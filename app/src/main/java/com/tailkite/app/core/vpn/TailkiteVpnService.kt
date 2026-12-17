package com.tailkite.app.core.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import android.util.Log
import androidx.core.app.NotificationCompat
import com.tailkite.app.MainActivity
import com.tailkite.app.R
import com.tailkite.app.core.engine.LibTailscaleBridge
import com.tailkite.app.model.RoutePolicy
import com.tailkite.app.model.VpnState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import libtailscale.IPNService
import libtailscale.Libtailscale
import libtailscale.VPNServiceBuilder
import java.net.Inet4Address
import java.net.InetAddress
import java.util.UUID

/**
 * TailKite 原生 Android VpnService，实现官方 libtailscale.IPNService。
 * 将 VpnService.Builder / protect(fd) 移交给 Go 内核建立真实 WireGuard TUN 隧道。
 */
class TailkiteVpnService : VpnService(), IPNService {

    private val instanceId: String = UUID.randomUUID().toString()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var closed: Boolean = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun id(): String = instanceId

    override fun newBuilder(): VPNServiceBuilder {
        val builder = Builder()
            .setSession("TailKite")
            .allowFamily(OsConstants.AF_INET)
            .allowFamily(OsConstants.AF_INET6)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }
        val physicalNetwork = findActivePhysicalNetwork()
        if (physicalNetwork != null) {
            builder.setUnderlyingNetworks(arrayOf(physicalNetwork))
        }
        Log.i("TailkiteVpnService", "newBuilder() called, underlyingNetwork=$physicalNetwork")
        return TailkiteVpnServiceBuilder(builder)
    }

    override fun updateVpnStatus(active: Boolean) {
        _vpnState.value = if (active) VpnState.CONNECTED else VpnState.DISCONNECTED
    }

    override fun close() {
        if (closed) return
        closed = true
        unregisterPhysicalNetworkCallback()
        runCatching { Libtailscale.serviceDisconnect(this) }
        disconnectVPN()
    }

    override fun disconnectVPN() {
        _vpnState.value = VpnState.DISCONNECTED
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                _vpnState.value = VpnState.DISCONNECTING
                close()
                return START_NOT_STICKY
            }
            ACTION_UPDATE_POLICY -> {
                val accountName = intent.getStringExtra(EXTRA_ACCOUNT_NAME) ?: currentAccountName
                val tailscaleIp = intent.getStringExtra(EXTRA_TAILSCALE_IP) ?: currentTailscaleIp
                val policyName = intent.getStringExtra(EXTRA_ROUTE_POLICY) ?: RoutePolicy.DIRECT_FIRST.name
                val policy = runCatching { RoutePolicy.valueOf(policyName) }.getOrDefault(RoutePolicy.DIRECT_FIRST)
                if (_vpnState.value == VpnState.CONNECTED) {
                    updateNotification(accountName, tailscaleIp, policy)
                }
                return START_STICKY
            }
            ACTION_START, null -> {
                val accountName = intent?.getStringExtra(EXTRA_ACCOUNT_NAME) ?: "TailKite"
                val tailscaleIp = intent?.getStringExtra(EXTRA_TAILSCALE_IP) ?: ""
                val policyName = intent?.getStringExtra(EXTRA_ROUTE_POLICY) ?: RoutePolicy.DIRECT_FIRST.name
                val policy = runCatching { RoutePolicy.valueOf(policyName) }.getOrDefault(RoutePolicy.DIRECT_FIRST)
                closed = false
                startNativeTunnel(accountName, tailscaleIp, policy)
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startNativeTunnel(accountName: String, tailscaleIp: String, policy: RoutePolicy) {
        currentAccountName = accountName
        currentTailscaleIp = tailscaleIp
        _vpnState.value = VpnState.CONNECTING
        startForeground(NOTIFICATION_ID, buildNotification(accountName, tailscaleIp, policy))
        registerPhysicalNetworkCallback()
        serviceScope.launch {
            runCatching {
                LibTailscaleBridge.ensureStarted(applicationContext)
                publishCurrentPhysicalNetwork()
                LibTailscaleBridge.applyNativeRoutePolicy(policy)
                Log.i("TailkiteVpnService", "Requesting native VPN tunnel for $accountName")
                Libtailscale.requestVPN(this@TailkiteVpnService)

                // 先翻转一次 WantRunning=false -> true，强制 Go 内核重新下发 router.Config 以触发 updateTUN 建立 tun0
                LibTailscaleBridge.callLocalApi(
                    method = "PATCH",
                    endpoint = "prefs",
                    bodyJson = """{"WantRunning":false,"WantRunningSet":true}"""
                )
                delay(250L)
                LibTailscaleBridge.callLocalApi(
                    method = "PATCH",
                    endpoint = "prefs",
                    bodyJson = """{"WantRunning":true,"WantRunningSet":true,"RouteAll":true,"RouteAllSet":true}"""
                )
            }.onFailure { err ->
                Log.e("TailkiteVpnService", "Failed to start native VPN tunnel", err)
                _vpnState.value = VpnState.ERROR
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun findActivePhysicalNetwork(): Network? {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        return cm.allNetworks.firstOrNull { net ->
            val caps = cm.getNetworkCapabilities(net)
            caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        } ?: cm.activeNetwork
    }

    private fun publishCurrentPhysicalNetwork(network: Network? = findActivePhysicalNetwork()) {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        if (network == null) {
            runCatching { Libtailscale.onAndroidNetworkChanged("", 0L, "", "") }
            return
        }
        val props = cm.getLinkProperties(network) ?: return
        val ifname = props.interfaceName.orEmpty()
        val gateway = props.routes
            .filter { it.isDefaultRoute && it.gateway != null }
            .sortedBy { if (it.gateway is Inet4Address) 0 else 1 }
            .firstNotNullOfOrNull { it.gateway?.hostAddress }
            .orEmpty()
        val dnsConfig = buildString {
            props.dnsServers.forEach { ip ->
                ip.hostAddress?.let { append(it).append(' ') }
            }
            props.domains?.let { append('\n').append(it) }
        }
        Log.i("TailkiteVpnService", "Publishing physical network: ifname=$ifname gateway=$gateway")
        runCatching {
            Libtailscale.onAndroidNetworkChanged(ifname, network.networkHandle, gateway, dnsConfig)
        }
    }

    private fun registerPhysicalNetworkCallback() {
        unregisterPhysicalNetworkCallback()
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                setUnderlyingNetworks(arrayOf(network))
                publishCurrentPhysicalNetwork(network)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) {
                publishCurrentPhysicalNetwork(network)
            }
        }
        networkCallback = cb
        runCatching { cm.registerNetworkCallback(req, cb) }
    }

    private fun unregisterPhysicalNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    override fun onRevoke() {
        close()
        super.onRevoke()
    }

    override fun onDestroy() {
        if (!closed) {
            close()
        }
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
                setShowBadge(false)
            }
            manager?.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(accountName: String, tailscaleIp: String, policy: RoutePolicy) {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, buildNotification(accountName, tailscaleIp, policy))
    }

    private fun buildNotification(
        accountName: String,
        tailscaleIp: String,
        policy: RoutePolicy
    ): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, TailkiteVpnService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val subtitle = buildString {
            if (tailscaleIp.isNotBlank()) {
                append(tailscaleIp)
                append(" · ")
            }
            append(policy.label)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_notification)
            .setContentTitle("TailKite · $accountName")
            .setContentText(subtitle)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .addAction(0, "断开", stopPendingIntent)
            .build()
    }

    private class TailkiteVpnServiceBuilder(
        private val builder: VpnService.Builder
    ) : VPNServiceBuilder {
        override fun setMTU(mtu: Int) {
            builder.setMtu(mtu)
        }

        override fun addDNSServer(server: String) {
            builder.addDnsServer(server)
        }

        override fun addSearchDomain(domain: String) {
            builder.addSearchDomain(domain)
        }

        override fun addRoute(prefix: String, mask: Int) {
            builder.addRoute(prefix, mask)
        }

        override fun excludeRoute(prefix: String, mask: Int) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val addr = InetAddress.getByName(prefix)
                builder.excludeRoute(IpPrefix(addr, mask))
            }
        }

        override fun addAddress(address: String, mask: Int) {
            builder.addAddress(address, mask)
        }

        override fun establish(): libtailscale.ParcelFileDescriptor? {
            val established = builder.establish()
            Log.i("TailkiteVpnService", "TUN establish() result=${established != null}")
            return established?.let { TailkiteParcelFileDescriptor(it) }
        }
    }

    private class TailkiteParcelFileDescriptor(
        private val fd: ParcelFileDescriptor
    ) : libtailscale.ParcelFileDescriptor {
        override fun detach(): Int = fd.detachFd()
    }

    companion object {
        const val ACTION_START = "com.tailkite.app.vpn.START"
        const val ACTION_STOP = "com.tailkite.app.vpn.STOP"
        const val ACTION_UPDATE_POLICY = "com.tailkite.app.vpn.UPDATE_POLICY"

        const val EXTRA_ACCOUNT_NAME = "extra_account_name"
        const val EXTRA_TAILSCALE_IP = "extra_tailscale_ip"
        const val EXTRA_ROUTE_POLICY = "extra_route_policy"

        private const val CHANNEL_ID = "tailkite_vpn_channel"
        private const val NOTIFICATION_ID = 10086

        private var currentAccountName: String = "TailKite"
        private var currentTailscaleIp: String = ""

        private val _vpnState = MutableStateFlow(VpnState.DISCONNECTED)
        val vpnState: StateFlow<VpnState> = _vpnState.asStateFlow()

        fun markConnectedIfConnecting() {
            if (_vpnState.value == VpnState.CONNECTING) {
                _vpnState.value = VpnState.CONNECTED
            }
        }

        fun start(
            context: Context,
            accountName: String,
            tailscaleIp: String,
            policy: RoutePolicy
        ) {
            val intent = Intent(context, TailkiteVpnService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_ACCOUNT_NAME, accountName)
                putExtra(EXTRA_TAILSCALE_IP, tailscaleIp)
                putExtra(EXTRA_ROUTE_POLICY, policy.name)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, TailkiteVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun updatePolicy(
            context: Context,
            accountName: String,
            tailscaleIp: String,
            policy: RoutePolicy
        ) {
            val intent = Intent(context, TailkiteVpnService::class.java).apply {
                action = ACTION_UPDATE_POLICY
                putExtra(EXTRA_ACCOUNT_NAME, accountName)
                putExtra(EXTRA_TAILSCALE_IP, tailscaleIp)
                putExtra(EXTRA_ROUTE_POLICY, policy.name)
            }
            context.startService(intent)
        }
    }
}
