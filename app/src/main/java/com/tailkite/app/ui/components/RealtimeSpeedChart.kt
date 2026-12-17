package com.tailkite.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tailkite.app.model.TrafficSample
import com.tailkite.app.ui.i18n.LocalStrings
import com.tailkite.app.ui.theme.TailkiteSemanticColors
import java.util.Locale
import kotlin.math.max

/**
 * 极简风格实时上传 / 下载速率双曲线面积图（带 Y 轴速率刻度与 X 轴时间刻度）。
 */
@Composable
fun RealtimeSpeedChart(
    samples: List<TrafficSample>,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    val latest = samples.lastOrNull()
    val firstTimestamp = samples.firstOrNull()?.timestampMillis ?: 0L
    val spanMillis = ((latest?.timestampMillis ?: firstTimestamp) - firstTimestamp).coerceAtLeast(1L)
    val currentDown = latest?.downloadBytesPerSec ?: 0L
    val currentUp = latest?.uploadBytesPerSec ?: 0L

    val downColor = MaterialTheme.colorScheme.primary
    val upColor = TailkiteSemanticColors.DirectBlue
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier = modifier.fillMaxWidth()) {
        // 顶部实时数值直读行
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SpeedStatPill(
                label = strings.downloadLabel,
                arrow = "↓",
                value = formatBytesPerSec(currentDown),
                dotColor = downColor,
                modifier = Modifier.weight(1f)
            )
            SpeedStatPill(
                label = strings.uploadLabel,
                arrow = "↑",
                value = formatBytesPerSec(currentUp),
                dotColor = upColor,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        val actualPeak = samples.maxOfOrNull { max(it.downloadBytesPerSec, it.uploadBytesPerSec) } ?: 0L
        val chartScaleMax = max(1024L, actualPeak)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            // 图表主体：左侧 Y 轴刻度 + 右侧 Canvas 双曲线
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Y 轴 3 档速率刻度
                Column(
                    modifier = Modifier
                        .width(42.dp)
                        .fillMaxHeight()
                        .padding(end = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = formatAxisSpeed(chartScaleMax),
                        fontSize = 9.5.sp,
                        lineHeight = 11.sp,
                        color = axisTextColor,
                        textAlign = TextAlign.End,
                        maxLines = 1
                    )
                    Text(
                        text = formatAxisSpeed(chartScaleMax / 2L),
                        fontSize = 9.5.sp,
                        lineHeight = 11.sp,
                        color = axisTextColor,
                        textAlign = TextAlign.End,
                        maxLines = 1
                    )
                    Text(
                        text = "0",
                        fontSize = 9.5.sp,
                        lineHeight = 11.sp,
                        color = axisTextColor,
                        textAlign = TextAlign.End,
                        maxLines = 1
                    )
                }

                // 折线/面积图画布
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 4.dp)
                    ) {
                        val w = size.width
                        val h = size.height
                        if (w <= 0f || h <= 0f) return@Canvas

                        // 与 Y 轴 100% / 50% / 0% 对齐的 3 条极细水平网格参考线
                        listOf(0f, 0.5f, 1f).forEach { ratio ->
                            val y = h * ratio
                            drawLine(
                                color = gridColor.copy(alpha = 0.65f),
                                start = Offset(0f, y),
                                end = Offset(w, y),
                                strokeWidth = 0.8.dp.toPx()
                            )
                        }

                        if (samples.size < 2) return@Canvas

                        fun buildLineAndFill(extractor: (TrafficSample) -> Long): Pair<Path, Path> {
                            val line = Path()
                            val fill = Path()
                            samples.forEachIndexed { idx, sample ->
                                val x = w * ((sample.timestampMillis - firstTimestamp).toDouble() / spanMillis).toFloat()
                                val norm = (extractor(sample).toFloat() / chartScaleMax.toFloat()).coerceIn(0f, 1f)
                                val y = h - norm * h
                                if (idx == 0) {
                                    line.moveTo(x, y)
                                    fill.moveTo(x, h)
                                    fill.lineTo(x, y)
                                } else {
                                    line.lineTo(x, y)
                                    fill.lineTo(x, y)
                                }
                            }
                            fill.lineTo(w, h)
                            fill.close()
                            return line to fill
                        }

                        val (downLine, downFill) = buildLineAndFill { it.downloadBytesPerSec }
                        val (upLine, upFill) = buildLineAndFill { it.uploadBytesPerSec }

                        drawPath(
                            path = downFill,
                            brush = Brush.verticalGradient(
                                colors = listOf(downColor.copy(alpha = 0.14f), Color.Transparent),
                                startY = 0f,
                                endY = h
                            )
                        )
                        drawPath(
                            path = downLine,
                            color = downColor,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )

                        drawPath(
                            path = upFill,
                            brush = Brush.verticalGradient(
                                colors = listOf(upColor.copy(alpha = 0.12f), Color.Transparent),
                                startY = 0f,
                                endY = h
                            )
                        )
                        drawPath(
                            path = upLine,
                            color = upColor,
                            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }

                    Text(
                        text = "${strings.peakPrefix} ${formatBytesPerSec(actualPeak)}",
                        fontSize = 9.5.sp,
                        lineHeight = 11.sp,
                        color = axisTextColor,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 2.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // X 轴时间刻度（与右侧画布左对齐）
            val spanSec = (spanMillis / 1000L).coerceAtLeast(1L)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 42.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "-${spanSec}s",
                    fontSize = 9.5.sp,
                    lineHeight = 11.sp,
                    color = axisTextColor
                )
                Text(
                    text = "-${spanSec / 2}s",
                    fontSize = 9.5.sp,
                    lineHeight = 11.sp,
                    color = axisTextColor
                )
                Text(
                    text = strings.liveAxisLabel,
                    fontSize = 9.5.sp,
                    lineHeight = 11.sp,
                    color = axisTextColor
                )
            }
        }
    }
}

private fun formatAxisSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return "0"
    val kb = bytesPerSec / 1024.0
    val mb = kb / 1024.0
    return when {
        mb >= 10.0 -> String.format(Locale.US, "%.0fM", mb)
        mb >= 1.0 -> String.format(Locale.US, "%.1fM", mb)
        kb >= 10.0 -> String.format(Locale.US, "%.0fK", kb)
        kb >= 1.0 -> String.format(Locale.US, "%.1fK", kb)
        else -> "${bytesPerSec}B"
    }
}

@Composable
private fun SpeedStatPill(
    label: String,
    arrow: String,
    value: String,
    dotColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "$label $arrow",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false
        )
    }
}
