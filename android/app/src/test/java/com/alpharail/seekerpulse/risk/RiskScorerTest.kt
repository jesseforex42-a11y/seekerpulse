package com.alpharail.seekerpulse.risk

import com.alpharail.seekerpulse.model.RiskLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class RiskScorerTest {

    @Test
    fun `scores newborn thin liquidity extreme imbalance pool as CRITICAL`() {
        val now = 1_765_000_000_000L
        val twoHoursAgoIso = Instant.ofEpochMilli(now - 2 * 3_600_000L).toString()

        val (score, factors) = RiskScorer.computeSixFactors(
            liquidityUsd = 3_200.0,
            fdvUsd = 950_000.0,
            volume24hUsd = 140_000.0,
            buys24h = 410,
            sells24h = 25,
            createdAtIso = twoHoursAgoIso,
            priceChange1h = 68.5,
            priceChange24h = 210.0,
            nowMillis = now
        )

        assertEquals(6, factors.size)
        assertTrue("Expected critical score >= 65, got $score", score >= 65)
        assertEquals(RiskLevel.CRITICAL, RiskScorer.riskLevelForScore(score))
    }

    @Test
    fun `scores mature deep liquidity balanced pool as LOW`() {
        val now = 1_765_000_000_000L
        val tenDaysAgoIso = Instant.ofEpochMilli(now - 10L * 24 * 3_600_000L).toString()

        val (score, factors) = RiskScorer.computeSixFactors(
            liquidityUsd = 450_000.0,
            fdvUsd = 1_200_000.0,
            volume24hUsd = 180_000.0,
            buys24h = 520,
            sells24h = 500,
            createdAtIso = tenDaysAgoIso,
            priceChange1h = 2.4,
            priceChange24h = -4.1,
            nowMillis = now
        )

        assertEquals(6, factors.size)
        assertTrue("Expected low score < 25, got $score", score < 25)
        assertEquals(RiskLevel.LOW, RiskScorer.riskLevelForScore(score))
    }

    @Test
    fun `formats prices compact USD percents and reconstructs sparkline`() {
        assertEquals("$0.00024", RiskScorer.formatUsdPrice(0.000237))
        assertEquals("$44.9K", RiskScorer.formatCompactUsd(44_882.16))
        assertEquals("$1.25M", RiskScorer.formatCompactUsd(1_250_000.0))
        assertEquals("+12.4%", RiskScorer.formatPercent(12.4))

        val spark = RiskScorer.buildSparklineFromChanges(
            currentPrice = 1.0,
            change24h = 100.0,
            change6h = 25.0,
            change1h = 0.0,
            change15m = 0.0,
            change5m = 0.0
        )
        assertEquals(8, spark.size)
        assertEquals(0.5, spark.first(), 1e-6)
        assertEquals(1.0, spark.last(), 1e-6)
    }

    @Test
    fun `strips Unicode BiDi and RTL override spoofing characters`() {
        val malicious = "\u202EDELTA\u202C\u200F \u2066SOL\u2069\u061C\u200E"
        val cleaned = RiskScorer.sanitizeDisplayText(malicious)
        assertEquals("DELTA SOL", cleaned)
        assertEquals("DELTA Risk Inspector", "$cleaned".substringBefore(" ") + " Risk Inspector")
    }
}
