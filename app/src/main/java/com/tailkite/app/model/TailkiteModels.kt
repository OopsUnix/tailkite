package com.tailkite.app.model

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色模式"),
    DARK("深色模式")
}

@Serializable
enum class AppLanguage(val label: String) {
    SYSTEM("跟随系统"),
    ZH_CN("简体中文"),
    EN("English")
}

enum class VpnState(val label: String) {
    DISCONNECTED("未连接"),
    CONNECTING("连接中"),
    CONNECTED("已连接"),
    DISCONNECTING("断开中"),
    ERROR("连接异常")
}

enum class NetworkType(val label: String) {
    WIFI("Wi-Fi"),
    CELLULAR("移动数据"),
    ETHERNET("以太网"),
    NONE("无网络")
}

enum class NatType(val label: String, val detail: String) {
    OPEN_INTERNET("Open Internet", "公网直达，无需穿透"),
    FULL_CONE("Full Cone NAT", "完全锥型，极易 P2P 直连"),
    RESTRICTED_CONE("Restricted Cone", "受限锥型，支持 P2P 打洞"),
    PORT_RESTRICTED("Port Restricted", "端口受限，多数可直连"),
    SYMMETRIC("Symmetric NAT", "对称型 NAT，易回退中继"),
    UNKNOWN("探测中", "正在通过 STUN 探测")
}

@Serializable
enum class RoutePolicy(val label: String, val subtitle: String) {
    DIRECT_FIRST("直连优先", "优先内网/P2P UDP 打洞，不可达时回退 DERP"),
    FORCE_DIRECT("强制直连", "仅允许内网/P2P 直连，禁止回退至 DERP 中继"),
    RELAY_FIRST("中继优先", "强制经由 DERP 中继节点转发，规避 UDP 限速")
}

enum class LinkPathType(val label: String) {
    LAN("内网"),
    DIRECT("直连"),
    RELAY("中继")
}

@Serializable
enum class AuthType(val label: String) {
    API_KEY("API Access Token"),
    OAUTH_CLIENT("OAuth Client")
}

@Serializable
data class AccountProfile(
    val id: String,
    val displayName: String,
    val email: String,
    val tailnet: String = "-",
    val tailnetDnsName: String = "",
    val authType: AuthType = AuthType.API_KEY,
    val apiKey: String = "",
    val oauthClientId: String = "",
    val oauthClientSecret: String = "",
    val cachedTailscaleIp: String = "",
    val cachedHostname: String = "",
    val isLoggedIn: Boolean = true,
    val lastActiveAt: Long = System.currentTimeMillis()
) {
    val hasControlPlaneCredentials: Boolean
        get() = when (authType) {
            AuthType.API_KEY -> apiKey.isNotBlank()
            AuthType.OAUTH_CLIENT -> oauthClientId.isNotBlank() && oauthClientSecret.isNotBlank()
        }
}

data class LocalNetworkInfo(
    val hostname: String = "android-tailkite",
    val publicIpv4: String = "探测中...",
    val publicIpv6: String = "未分配",
    val tailscaleIp: String = "100.64.0.10",
    val lanIp: String = "192.168.1.108",
    val networkType: NetworkType = NetworkType.WIFI,
    val natType: NatType = NatType.UNKNOWN,
    val preferredDerp: String = "HKG · 香港"
)

data class TailscaleDevice(
    val id: String,
    val name: String,
    val hostname: String,
    val os: String,
    val lanIp: String,
    val tailscaleIp: String,
    val ipv6: String = "",
    val isOnline: Boolean,
    val lastSeenText: String,
    val authorized: Boolean,
    val advertisedRoutes: List<String> = emptyList(),
    val enabledRoutes: List<String> = emptyList(),
    val isExitNode: Boolean = false,
    val isExitNodeOption: Boolean = false,
    val user: String = "",
    val clientVersion: String = ""
) {
    val subnetRoutes: List<String>
        get() = (enabledRoutes + advertisedRoutes)
            .distinct()
            .filterNot { it == "0.0.0.0/0" || it == "::/0" }

    val hasSubnetRouter: Boolean
        get() = subnetRoutes.isNotEmpty()

    val hasExitNodeBadge: Boolean
        get() = isExitNode || isExitNodeOption ||
            advertisedRoutes.any { it == "0.0.0.0/0" || it == "::/0" } ||
            enabledRoutes.any { it == "0.0.0.0/0" || it == "::/0" }
}

data class LinkMetrics(
    val targetDeviceId: String = "",
    val targetDeviceName: String = "未选择目标",
    val targetTailscaleIp: String = "--",
    val targetLanIp: String = "--",
    val targetPublicEndpoint: String = "--",
    val pathType: LinkPathType = LinkPathType.DIRECT,
    val relayLabel: String = "P2P 直连",
    val relayEndpoint: String = "--",
    val latencyMs: Double = 0.0,
    val jitterMs: Double = 0.0,
    val packetLossPercent: Double = 0.0,
    val statusText: String = "等待连接",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class TrafficSample(
    val timestampMillis: Long,
    val downloadBytesPerSec: Long,
    val uploadBytesPerSec: Long
)
