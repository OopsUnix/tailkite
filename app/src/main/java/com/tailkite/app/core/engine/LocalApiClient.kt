package com.tailkite.app.core.engine

import com.tailkite.app.model.AccountProfile
import com.tailkite.app.model.AuthType
import com.tailkite.app.model.TailscaleDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.net.URLEncoder

/**
 * 进程内 Tailscale LocalAPI 客户端（通过 LibTailscaleBridge 直接调用 Go 内核，无网络开销）。
 */
class LocalApiClient(
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    suspend fun getStatus(): Result<LocalStatusDto> = withContext(Dispatchers.IO) {
        LibTailscaleBridge.callLocalApi("GET", "status").mapCatching { (code, body) ->
            if (code !in 200..299) error("LocalAPI status 失败 ($code): $body")
            json.decodeFromString<LocalStatusDto>(body)
        }
    }

    suspend fun getDerpMap(): Result<LocalDerpMapDto> = withContext(Dispatchers.IO) {
        LibTailscaleBridge.callLocalApi("GET", "derpmap").mapCatching { (code, body) ->
            if (code !in 200..299) error("LocalAPI derpmap 失败 ($code): $body")
            json.decodeFromString<LocalDerpMapDto>(body)
        }
    }

    suspend fun listProfiles(): Result<List<LocalLoginProfileDto>> = withContext(Dispatchers.IO) {
        LibTailscaleBridge.callLocalApi("GET", "profiles/").mapCatching { (code, body) ->
            if (code !in 200..299) error("LocalAPI profiles 失败 ($code): $body")
            if (body.isBlank() || body.trim() == "null") emptyList()
            else json.decodeFromString<List<LocalLoginProfileDto>>(body)
        }
    }

    suspend fun getCurrentProfile(): Result<LocalLoginProfileDto?> = withContext(Dispatchers.IO) {
        LibTailscaleBridge.callLocalApi("GET", "profiles/current").mapCatching { (code, body) ->
            if (code !in 200..299) return@mapCatching null
            if (body.isBlank() || body.trim() == "null") null
            else json.decodeFromString<LocalLoginProfileDto>(body)
        }
    }

    suspend fun switchProfile(profileId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val endpoint = if (profileId.isBlank()) "profiles/" else "profiles/$profileId"
        val method = if (profileId.isBlank()) "PUT" else "POST"
        LibTailscaleBridge.callLocalApi(method, endpoint).mapCatching { (code, body) ->
            if (code !in 200..299) error("LocalAPI 切换账号失败 ($code): $body")
        }
    }

    suspend fun deleteProfile(profileId: String): Result<Unit> = withContext(Dispatchers.IO) {
        LibTailscaleBridge.callLocalApi("DELETE", "profiles/$profileId").mapCatching { (code, body) ->
            if (code !in 200..299) error("LocalAPI 删除账号失败 ($code): $body")
        }
    }

    suspend fun setWantRunning(wantRunning: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val payload = """{"WantRunning":$wantRunning,"WantRunningSet":true}"""
        LibTailscaleBridge.callLocalApi("PATCH", "prefs", payload).mapCatching { (code, body) ->
            if (code !in 200..299) error("LocalAPI prefs 失败 ($code): $body")
        }
    }

    suspend fun startInteractiveLogin(): Result<Unit> = withContext(Dispatchers.IO) {
        LibTailscaleBridge.callLocalApi("POST", "login-interactive").mapCatching { (code, body) ->
            if (code !in 200..299) error("LocalAPI login-interactive 失败 ($code): $body")
        }
    }

    suspend fun ping(ip: String, type: String = "disco"): Result<LocalPingResultDto> =
        withContext(Dispatchers.IO) {
            val encodedIp = URLEncoder.encode(ip, "UTF-8")
            val endpoint = "ping?ip=$encodedIp&type=$type"
            LibTailscaleBridge.callLocalApi("POST", endpoint, timeoutMillis = 4_500L)
                .mapCatching { (code, body) ->
                    if (code !in 200..299) error("LocalAPI ping 失败 ($code): $body")
                    json.decodeFromString<LocalPingResultDto>(body)
                }
        }

    fun parseNotify(notifyJson: String): ParsedNotify? = runCatching {
        val dto = json.decodeFromString<IpnNotifyDto>(notifyJson)
        ParsedNotify(
            browseToUrl = dto.browseToURL?.takeIf { it.startsWith("http") },
            loginFinished = dto.loginFinished != null,
            backendStateCode = dto.state
        )
    }.getOrNull()

    fun mapProfilesToAccounts(
        profiles: List<LocalLoginProfileDto>,
        currentProfile: LocalLoginProfileDto?,
        status: LocalStatusDto?
    ): Pair<List<AccountProfile>, String?> {
        val selfIp = status?.self?.tailscaleIPs?.firstOrNull { !it.contains(":") }.orEmpty()
        val selfHostname = status?.self?.hostName.orEmpty()
        val currentTailnet = status?.currentTailnet?.name.orEmpty()
        val currentMagicDns = status?.currentTailnet?.magicDnsSuffix?.trimEnd('.').orEmpty()
        val currentId = currentProfile?.id?.takeIf { it.isNotBlank() }

        val mapped = profiles
            .filter { p ->
                p.id.isNotBlank() && (
                    !p.userProfile?.loginName.isNullOrBlank() ||
                        p.name.isNotBlank() ||
                        !p.networkProfile?.domainName.isNullOrBlank()
                    )
            }
            .map { p ->
                val isCurrent = p.id == currentId
                val email = p.userProfile?.loginName
                    ?.takeIf { it.isNotBlank() }
                    ?: p.name.takeIf { it.contains("@") }
                    ?: "tailscale-user"
                val tailnet = p.networkProfile?.domainName
                    ?.takeIf { it.isNotBlank() }
                    ?: (if (isCurrent) currentTailnet else "")
                    ?: "-"
                val dnsName = p.networkProfile?.magicDnsName
                    ?.trimEnd('.')
                    ?.takeIf { it.isNotBlank() }
                    ?: (if (isCurrent) currentMagicDns else "")
                val displayName = p.userProfile?.displayName
                    ?.takeIf { it.isNotBlank() }
                    ?: p.name.takeIf { it.isNotBlank() }
                    ?: email.substringBefore("@")

                AccountProfile(
                    id = p.id,
                    displayName = displayName,
                    email = email,
                    tailnet = tailnet.ifBlank { "-" },
                    tailnetDnsName = dnsName,
                    authType = AuthType.API_KEY,
                    cachedTailscaleIp = if (isCurrent) selfIp else "",
                    cachedHostname = if (isCurrent) selfHostname else "",
                    isLoggedIn = true
                )
            }.toMutableList()

        // 兜底：若 profiles 接口暂时为空，但 status.self 已有有效登录节点
        if (mapped.isEmpty() && status?.self != null && selfIp.isNotBlank()) {
            val selfUser = status.user?.values?.firstOrNull()
            val fallbackId = currentId ?: status.self.id.ifBlank { "tailscale-current" }
            val email = selfUser?.loginName?.takeIf { it.isNotBlank() } ?: "tailscale-user"
            val displayName = selfUser?.displayName?.takeIf { it.isNotBlank() }
                ?: email.substringBefore("@")
            mapped.add(
                AccountProfile(
                    id = fallbackId,
                    displayName = displayName,
                    email = email,
                    tailnet = currentTailnet.ifBlank { "-" },
                    tailnetDnsName = currentMagicDns,
                    authType = AuthType.API_KEY,
                    cachedTailscaleIp = selfIp,
                    cachedHostname = selfHostname,
                    isLoggedIn = true
                )
            )
            return mapped to fallbackId
        }

        return mapped to (currentId ?: mapped.firstOrNull()?.id)
    }

    fun mapStatusToDevices(status: LocalStatusDto): List<TailscaleDevice> {
        val peers = status.peer ?: return emptyList()
        return peers.values.map { p ->
            val ipv4 = p.tailscaleIPs?.firstOrNull { !it.contains(":") } ?: "--"
            val ipv6 = p.tailscaleIPs?.firstOrNull { it.contains(":") } ?: ""
            val name = p.hostName.ifBlank { p.dnsName.substringBefore(".") }.ifBlank { p.id }
            val lanIp = p.curAddr
                ?.substringBeforeLast(":")
                ?.takeIf { it.startsWith("192.168.") || it.startsWith("10.") || it.startsWith("172.") }
                ?: "--"
            val routes = p.primaryRoutes.orEmpty()
            TailscaleDevice(
                id = p.id.ifBlank { ipv4 },
                name = name,
                hostname = p.hostName.ifBlank { name },
                os = p.os.ifBlank { "unknown" },
                lanIp = lanIp,
                tailscaleIp = ipv4,
                ipv6 = ipv6,
                isOnline = p.online,
                lastSeenText = if (p.online) "当前在线" else "离线",
                authorized = true,
                advertisedRoutes = routes,
                enabledRoutes = routes,
                isExitNode = p.exitNode,
                isExitNodeOption = p.exitNodeOption
            )
        }
    }
}

