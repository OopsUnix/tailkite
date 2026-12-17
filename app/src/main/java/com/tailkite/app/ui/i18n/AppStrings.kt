package com.tailkite.app.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import com.tailkite.app.model.AppLanguage
import com.tailkite.app.model.LinkPathType
import com.tailkite.app.model.NatType
import com.tailkite.app.model.NetworkType
import com.tailkite.app.model.RoutePolicy
import com.tailkite.app.model.ThemeMode
import com.tailkite.app.model.VpnState
import java.util.Locale

data class TailkiteStrings(
    // Bottom nav
    val tabHome: String,
    val tabMesh: String,
    val tabSettings: String,
    // Home
    val localInfoTitle: String,
    val networkTypeLabel: String,
    val natTypeLabel: String,
    val tailscaleIpLabel: String,
    val publicIpv4Label: String,
    val publicIpv6Label: String,
    val targetLinkTitle: String,
    val linkPolicyLabel: String,
    val routeLabel: String,
    val latencySectionLabel: String,
    val latencyLabel: String,
    val jitterLabel: String,
    val packetLossLabel: String,
    val speedLabel: String,
    val downloadLabel: String,
    val uploadLabel: String,
    val peakPrefix: String,
    val liveAxisLabel: String,
    val pickTargetTitle: String,
    val noAuthorizedDevices: String,
    val closeBtn: String,
    val copiedPrefix: String,
    // Mesh
    val meshTitle: String,
    val pendingApprovalPrefix: String,
    val rejectBtn: String,
    val approveBtn: String,
    val searchPlaceholder: String,
    val filterAll: String,
    val filterOnline: String,
    val filterSubnet: String,
    val filterExitNode: String,
    val deviceListPrefix: String,
    val noMatchingDevices: String,
    val lanIpLabel: String,
    val exitNodeBadge: String,
    val subnetRoutePrefix: String,
    // Settings
    val settingsTitle: String,
    val accountsSectionPrefix: String,
    val addAccountBtn: String,
    val noAccountHint: String,
    val appearanceSection: String,
    val uiThemeLabel: String,
    val uiLanguageLabel: String,
    val kernelSection: String,
    val kernelLabel: String,
    val kernelLoaded: String,
    val kernelNotLoaded: String,
    val aboutSection: String,
    val versionLabel: String,
    val projectLabel: String,
    val kernelRepoLabel: String,
    val openSourceLicensesLabel: String,
    val editAccountTitle: String,
    val accountAliasLabel: String,
    val accountAliasPlaceholder: String,
    val accountEmailLabel: String,
    val tailnetNameLabel: String,
    val tailnetDnsNameLabel: String,
    val saveBtn: String,
    val cancelBtn: String,
    // Enum labels
    val vpnStateLabel: (VpnState) -> String,
    val networkTypeText: (NetworkType) -> String,
    val natTypeDetail: (NatType) -> String,
    val routePolicyLabel: (RoutePolicy) -> String,
    val linkPathLabel: (LinkPathType) -> String,
    val themeModeLabel: (ThemeMode) -> String,
    val appLanguageLabel: (AppLanguage) -> String
)

val ChineseStrings = TailkiteStrings(
    tabHome = "首页",
    tabMesh = "组网",
    tabSettings = "设置",
    localInfoTitle = "本机信息",
    networkTypeLabel = "网络类型",
    natTypeLabel = "NAT 类型",
    tailscaleIpLabel = "Tailscale 内网 IP",
    publicIpv4Label = "公网 IPv4",
    publicIpv6Label = "公网 IPv6",
    targetLinkTitle = "目的链路",
    linkPolicyLabel = "链路",
    routeLabel = "路由",
    latencySectionLabel = "延迟",
    latencyLabel = "延迟",
    jitterLabel = "抖动",
    packetLossLabel = "丢包",
    speedLabel = "速率",
    downloadLabel = "实时下载",
    uploadLabel = "实时上传",
    peakPrefix = "峰值",
    liveAxisLabel = "实时",
    pickTargetTitle = "选择链路监控目标",
    noAuthorizedDevices = "当前账号下暂无已授权设备。",
    closeBtn = "关闭",
    copiedPrefix = "已复制",
    meshTitle = "组网设备",
    pendingApprovalPrefix = "待审批",
    rejectBtn = "拒绝",
    approveBtn = "批准接入",
    searchPlaceholder = "搜索设备或 IP",
    filterAll = "全部",
    filterOnline = "在线",
    filterSubnet = "子网路由",
    filterExitNode = "出口节点",
    deviceListPrefix = "接入设备列表",
    noMatchingDevices = "暂无符合条件的设备",
    lanIpLabel = "内网 IP",
    exitNodeBadge = "出口节点",
    subnetRoutePrefix = "子网路由",
    settingsTitle = "设置",
    accountsSectionPrefix = "Tailscale 账号管理",
    addAccountBtn = "添加账号",
    noAccountHint = "尚未添加账号，请点击右上角「添加账号」登录 Tailscale。",
    appearanceSection = "外观",
    uiThemeLabel = "界面外观",
    uiLanguageLabel = "界面语言",
    kernelSection = "内核",
    kernelLabel = "libtailscale Go 内核",
    kernelLoaded = "已加载",
    kernelNotLoaded = "未加载",
    aboutSection = "关于",
    versionLabel = "版本号",
    projectLabel = "项目",
    kernelRepoLabel = "内核",
    openSourceLicensesLabel = "开源许可",
    editAccountTitle = "编辑账号配置",
    accountAliasLabel = "账号备注名",
    accountAliasPlaceholder = "例如：我的家庭网",
    accountEmailLabel = "账号邮箱",
    tailnetNameLabel = "Tailnet name",
    tailnetDnsNameLabel = "Tailnet DNS name",
    saveBtn = "保存",
    cancelBtn = "取消",
    vpnStateLabel = { it.label },
    networkTypeText = { it.label },
    natTypeDetail = { it.detail },
    routePolicyLabel = { it.label },
    linkPathLabel = { it.label },
    themeModeLabel = { it.label },
    appLanguageLabel = { it.label }
)

