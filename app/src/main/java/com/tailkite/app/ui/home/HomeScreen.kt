package com.tailkite.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tailkite.app.model.LinkPathType
import com.tailkite.app.model.NetworkType
import com.tailkite.app.model.RoutePolicy
import com.tailkite.app.model.TailscaleDevice
import com.tailkite.app.model.VpnState
import com.tailkite.app.ui.TailkiteUiState
import com.tailkite.app.ui.components.RealtimeSpeedChart
import com.tailkite.app.ui.components.SynoCard
import com.tailkite.app.ui.components.SynoPillBadge
import com.tailkite.app.ui.components.SynoSectionHeader
import com.tailkite.app.ui.components.SynoSegmentedSelector
import com.tailkite.app.ui.components.TrafficFlowDiagram
import com.tailkite.app.ui.i18n.LocalStrings
import com.tailkite.app.ui.theme.TailkiteSemanticColors
import java.util.Locale

@Composable
fun HomeScreen(
    state: TailkiteUiState,
    onToggleVpn: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onSelectTarget: (TailscaleDevice) -> Unit,
    onSelectPolicy: (RoutePolicy) -> Unit,
    onNotify: (String) -> Unit
) {
    val strings = LocalStrings.current
    val clipboard = LocalClipboardManager.current
    var showTargetPicker by remember { mutableStateOf(false) }

    val isConnected = state.vpnState == VpnState.CONNECTED || state.vpnState == VpnState.CONNECTING
    val statusDotColor = when (state.vpnState) {
        VpnState.CONNECTED -> TailkiteSemanticColors.OnlineGreen
        VpnState.CONNECTING, VpnState.DISCONNECTING -> TailkiteSemanticColors.RelayAmber
        VpnState.ERROR -> TailkiteSemanticColors.DangerRed
        VpnState.DISCONNECTED -> TailkiteSemanticColors.OfflineGray
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 顶栏标题 + 状态胶囊
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "TailKite",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    val badgeText = if (state.vpnState == VpnState.CONNECTED) {
                        "${strings.linkPathLabel(state.linkMetrics.pathType)} · ${
                            String.format(Locale.US, "%.0fms", state.linkMetrics.latencyMs)
                        }"
                    } else {
                        strings.vpnStateLabel(state.vpnState)
                    }
                    SynoPillBadge(
                        text = badgeText,
                        dotColor = statusDotColor,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "刷新网络状态",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }

        // 1. VPN 总开关主卡（SynoHub 主设备卡风格）
        item {
            SynoCard(cornerRadius = 22.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val realTailnet = state.activeAccount
                        ?.tailnet
                        ?.takeIf { it.isNotBlank() && it != "-" }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tailscale VPN",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (realTailnet != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = realTailnet,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = isConnected,
                        onCheckedChange = onToggleVpn,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            uncheckedBorderColor = MaterialTheme.colorScheme.outline
                        )
                    )
                }
            }
        }

        // 2. 本机信息卡片（公网 IPv4 / IPv6 / Tailscale 内网 IP / 网络类型 / NAT 类型）
        item {
            SynoSectionHeader(title = strings.localInfoTitle)
            Spacer(modifier = Modifier.height(6.dp))
            SynoCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LocalInfoTile(
                            label = strings.networkTypeLabel,
                            value = strings.networkTypeText(state.localNetworkInfo.networkType),
                            subtext = state.localNetworkInfo.lanIp,
                            icon = if (state.localNetworkInfo.networkType == NetworkType.CELLULAR)
                                Icons.Outlined.SignalCellularAlt else Icons.Outlined.Wifi,
                            modifier = Modifier.weight(1f)
                        )
                        LocalInfoTile(
                            label = strings.natTypeLabel,
                            value = state.localNetworkInfo.natType.label,
                            subtext = strings.natTypeDetail(state.localNetworkInfo.natType),
                            icon = Icons.Outlined.Router,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    IpCopyRow(
                        label = strings.tailscaleIpLabel,
                        value = state.localNetworkInfo.tailscaleIp,
                        onCopy = {
                            clipboard.setText(AnnotatedString(it))
                            onNotify("${strings.copiedPrefix}: $it")
                        }
                    )
                    IpCopyRow(
                        label = strings.publicIpv4Label,
                        value = state.localNetworkInfo.publicIpv4,
                        onCopy = {
                            clipboard.setText(AnnotatedString(it))
                            onNotify("${strings.copiedPrefix}: $it")
                        }
                    )
                    IpCopyRow(
                        label = strings.publicIpv6Label,
                        value = state.localNetworkInfo.publicIpv6,
                        abbreviateMiddle = true,
                        onCopy = {
                            clipboard.setText(AnnotatedString(it))
                            onNotify("${strings.copiedPrefix}: $it")
                        }
                    )
                }
            }
        }

        // 3. 目的链路（目标监控 + 链路 + 路由 + 延迟 + 速率）
        item {
            SynoSectionHeader(title = strings.targetLinkTitle)
            Spacer(modifier = Modifier.height(6.dp))
            SynoCard {
                // 目标摘要行（点击直接切换监控目标）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showTargetPicker = true }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = state.linkMetrics.targetDeviceName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.Outlined.KeyboardArrowDown,
                                contentDescription = strings.pickTargetTitle,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = if (state.linkMetrics.targetPublicEndpoint.isNotBlank() && state.linkMetrics.targetPublicEndpoint != "--") {
                                "${state.linkMetrics.targetTailscaleIp} · ${state.linkMetrics.targetPublicEndpoint}"
                            } else {
                                state.linkMetrics.targetTailscaleIp
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val pathDot = when (state.linkMetrics.pathType) {
                        LinkPathType.LAN -> TailkiteSemanticColors.OnlineGreen
                        LinkPathType.DIRECT -> TailkiteSemanticColors.DirectBlue
                        LinkPathType.RELAY -> TailkiteSemanticColors.RelayAmber
                    }
                    SynoPillBadge(
                        text = strings.linkPathLabel(state.linkMetrics.pathType),
                        dotColor = if (state.vpnState == VpnState.CONNECTED) pathDot else TailkiteSemanticColors.OfflineGray
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = strings.linkPolicyLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                SynoSegmentedSelector(
                    options = RoutePolicy.entries,
                    selected = state.routePolicy,
                    labelProvider = { strings.routePolicyLabel(it) },
                    onSelect = onSelectPolicy
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = strings.routeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                val latestSample = state.trafficHistory.lastOrNull()
                val hasTraffic = (latestSample?.downloadBytesPerSec ?: 0L) > 0L ||
                    (latestSample?.uploadBytesPerSec ?: 0L) > 0L
                TrafficFlowDiagram(
                    vpnState = state.vpnState,
                    hasTraffic = hasTraffic,
                    localInfo = state.localNetworkInfo,
                    linkMetrics = state.linkMetrics
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = strings.latencySectionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricBlock(
                        label = strings.latencyLabel,
                        value = if (state.vpnState == VpnState.CONNECTED)
                            String.format(Locale.US, "%.1f", state.linkMetrics.latencyMs) else "--",
                        unit = "ms",
                        modifier = Modifier.weight(1f)
                    )
                    MetricBlock(
                        label = strings.jitterLabel,
                        value = if (state.vpnState == VpnState.CONNECTED)
                            String.format(Locale.US, "%.1f", state.linkMetrics.jitterMs) else "--",
                        unit = "ms",
                        modifier = Modifier.weight(1f)
                    )
                    MetricBlock(
                        label = strings.packetLossLabel,
                        value = if (state.vpnState == VpnState.CONNECTED)
                            String.format(Locale.US, "%.1f", state.linkMetrics.packetLossPercent) else "--",
                        unit = "%",
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = strings.speedLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                RealtimeSpeedChart(samples = state.trafficHistory)
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }

    if (showTargetPicker) {
        TargetPickerDialog(
            devices = state.authorizedDevices,
            selectedId = state.linkMetrics.targetDeviceId,
            onDismiss = { showTargetPicker = false },
            onSelect = { device ->
                onSelectTarget(device)
                showTargetPicker = false
            }
        )
    }
}

@Composable
private fun LocalInfoTile(
    label: String,
    value: String,
    subtext: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtext,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun IpCopyRow(
    label: String,
    value: String,
    abbreviateMiddle: Boolean = false,
    onCopy: (String) -> Unit
) {
    val displayValue = remember(value, abbreviateMiddle) {
        if (abbreviateMiddle && value.length > 22) {
            "${value.take(10)}...${value.takeLast(8)}"
        } else {
            value
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .clickable { onCopy(value) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(10.dp))
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End
        ) {
            Text(
                text = displayValue,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = "复制",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun MetricBlock(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 2.dp)
            )
        }
    }
}

@Composable
private fun TargetPickerDialog(
    devices: List<TailscaleDevice>,
    selectedId: String,
    onDismiss: () -> Unit,
    onSelect: (TailscaleDevice) -> Unit
) {
    val strings = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.pickTargetTitle, style = MaterialTheme.typography.titleLarge) },
        text = {
            if (devices.isEmpty()) {
                Text(strings.noAuthorizedDevices, style = MaterialTheme.typography.bodyMedium)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    devices.forEach { device ->
                        val isSelected = device.id == selectedId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh
                                    else MaterialTheme.colorScheme.surfaceContainerLow
                                )
                                .clickable { onSelect(device) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (device.isOnline) TailkiteSemanticColors.OnlineGreen
                                                else TailkiteSemanticColors.OfflineGray
                                            )
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = device.name,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${device.tailscaleIp} · 内网 ${device.lanIp}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = "已选中",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.closeBtn)
            }
        }
    )
}
