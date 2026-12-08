package com.alpharail.seekerpulse

import android.content.Context
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alpharail.seekerpulse.haptics.ShakeDetector
import com.alpharail.seekerpulse.model.MainNavTab
import com.alpharail.seekerpulse.ui.components.CoinGeckoAttributionFooter
import com.alpharail.seekerpulse.ui.components.RadarScreen
import com.alpharail.seekerpulse.ui.components.TokenInspectorContent
import com.alpharail.seekerpulse.ui.components.WalletScreen
import com.alpharail.seekerpulse.ui.theme.SeekerColors
import com.alpharail.seekerpulse.ui.theme.SeekerPulseTheme
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender

class MainActivity : ComponentActivity() {

    private lateinit var activityResultSender: ActivityResultSender
    private val viewModel: SeekerPulseViewModel by viewModels()

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        activityResultSender = ActivityResultSender(this)

        setContent {
            SeekerPulseTheme {
                val state by viewModel.uiState.collectAsState()
                val context = LocalContext.current
                val lifecycleOwner = LocalLifecycleOwner.current

                val shakeDetector = remember {
                    ShakeDetector {
                        viewModel.triggerShakeToScan(context)
                    }
                }

                // Register hardware Accelerometer listener for Shake-to-Scan
                DisposableEffect(lifecycleOwner) {
                    val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
                    val accel = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                    val observer = LifecycleEventObserver { _, event ->
                        if (accel == null) return@LifecycleEventObserver
                        when (event) {
                            Lifecycle.Event.ON_RESUME ->
                                sensorManager.registerListener(shakeDetector, accel, SensorManager.SENSOR_DELAY_UI)
                            Lifecycle.Event.ON_PAUSE ->
                                sensorManager.unregisterListener(shakeDetector)
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                        sensorManager?.unregisterListener(shakeDetector)
                    }
                }

                Scaffold(
                    containerColor = SeekerColors.ObsidianBg,
                    bottomBar = {
                        Column {
                            CoinGeckoAttributionFooter()
                            NavigationBar(
                                containerColor = SeekerColors.CardSurface
                            ) {
                                MainNavTab.entries.forEach { tab ->
                                    val icon = when (tab) {
                                        MainNavTab.RADAR -> Icons.Default.Radar
                                        MainNavTab.INSPECTOR -> Icons.Default.Analytics
                                        MainNavTab.WALLET -> Icons.Default.AccountBalanceWallet
                                    }
                                    NavigationBarItem(
                                        selected = state.activeTab == tab,
                                        onClick = { viewModel.selectMainTab(tab) },
                                        icon = { Icon(icon, contentDescription = tab.title) },
                                        label = { Text(tab.title) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = SeekerColors.SolanaMint,
                                            selectedTextColor = SeekerColors.SolanaMint,
                                            unselectedIconColor = SeekerColors.TextSecondary,
                                            unselectedTextColor = SeekerColors.TextSecondary,
                                            indicatorColor = SeekerColors.SolanaPurple.copy(alpha = 0.25f)
                                        )
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    when (state.activeTab) {
                        MainNavTab.RADAR -> RadarScreen(
                            state = state,
                            onSelectFeedTab = viewModel::selectFeedTab,
                            onSearchChange = viewModel::updateSearchQuery,
                            onRefresh = { viewModel.loadFeed(isRefresh = true) },
                            onSelectPool = { pool ->
                                viewModel.inspectToken(pool, context, openSheet = true)
                            },
                            onQuickScan = { viewModel.triggerShakeToScan(context) },
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        )

                        MainNavTab.INSPECTOR -> {
                            val token = state.selectedToken
                            val isWatchlisted = token != null && state.watchlist.any { it.poolAddress == token.poolAddress }
                            TokenInspectorContent(
                                token = token,
                                sparklinePrices = state.selectedSparkline,
                                isWatchlisted = isWatchlisted,
                                isWalletBusy = state.wallet.isBusy,
                                isReadOnlyDemo = state.wallet.isReadOnlyDemo,
                                latestAttestation = state.latestAttestation,
                                bannerMessage = state.bannerMessage,
                                onAttestOnChain = { t -> viewModel.attestTokenRiskOnChain(activityResultSender, t) },
                                onToggleWatchlist = { t -> viewModel.toggleWatchlistAlert(t) },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            )
                        }

                        MainNavTab.WALLET -> WalletScreen(
                            state = state,
                            onConnectMwa = { viewModel.connectMwaWallet(activityResultSender) },
                            onActivateReadOnlyDemo = viewModel::activateReadOnlyDemoWallet,
                            onDisconnectWallet = { viewModel.disconnectWallet(activityResultSender) },
                            onRemoveWatchlist = viewModel::removeWatchlistAlert,
                            onSaveApiUrl = viewModel::updateApiBaseUrl,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        )
                    }
                }

                // Bottom Sheet Risk Inspector on tap / Shake-to-Scan
                if (state.showInspectorSheet && state.selectedToken != null) {
                    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                    val token = state.selectedToken!!
                    val isWatchlisted = state.watchlist.any { it.poolAddress == token.poolAddress }
                    ModalBottomSheet(
                        onDismissRequest = viewModel::closeInspectorSheet,
                        sheetState = sheetState,
                        containerColor = SeekerColors.CardSurface
                    ) {
                        TokenInspectorContent(
                            token = token,
                            sparklinePrices = state.selectedSparkline,
                            isWatchlisted = isWatchlisted,
                            isWalletBusy = state.wallet.isBusy,
                            isReadOnlyDemo = state.wallet.isReadOnlyDemo,
                            latestAttestation = state.latestAttestation,
                            bannerMessage = state.bannerMessage,
                            onAttestOnChain = { t -> viewModel.attestTokenRiskOnChain(activityResultSender, t) },
                            onToggleWatchlist = { t -> viewModel.toggleWatchlistAlert(t) }
                        )
                    }
                }
            }
        }
    }
}
