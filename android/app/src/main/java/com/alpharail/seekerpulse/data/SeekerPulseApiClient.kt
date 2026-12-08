package com.alpharail.seekerpulse.data

import com.alpharail.seekerpulse.BuildConfig
import com.alpharail.seekerpulse.model.OhlcvCandle
import com.alpharail.seekerpulse.model.PoolToken
import com.alpharail.seekerpulse.model.RadarFeedTab
import com.alpharail.seekerpulse.model.RiskFactor
import com.alpharail.seekerpulse.risk.RiskScorer
import com.alpharail.seekerpulse.solana.SolanaTxBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

data class PoolFeedResponse(
    val pools: List<PoolToken>,
    val isLiveFromBackend: Boolean,
    val sourceNote: String
)

data class DevnetWalletProfile(
    val solBalance: Double,
    val hasSgtOrSeekerToken: Boolean,
    val hasSkrToken: Boolean,
    val note: String
)

object PoolJsonParser {

    fun parsePoolListResponse(rawJson: String): List<PoolToken> {
        val root = JSONObject(rawJson)
        val array = when {
            root.has("pools") && root.optJSONArray("pools") != null -> root.getJSONArray("pools")
            root.has("tokens") && root.optJSONArray("tokens") != null -> root.getJSONArray("tokens")
            root.has("data") && root.optJSONArray("data") != null -> root.getJSONArray("data")
            root.has("data") && root.optJSONObject("data")?.optJSONArray("data") != null ->
                root.getJSONObject("data").getJSONArray("data")
            else -> JSONArray()
        }
        val list = ArrayList<PoolToken>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            parseSinglePool(obj)?.let(list::add)
        }
        return list
    }

    fun parseSnapshotPair(rawJson: String): Pair<List<PoolToken>, List<PoolToken>> {
        val root = JSONObject(rawJson)
        val trendingArr = root.optJSONObject("trending")?.optJSONArray("data") ?: JSONArray()
        val newArr = root.optJSONObject("newPools")?.optJSONArray("data")
            ?: root.optJSONObject("new_pools")?.optJSONArray("data")
            ?: JSONArray()
        return parseArray(trendingArr) to parseArray(newArr)
    }

    private fun parseArray(arr: JSONArray): List<PoolToken> {
        val out = ArrayList<PoolToken>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            parseSinglePool(obj)?.let(out::add)
        }
        return out
    }

    fun parseSinglePool(obj: JSONObject): PoolToken? {
        // Supports: (1) Live Cloud Run backend DTO (metrics + baseToken + risk.factors),
        // (2) Raw GeckoTerminal JSON-API (attributes + relationships), and (3) flat DTOs.
        val attrs = obj.optJSONObject("attributes") ?: obj
        val metrics = obj.optJSONObject("metrics")
        val rels = obj.optJSONObject("relationships")
        val baseTokenObj = obj.optJSONObject("baseToken")

        val poolAddress = RiskScorer.sanitizeDisplayText(
            attrs.optString("address")
                .ifBlank { obj.optString("poolAddress") }
                .ifBlank { obj.optString("id").removePrefix("solana_") }
        )
        if (poolAddress.isBlank()) return null

        val pairName = RiskScorer.sanitizeDisplayText(
            attrs.optString("name")
                .ifBlank { obj.optString("pairName") }
        ).ifBlank { "UNKNOWN / SOL" }
        val symbol = RiskScorer.sanitizeDisplayText(
            baseTokenObj?.optString("symbol").orEmpty()
                .ifBlank { obj.optString("symbol") }
                .ifBlank { pairName.substringBefore("/") }
        ).ifBlank { "TKN" }

        val rawBaseId = rels?.optJSONObject("base_token")?.optJSONObject("data")?.optString("id").orEmpty()
        val baseMint = RiskScorer.sanitizeDisplayText(
            baseTokenObj?.optString("address").orEmpty()
                .ifBlank { obj.optString("baseMint") }
                .ifBlank { obj.optString("mint") }
                .ifBlank { rawBaseId.removePrefix("solana_") }
        ).ifBlank { poolAddress }

        val rawDex = rels?.optJSONObject("dex")?.optJSONObject("data")?.optString("id").orEmpty()
        val dexName = RiskScorer.sanitizeDisplayText(
            obj.optString("dex")
                .ifBlank { obj.optString("dexName") }
                .ifBlank { attrs.optString("dex") }
                .ifBlank { rawDex }
        ).ifBlank { "solana-dex" }

        val priceUsd = metrics?.optDoubleSafe("priceUsd")
            ?: attrs.optDoubleSafe("base_token_price_usd")
            ?: obj.optDoubleSafe("priceUsd")
            ?: 0.0
        val liquidityUsd = metrics?.optDoubleSafe("reserveUsd")
            ?: attrs.optDoubleSafe("reserve_in_usd")
            ?: obj.optDoubleSafe("liquidityUsd")
            ?: 0.0
        val fdvUsd = metrics?.optDoubleSafe("fdvUsd")
            ?: metrics?.optDoubleSafe("marketCapUsd")
            ?: attrs.optDoubleSafe("fdv_usd")
            ?: attrs.optDoubleSafe("market_cap_usd")
            ?: obj.optDoubleSafe("fdvUsd")
            ?: 0.0

        val priceChangeObj = metrics?.optJSONObject("priceChangePct")
            ?: attrs.optJSONObject("price_change_percentage")
        val p5m = priceChangeObj?.optDoubleSafe("m5") ?: obj.optDoubleSafe("priceChange5m") ?: 0.0
        val p15m = priceChangeObj?.optDoubleSafe("m15") ?: obj.optDoubleSafe("priceChange15m") ?: 0.0
        val p1h = priceChangeObj?.optDoubleSafe("h1") ?: obj.optDoubleSafe("priceChange1h") ?: 0.0
        val p6h = priceChangeObj?.optDoubleSafe("h6") ?: obj.optDoubleSafe("priceChange6h") ?: 0.0
        val p24h = priceChangeObj?.optDoubleSafe("h24") ?: obj.optDoubleSafe("priceChange24h") ?: 0.0

        val volObj = attrs.optJSONObject("volume_usd")
        val vol24h = metrics?.optDoubleSafe("volume24hUsd")
            ?: volObj?.optDoubleSafe("h24")
            ?: obj.optDoubleSafe("volume24hUsd")
            ?: 0.0

        val txObj = attrs.optJSONObject("transactions")
        val h1Tx = metrics?.optJSONObject("transactions1h") ?: txObj?.optJSONObject("h1")
        val h24Tx = txObj?.optJSONObject("h24")
        val buys1h = h1Tx?.optInt("buys", 0) ?: obj.optInt("buys1h", 0)
        val sells1h = h1Tx?.optInt("sells", 0) ?: obj.optInt("sells1h", 0)
        val buys24h = h24Tx?.optInt("buys", buys1h) ?: obj.optInt("buys24h", buys1h)
        val sells24h = h24Tx?.optInt("sells", sells1h) ?: obj.optInt("sells24h", sells1h)

        val createdAtIso = obj.optString("poolCreatedAt")
            .ifBlank { attrs.optString("pool_created_at") }
            .ifBlank { obj.optString("createdAtIso") }

        val riskObj = obj.optJSONObject("risk")
        val backendScore = when {
            riskObj != null && riskObj.has("score") -> riskObj.optInt("score", -1)
            obj.has("riskScore") && !obj.isNull("riskScore") -> obj.optInt("riskScore", -1)
            else -> -1
        }

        val (computedScore, computedFactors) = RiskScorer.computeSixFactors(
            liquidityUsd = liquidityUsd,
            fdvUsd = fdvUsd,
            volume24hUsd = vol24h,
            buys24h = buys24h,
            sells24h = sells24h,
            createdAtIso = createdAtIso,
            priceChange1h = p1h,
            priceChange24h = p24h
        )

        val finalScore = if (backendScore in 0..100) backendScore else computedScore
        val finalFactors = parseBackendRiskFactorsObj(riskObj?.optJSONObject("factors"), liquidityUsd)
            ?: parseBackendFactorsArray(obj.optJSONArray("riskFactors"))
            ?: computedFactors
        val sparkline = parseSparkline(obj.optJSONArray("sparklinePrices"))
            ?: RiskScorer.buildSparklineFromChanges(priceUsd, p24h, p6h, p1h, p15m, p5m)

        return PoolToken(
            poolAddress = poolAddress,
            baseMint = baseMint,
            symbol = symbol,
            pairName = pairName,
            dexName = dexName,
            priceUsd = priceUsd,
            priceChange5m = p5m,
            priceChange15m = p15m,
            priceChange1h = p1h,
            priceChange6h = p6h,
            priceChange24h = p24h,
            liquidityUsd = liquidityUsd,
            fdvUsd = fdvUsd,
            volume24hUsd = vol24h,
            buys1h = buys1h,
            sells1h = sells1h,
            buys24h = buys24h,
            sells24h = sells24h,
            createdAtIso = createdAtIso,
            riskScore = finalScore,
            riskLevel = RiskScorer.riskLevelForScore(finalScore),
            riskFactors = finalFactors,
            sparklinePrices = sparkline
        )
    }

    private fun parseBackendRiskFactorsObj(factorsObj: JSONObject?, liquidityUsd: Double): List<RiskFactor>? {
        if (factorsObj == null) return null
        val out = mutableListOf<RiskFactor>()
        factorsObj.optJSONObject("liquidityDepth")?.let { f ->
            val v = f.optDoubleSafe("valueUsd") ?: liquidityUsd
            out.add(
                RiskFactor(
                    name = "Liquidity Depth",
                    score = f.optInt("score", 0),
                    maxScore = f.optInt("maxPoints", 25),
                    metricLabel = RiskScorer.formatCompactUsd(v),
                    detail = formatSignal(f.optString("signal"))
                )
            )
        }
        factorsObj.optJSONObject("liquidityToFdv")?.let { f ->
            val ratio = f.optDoubleSafe("ratio")
            val pctLabel = ratio?.let { String.format(Locale.US, "%.1f%%", it * 100.0) } ?: "N/A"
            out.add(
                RiskFactor(
                    name = "Liq / FDV Ratio",
                    score = f.optInt("score", 0),
                    maxScore = f.optInt("maxPoints", 20),
                    metricLabel = pctLabel,
                    detail = formatSignal(f.optString("signal"))
                )
            )
        }
        factorsObj.optJSONObject("washVolumeAnomaly")?.let { f ->
            val churn = f.optDoubleSafe("churnRatio")
            val label = churn?.let { String.format(Locale.US, "%.1fx Vol/Liq", it) } ?: "N/A"
            out.add(
                RiskFactor(
                    name = "Wash-Volume Churn",
                    score = f.optInt("score", 0),
                    maxScore = f.optInt("maxPoints", 15),
                    metricLabel = label,
                    detail = formatSignal(f.optString("signal"))
                )
            )
        }
        factorsObj.optJSONObject("orderFlowImbalance")?.let { f ->
            val buys = f.optInt("buys1h", 0)
            val sells = f.optInt("sells1h", 0)
            out.add(
                RiskFactor(
                    name = "Buy / Sell Imbalance",
                    score = f.optInt("score", 0),
                    maxScore = f.optInt("maxPoints", 15),
                    metricLabel = "${buys}B / ${sells}S (1h)",
                    detail = formatSignal(f.optString("signal"))
                )
            )
        }
        factorsObj.optJSONObject("poolAge")?.let { f ->
            val ageHours = f.optDoubleSafe("ageHours")
            val label = ageHours?.let {
                if (it < 24.0) String.format(Locale.US, "%.1fh old", it)
                else String.format(Locale.US, "%.1fd old", it / 24.0)
            } ?: "Unknown age"
            out.add(
                RiskFactor(
                    name = "Pool Age",
                    score = f.optInt("score", 0),
                    maxScore = f.optInt("maxPoints", 15),
                    metricLabel = label,
                    detail = formatSignal(f.optString("signal"))
                )
            )
        }
        factorsObj.optJSONObject("priceShock")?.let { f ->
            val h1 = f.optDoubleSafe("h1ChangePct") ?: 0.0
            out.add(
                RiskFactor(
                    name = "Price Shock",
                    score = f.optInt("score", 0),
                    maxScore = f.optInt("maxPoints", 10),
                    metricLabel = String.format(Locale.US, "1h %+.1f%%", h1),
                    detail = formatSignal(f.optString("signal"))
                )
            )
        }
        return out.takeIf { it.size >= 4 }
    }

    private fun formatSignal(signal: String): String =
        signal.replace('_', ' ').lowercase(Locale.US)
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }

    fun parseOhlcvResponse(rawJson: String): List<OhlcvCandle> {
        val root = JSONObject(rawJson)
        val arr = root.optJSONArray("ohlcv")
            ?: root.optJSONArray("candles")
            ?: root.optJSONObject("data")?.optJSONObject("attributes")?.optJSONArray("ohlcv_list")
            ?: root.optJSONArray("data")
            ?: JSONArray()
        val candles = ArrayList<OhlcvCandle>(arr.length())
        for (i in 0 until arr.length()) {
            val tuple = arr.optJSONArray(i)
            if (tuple != null && tuple.length() >= 5) {
                candles.add(
                    OhlcvCandle(
                        timestampSec = tuple.optLong(0),
                        open = tuple.optDouble(1),
                        high = tuple.optDouble(2),
                        low = tuple.optDouble(3),
                        close = tuple.optDouble(4),
                        volume = tuple.optDouble(5, 0.0)
                    )
                )
            } else {
                val obj = arr.optJSONObject(i) ?: continue
                candles.add(
                    OhlcvCandle(
                        timestampSec = obj.optLong("timestamp", obj.optLong("t", i.toLong())),
                        open = obj.optDouble("open", obj.optDouble("o", 0.0)),
                        high = obj.optDouble("high", obj.optDouble("h", 0.0)),
                        low = obj.optDouble("low", obj.optDouble("l", 0.0)),
                        close = obj.optDouble("close", obj.optDouble("c", 0.0)),
                        volume = obj.optDouble("volumeUsd", obj.optDouble("volume", obj.optDouble("v", 0.0)))
                    )
                )
            }
        }
        return candles.sortedBy { it.timestampSec }
    }

    private fun parseBackendFactorsArray(arr: JSONArray?): List<RiskFactor>? {
        if (arr == null || arr.length() == 0) return null
        val list = ArrayList<RiskFactor>(arr.length())
        for (i in 0 until arr.length()) {
            val f = arr.optJSONObject(i) ?: continue
            list.add(
                RiskFactor(
                    name = f.optString("name", "Factor"),
                    score = f.optInt("score", 0),
                    maxScore = f.optInt("maxScore", 20),
                    metricLabel = f.optString("metricLabel", f.optString("metric", "")),
                    detail = f.optString("detail", "")
                )
            )
        }
        return list.takeIf { it.isNotEmpty() }
    }

    private fun parseSparkline(arr: JSONArray?): List<Double>? {
        if (arr == null || arr.length() < 2) return null
        val pts = ArrayList<Double>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.optDouble(i, Double.NaN)
            if (!v.isNaN()) pts.add(v)
        }
        return pts.takeIf { it.size >= 2 }
    }

    private fun JSONObject.optDoubleSafe(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val raw = opt(key) ?: return null
        return when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull()
            else -> null
        }
    }
}