data class ParsedNotify(
    val browseToUrl: String?,
    val loginFinished: Boolean,
    val backendStateCode: Int?
)

@Serializable
data class LocalStatusDto(
    @SerialName("BackendState") val backendState: String = "",
    @SerialName("AuthURL") val authURL: String = "",
    @SerialName("Self") val self: LocalPeerDto? = null,
    @SerialName("Peer") val peer: Map<String, LocalPeerDto>? = null,
    @SerialName("CurrentTailnet") val currentTailnet: LocalTailnetDto? = null,
    @SerialName("User") val user: Map<String, LocalUserProfileDto>? = null
)

@Serializable
data class LocalTailnetDto(
    @SerialName("Name") val name: String = "",
    @SerialName("MagicDNSSuffix") val magicDnsSuffix: String = ""
)

@Serializable
data class LocalLoginProfileDto(
    @SerialName("ID") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("NetworkProfile") val networkProfile: LocalNetworkProfileDto? = null,
    @SerialName("UserProfile") val userProfile: LocalUserProfileDto? = null
)

@Serializable
data class LocalNetworkProfileDto(
    @SerialName("DomainName") val domainName: String = "",
    @SerialName("MagicDNSName") val magicDnsName: String = ""
)

@Serializable
data class LocalUserProfileDto(
    @SerialName("LoginName") val loginName: String = "",
    @SerialName("DisplayName") val displayName: String = ""
)