val EnglishStrings = TailkiteStrings(
    tabHome = "Home",
    tabMesh = "Mesh",
    tabSettings = "Settings",
    localInfoTitle = "Local Device",
    networkTypeLabel = "Network",
    natTypeLabel = "NAT Type",
    tailscaleIpLabel = "Tailscale IP",
    publicIpv4Label = "Public IPv4",
    publicIpv6Label = "Public IPv6",
    targetLinkTitle = "Target Link",
    linkPolicyLabel = "Policy",
    routeLabel = "Route",
    latencySectionLabel = "Latency",
    latencyLabel = "Latency",
    jitterLabel = "Jitter",
    packetLossLabel = "Loss",
    speedLabel = "Speed",
    downloadLabel = "Download",
    uploadLabel = "Upload",
    peakPrefix = "Peak",
    liveAxisLabel = "Now",
    pickTargetTitle = "Select Target Device",
    noAuthorizedDevices = "No authorized devices in this tailnet.",
    closeBtn = "Close",
    copiedPrefix = "Copied",
    meshTitle = "Mesh Devices",
    pendingApprovalPrefix = "Pending Approval",
    rejectBtn = "Reject",
    approveBtn = "Approve",
    searchPlaceholder = "Search device or IP",
    filterAll = "All",
    filterOnline = "Online",
    filterSubnet = "Subnet",
    filterExitNode = "Exit Node",
    deviceListPrefix = "Connected Devices",
    noMatchingDevices = "No matching devices",
    lanIpLabel = "LAN IP",
    exitNodeBadge = "Exit Node",
    subnetRoutePrefix = "Subnet",
    settingsTitle = "Settings",
    accountsSectionPrefix = "Tailscale Accounts",
    addAccountBtn = "Add Account",
    noAccountHint = "No accounts yet. Tap Add Account to sign in to Tailscale.",
    appearanceSection = "Appearance",
    uiThemeLabel = "Theme",
    uiLanguageLabel = "Language",
    kernelSection = "Kernel",
    kernelLabel = "libtailscale Go Kernel",
    kernelLoaded = "Loaded",
    kernelNotLoaded = "Unavailable",
    aboutSection = "About",
    versionLabel = "Version",
    projectLabel = "Project",
    kernelRepoLabel = "Kernel",
    openSourceLicensesLabel = "Licenses",
    editAccountTitle = "Edit Account",
    accountAliasLabel = "Display Name",
    accountAliasPlaceholder = "e.g. Home Tailnet",
    accountEmailLabel = "Email",
    tailnetNameLabel = "Tailnet name",
    tailnetDnsNameLabel = "Tailnet DNS name",
    saveBtn = "Save",
    cancelBtn = "Cancel",
    vpnStateLabel = {
        when (it) {
            VpnState.DISCONNECTED -> "Disconnected"
            VpnState.CONNECTING -> "Connecting"
            VpnState.CONNECTED -> "Connected"
            VpnState.DISCONNECTING -> "Disconnecting"
            VpnState.ERROR -> "Error"
        }
    },
    networkTypeText = {
        when (it) {
            NetworkType.WIFI -> "Wi-Fi"
            NetworkType.CELLULAR -> "Cellular"
            NetworkType.ETHERNET -> "Ethernet"
            NetworkType.NONE -> "Offline"
        }
    },
    natTypeDetail = {
        when (it) {
            NatType.OPEN_INTERNET -> "Direct public reachability"
            NatType.FULL_CONE -> "Easy P2P traversal"
            NatType.RESTRICTED_CONE -> "P2P hole-punching supported"
            NatType.PORT_RESTRICTED -> "Direct in most cases"
            NatType.SYMMETRIC -> "May fall back to relay"
            NatType.UNKNOWN -> "Probing via STUN"
        }
    },
    routePolicyLabel = {
        when (it) {
            RoutePolicy.DIRECT_FIRST -> "Direct First"
            RoutePolicy.FORCE_DIRECT -> "Force Direct"
            RoutePolicy.RELAY_FIRST -> "Relay First"
        }
    },
    linkPathLabel = {
        when (it) {
            LinkPathType.LAN -> "LAN"
            LinkPathType.DIRECT -> "Direct"
            LinkPathType.RELAY -> "Relay"
        }
    },
    themeModeLabel = {
        when (it) {
            ThemeMode.SYSTEM -> "System"
            ThemeMode.LIGHT -> "Light"
            ThemeMode.DARK -> "Dark"
        }
    },
    appLanguageLabel = {
        when (it) {
            AppLanguage.SYSTEM -> "System"
            AppLanguage.ZH_CN -> "简体中文"
            AppLanguage.EN -> "English"
        }
    }
)

val LocalStrings = compositionLocalOf { ChineseStrings }

@Composable
fun resolveStrings(language: AppLanguage): TailkiteStrings {
    return when (language) {
        AppLanguage.ZH_CN -> ChineseStrings
        AppLanguage.EN -> EnglishStrings
        AppLanguage.SYSTEM -> {
            val lang = Locale.getDefault().language.lowercase(Locale.ROOT)
            if (lang.startsWith("zh")) ChineseStrings else EnglishStrings
        }
    }
}
