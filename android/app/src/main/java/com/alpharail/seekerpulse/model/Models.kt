package com.alpharail.seekerpulse.model

enum class RiskLevel(val label: String) {
    LOW("LOW"),
    MEDIUM("MEDIUM"),
    HIGH("HIGH"),
    CRITICAL("CRITICAL")
}

data class RiskFactor(
    val name: String,
    val score: Int,
    val maxScore: Int,
    val metricLabel: String,
    val detail: String
)

data class PoolToken(
    val poolAddress: String,
    val baseMint: String,
    val symbol: String,
    val pairName: String,
    val dexName: String,
    val priceUsd: Double,
    val priceChange5m: Double,
    val priceChange15m: Double,
    val priceChange1h: Double,
    val priceChange6h: Double,
    val priceChange24h: Double,
    val liquidityUsd: Double,
    val fdvUsd: Double,
    val volume24hUsd: Double,
    val buys1h: Int,
    val sells1h: Int,
    val buys24h: Int,
    val sells24h: Int,
    val createdAtIso: String,
    val riskScore: Int,
    val riskLevel: RiskLevel,
    val riskFactors: List<RiskFactor>,
    val sparklinePrices: List<Double>
)

data class OhlcvCandle(
    val timestampSec: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double
)

data class AttestationRecord(
    val signature: String,
    val symbol: String,
    val mint: String,
    val riskScore: Int,
    val timestampMs: Long
)

data class WatchlistAlert(
    val poolAddress: String,
    val baseMint: String,
    val symbol: String,
    val thresholdScore: Int,
    val lastKnownScore: Int
)

data class WalletState(
    val isConnected: Boolean = false,
    val isReadOnlyDemo: Boolean = false,
    val publicKeyBase58: String? = null,
    val accountLabel: String? = null,
    val authToken: String? = null,
    val devnetSolBalance: Double? = null,
    val hasSeekerGenesisToken: Boolean = false,
    val hasSkrToken: Boolean = false,
    val sgtStatusText: String = "Connect wallet to verify SGT / SKR status",
    val attestations: List<AttestationRecord> = emptyList(),
    val isBusy: Boolean = false,
    val statusMessage: String? = null
)

enum class RadarFeedTab(val title: String) {
    TRENDING("Trending Pools"),
    NEW_LAUNCHES("New Launches")
}

enum class MainNavTab(val title: String) {
    RADAR("Radar"),
    INSPECTOR("Inspector"),
    WALLET("Wallet")
}
