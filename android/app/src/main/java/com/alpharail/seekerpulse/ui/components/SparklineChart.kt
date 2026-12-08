package com.alpharail.seekerpulse.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alpharail.seekerpulse.risk.RiskScorer
import com.alpharail.seekerpulse.ui.theme.SeekerColors

@Composable
fun SparklineChart(
    prices: List<Double>,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val safePrices = if (prices.size >= 2) prices else listOf(1.0, 1.0)
    val minVal = safePrices.minOrNull() ?: 0.0
    val maxVal = safePrices.maxOrNull() ?: 0.0
    val range = (maxVal - minVal).takeIf { it > 0.0 } ?: (maxVal * 0.01).coerceAtLeast(1e-9)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(SeekerColors.ObsidianBg, RoundedCornerShape(14.dp))
            .border(1.dp, SeekerColors.BorderStroke, RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "24H / OHLCV TREND",
                color = SeekerColors.TextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
            Text(
                text = "H ${RiskScorer.formatUsdPrice(maxVal)}  •  L ${RiskScorer.formatUsdPrice(minVal)}",
                color = SeekerColors.TextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .padding(top = 8.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val padY = 8.dp.toPx()
                val usableH = (h - padY * 2f).coerceAtLeast(1f)

                // Subtle horizontal guide lines
                listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
                    val gy = padY + usableH * frac
                    drawLine(
                        color = SeekerColors.BorderStroke.copy(alpha = 0.6f),
                        start = Offset(0f, gy),
                        end = Offset(w, gy),
                        strokeWidth = 1f
                    )
                }

                val stepX = if (safePrices.size > 1) w / (safePrices.size - 1).toFloat() else w
                val linePath = Path()
                val fillPath = Path()

                safePrices.forEachIndexed { idx, value ->
                    val x = idx * stepX
                    val norm = ((value - minVal) / range).toFloat().coerceIn(0f, 1f)
                    val y = padY + usableH * (1f - norm)
                    if (idx == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, h)
                        fillPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                    if (idx == safePrices.lastIndex) {
                        fillPath.lineTo(x, h)
                        fillPath.close()
                    }
                }

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(accentColor.copy(alpha = 0.28f), Color.Transparent)
                    )
                )
                drawPath(
                    path = linePath,
                    color = accentColor,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                val lastNorm = ((safePrices.last() - minVal) / range).toFloat().coerceIn(0f, 1f)
                val lastY = padY + usableH * (1f - lastNorm)
                drawCircle(
                    color = accentColor.copy(alpha = 0.30f),
                    radius = 7.dp.toPx(),
                    center = Offset(w, lastY)
                )
                drawCircle(
                    color = accentColor,
                    radius = 3.5.dp.toPx(),
                    center = Offset(w, lastY)
                )
            }
        }
    }
}
