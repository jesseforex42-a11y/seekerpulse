package com.alpharail.seekerpulse.risk

import com.alpharail.seekerpulse.model.RiskFactor
import com.alpharail.seekerpulse.model.RiskLevel
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

object RiskScorer {

    fun riskLevelForScore(score: Int): RiskLevel = when {
        score >= 65 -> RiskLevel.CRITICAL
        score >= 50 -> RiskLevel.HIGH
        score >= 25 -> RiskLevel.MEDIUM
        else -> RiskLevel.LOW
    }

    fun computeSixFactors(
        liquidityUsd: Double,
        fdvUsd: Double,
        volume24hUsd: Double,
        buys24h: Int,
        sells24h: Int,
        createdAtIso: String,
        priceChange1h: Double,
        priceChange24h: Double,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<Int, List<RiskFactor>> {
        // 1. Liquidity Depth (0..25)
        val liqScore = when {
            liquidityUsd < 5_000.0 -> 25
            liquidityUsd < 15_000.0 -> 20
            liquidityUsd < 40_000.0 -> 14
            liquidityUsd < 100_000.0 -> 7
            else -> 2
        }
        val liqFactor = RiskFactor(
            name = "Liquidity Depth",
            score = liqScore,
            maxScore = 25,
            metricLabel = formatCompactUsd(liquidityUsd),
            detail = if (liquidityUsd < 15_000.0) "Shallow exit depth; high slippage" else "Pool reserve depth"
        )

        // 2. Liq / FDV Ratio (0..20)
        val liqFdvRatio = if (fdvUsd > 0.0) (liquidityUsd / fdvUsd) else 0.0
        val liqFdvScore = when {
            fdvUsd <= 0.0 -> 14
            liqFdvRatio < 0.015 -> 20
            liqFdvRatio < 0.04 -> 15
            liqFdvRatio < 0.10 -> 9
            liqFdvRatio < 0.20 -> 4
            else -> 1
        }
        val liqFdvFactor = RiskFactor(
            name = "Liq / FDV Ratio",
            score = liqFdvScore,
            maxScore = 20,
            metricLabel = String.format(Locale.US, "%.1f%%", liqFdvRatio * 100.0),
            detail = if (liqFdvRatio < 0.04) "Low float vs FDV dilution risk" else "Healthy reserve backing"
        )

        // 3. Wash-Volume Churn (0..15)
        val churn = if (liquidityUsd > 0.0) volume24hUsd / liquidityUsd else 99.0
        val churnScore = when {
            churn > 25.0 -> 15
            churn > 12.0 -> 11
            churn > 5.0 -> 6
            else -> 2
        }
        val churnFactor = RiskFactor(
            name = "Wash-Volume Churn",
            score = churnScore,
            maxScore = 15,
            metricLabel = String.format(Locale.US, "%.1fx Vol/Liq", churn),
            detail = if (churn > 12.0) "Elevated 24h turnover vs liquidity" else "Organic turnover ratio"
        )

        // 4. Buy / Sell Imbalance (0..15)
        val totalTx = buys24h + sells24h
        val buyShare = if (totalTx > 0) buys24h.toDouble() / totalTx.toDouble() else 0.5
        val skew = abs(buyShare - 0.5)
        val imbalanceScore = when {
            totalTx < 20 -> 13
            skew > 0.30 -> 15
            skew > 0.18 -> 10
            skew > 0.08 -> 5
            else -> 2
        }
        val imbalanceFactor = RiskFactor(
            name = "Buy / Sell Imbalance",
            score = imbalanceScore,
            maxScore = 15,
            metricLabel = "${(buyShare * 100).toInt()}% Buys (${totalTx} tx)",
            detail = if (skew > 0.18) "Skewed order flow pressure" else "Balanced 24h flow"
        )

        // 5. Pool Age (0..15)
        val ageHours = parseAgeHours(createdAtIso, nowMillis)
        val ageScore = when {
            ageHours == null -> 10
            ageHours < 6.0 -> 15
            ageHours < 24.0 -> 11
            ageHours < 72.0 -> 6
            else -> 2
        }
        val ageLabel = ageHours?.let {
            if (it < 24.0) String.format(Locale.US, "%.1fh old", it)
            else String.format(Locale.US, "%.1fd old", it / 24.0)
        } ?: "Unknown age"
        val ageFactor = RiskFactor(
            name = "Pool Age",
            score = ageScore,
            maxScore = 15,
            metricLabel = ageLabel,
            detail = if ((ageHours ?: 0.0) < 24.0) "Newly launched long-tail pool" else "Established pool lifetime"
        )

        // 6. Price Shock (0..10)
        val shockMag = max(abs(priceChange1h), abs(priceChange24h) / 2.5)
        val shockScore = when {
            shockMag > 45.0 -> 10
            shockMag > 22.0 -> 7
            shockMag > 10.0 -> 4
            else -> 1
        }
        val shockFactor = RiskFactor(
            name = "Price Shock",
            score = shockScore,
            maxScore = 10,
            metricLabel = String.format(Locale.US, "1h %+.1f%%", priceChange1h),
            detail = if (shockMag > 22.0) "Extreme short-term volatility" else "Contained price variance"
        )

        val factors = listOf(
            liqFactor,
            liqFdvFactor,
            churnFactor,
            imbalanceFactor,
            ageFactor,
            shockFactor
        )
        val totalScore = factors.sumOf { it.score }.coerceIn(0, 100)
        return totalScore to factors
    }

    fun parseAgeHours(iso: String, nowMillis: Long = System.currentTimeMillis()): Double? {
        if (iso.isBlank()) return null
        return try {
            val createdMs = Instant.parse(iso).toEpochMilli()
            val diffHours = ChronoUnit.MINUTES.between(
                Instant.ofEpochMilli(createdMs),
                Instant.ofEpochMilli(nowMillis)
            ) / 60.0
            diffHours.coerceAtLeast(0.0)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Reconstructs a realistic historical price path ending at [currentPrice] using
     * GeckoTerminal multi-window percentage changes (24h, 6h, 1h, 30m, 15m, 5m).
     */
    fun buildSparklineFromChanges(
        currentPrice: Double,
        change24h: Double,
        change6h: Double,
        change1h: Double,
        change15m: Double,
        change5m: Double
    ): List<Double> {
        if (currentPrice <= 0.0) return listOf(0.0, 0.0)
        fun pastPrice(pct: Double): Double {
            val denom = 1.0 + (pct / 100.0)
            return if (denom > 0.05) currentPrice / denom else currentPrice * 2.0
        }
        val p24 = pastPrice(change24h)
        val p6 = pastPrice(change6h)
        val p1 = pastPrice(change1h)
        val p15 = pastPrice(change15m)
        val p5 = pastPrice(change5m)
        val anchors = listOf(p24, (p24 + p6) / 2.0, p6, (p6 + p1) / 2.0, p1, p15, p5, currentPrice)
        return anchors
    }

    fun formatUsdPrice(price: Double): String = when {
        price <= 0.0 -> "$0.00"
        price < 0.0001 -> String.format(Locale.US, "$%.7f", price)
        price < 0.01 -> String.format(Locale.US, "$%.5f", price)
        price < 1.0 -> String.format(Locale.US, "$%.4f", price)
        else -> String.format(Locale.US, "$%.2f", price)
    }

    fun formatCompactUsd(value: Double): String = when {
        value >= 1_000_000_000.0 -> String.format(Locale.US, "$%.2fB", value / 1_000_000_000.0)
        value >= 1_000_000.0 -> String.format(Locale.US, "$%.2fM", value / 1_000_000.0)
        value >= 1_000.0 -> String.format(Locale.US, "$%.1fK", value / 1_000.0)
        else -> String.format(Locale.US, "$%.0f", value)
    }

    private val BIDI_CONTROL_REGEX =
        Regex("[\u200E\u200F\u202A-\u202E\u2066-\u2069\u061C\u0000-\u001F\u007F]")

    /** Strips Unicode BiDi/RTL override & C0 control characters to prevent UI text-reversal spoofing. */
    fun sanitizeDisplayText(raw: String): String =
        raw.replace(BIDI_CONTROL_REGEX, "").trim()

    fun formatPercent(pct: Double): String =
        String.format(Locale.US, "%+.1f%%", pct)
}
