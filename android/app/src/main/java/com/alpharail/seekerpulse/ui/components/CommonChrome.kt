package com.alpharail.seekerpulse.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alpharail.seekerpulse.model.RiskLevel
import com.alpharail.seekerpulse.ui.theme.SeekerColors
import com.alpharail.seekerpulse.ui.theme.riskColor

@Composable
fun RiskBadge(score: Int, level: RiskLevel, modifier: Modifier = Modifier) {
    val accent = riskColor(level)
    Row(
        modifier = modifier
            .background(accent.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = "$score",
            color = accent,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
        Text(
            text = level.label,
            color = accent,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = 10.sp
        )
    }
}

@Composable
fun BuySellPressureBar(buys: Int, sells: Int, modifier: Modifier = Modifier) {
    val total = (buys + sells).coerceAtLeast(1)
    val buyFraction = (buys.toFloat() / total.toFloat()).coerceIn(0.05f, 0.95f)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "BUYS $buys",
                color = SeekerColors.SolanaMint,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
            Text(
                text = "SELLS $sells",
                color = SeekerColors.RiskCritical,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(SeekerColors.RiskCritical.copy(alpha = 0.85f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(buyFraction)
                    .fillMaxHeight()
                    .background(SeekerColors.SolanaMint)
            )
        }
    }
}

@Composable
fun CoinGeckoAttributionFooter(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(SeekerColors.ObsidianBg)
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Data powered by CoinGecko API",
            color = SeekerColors.TextMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp
        )
    }
}
