package com.alpharail.seekerpulse.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alpharail.seekerpulse.SeekerPulseUiState
import com.alpharail.seekerpulse.model.PoolToken
import com.alpharail.seekerpulse.model.RadarFeedTab
import com.alpharail.seekerpulse.risk.RiskScorer
import com.alpharail.seekerpulse.ui.theme.SeekerColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadarScreen(
    state: SeekerPulseUiState,
    onSelectFeedTab: (RadarFeedTab) -> Unit,
    onSearchChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onSelectPool: (PoolToken) -> Unit,
    onQuickScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SeekerColors.ObsidianBg)
            .padding(horizontal = 14.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))

        // Header + Status pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "SEEKERPULSE",
                    color = SeekerColors.SolanaMint,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                Text(
                    text = if (state.isLiveFromBackend) "LIVE SOLANA LONG-TAIL RADAR" else "DEMO SNAPSHOT MODE",
                    color = SeekerColors.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(SeekerColors.SolanaPurple.copy(alpha = 0.18f))
                    .border(1.dp, SeekerColors.SolanaPurple.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
                    .clickable(onClick = onQuickScan)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Sensors,
                    contentDescription = "Shake to scan",
                    tint = SeekerColors.SeekerCyan,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "SHAKE SCAN",
                    color = SeekerColors.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Segmented toggle: Trending Pools / New Launches
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(SeekerColors.CardSurface)
                .border(1.dp, SeekerColors.BorderStroke, RoundedCornerShape(12.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            RadarFeedTab.entries.forEach { tab ->
                val selected = state.feedTab == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (selected) SeekerColors.SolanaPurple.copy(alpha = 0.28f)
                            else SeekerColors.CardSurface
                        )
                        .border(
                            width = if (selected) 1.dp else 0.dp,
                            color = if (selected) SeekerColors.SolanaMint.copy(alpha = 0.65f) else SeekerColors.CardSurface,
                            shape = RoundedCornerShape(9.dp)
                        )
                        .clickable { onSelectFeedTab(tab) }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.title,
                        color = if (selected) SeekerColors.SolanaMint else SeekerColors.TextSecondary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Quick Mint / Symbol Search
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onSearchChange,
            placeholder = {
                Text(
                    text = "Search symbol, pair, or Solana mint...",
                    color = SeekerColors.TextMuted,
                    fontSize = 13.sp
                )
            },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = SeekerColors.TextSecondary)
            },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = SeekerColors.TextSecondary)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = SeekerColors.CardSurface,
                unfocusedContainerColor = SeekerColors.CardSurface,
                focusedBorderColor = SeekerColors.SeekerCyan,
                unfocusedBorderColor = SeekerColors.BorderStroke,
                focusedTextColor = SeekerColors.TextPrimary,
                unfocusedTextColor = SeekerColors.TextPrimary
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(8.dp))

        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f)
        ) {
            when {
                state.isLoadingFeed -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = SeekerColors.SolanaMint)
                    }
                }
                state.filteredPools.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "No matching Solana pools found.",
                            color = SeekerColors.TextSecondary
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 84.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(state.filteredPools, key = { it.poolAddress }) { pool ->
                            PoolTokenCard(pool = pool, onClick = { onSelectPool(pool) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PoolTokenCard(pool: PoolToken, onClick: () -> Unit) {
    val safeSymbol = RiskScorer.sanitizeDisplayText(pool.symbol).ifBlank { "TKN" }
    val safeDex = RiskScorer.sanitizeDisplayText(pool.dexName).ifBlank { "SOLANA" }
    val safePair = RiskScorer.sanitizeDisplayText(pool.pairName)
    val safeMint = RiskScorer.sanitizeDisplayText(pool.baseMint)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SeekerColors.CardSurface)
            .border(1.dp, SeekerColors.BorderStroke, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = safeSymbol,
                        color = SeekerColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = safeDex.uppercase(),
                        color = SeekerColors.SeekerCyan,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .background(SeekerColors.SeekerCyan.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = "$safePair  •  ${safeMint.take(6)}…${safeMint.takeLast(4)}",
                    color = SeekerColors.TextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            RiskBadge(score = pool.riskScore, level = pool.riskLevel)
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            MetricPill(
                label = "PRICE",
                value = RiskScorer.formatUsdPrice(pool.priceUsd),
                valueColor = SeekerColors.TextPrimary
            )
            MetricPill(
                label = "1H / 24H",
                value = "${RiskScorer.formatPercent(pool.priceChange1h)} / ${RiskScorer.formatPercent(pool.priceChange24h)}",
                valueColor = if (pool.priceChange1h >= 0) SeekerColors.SolanaMint else SeekerColors.RiskCritical
            )
            MetricPill(
                label = "LIQUIDITY",
                value = RiskScorer.formatCompactUsd(pool.liquidityUsd),
                valueColor = SeekerColors.TextPrimary
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        BuySellPressureBar(
            buys = if (pool.buys1h + pool.sells1h > 0) pool.buys1h else pool.buys24h,
            sells = if (pool.buys1h + pool.sells1h > 0) pool.sells1h else pool.sells24h
        )
    }
}

@Composable
private fun MetricPill(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color) {
    Column {
        Text(
            text = label,
            color = SeekerColors.TextMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp
        )
        Text(
            text = value,
            color = valueColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp
        )
    }
}