class SeekerPulseApiClient(
    private val fallbackJsonProvider: () -> String
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun fetchPools(baseUrl: String, tab: RadarFeedTab): PoolFeedResponse = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val path = when (tab) {
            RadarFeedTab.TRENDING -> "/api/solana/trending?limit=25"
            RadarFeedTab.NEW_LAUNCHES -> "/api/solana/new-pools?limit=25"
        }

        val body = getString("$cleanBase$path")
        if (body != null) {
            val parsed = runCatching { PoolJsonParser.parsePoolListResponse(body) }.getOrNull()
            if (!parsed.isNullOrEmpty()) {
                return@withContext PoolFeedResponse(
                    pools = parsed,
                    isLiveFromBackend = true,
                    sourceNote = "Live Cloud Run Backend ($cleanBase)"
                )
            }
        }

        // Offline resilience fallback using bundled GeckoTerminal snapshot
        val (trending, newPools) = runCatching {
            PoolJsonParser.parseSnapshotPair(fallbackJsonProvider())
        }.getOrElse { emptyList<PoolToken>() to emptyList() }
        val chosen = if (tab == RadarFeedTab.TRENDING) trending else newPools.ifEmpty { trending }
        PoolFeedResponse(
            pools = chosen,
            isLiveFromBackend = false,
            sourceNote = "Offline GeckoTerminal Snapshot (Backend unreachable)"
        )
    }

    suspend fun searchPools(baseUrl: String, query: String, currentList: List<PoolToken>): List<PoolToken> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext currentList
            val lower = trimmed.lowercase()
            val localMatches = currentList.filter {
                it.symbol.lowercase().contains(lower) ||
                    it.pairName.lowercase().contains(lower) ||
                    it.baseMint.lowercase().contains(lower) ||
                    it.poolAddress.lowercase().contains(lower)
            }
            if (localMatches.isNotEmpty() || trimmed.length < 32) {
                return@withContext localMatches
            }
            // If user pasted a full Solana mint/pool address not in the top 25 list, query backend directly
            val cleanBase = baseUrl.trim().trimEnd('/')
            val body = getString("$cleanBase/api/solana/token/$trimmed/risk")
            if (body != null) {
                val obj = runCatching { JSONObject(body).optJSONObject("pool") }.getOrNull()
                val single = obj?.let { runCatching { PoolJsonParser.parseSinglePool(it) }.getOrNull() }
                if (single != null) return@withContext listOf(single)
            }
            localMatches
        }

    suspend fun fetchOhlcvCloses(baseUrl: String, poolOrMintAddress: String, fallback: List<Double>): List<Double> =
        withContext(Dispatchers.IO) {
            val cleanBase = baseUrl.trim().trimEnd('/')
            val body = getString("$cleanBase/api/solana/token/$poolOrMintAddress/risk")
            if (body != null) {
                val candles = runCatching { PoolJsonParser.parseOhlcvResponse(body) }.getOrNull()
                if (!candles.isNullOrEmpty() && candles.size >= 3) {
                    return@withContext candles.map { it.close }
                }
            }
            fallback
        }

    suspend fun fetchLatestDevnetBlockhash(baseUrl: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val proxyBody = getString("$cleanBase/api/solana/latest-blockhash?cluster=devnet")
        if (proxyBody != null) {
            val hash = runCatching {
                val obj = JSONObject(proxyBody)
                obj.optString("blockhash")
                    .ifBlank { obj.optJSONObject("value")?.optString("blockhash").orEmpty() }
            }.getOrNull()
            if (!hash.isNullOrBlank()) return@withContext Result.success(hash)
        }

        // Direct Solana Devnet public RPC fallback
        runCatching {
            val rpcPayload = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "getLatestBlockhash")
                put("params", JSONArray().put(JSONObject().put("commitment", "finalized")))
            }
            val resp = postJson(BuildConfig.SOLANA_DEVNET_RPC, rpcPayload.toString())
                ?: error("Solana Devnet RPC unreachable")
            val hash = JSONObject(resp)
                .getJSONObject("result")
                .getJSONObject("value")
                .getString("blockhash")
            require(hash.isNotBlank()) { "Empty Devnet blockhash" }
            hash
        }
    }

    suspend fun fetchDevnetWalletProfile(baseUrl: String, pubkeyBase58: String): DevnetWalletProfile =
        withContext(Dispatchers.IO) {
            val cleanBase = baseUrl.trim().trimEnd('/')
            val proxyBody = getString("$cleanBase/api/solana/wallet/$pubkeyBase58/seeker-status?cluster=devnet")
            if (proxyBody != null) {
                val parsed = runCatching {
                    val o = JSONObject(proxyBody)
                    val seeker = o.optJSONObject("seeker")
                    DevnetWalletProfile(
                        solBalance = o.optDouble("solBalance", 0.0),
                        hasSgtOrSeekerToken = seeker?.optBoolean("hasSgt", false) ?: false,
                        hasSkrToken = seeker?.optBoolean("hasSkr", false) ?: false,
                        note = seeker?.optString("note", "Verified via SeekerPulse backend")
                            ?: "Verified via SeekerPulse backend"
                    )
                }.getOrNull()
                if (parsed != null) return@withContext parsed
            }

            // Direct Solana Devnet RPC fallback
            val lamports = runCatching {
                val req = JSONObject().apply {
                    put("jsonrpc", "2.0")
                    put("id", 1)
                    put("method", "getBalance")
                    put("params", JSONArray().put(pubkeyBase58))
                }
                val resp = postJson(BuildConfig.SOLANA_DEVNET_RPC, req.toString()) ?: return@runCatching 0L
                JSONObject(resp).getJSONObject("result").getLong("value")
            }.getOrDefault(0L)

            val mints = runCatching {
                val req = JSONObject().apply {
                    put("jsonrpc", "2.0")
                    put("id", 2)
                    put("method", "getTokenAccountsByOwner")
                    put(
                        "params",
                        JSONArray()
                            .put(pubkeyBase58)
                            .put(JSONObject().put("programId", "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"))
                            .put(JSONObject().put("encoding", "jsonParsed"))
                    )
                }
                val resp = postJson(BuildConfig.SOLANA_DEVNET_RPC, req.toString()) ?: return@runCatching emptySet<String>()
                val values = JSONObject(resp).getJSONObject("result").getJSONArray("value")
                val set = mutableSetOf<String>()
                for (i in 0 until values.length()) {
                    val mint = values.optJSONObject(i)
                        ?.optJSONObject("account")
                        ?.optJSONObject("data")
                        ?.optJSONObject("parsed")
                        ?.optJSONObject("info")
                        ?.optString("mint")
                    if (!mint.isNullOrBlank()) set.add(mint)
                }
                set
            }.getOrDefault(emptySet())

            val hasSkr = mints.contains(SolanaTxBuilder.SKR_MINT_MAINNET)
            val hasSgt = mints.contains(SolanaTxBuilder.SGT_COLLECTION_HINT)
            val sol = lamports / 1_000_000_000.0
            DevnetWalletProfile(
                solBalance = sol,
                hasSgtOrSeekerToken = hasSgt,
                hasSkrToken = hasSkr,
                note = when {
                    hasSgt || hasSkr -> "Seeker ecosystem token detected on-chain"
                    else -> "Devnet balance live (${mints.size} SPL accounts); SGT mints reside on Mainnet"
                }
            )
        }

    private fun getString(url: String): String? {
        return try {
            val req = Request.Builder().url(url).get().build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun postJson(url: String, jsonBody: String): String? {
        return try {
            val req = Request.Builder()
                .url(url)
                .post(jsonBody.toRequestBody(jsonMediaType))
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
