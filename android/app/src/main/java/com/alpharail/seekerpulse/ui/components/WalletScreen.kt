package com.alpharail.seekerpulse.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alpharail.seekerpulse.BuildConfig
import com.alpharail.seekerpulse.SeekerPulseUiState
import com.alpharail.seekerpulse.model.WatchlistAlert
import com.alpharail.seekerpulse.risk.RiskScorer
import com.alpharail.seekerpulse.solana.SolanaTxBuilder
import com.alpharail.seekerpulse.ui.theme.SeekerColors
import java.util.Locale

@Composable
fun WalletScreen(
    state: SeekerPulseUiState,
    onConnectMwa: () -> Unit,
    onActivateReadOnlyDemo: () -> Unit,
    onDisconnectWallet: () -> Unit,
    onRemoveWatchlist: (String) -> Unit,
    onSaveApiUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val wallet = state.wallet
    var apiInput by remember(state.apiBaseUrl) { mutableStateOf(state.apiBaseUrl) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SeekerColors.ObsidianBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "SEEKER WALLET & WATCHLIST",
            color = SeekerColors.SolanaMint,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp
        )

        // MWA 2.0 Wallet Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SeekerColors.CardSurface, RoundedCornerShape(14.dp))
                .border(1.dp, SeekerColors.BorderStroke, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Default.AccountBalanceWallet,
                        contentDescription = null,
                        tint = SeekerColors.SolanaMint
                    )
                    Text(
                        text = wallet.accountLabel ?: "Solana Mobile Wallet (MWA 2.0)",
                        color = SeekerColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Seeker Genesis Token (SGT) / SKR Verified Badge
                val sgtLabel = when {
                    wallet.isReadOnlyDemo -> "READ-ONLY DEMO"
                    wallet.hasSeekerGenesisToken || wallet.hasSkrToken -> "SGT / SKR VERIFIED"
                    wallet.isConnected -> "MWA CONNECTED"
                    else -> "DISCONNECTED"
                }
                val badgeColor = when {
                    wallet.isReadOnlyDemo -> SeekerColors.RiskMedium
                    wallet.hasSeekerGenesisToken || wallet.hasSkrToken -> SeekerColors.SolanaMint
                    wallet.isConnected -> SeekerColors.SeekerCyan
                    else -> SeekerColors.TextMuted
                }
                Row(
                    modifier = Modifier
                        .background(badgeColor.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                        .border(1.dp, badgeColor, RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.Verified, contentDescription = null, tint = badgeColor, modifier = Modifier.height(14.dp))
                    Text(
                        text = sgtLabel,
                        color = badgeColor,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            if (wallet.isConnected && !wallet.publicKeyBase58.isNullOrBlank()) {
                Text(
                    text = "Pubkey: ${wallet.publicKeyBase58}",
                    color = SeekerColors.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                Text(
                    text = "Devnet SOL Balance: ${
                        wallet.devnetSolBalance?.let { String.format(Locale.US, "%.4f SOL", it) } ?: "Fetching..."
                    }",
                    color = SeekerColors.SolanaMint,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Text(
                    text = "SGT / SKR Status: ${wallet.sgtStatusText}",
                    color = SeekerColors.TextMuted,
                    fontSize = 11.sp
                )
                OutlinedButton(
                    onClick = onDisconnectWallet,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Disconnect Wallet", color = SeekerColors.RiskCritical)
                }
            } else {
                Text(
                    text = "Connect Solana Mobile Fake Wallet, Phantom, Solflare, or Seeker Seed Vault via MWA 2.0.",
                    color = SeekerColors.TextSecondary,
                    fontSize = 12.sp
                )
                Button(
                    onClick = onConnectMwa,
                    enabled = !wallet.isBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SeekerColors.SolanaMint,
                        contentColor = SeekerColors.ObsidianBg
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (wallet.isBusy) "Connecting MWA..." else "Connect Seeker / MWA Wallet",
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(
                    onClick = onActivateReadOnlyDemo,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Judge Read-Only Demo Wallet (READ-ONLY DEMO)",
                        color = SeekerColors.RiskMedium,
                        fontSize = 12.sp
                    )
                }
            }

            if (!wallet.statusMessage.isNullOrBlank()) {
                Text(
                    text = wallet.statusMessage,
                    color = SeekerColors.SeekerCyan,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        }

        // On-Chain Attestation History (Solscan Devnet Links)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SeekerColors.CardSurface, RoundedCornerShape(14.dp))
                .border(1.dp, SeekerColors.BorderStroke, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "ON-CHAIN ATTESTATION HISTORY (DEVNET)",
                color = SeekerColors.SolanaPurple,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            if (wallet.attestations.isEmpty()) {
                Text(
                    text = "No Devnet memo attestations yet. Open any token Inspector and tap 'Attest Risk On-Chain'.",
                    color = SeekerColors.TextMuted,
                    fontSize = 12.sp
                )
            } else {
                wallet.attestations.forEach { rec ->
                    val url = SolanaTxBuilder.solscanDevnetTxUrl(rec.signature)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SeekerColors.ElevatedSurface)
                            .clickable {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${RiskScorer.sanitizeDisplayText(rec.symbol)} • RISK ${rec.riskScore}/100",
                                color = SeekerColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "${rec.signature.take(14)}…${rec.signature.takeLast(8)}",
                                color = SeekerColors.SeekerCyan,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        }
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Solscan", tint = SeekerColors.SolanaMint)
                    }
                }
            }
        }

        // Saved Haptic Watchlist
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SeekerColors.CardSurface, RoundedCornerShape(14.dp))
                .border(1.dp, SeekerColors.BorderStroke, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "HAPTIC WATCHLIST ALERTS (${state.watchlist.size})",
                color = SeekerColors.SeekerCyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            if (state.watchlist.isEmpty()) {
                Text(
                    text = "No saved alerts. Tap 'Add Haptic Watchlist Alert' in any Token Inspector.",
                    color = SeekerColors.TextMuted,
                    fontSize = 12.sp
                )
            } else {
                state.watchlist.forEach { alert ->
                    WatchlistRow(alert = alert, onRemove = { onRemoveWatchlist(alert.poolAddress) })
                }
            }
        }

        // Backend Endpoint Configuration (Zero API keys bundled in APK!)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SeekerColors.CardSurface, RoundedCornerShape(14.dp))
                .border(1.dp, SeekerColors.BorderStroke, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "BACKEND API PROXY ENDPOINT",
                color = SeekerColors.TextSecondary,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            OutlinedTextField(
                value = apiInput,
                onValueChange = { apiInput = it },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SeekerColors.SolanaMint,
                    unfocusedBorderColor = SeekerColors.BorderStroke,
                    focusedTextColor = SeekerColors.TextPrimary,
                    unfocusedTextColor = SeekerColors.TextPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        apiInput = "http://10.0.2.2:8080"
                        onSaveApiUrl("http://10.0.2.2:8080")
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Local :8080", fontSize = 11.sp, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = {
                        apiInput = BuildConfig.API_BASE_URL
                        onSaveApiUrl(BuildConfig.API_BASE_URL)
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cloud URL", fontSize = 11.sp, maxLines = 1, softWrap = false)
                }
                Button(
                    onClick = { onSaveApiUrl(apiInput) },
                    colors = ButtonDefaults.buttonColors(containerColor = SeekerColors.SolanaMint, contentColor = SeekerColors.ObsidianBg),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Apply", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, softWrap = false)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun WatchlistRow(alert: WatchlistAlert, onRemove: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SeekerColors.ElevatedSurface, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            val safeAlertSym = RiskScorer.sanitizeDisplayText(alert.symbol).ifBlank { "TKN" }
            val safeAlertMint = RiskScorer.sanitizeDisplayText(alert.baseMint)
            Text(
                text = "$safeAlertSym  •  Alert >= ${alert.thresholdScore}/100",
                color = SeekerColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )
            Text(
                text = "Last score: ${alert.lastKnownScore}/100 • ${safeAlertMint.take(8)}…",
                color = SeekerColors.TextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Default.Delete, contentDescription = "Remove alert", tint = SeekerColors.RiskCritical)
        }
    }
}
