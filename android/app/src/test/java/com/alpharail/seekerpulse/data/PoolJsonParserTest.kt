package com.alpharail.seekerpulse.data

import com.alpharail.seekerpulse.model.RiskLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PoolJsonParserTest {

    @Test
    fun `parses GeckoTerminal pool attributes and relationships`() {
        val raw = """
        {
          "data": [
            {
              "id": "solana_2SsqUyn6b56CVFYPuntD7Yjz9XMZVVjEq6CFySjof46c",
              "type": "pool",
              "attributes": {
                "base_token_price_usd": "0.000237055",
                "address": "2SsqUyn6b56CVFYPuntD7Yjz9XMZVVjEq6CFySjof46c",
                "name": "Blip / WBTC",
                "pool_created_at": "2026-12-06T12:26:44Z",
                "fdv_usd": "220504.43",
                "price_change_percentage": {
                  "m5": "-3.13",
                  "m15": "-4.588",
                  "h1": "-2.495",
                  "h6": "-16.783",
                  "h24": "-43.264"
                },
                "transactions": {
                  "h1": { "buys": 127, "sells": 119 },
                  "h24": { "buys": 5920, "sells": 4567 }
                },
                "volume_usd": { "h24": "631913.81" },
                "reserve_in_usd": "44882.165"
              },
              "relationships": {
                "base_token": { "data": { "id": "solana_2V1VcRwbu9qpdfApnZ8iMwX8dTjZJK8eRy55jR5Upump" } },
                "dex": { "data": { "id": "pumpswap" } }
              }
            }
          ]
        }
        """.trimIndent()

        val pools = PoolJsonParser.parsePoolListResponse(raw)
        assertEquals(1, pools.size)
        val p = pools.first()
        assertEquals("Blip", p.symbol)
        assertEquals("2V1VcRwbu9qpdfApnZ8iMwX8dTjZJK8eRy55jR5Upump", p.baseMint)
        assertEquals("pumpswap", p.dexName)
        assertEquals(44882.165, p.liquidityUsd, 1e-3)
        assertEquals(127, p.buys1h)
        assertEquals(6, p.riskFactors.size)
        assertTrue(p.riskScore in 0..100)
    }

    @Test
    fun `parses live Cloud Run backend DTO and OHLCV objects`() {
        val dtoJson = """
        {
          "pools": [
            {
              "poolAddress": "2SsqUyn6b56CVFYPuntD7Yjz9XMZVVjEq6CFySjof46c",
              "name": "Blip / WBTC",
              "dex": "PumpSwap",
              "poolCreatedAt": "2026-12-06T12:26:44Z",
              "baseToken": {
                "address": "2V1VcRwbu9qpdfApnZ8iMwX8dTjZJK8eRy55jR5Upump",
                "symbol": "Blip"
              },
              "metrics": {
                "priceUsd": 0.0002346,
                "reserveUsd": 44782.39,
                "fdvUsd": 222026.52,
                "volume24hUsd": 630720.76,
                "priceChangePct": { "h1": 4.119, "h24": -39.108 },
                "transactions1h": { "buys": 107, "sells": 108 }
              },
              "risk": {
                "score": 72,
                "tier": "HIGH",
                "factors": {
                  "liquidityDepth": { "score": 18, "maxPoints": 25, "valueUsd": 44782.39, "signal": "MODERATE_LONG_TAIL_DEPTH" },
                  "liquidityToFdv": { "score": 15, "maxPoints": 20, "ratio": 0.2017, "signal": "STRONG_LIQUIDITY_COVERAGE" },
                  "washVolumeAnomaly": { "score": 11, "maxPoints": 15, "churnRatio": 14.08, "signal": "ELEVATED_TURNOVER" },
                  "orderFlowImbalance": { "score": 12, "maxPoints": 15, "buys1h": 107, "sells1h": 108, "signal": "BALANCED_TWO_SIDED_FLOW" },
                  "poolAge": { "score": 10, "maxPoints": 15, "ageHours": 18.5, "signal": "NEW_LAUNCH" },
                  "priceShock": { "score": 6, "maxPoints": 10, "h1ChangePct": 4.119, "signal": "MODERATE_VOLATILITY" }
                }
              }
            }
          ]
        }
        """.trimIndent()

        val pools = PoolJsonParser.parsePoolListResponse(dtoJson)
        assertEquals(1, pools.size)
        val p = pools.first()
        assertEquals("Blip", p.symbol)
        assertEquals(72, p.riskScore)
        assertEquals(RiskLevel.CRITICAL, p.riskLevel)
        assertEquals(6, p.riskFactors.size)

        val ohlcvJson = """
        {
          "ohlcv": [
            { "timestamp": 1765000200, "open": 0.040, "high": 0.045, "low": 0.039, "close": 0.043, "volumeUsd": 12000 },
            { "timestamp": 1765000100, "open": 0.038, "high": 0.041, "low": 0.037, "close": 0.040, "volumeUsd": 9000 }
          ]
        }
        """.trimIndent()
        val candles = PoolJsonParser.parseOhlcvResponse(ohlcvJson)
        assertEquals(2, candles.size)
        assertEquals(1765000100L, candles[0].timestampSec)
        assertEquals(0.043, candles[1].close, 1e-6)
    }

    @Test
    fun `sanitizes Unicode BiDi override chars in untrusted token metadata`() {
        val spoofedJson = """
        {
          "pools": [
            {
              "poolAddress": "PoolSpoof1111111111111111111111111111111111",
              "name": "\u202EDELTA\u202C / SOL",
              "dex": "\u200Fpumpswap\u2066",
              "baseToken": {
                "address": "MintSpoof1111111111111111111111111111111111",
                "symbol": "\u202EDELTA"
              },
              "metrics": { "priceUsd": 0.01, "reserveUsd": 5000.0 }
            }
          ]
        }
        """.trimIndent()

        val pools = PoolJsonParser.parsePoolListResponse(spoofedJson)
        assertEquals(1, pools.size)
        val p = pools.first()
        assertEquals("DELTA", p.symbol)
        assertEquals("DELTA / SOL", p.pairName)
        assertEquals("pumpswap", p.dexName)
    }
}
