package com.alpharail.seekerpulse.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alpharail.seekerpulse.model.AttestationRecord
import com.alpharail.seekerpulse.model.PoolToken
import com.alpharail.seekerpulse.model.RiskFactor
import com.alpharail.seekerpulse.risk.RiskScorer
import com.alpharail.seekerpulse.solana.SolanaTxBuilder
import com.alpharail.seekerpulse.ui.theme.SeekerColors
import com.alpharail.seekerpulse.ui.theme.riskColor

@Composable
fun TokenInspectorContent(
    token: PoolToken?,
    sparklinePrices: List<Double>,
    isWatchlisted: Boolean,
    isWalletBusy: Boolean,
    isReadOnlyDemo: Boolean,
    latestAttestation: AttestationRecord?,
    bannerMessage: String?,
    onAttestOnChain: (PoolToken) -> Unit,
    onToggleWatchlist: (PoolToken) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    if (token == null) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Tap any pool on Radar or shake your phone to inspect its 6-factor rug risk.",
                color = SeekerColors.TextSecondary
            )
        }
        return
    }

    val accent = riskColor(token.riskLevel)
    val safeSymbol = RiskScorer.sanitizeDisplayText(token.symbol).ifBlank { "TKN" }
    val safePair = RiskScorer.sanitizeDisplayText(token.pairName)
    val safeDex = RiskScorer.sanitizeDisplayText(token.dexName).ifBlank { "SOLANA" }
    val safeMint = RiskScorer.sanitizeDisplayText(token.baseMint)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Title row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$safeSymbol Risk Inspector",
                    color = SeekerColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
                Text(
                    text = "$safePair • ${safeDex.uppercase()}",
                    color = SeekerColors.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                Text(
                    text = "Mint: $safeMint",
                    color = SeekerColors.TextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            RiskBadge(score = token.riskScore, level = token.riskLevel)
        }

        // Haptic Danger Alert Banner when >= 50
        if (token.riskScore >= 50) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(accent.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                    .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = accent)
                Text(
                    text = if (token.riskScore >= 65) {
                        "CRITICAL RUG RISK (${token.riskScore}/100): Haptic danger alert triggered. Verify exit liquidity before swapping."
                    } else {
                        "ELEVATED RISK (${token.riskScore}/100): Thin float or sharp order imbalance detected."
                    },
                    color = SeekerColors.TextPrimary,
                    fontSize = 12.sp
                )
            }
        }

        if (!bannerMessage.isNullOrBlank()) {
            Text(
                text = bannerMessage,
                color = SeekerColors.SeekerCyan,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SeekerColors.ElevatedSurface, RoundedCornerShape(10.dp))
                    .padding(10.dp)
            )
        }

        // Custom Compose Canvas Sparkline / OHLCV Chart
        SparklineChart(prices = sparklinePrices, accentColor = accent)

        // Key metrics strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SeekerColors.CardSurface, RoundedCornerShape(12.dp))
                .border(1.dp, SeekerColors.BorderStroke, RoundedCornerShape(12.dp))
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            StatCol("PRICE", RiskScorer.formatUsdPrice(token.priceUsd))
            StatCol("LIQUIDITY", RiskScorer.formatCompactUsd(token.liquidityUsd))
            StatCol("FDV", RiskScorer.formatCompactUsd(token.fdvUsd))
            StatCol("24H VOL", RiskScorer.formatCompactUsd(token.volume24hUsd))
        }

        // 6-Factor Breakdown
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SeekerColors.CardSurface, RoundedCornerShape(14.dp))
                .border(1.dp, SeekerColors.BorderStroke, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "6-FACTOR RUG-RISK BREAKDOWN",
                color = SeekerColors.SolanaMint,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            token.riskFactors.forEach { factor ->
                RiskFactorRow(factor)
            }
        }

        // Latest Attestation Receipt (Clickable Solscan Devnet Link)
        if (latestAttestation != null && latestAttestation.mint == token.baseMint) {
            val solscanUrl = SolanaTxBuilder.solscanDevnetTxUrl(latestAttestation.signature)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SeekerColors.SolanaMint.copy(alpha = 0.14f))
                    .border(1.dp, SeekerColors.SolanaMint, RoundedCornerShape(12.dp))
                    .clickable {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(solscanUrl)))
                    }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DEVNET MEMO ATTESTED ON-CHAIN",
                        color = SeekerColors.SolanaMint,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "Tx: ${latestAttestation.signature.take(16)}…${latestAttestation.signature.takeLast(8)}",
                        color = SeekerColors.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "Tap to open on Solscan Devnet",
                        color = SeekerColors.SeekerCyan,
                        fontSize = 11.sp
                    )
                }
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open Solscan", tint = SeekerColors.SolanaMint)
            }
        }

        // Action buttons: MWA On-Chain Attestation & Haptic Watchlist Toggle
        Button(
            onClick = { onAttestOnChain(token) },
            enabled = !isWalletBusy,
            colors = ButtonDefaults.buttonColors(
                containerColor = SeekerColors.SolanaPurple,
                contentColor = SeekerColors.TextPrimary
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(
                text = when {
                    isWalletBusy -> "Signing via MWA..."
                    isReadOnlyDemo -> "Attest Risk On-Chain (Connect MWA First)"
                    else -> "Attest Risk On-Chain (MWA Devnet)"
                },
                fontWeight = FontWeight.Bold
            )
        }

        OutlinedButton(
            onClick = { onToggleWatchlist(token) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                Icons.Default.NotificationsActive,
                contentDescription = null,
                tint = if (isWatchlisted) SeekerColors.SolanaMint else SeekerColors.SeekerCyan,
                modifier = Modifier.padding(end = 8.dp)
            )
            Text(
                text = if (isWatchlisted) "Haptic Watchlist Alert Active (Tap to Remove)" else "Add Haptic Watchlist Alert",
                color = if (isWatchlisted) SeekerColors.SolanaMint else SeekerColors.TextPrimary
            )
        }

        CoinGeckoAttributionFooter()
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun StatCol(label: String, value: String) {
    Column {
        Text(
            text = label,
            color = SeekerColors.TextMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp
        )
        Text(
            text = value,
            color = SeekerColors.TextPrimary,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun RiskFactorRow(factor: RiskFactor) {
    val ratio = (factor.score.toFloat() / factor.maxScore.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    val barColor = when {
        ratio >= 0.72f -> SeekerColors.RiskCritical
        ratio >= 0.48f -> SeekerColors.RiskHigh
        ratio >= 0.25f -> SeekerColors.RiskMedium
        else -> SeekerColors.RiskLow
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = factor.name,
                color = SeekerColors.TextPrimary,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp
            )
            Text(
                text = "${factor.metricLabel}  (${factor.score}/${factor.maxScore})",
                color = barColor,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(SeekerColors.ObsidianBg)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio.coerceAtLeast(0.04f))
                    .fillMaxHeight()
                    .background(barColor)
            )
        }
        if (factor.detail.isNotBlank()) {
            Text(
                text = factor.detail,
                color = SeekerColors.TextMuted,
                fontSize = 11.sp
            )
        }
    }
}
