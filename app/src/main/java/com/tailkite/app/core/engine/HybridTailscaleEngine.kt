package com.tailkite.app.core.engine

import android.content.Context
import android.os.SystemClock
import com.tailkite.app.core.api.TailscaleApiClient
import com.tailkite.app.core.network.NetworkProbe
import com.tailkite.app.core.vpn.TailkiteVpnService
import com.tailkite.app.model.AccountProfile
import com.tailkite.app.model.LinkMetrics
import com.tailkite.app.model.LinkPathType
import com.tailkite.app.model.LocalNetworkInfo
import com.tailkite.app.model.RoutePolicy
import com.tailkite.app.model.TailscaleDevice
import com.tailkite.app.model.TrafficSample
import com.tailkite.app.model.VpnState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Tailscale 生产引擎实现：
 * 驱动 libtailscale.aar Go 内核建立真实 WireGuard TUN 隧道，通过进程内 LocalAPI 采集
 * 实时流量、Peer 状态、OAuth 登录链接与 Disco Ping 链路质量，并在绑定 API 凭证时调用官方 REST API v2。
 */
class HybridTailscaleEngine(
    private val context: Context,
    private val apiClient: TailscaleApiClient,
    private val networkProbe: NetworkProbe,
    private val localApiClient: LocalApiClient = LocalApiClient()
) : TailscaleEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val vpnState: StateFlow<VpnState> = TailkiteVpnService.vpnState

    private val _localNetworkInfo = MutableStateFlow(LocalNetworkInfo(tailscaleIp = "未分配", lanIp = "--"))
    override val localNetworkInfo: StateFlow<LocalNetworkInfo> = _localNetworkInfo.asStateFlow()

    private val _devices = MutableStateFlow<List<TailscaleDevice>>(emptyList())
    override val devices: StateFlow<List<TailscaleDevice>> = _devices.asStateFlow()

    private val _linkMetrics = MutableStateFlow(LinkMetrics())
    override val linkMetrics: StateFlow<LinkMetrics> = _linkMetrics.asStateFlow()

    private val _trafficHistory = MutableStateFlow<List<TrafficSample>>(emptyList())
    override val trafficHistory: StateFlow<List<TrafficSample>> = _trafficHistory.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    override val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _authUrlEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    override val authUrlEvents: SharedFlow<String> = _authUrlEvents.asSharedFlow()

    private val _loginCompletedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    override val loginCompletedEvents: SharedFlow<Unit> = _loginCompletedEvents.asSharedFlow()

    private val pingLatencyWindow = ArrayDeque<Double>()
    private var pingSentCount = 0
    private var cachedDerpMap: LocalDerpMapDto? = null
    private val knownTargetPublicEndpoints = mutableMapOf<String, String>()

    @Volatile private var currentPolicy: RoutePolicy = RoutePolicy.DIRECT_FIRST
    private val trafficLock = Any()
    private val telemetryMutex = Mutex()
    private var selectedTargetId: String? = null
    private var lastPeerCounters: PeerTrafficCounters? = null
    private var telemetryJob: Job? = null
    private var lastAuthUrlEmitted: String? = null
    private var awaitingLoginCompletion: Boolean = false
    private var profileIdBeforeLogin: String? = null
    private var notifyWatcherStarted = false

    init {
        startTelemetryLoop()
    }

    private fun ensureNativeKernelInitialized() {
        LibTailscaleBridge.ensureStarted(context)
        if (!notifyWatcherStarted) {
            notifyWatcherStarted = true
            LibTailscaleBridge.watchNotifications(mask = 0L) { notifyJson ->
                val parsed = localApiClient.parseNotify(notifyJson) ?: return@watchNotifications
                val url = parsed.browseToUrl
                if (!url.isNullOrBlank() && url != lastAuthUrlEmitted) {
                    lastAuthUrlEmitted = url
                    awaitingLoginCompletion = true
                    _authUrlEvents.tryEmit(url)
                }
                // LoginFinished 或进入 Stopped(4) / Running(6) 且正在等待登录完成时，自动通知关闭 WebView
                if (parsed.loginFinished || (awaitingLoginCompletion && (parsed.backendStateCode == 4 || parsed.backendStateCode == 6))) {
                    awaitingLoginCompletion = false
                    lastAuthUrlEmitted = null
                    profileIdBeforeLogin = null
                    _loginCompletedEvents.tryEmit(Unit)
                }
            }
        }
    }

    override suspend fun startVpn(account: AccountProfile?, policy: RoutePolicy) {
        currentPolicy = policy
        ensureNativeKernelInitialized()
        LibTailscaleBridge.applyNativeRoutePolicy(policy)
        TailkiteVpnService.start(
            context = context,
            accountName = account?.displayName ?: "Tailscale",
            tailscaleIp = account?.cachedTailscaleIp.orEmpty(),
            policy = policy
        )
        val status = localApiClient.getStatus().getOrNull()
        if (status != null) {
            if (status.authURL.isNotBlank() && status.authURL != lastAuthUrlEmitted) {
                lastAuthUrlEmitted = status.authURL
                _authUrlEvents.tryEmit(status.authURL)
            } else if (status.backendState == "NeedsLogin") {
                localApiClient.startInteractiveLogin()
            }
        }
    }

    override suspend fun stopVpn() {
        if (LibTailscaleBridge.getAppOrNull() != null) {
            localApiClient.setWantRunning(false)
        }
        TailkiteVpnService.stop(context)
        synchronized(trafficLock) {
            lastPeerCounters = null
        }
    }

    override suspend fun triggerInteractiveLogin() {
        ensureNativeKernelInitialized()
        lastAuthUrlEmitted = null
        awaitingLoginCompletion = true

        // 如果当前内核已经登录了一个账号，先记住原 Profile ID 再切到新空 Profile，
        // 避免覆盖已有账号，也便于用户直接取消退出登录页时自动切回原账号。
        val existingStatus = localApiClient.getStatus().getOrNull()
        val currentProfileId = localApiClient.getCurrentProfile().getOrNull()?.id?.takeIf { it.isNotBlank() }
        if (existingStatus != null && existingStatus.backendState != "NeedsLogin" && existingStatus.self != null) {
            profileIdBeforeLogin = currentProfileId
            localApiClient.switchProfile("")
        } else {
            profileIdBeforeLogin = currentProfileId
        }

        localApiClient.startInteractiveLogin().onFailure { err ->
            _lastError.value = err.message ?: "无法启动登录流程，请稍后重试"
        }
        val url = localApiClient.getStatus().getOrNull()?.authURL
        if (!url.isNullOrBlank() && url != lastAuthUrlEmitted) {
            lastAuthUrlEmitted = url
            _authUrlEvents.tryEmit(url)
        }
    }

    override suspend fun cancelInteractiveLogin() {
        // 先关闭等待登录标志，防止后续切回旧 Profile 触发的状态变化误报登录成功
        awaitingLoginCompletion = false
        lastAuthUrlEmitted = null
        val prevId = profileIdBeforeLogin
        profileIdBeforeLogin = null
        if (prevId.isNullOrBlank()) return

        ensureNativeKernelInitialized()
        val status = localApiClient.getStatus().getOrNull()
        val current = localApiClient.getCurrentProfile().getOrNull()
        val loginNotFinished = status == null || status.backendState == "NeedsLogin" || status.self == null
        if (loginNotFinished) {
            val tempEmptyId = current?.id?.takeIf {
                it.isNotBlank() && it != prevId && current.userProfile?.loginName.isNullOrBlank()
            }
            localApiClient.switchProfile(prevId)
            if (tempEmptyId != null) {
                localApiClient.deleteProfile(tempEmptyId)
            }
        }
    }

    override suspend fun fetchNativeProfiles(): Pair<List<AccountProfile>, String?> {
        ensureNativeKernelInitialized()
        val profiles = localApiClient.listProfiles().getOrDefault(emptyList())
        val current = localApiClient.getCurrentProfile().getOrNull()
        val status = localApiClient.getStatus().getOrNull()
        return localApiClient.mapProfilesToAccounts(profiles, current, status)
    }

    override suspend fun switchNativeProfile(profileId: String): Result<Unit> {
        ensureNativeKernelInitialized()
        return localApiClient.switchProfile(profileId).onSuccess {
            synchronized(trafficLock) {
                lastPeerCounters = null
                _trafficHistory.value = emptyList()
            }
        }
    }

    override suspend fun deleteNativeProfile(profileId: String): Result<Unit> {
        ensureNativeKernelInitialized()
        return localApiClient.deleteProfile(profileId)
    }

    override suspend fun setRoutePolicy(policy: RoutePolicy, account: AccountProfile?) {
        currentPolicy = policy
        pingLatencyWindow.clear()
        pingSentCount = 0

        if (vpnState.value == VpnState.CONNECTED) {
            TailkiteVpnService.updatePolicy(
                context = context,
                accountName = account?.displayName ?: "Tailscale",
                tailscaleIp = account?.cachedTailscaleIp.orEmpty(),
                policy = policy
            )
        }
        // 通过 Go 内核 envknob.Setenv + DebugRebind() 真正切换底层数据面路径
        LibTailscaleBridge.applyNativeRoutePolicy(policy)

        if (vpnState.value == VpnState.CONNECTED) {
            // 等待 DebugRebind 生效后发起真实 Ping，完全由内核真实回包更新 UI，不做虚假切换
            delay(350L)
            sampleTelemetry(doPing = true)
        }
    }

    override suspend fun selectMonitorTarget(deviceId: String) {
        synchronized(trafficLock) {
            updateMonitorTarget(deviceId)
        }
    }

    override suspend fun refreshNetworkInfo(account: AccountProfile?) {
        ensureNativeKernelInitialized()
        var tailscaleIp = account?.cachedTailscaleIp.orEmpty()
        var hostname = account?.cachedHostname.orEmpty()

        localApiClient.getStatus().getOrNull()?.self?.let { self ->
            self.tailscaleIPs?.firstOrNull { !it.contains(":") }?.let { tailscaleIp = it }
            if (self.hostName.isNotBlank()) hostname = self.hostName
        }

        val info = networkProbe.probe(
            tailscaleIp = tailscaleIp,
            hostname = hostname
        )
        _localNetworkInfo.value = info
    }

    override suspend fun refreshDevices(account: AccountProfile?) {
        ensureNativeKernelInitialized()
        val nativeDevices = localApiClient.getStatus().getOrNull()
            ?.let { localApiClient.mapStatusToDevices(it) }
            .orEmpty()

        val apiDevices = if (account != null && account.hasControlPlaneCredentials) {
            apiClient.fetchDevices(account).getOrElse { err ->
                _lastError.value = err.message
                emptyList()
            }
        } else {
            emptyList()
        }

        val merged = mergeNativeAndApiDevices(nativeDevices, apiDevices)
        _devices.value = merged
        ensureValidTarget(merged)
    }

    override suspend fun approveDevice(
        account: AccountProfile,
        deviceId: String
    ): Result<Unit> {
        return if (account.hasControlPlaneCredentials) {
            apiClient.authorizeDevice(account, deviceId, authorized = true).also { res ->
                if (res.isSuccess) refreshDevices(account)
                else _lastError.value = res.exceptionOrNull()?.message
            }
        } else {
            Result.failure(IllegalStateException("请在「设置」中为当前账号配置 Tailscale API Token 或 OAuth 凭证后再执行审批"))
        }
    }

    override suspend fun rejectDevice(
        account: AccountProfile,
        deviceId: String
    ): Result<Unit> {
        return if (account.hasControlPlaneCredentials) {
            apiClient.deleteDevice(account, deviceId).also { res ->
                if (res.isSuccess) refreshDevices(account)
                else _lastError.value = res.exceptionOrNull()?.message
            }
        } else {
            Result.failure(IllegalStateException("请在「设置」中为当前账号配置 Tailscale API Token 或 OAuth 凭证"))
        }
    }

    override fun clearError() {
        _lastError.value = null
    }

    private fun mergeNativeAndApiDevices(
        nativeDevices: List<TailscaleDevice>,
        apiDevices: List<TailscaleDevice>
    ): List<TailscaleDevice> {
        if (apiDevices.isEmpty()) return nativeDevices
        if (nativeDevices.isEmpty()) return apiDevices
        val nativeByIp = nativeDevices.associateBy { it.tailscaleIp }
        val merged = apiDevices.map { apiDev ->
            val native = nativeByIp[apiDev.tailscaleIp]
            if (native != null) {
                apiDev.copy(
                    isOnline = native.isOnline || apiDev.isOnline,
                    lanIp = if (apiDev.lanIp != "--") apiDev.lanIp else native.lanIp
                )
            } else {
                apiDev
            }
        }.toMutableList()
        val existingIps = merged.map { it.tailscaleIp }.toSet()
        nativeDevices.filter { it.tailscaleIp !in existingIps }.forEach { merged.add(it) }
        return merged
    }

    private fun ensureValidTarget(list: List<TailscaleDevice>) = synchronized(trafficLock) {
        val authorized = list.filter { it.authorized }
        if (authorized.none { it.id == selectedTargetId }) {
            updateMonitorTarget(authorized.firstOrNull { it.isOnline }?.id ?: authorized.firstOrNull()?.id)
        }
    }

    private fun updateMonitorTarget(deviceId: String?) {
        if (selectedTargetId == deviceId) return
        selectedTargetId = deviceId
        lastPeerCounters = null
        _trafficHistory.value = emptyList()
        pingLatencyWindow.clear()
        pingSentCount = 0
    }

    private fun startTelemetryLoop() {
        telemetryJob?.cancel()
        telemetryJob = scope.launch {
            var tick = 0
            while (isActive) {
                delay(1000L)
                tick++
                sampleTelemetry(doPing = tick % 3 == 0)
            }
        }
    }

    private suspend fun sampleTelemetry(doPing: Boolean) = telemetryMutex.withLock {
        pollNativeTelemetry(doPing)
    }

    private suspend fun pollNativeTelemetry(doPing: Boolean) {
        if (LibTailscaleBridge.getAppOrNull() == null) return
        val status = localApiClient.getStatus().getOrNull() ?: return
        val sampledAt = SystemClock.elapsedRealtime()

        // 同步 Go 内核 Running 状态到 VpnService，避免一直卡在「连接中」
        if (status.backendState == "Running" && vpnState.value == VpnState.CONNECTING) {
            TailkiteVpnService.markConnectedIfConnecting()
        }

        // 兜底检测登录完成：若正在等待登录，且内核状态已离开 NeedsLogin 且 AuthURL 已清空
        if (awaitingLoginCompletion && status.backendState != "NeedsLogin" && status.authURL.isBlank() && status.self != null) {
            awaitingLoginCompletion = false
            lastAuthUrlEmitted = null
            _loginCompletedEvents.tryEmit(Unit)
        }

        status.self?.tailscaleIPs?.firstOrNull { !it.contains(":") }?.let { ip ->
            if (_localNetworkInfo.value.tailscaleIp != ip) {
                _localNetworkInfo.value = _localNetworkInfo.value.copy(
                    tailscaleIp = ip,
                    hostname = status.self.hostName.ifBlank { _localNetworkInfo.value.hostname }
                )
            }
        }

        // 实时同步 Go 内核 Peer 列表（解决连接后目的链路与组网列表未刷新问题）
        val nativeDevices = localApiClient.mapStatusToDevices(status)
        if (nativeDevices.isNotEmpty()) {
            val currentDevices = _devices.value
            val nativeAddresses = nativeDevices.mapTo(mutableSetOf()) { it.tailscaleIp }
            // Keep control-plane device IDs for peers that are still present in LocalAPI.
            val currentMetadata = currentDevices.mapNotNull { device ->
                when {
                    !device.authorized -> device
                    device.tailscaleIp in nativeAddresses -> device.copy(isOnline = false)
                    else -> null
                }
            }
            val merged = mergeNativeAndApiDevices(nativeDevices, currentMetadata)
            if (merged != currentDevices) {
                _devices.value = merged
            }
            ensureValidTarget(_devices.value)
        }

        val isEffectivelyConnected = vpnState.value == VpnState.CONNECTED && status.backendState == "Running"
        val (target, peerDtoForTarget) = synchronized(trafficLock) {
            val devices = _devices.value
            ensureValidTarget(devices)
            val target = devices.firstOrNull { it.id == selectedTargetId }
            val peer = target?.let { device ->
                status.peer?.entries?.firstOrNull { (_, candidate) ->
                    val addresses = candidate.tailscaleIPs.orEmpty()
                    device.tailscaleIp in addresses || device.ipv6 in addresses
                }
            }
            val counters = peer?.takeIf { isEffectivelyConnected }?.let {
                PeerTrafficCounters(it.key, sampledAt, it.value.rxBytes, it.value.txBytes)
            }
            if (target != null) {
                val sample = counters?.sampleSince(lastPeerCounters) ?: TrafficSample(sampledAt, 0L, 0L)
                _trafficHistory.value = (_trafficHistory.value + sample).takeLast(45)
            }
            lastPeerCounters = counters
            target to peer?.value
        }

        if (target == null) {
            _linkMetrics.value = LinkMetrics(statusText = "暂无可用目标节点")
            return
        }

        if (!isEffectivelyConnected) {
            _linkMetrics.value = LinkMetrics(
                targetDeviceId = target.id,
                targetDeviceName = target.name,
                targetTailscaleIp = target.tailscaleIp,
                targetLanIp = target.lanIp,
                pathType = LinkPathType.DIRECT,
                relayLabel = "未连接",
                relayEndpoint = "--",
                statusText = "未连接"
            )
            return
        }

        // 先根据 Peer 当前信息立即填充目标元数据，避免等待首次 Ping 时空白
        peerDtoForTarget?.curAddr?.takeIf { it.isNotBlank() }?.let { addr ->
            knownTargetPublicEndpoints[target.id] = addr
        }
        val knownPublicEndpoint = knownTargetPublicEndpoints[target.id] ?: "--"

        if (_linkMetrics.value.targetDeviceId != target.id || _linkMetrics.value.relayEndpoint == "--") {
            val curAddr = peerDtoForTarget?.curAddr.orEmpty()
            val relayCode = peerDtoForTarget?.relay.orEmpty()
            val initPathType = when {
                curAddr.startsWith("192.168.") || curAddr.startsWith("10.") -> LinkPathType.LAN
                curAddr.isNotBlank() -> LinkPathType.DIRECT
                currentPolicy == RoutePolicy.FORCE_DIRECT -> LinkPathType.DIRECT
                else -> LinkPathType.RELAY
            }
            val initLabel = when (initPathType) {
                LinkPathType.LAN -> "局域网内网"
                LinkPathType.DIRECT -> if (curAddr.isBlank()) "直连不可达" else "P2P 直连"
                LinkPathType.RELAY -> if (relayCode.isNotBlank()) "DERP · ${relayCode.uppercase()}" else "DERP 中继"
            }
            _linkMetrics.value = _linkMetrics.value.copy(
                targetDeviceId = target.id,
                targetDeviceName = target.name,
                targetTailscaleIp = target.tailscaleIp,
                targetLanIp = target.lanIp,
                targetPublicEndpoint = knownPublicEndpoint,
                pathType = initPathType,
                relayLabel = initLabel,
                relayEndpoint = when {
                    curAddr.isNotBlank() -> curAddr
                    currentPolicy == RoutePolicy.FORCE_DIRECT -> "--"
                    relayCode.isNotBlank() -> "DERP($relayCode)"
                    else -> target.tailscaleIp
                },
                statusText = initLabel
            )
        }

        val shouldPingNow = (doPing || pingSentCount == 0) && target.tailscaleIp != "--"
        if (shouldPingNow) {
            pingSentCount++
            val pingRes = localApiClient.ping(target.tailscaleIp, type = "disco").getOrNull()
            val isRelay = pingRes != null && (pingRes.endpoint.isBlank() || pingRes.derpRegionCode.isNotBlank())
            if (pingRes != null && pingRes.err.isBlank() && pingRes.latencySeconds > 0 &&
                !(currentPolicy == RoutePolicy.FORCE_DIRECT && isRelay)
            ) {
                val ms = pingRes.latencySeconds * 1000.0
                if (pingLatencyWindow.size >= 15) pingLatencyWindow.removeFirst()
                pingLatencyWindow.addLast(ms)

                val (avg, jitter, loss) = calculateMetricsStats(pingLatencyWindow.toList(), pingSentCount.coerceAtMost(15))
                if (!isRelay && pingRes.endpoint.isNotBlank()) {
                    knownTargetPublicEndpoints[target.id] = pingRes.endpoint
                }
                val targetPubEp = knownTargetPublicEndpoints[target.id] ?: "--"

                val isLan = !isRelay && (pingRes.endpoint.startsWith("192.168.") || pingRes.endpoint.startsWith("10."))
                val pathType = when {
                    isRelay -> LinkPathType.RELAY
                    isLan -> LinkPathType.LAN
                    else -> LinkPathType.DIRECT
                }
                val regionCode = pingRes.derpRegionCode
                    .ifBlank { peerDtoForTarget?.relay.orEmpty() }
                    .ifBlank { "DERP" }
                    .uppercase()
                val relayLabel = when (pathType) {
                    LinkPathType.LAN -> "局域网内网"
                    LinkPathType.DIRECT -> "P2P 直连"
                    LinkPathType.RELAY -> "DERP · $regionCode"
                }
                val endpoint = if (isRelay) {
                    resolveDerpNodeEndpoint(pingRes.derpRegionId, regionCode)
                } else {
                    pingRes.endpoint
                }

                _linkMetrics.value = LinkMetrics(
                    targetDeviceId = target.id,
                    targetDeviceName = target.name,
                    targetTailscaleIp = target.tailscaleIp,
                    targetLanIp = target.lanIp,
                    targetPublicEndpoint = targetPubEp,
                    pathType = pathType,
                    relayLabel = relayLabel,
                    relayEndpoint = endpoint,
                    latencyMs = avg,
                    jitterMs = jitter,
                    packetLossPercent = loss,
                    statusText = relayLabel,
                    updatedAtMillis = System.currentTimeMillis()
                )
            } else if (currentPolicy == RoutePolicy.FORCE_DIRECT) {
                val (avg, jitter, loss) = calculateMetricsStats(pingLatencyWindow.toList(), pingSentCount.coerceAtMost(15))
                _linkMetrics.value = _linkMetrics.value.copy(
                    pathType = LinkPathType.DIRECT,
                    relayLabel = "直连不可达",
                    relayEndpoint = "--",
                    latencyMs = avg,
                    jitterMs = jitter,
                    packetLossPercent = loss,
                    statusText = "直连不可达"
                )
            }
        }
    }

    private suspend fun resolveDerpNodeEndpoint(regionId: Int, regionCode: String): String {
        val map = cachedDerpMap ?: localApiClient.getDerpMap().getOrNull()?.also { cachedDerpMap = it }
        if (map != null) {
            val region = map.regions[regionId.toString()]
                ?: map.regions.values.firstOrNull { it.regionCode.equals(regionCode, ignoreCase = true) }
            val node = region?.nodes?.firstOrNull { it.ipv4.isNotBlank() }
                ?: region?.nodes?.firstOrNull { it.ipv6.isNotBlank() }
                ?: region?.nodes?.firstOrNull()
            if (node != null) {
                val port = if (node.derpPort > 0) node.derpPort else 443
                val host = node.ipv4.ifBlank { node.ipv6.ifBlank { node.hostName } }
                if (host.isNotBlank()) return "$host:$port"
            }
        }
        return "DERP($regionCode)"
    }

    companion object {
        fun calculateMetricsStats(samplesMs: List<Double>, totalSent: Int): Triple<Double, Double, Double> {
            if (totalSent <= 0) return Triple(0.0, 0.0, 0.0)
            if (samplesMs.isEmpty()) return Triple(0.0, 0.0, 100.0)
            val avg = samplesMs.average()
            val jitter = if (samplesMs.size < 2) {
                0.0
            } else {
                samplesMs.zipWithNext { a, b -> abs(b - a) }.average()
            }
            val loss = ((totalSent - samplesMs.size).coerceAtLeast(0).toDouble() / totalSent) * 100.0
            return Triple(avg, jitter, loss)
        }
    }
}
