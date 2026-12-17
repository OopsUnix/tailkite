package com.tailkite.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tailkite.app.model.LinkMetrics
import com.tailkite.app.model.LinkPathType
import com.tailkite.app.model.LocalNetworkInfo
import com.tailkite.app.model.VpnState
import com.tailkite.app.ui.theme.TailkiteSemanticColors

/**
 * 动态流量路由图：
 * 一屏自适应三段式横向拓扑（本机 -> 传输路径 -> 目标节点）。
 * - 一旦检测到流量，单颗高亮光点将完整跑完两段全程（绝不在中途突兀消失）；
 * - 全程跑完后若已无流量，连线柔和渐变为中性灰。
 */
@Composable
fun TrafficFlowDiagram(
    vpnState: VpnState,
    hasTraffic: Boolean,
    localInfo: LocalNetworkInfo,
    linkMetrics: LinkMetrics,
    modifier: Modifier = Modifier
) {
    val isConnected = vpnState == VpnState.CONNECTED
    val currentShouldFlow by rememberUpdatedState(isConnected && hasTraffic)

    val pulseAnim = remember { Animatable(0f) }
    var isCycleRunning by remember { mutableStateOf(false) }

    // 仅随 isConnected 生命周期管理，hasTraffic 归零时不会取消协程，确保光点完整跑完 0f -> 1f 全程
    LaunchedEffect(isConnected) {
        if (!isConnected) {
            isCycleRunning = false
            pulseAnim.snapTo(0f)
            return@LaunchedEffect
        }
        while (true) {
            snapshotFlow { currentShouldFlow }.first { it }
            isCycleRunning = true
            try {
                while (currentShouldFlow) {
                    pulseAnim.snapTo(0f)
                    pulseAnim.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 1650, easing = LinearEasing)
                    )
                }
            } finally {
                isCycleRunning = false
                pulseAnim.snapTo(0f)
            }
        }
    }

    val cycleProgress = pulseAnim.value
    val isVisuallyFlowing = isConnected && isCycleRunning

    // 单光点两段接力：0.00~0.44 走第一段，0.44~0.56 穿过中间节点，0.56~1.00 走第二段
    val seg1Progress: Float? = if (isVisuallyFlowing && cycleProgress <= 0.44f) {
        (cycleProgress / 0.44f).coerceIn(0f, 1f)
    } else null

    val seg2Progress: Float? = if (isVisuallyFlowing && cycleProgress >= 0.56f) {
        ((cycleProgress - 0.56f) / 0.44f).coerceIn(0f, 1f)
    } else null

    val linkAccent = when {
        !isConnected -> MaterialTheme.colorScheme.outline
        linkMetrics.pathType == LinkPathType.LAN -> TailkiteSemanticColors.OnlineGreen
        linkMetrics.pathType == LinkPathType.DIRECT -> TailkiteSemanticColors.DirectBlue
        else -> TailkiteSemanticColors.RelayAmber
    }

    val targetLineColor = if (isVisuallyFlowing) {
        linkAccent.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val connectorLineColor by animateColorAsState(
        targetValue = targetLineColor,
        animationSpec = tween(durationMillis = 450),
        label = "connector_line_color"
    )

    val pureMidIp = remember(linkMetrics.relayEndpoint) {
        stripEndpointPort(linkMetrics.relayEndpoint)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 1. 左侧：本机节点卡片
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Outlined.Smartphone,
                    contentDescription = "本机",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (isConnected) TailkiteSemanticColors.DirectBlue else TailkiteSemanticColors.OfflineGray)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = localInfo.hostname,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = localInfo.tailscaleIp,
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 第一段连接线（本机 -> 中间路由节点）
        SinglePulseConnector(
            pulseProgress = seg1Progress,
            lineColor = connectorLineColor,
            pulseColor = linkAccent,
            modifier = Modifier.width(20.dp).height(20.dp)
        )

        // 2. 中间：链路/中继节点卡片（副标题仅展示纯 IP）
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(
                width = 1.2.dp,
                color = if (isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val midIcon = when (linkMetrics.pathType) {
                    LinkPathType.LAN -> Icons.Outlined.Router
                    LinkPathType.DIRECT -> Icons.Outlined.Hub
                    LinkPathType.RELAY -> Icons.Outlined.CloudQueue
                }
                Icon(
                    imageVector = midIcon,
                    contentDescription = "传输路径",
                    tint = if (isConnected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = linkMetrics.relayLabel,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = pureMidIp,
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 第二段连接线（中间路由节点 -> 目标节点）
        SinglePulseConnector(
            pulseProgress = seg2Progress,
            lineColor = connectorLineColor,
            pulseColor = linkAccent,
            modifier = Modifier.width(20.dp).height(20.dp)
        )

        // 3. 右侧：目标节点简约卡片
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(
                width = 1.2.dp,
                color = if (isConnected) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Outlined.Dns,
                    contentDescription = "目标节点",
                    tint = if (isConnected) linkAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (isConnected) linkAccent else TailkiteSemanticColors.OfflineGray)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = linkMetrics.targetDeviceName,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = linkMetrics.targetTailscaleIp,
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun stripEndpointPort(endpoint: String): String {
    val trimmed = endpoint.trim()
    if (trimmed.isBlank() || trimmed == "--") return "--"
    // [IPv6]:port
    if (trimmed.startsWith("[")) {
        val endBracket = trimmed.indexOf(']')
        if (endBracket > 1) return trimmed.substring(1, endBracket)
    }
    // IPv4:port 或 host:port（排除裸 IPv6 地址，其包含多个冒号）
    val colonCount = trimmed.count { it == ':' }
    if (colonCount == 1) {
        return trimmed.substringBeforeLast(':')
    }
    return trimmed
}

@Composable
private fun SinglePulseConnector(
    pulseProgress: Float?,
    lineColor: Color,
    pulseColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val y = size.height / 2f
        drawLine(
            color = lineColor,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 1.8.dp.toPx(),
            cap = StrokeCap.Round
        )
        if (pulseProgress != null) {
            // 首尾 15% 柔和淡入淡出，避免进出卡片边缘时突兀跳变
            val edgeAlpha = when {
                pulseProgress < 0.15f -> pulseProgress / 0.15f
                pulseProgress > 0.85f -> (1f - pulseProgress) / 0.15f
                else -> 1f
            }.coerceIn(0f, 1f)

            val cx = size.width * pulseProgress
            drawCircle(
                color = pulseColor.copy(alpha = 0.25f * edgeAlpha),
                radius = 5.dp.toPx(),
                center = Offset(cx, y)
            )
            drawCircle(
                color = pulseColor.copy(alpha = edgeAlpha),
                radius = 2.5.dp.toPx(),
                center = Offset(cx, y)
            )
        }
    }
}
