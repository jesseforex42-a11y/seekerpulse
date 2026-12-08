package com.alpharail.seekerpulse

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alpharail.seekerpulse.data.LocalPrefsStore
import com.alpharail.seekerpulse.data.SeekerPulseApiClient
import com.alpharail.seekerpulse.haptics.HapticHelper
import com.alpharail.seekerpulse.model.AttestationRecord
import com.alpharail.seekerpulse.model.MainNavTab
import com.alpharail.seekerpulse.model.PoolToken
import com.alpharail.seekerpulse.model.RadarFeedTab
import com.alpharail.seekerpulse.model.WalletState
import com.alpharail.seekerpulse.model.WatchlistAlert
import com.alpharail.seekerpulse.solana.SolanaTxBuilder
import com.alpharail.seekerpulse.wallet.MwaAttestOutcome
import com.alpharail.seekerpulse.wallet.MwaConnectOutcome
import com.alpharail.seekerpulse.wallet.MwaWalletManager
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SeekerPulseUiState(
    val activeTab: MainNavTab = MainNavTab.RADAR,
    val feedTab: RadarFeedTab = RadarFeedTab.TRENDING,
    val searchQuery: String = "",
    val pools: List<PoolToken> = emptyList(),
    val filteredPools: List<PoolToken> = emptyList(),
    val selectedToken: PoolToken? = null,
    val showInspectorSheet: Boolean = false,
    val selectedSparkline: List<Double> = emptyList(),
    val isLoadingFeed: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLiveFromBackend: Boolean = false,
    val sourceNote: String = "Initializing...",
    val apiBaseUrl: String = BuildConfig.API_BASE_URL,
    val wallet: WalletState = WalletState(),
    val watchlist: List<WatchlistAlert> = emptyList(),
    val latestAttestation: AttestationRecord? = null,
    val bannerMessage: String? = null
)

class SeekerPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = LocalPrefsStore(application)
    private val api = SeekerPulseApiClient {
        application.resources.openRawResource(R.raw.fallback_pools).bufferedReader().use { it.readText() }
    }
    private val mwaManager = MwaWalletManager()

    private val _uiState = MutableStateFlow(
        SeekerPulseUiState(
            apiBaseUrl = prefs.getApiBaseUrl(),
            watchlist = prefs.loadWatchlist(),
            wallet = WalletState(
                isConnected = prefs.loadWalletPubkey() != null,
                isReadOnlyDemo = prefs.isReadOnlyDemo(),
                publicKeyBase58 = prefs.loadWalletPubkey(),
                accountLabel = prefs.loadWalletLabel(),
                authToken = prefs.loadWalletAuthToken(),
                attestations = prefs.loadAttestations()
            )
        )
    )
    val uiState: StateFlow<SeekerPulseUiState> = _uiState.asStateFlow()

    init {
        mwaManager.restoreAuthToken(prefs.loadWalletAuthToken())
        loadFeed(isRefresh = false)
        prefs.loadWalletPubkey()?.let { refreshWalletTelemetry(it, prefs.isReadOnlyDemo()) }
    }

    fun selectMainTab(tab: MainNavTab) {
        _uiState.update {
            val defaultToken = it.selectedToken ?: it.pools.maxByOrNull { p -> p.riskScore }
            it.copy(
                activeTab = tab,
                selectedToken = defaultToken,
                selectedSparkline = if (it.selectedToken == null && defaultToken != null) {
                    defaultToken.sparklinePrices
                } else it.selectedSparkline
            )
        }
    }

    fun selectFeedTab(tab: RadarFeedTab) {
        if (_uiState.value.feedTab == tab) return
        _uiState.update { it.copy(feedTab = tab, searchQuery = "") }
        loadFeed(isRefresh = false)
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { state ->
            val q = query.trim().lowercase()
            val localFiltered = if (q.isEmpty()) state.pools else {
                state.pools.filter {
                    it.symbol.lowercase().contains(q) ||
                        it.pairName.lowercase().contains(q) ||
                        it.baseMint.lowercase().contains(q) ||
                        it.poolAddress.lowercase().contains(q)
                }
            }
            state.copy(searchQuery = query, filteredPools = localFiltered)
        }
        if (query.trim().length >= 3) {
            viewModelScope.launch {
                val results = api.searchPools(_uiState.value.apiBaseUrl, query, _uiState.value.pools)
                _uiState.update { state ->
                    if (state.searchQuery.trim().equals(query.trim(), ignoreCase = true)) {
                        state.copy(filteredPools = results)
                    } else state
                }
            }
        }
    }

    fun loadFeed(isRefresh: Boolean = true) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingFeed = !isRefresh && it.pools.isEmpty(),
                    isRefreshing = isRefresh
                )
            }
            val resp = api.fetchPools(_uiState.value.apiBaseUrl, _uiState.value.feedTab)
            val currentQuery = _uiState.value.searchQuery.trim().lowercase()
            val filtered = if (currentQuery.isEmpty()) resp.pools else {
                resp.pools.filter {
                    it.symbol.lowercase().contains(currentQuery) ||
                        it.pairName.lowercase().contains(currentQuery) ||
                        it.baseMint.lowercase().contains(currentQuery)
                }
            }
            _uiState.update { state ->
                val selected = state.selectedToken ?: resp.pools.firstOrNull()
                state.copy(
                    pools = resp.pools,
                    filteredPools = filtered,
                    selectedToken = selected,
                    selectedSparkline = if (state.selectedToken == null && selected != null) {
                        selected.sparklinePrices
                    } else state.selectedSparkline,
                    isLoadingFeed = false,
                    isRefreshing = false,
                    isLiveFromBackend = resp.isLiveFromBackend,
                    sourceNote = resp.sourceNote
                )
            }
        }
    }

    fun inspectToken(token: PoolToken, context: Context, openSheet: Boolean = true) {
        if (token.riskScore >= 65) {
            HapticHelper.triggerDangerWarning(context, isCritical = true)
        } else if (token.riskScore >= 50) {
            HapticHelper.triggerDangerWarning(context, isCritical = false)
        }
        _uiState.update {
            it.copy(
                selectedToken = token,
                selectedSparkline = token.sparklinePrices,
                showInspectorSheet = openSheet,
                latestAttestation = null,
                bannerMessage = null
            )
        }
        viewModelScope.launch {
            val candles = api.fetchOhlcvCloses(
                _uiState.value.apiBaseUrl,
                token.poolAddress,
                token.sparklinePrices
            )
            _uiState.update { state ->
                if (state.selectedToken?.poolAddress == token.poolAddress) {
                    state.copy(selectedSparkline = candles)
                } else state
            }
        }
    }

    fun triggerShakeToScan(context: Context) {
        val candidates = _uiState.value.pools
        if (candidates.isEmpty()) return
        HapticHelper.triggerScanPulse(context)
        val highestRisk = candidates.maxByOrNull { it.riskScore } ?: return
        inspectToken(highestRisk, context, openSheet = true)
        _uiState.update {
            it.copy(bannerMessage = "Shake-to-Scan locked highest risk alert: ${highestRisk.symbol} (${highestRisk.riskScore}/100)")
        }
    }

    fun closeInspectorSheet() {
        _uiState.update { it.copy(showInspectorSheet = false) }
    }

    fun toggleWatchlistAlert(token: PoolToken, thresholdScore: Int = 65) {
        val current = _uiState.value.watchlist.toMutableList()
        val existingIdx = current.indexOfFirst { it.poolAddress == token.poolAddress }
        val message = if (existingIdx >= 0) {
            current.removeAt(existingIdx)
            "Removed ${token.symbol} from haptic watchlist"
        } else {
            current.add(
                0,
                WatchlistAlert(
                    poolAddress = token.poolAddress,
                    baseMint = token.baseMint,
                    symbol = token.symbol,
                    thresholdScore = thresholdScore,
                    lastKnownScore = token.riskScore
                )
            )
            "Added ${token.symbol} haptic alert (>= $thresholdScore/100)"
        }
        prefs.saveWatchlist(current)
        _uiState.update { it.copy(watchlist = current, bannerMessage = message) }
    }

    fun removeWatchlistAlert(poolAddress: String) {
        val updated = _uiState.value.watchlist.filterNot { it.poolAddress == poolAddress }
        prefs.saveWatchlist(updated)
        _uiState.update { it.copy(watchlist = updated) }
    }

    fun connectMwaWallet(sender: ActivityResultSender) {
        viewModelScope.launch {
            _uiState.update { it.copy(wallet = it.wallet.copy(isBusy = true, statusMessage = "Opening MWA 2.0 wallet...")) }
            when (val outcome = mwaManager.connect(sender)) {
                is MwaConnectOutcome.Connected -> {
                    prefs.saveWalletSession(
                        publicKeyBase58 = outcome.publicKeyBase58,
                        authToken = outcome.authToken,
                        accountLabel = outcome.accountLabel,
                        isReadOnlyDemo = false
                    )
                    _uiState.update {
                        it.copy(
                            wallet = it.wallet.copy(
                                isConnected = true,
                                isReadOnlyDemo = false,
                                publicKeyBase58 = outcome.publicKeyBase58,
                                accountLabel = outcome.accountLabel,
                                authToken = outcome.authToken,
                                isBusy = false,
                                statusMessage = "Connected via MWA 2.0"
                            )
                        )
                    }
                    refreshWalletTelemetry(outcome.publicKeyBase58, isDemo = false)
                }
                is MwaConnectOutcome.NoWallet -> {
                    _uiState.update {
                        it.copy(wallet = it.wallet.copy(isBusy = false, statusMessage = outcome.message))
                    }
                }
                is MwaConnectOutcome.Failed -> {
                    _uiState.update {
                        it.copy(wallet = it.wallet.copy(isBusy = false, statusMessage = outcome.message))
                    }
                }
            }
        }
    }

    fun activateReadOnlyDemoWallet() {
        val demoPubkey = "Seeker1111111111111111111111111111111111111"
        prefs.saveWalletSession(
            publicKeyBase58 = demoPubkey,
            authToken = null,
            accountLabel = "READ-ONLY DEMO",
            isReadOnlyDemo = true
        )
        _uiState.update {
            it.copy(
                wallet = it.wallet.copy(
                    isConnected = true,
                    isReadOnlyDemo = true,
                    publicKeyBase58 = demoPubkey,
                    accountLabel = "READ-ONLY DEMO (No Private Key)",
                    authToken = null,
                    hasSeekerGenesisToken = true,
                    hasSkrToken = false,
                    devnetSolBalance = 1.4205,
                    sgtStatusText = "READ-ONLY DEMO preview (real MWA wallet required to sign Devnet transactions)",
                    statusMessage = "Read-Only Demo preview active — signing disabled until real MWA wallet is connected."
                )
            )
        }
    }

    fun disconnectWallet(sender: ActivityResultSender) {
        viewModelScope.launch {
            val wasDemo = _uiState.value.wallet.isReadOnlyDemo
            if (!wasDemo) {
                mwaManager.disconnect(sender)
            }
            prefs.clearWalletSession()
            _uiState.update {
                it.copy(
                    wallet = WalletState(
                        attestations = it.wallet.attestations,
                        statusMessage = "Wallet disconnected"
                    )
                )
            }
        }
    }

    fun attestTokenRiskOnChain(sender: ActivityResultSender, token: PoolToken) {
        val wallet = _uiState.value.wallet
        if (wallet.isReadOnlyDemo) {
            _uiState.update {
                it.copy(
                    bannerMessage = "READ-ONLY DEMO cannot sign transactions. Connect a real MWA wallet (Fake Wallet / Phantom / Seeker) in the Wallet tab."
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    wallet = it.wallet.copy(isBusy = true, statusMessage = "Fetching Devnet blockhash..."),
                    bannerMessage = "Fetching fresh Solana Devnet blockhash..."
                )
            }
            val blockhashResult = api.fetchLatestDevnetBlockhash(_uiState.value.apiBaseUrl)
            val blockhash = blockhashResult.getOrElse { err ->
                _uiState.update {
                    it.copy(
                        wallet = it.wallet.copy(isBusy = false, statusMessage = err.message),
                        bannerMessage = "Devnet blockhash failed: ${err.message}"
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(bannerMessage = "Approve Memo tx in MWA Wallet (${SolanaTxBuilder.buildMemoPayload(token.riskScore, token.symbol, token.baseMint)})")
            }

            when (
                val outcome = mwaManager.signAndSendRiskAttestation(
                    sender = sender,
                    recentBlockhashBase58 = blockhash,
                    riskScore = token.riskScore,
                    symbol = token.symbol,
                    mintAddress = token.baseMint
                )
            ) {
                is MwaAttestOutcome.Sent -> {
                    val record = AttestationRecord(
                        signature = outcome.signatureBase58,
                        symbol = token.symbol,
                        mint = token.baseMint,
                        riskScore = token.riskScore,
                        timestampMs = System.currentTimeMillis()
                    )
                    val updatedHistory = listOf(record) + _uiState.value.wallet.attestations
                    prefs.saveAttestations(updatedHistory)
                    prefs.saveWalletSession(
                        publicKeyBase58 = outcome.publicKeyBase58,
                        authToken = outcome.authToken,
                        accountLabel = _uiState.value.wallet.accountLabel ?: "Seeker / MWA Wallet",
                        isReadOnlyDemo = false
                    )
                    _uiState.update {
                        it.copy(
                            latestAttestation = record,
                            bannerMessage = "Attested on Solana Devnet!",
                            wallet = it.wallet.copy(
                                isConnected = true,
                                isReadOnlyDemo = false,
                                publicKeyBase58 = outcome.publicKeyBase58,
                                authToken = outcome.authToken,
                                attestations = updatedHistory,
                                isBusy = false,
                                statusMessage = "Attested ${token.symbol} on Devnet"
                            )
                        )
                    }
                    refreshWalletTelemetry(outcome.publicKeyBase58, isDemo = false)
                }
                is MwaAttestOutcome.NoWallet -> {
                    _uiState.update {
                        it.copy(
                            wallet = it.wallet.copy(isBusy = false, statusMessage = outcome.message),
                            bannerMessage = outcome.message
                        )
                    }
                }
                is MwaAttestOutcome.Failed -> {
                    _uiState.update {
                        it.copy(
                            wallet = it.wallet.copy(isBusy = false, statusMessage = outcome.message),
                            bannerMessage = "Attestation cancelled/failed: ${outcome.message}"
                        )
                    }
                }
            }
        }
    }

    fun updateApiBaseUrl(newUrl: String) {
        val cleaned = newUrl.trim().ifBlank { BuildConfig.API_BASE_URL }
        prefs.setApiBaseUrl(cleaned)
        _uiState.update { it.copy(apiBaseUrl = cleaned, bannerMessage = "API endpoint set to $cleaned") }
        loadFeed(isRefresh = true)
    }

    private fun refreshWalletTelemetry(pubkeyBase58: String, isDemo: Boolean) {
        if (isDemo) return
        viewModelScope.launch {
            val profile = api.fetchDevnetWalletProfile(_uiState.value.apiBaseUrl, pubkeyBase58)
            _uiState.update {
                it.copy(
                    wallet = it.wallet.copy(
                        devnetSolBalance = profile.solBalance,
                        hasSeekerGenesisToken = profile.hasSgtOrSeekerToken,
                        hasSkrToken = profile.hasSkrToken,
                        sgtStatusText = profile.note
                    )
                )
            }
        }
    }
}