@Serializable
data class LocalPeerDto(
    @SerialName("ID") val id: String = "",
    @SerialName("HostName") val hostName: String = "",
    @SerialName("DNSName") val dnsName: String = "",
    @SerialName("OS") val os: String = "",
    @SerialName("TailscaleIPs") val tailscaleIPs: List<String>? = null,
    @SerialName("CurAddr") val curAddr: String? = null,
    @SerialName("Relay") val relay: String? = null,
    @SerialName("Online") val online: Boolean = false,
    @SerialName("RxBytes") val rxBytes: Long = 0L,
    @SerialName("TxBytes") val txBytes: Long = 0L,
    @SerialName("ExitNode") val exitNode: Boolean = false,
    @SerialName("ExitNodeOption") val exitNodeOption: Boolean = false,
    @SerialName("PrimaryRoutes") val primaryRoutes: List<String>? = null
)

@Serializable
data class LocalPingResultDto(
    @SerialName("IP") val ip: String = "",
    @SerialName("NodeIP") val nodeIp: String = "",
    @SerialName("NodeName") val nodeName: String = "",
    @SerialName("Err") val err: String = "",
    @SerialName("LatencySeconds") val latencySeconds: Double = 0.0,
    @SerialName("Endpoint") val endpoint: String = "",
    @SerialName("DERPRegionID") val derpRegionId: Int = 0,
    @SerialName("DERPRegionCode") val derpRegionCode: String = ""
)

@Serializable
data class LocalDerpMapDto(
    @SerialName("Regions") val regions: Map<String, LocalDerpRegionDto> = emptyMap()
)

@Serializable
data class LocalDerpRegionDto(
    @SerialName("RegionID") val regionId: Int = 0,
    @SerialName("RegionCode") val regionCode: String = "",
    @SerialName("RegionName") val regionName: String = "",
    @SerialName("Nodes") val nodes: List<LocalDerpNodeDto> = emptyList()
)

@Serializable
data class LocalDerpNodeDto(
    @SerialName("Name") val name: String = "",
    @SerialName("HostName") val hostName: String = "",
    @SerialName("IPv4") val ipv4: String = "",
    @SerialName("IPv6") val ipv6: String = "",
    @SerialName("DERPPort") val derpPort: Int = 0
)

@Serializable
private data class IpnNotifyDto(
    @SerialName("State") val state: Int? = null,
    @SerialName("BrowseToURL") val browseToURL: String? = null,
    @SerialName("LoginFinished") val loginFinished: JsonElement? = null
)
