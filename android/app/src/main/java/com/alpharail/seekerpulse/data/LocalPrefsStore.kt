package com.alpharail.seekerpulse.data

import android.content.Context
import com.alpharail.seekerpulse.BuildConfig
import com.alpharail.seekerpulse.model.AttestationRecord
import com.alpharail.seekerpulse.model.WatchlistAlert
import org.json.JSONArray
import org.json.JSONObject

class LocalPrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("seekerpulse_prefs", Context.MODE_PRIVATE)

    fun getApiBaseUrl(): String =
        prefs.getString(KEY_API_BASE_URL, BuildConfig.API_BASE_URL) ?: BuildConfig.API_BASE_URL

    fun setApiBaseUrl(url: String) {
        prefs.edit().putString(KEY_API_BASE_URL, url.trim()).apply()
    }

    fun saveWalletSession(
        publicKeyBase58: String,
        authToken: String?,
        accountLabel: String?,
        isReadOnlyDemo: Boolean
    ) {
        prefs.edit()
            .putString(KEY_WALLET_PUBKEY, publicKeyBase58)
            .putString(KEY_WALLET_AUTH_TOKEN, authToken)
            .putString(KEY_WALLET_LABEL, accountLabel)
            .putBoolean(KEY_WALLET_DEMO, isReadOnlyDemo)
            .apply()
    }

    fun clearWalletSession() {
        prefs.edit()
            .remove(KEY_WALLET_PUBKEY)
            .remove(KEY_WALLET_AUTH_TOKEN)
            .remove(KEY_WALLET_LABEL)
            .remove(KEY_WALLET_DEMO)
            .apply()
    }

    fun loadWalletPubkey(): String? = prefs.getString(KEY_WALLET_PUBKEY, null)
    fun loadWalletAuthToken(): String? = prefs.getString(KEY_WALLET_AUTH_TOKEN, null)
    fun loadWalletLabel(): String? = prefs.getString(KEY_WALLET_LABEL, null)
    fun isReadOnlyDemo(): Boolean = prefs.getBoolean(KEY_WALLET_DEMO, false)

    fun loadWatchlist(): List<WatchlistAlert> {
        val raw = prefs.getString(KEY_WATCHLIST, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        WatchlistAlert(
                            poolAddress = o.getString("poolAddress"),
                            baseMint = o.getString("baseMint"),
                            symbol = o.getString("symbol"),
                            thresholdScore = o.getInt("thresholdScore"),
                            lastKnownScore = o.optInt("lastKnownScore", 0)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveWatchlist(alerts: List<WatchlistAlert>) {
        val arr = JSONArray()
        alerts.forEach { a ->
            arr.put(
                JSONObject().apply {
                    put("poolAddress", a.poolAddress)
                    put("baseMint", a.baseMint)
                    put("symbol", a.symbol)
                    put("thresholdScore", a.thresholdScore)
                    put("lastKnownScore", a.lastKnownScore)
                }
            )
        }
        prefs.edit().putString(KEY_WATCHLIST, arr.toString()).apply()
    }

    fun loadAttestations(): List<AttestationRecord> {
        val raw = prefs.getString(KEY_ATTESTATIONS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        AttestationRecord(
                            signature = o.getString("signature"),
                            symbol = o.getString("symbol"),
                            mint = o.getString("mint"),
                            riskScore = o.getInt("riskScore"),
                            timestampMs = o.getLong("timestampMs")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveAttestations(records: List<AttestationRecord>) {
        val arr = JSONArray()
        records.take(30).forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("signature", r.signature)
                    put("symbol", r.symbol)
                    put("mint", r.mint)
                    put("riskScore", r.riskScore)
                    put("timestampMs", r.timestampMs)
                }
            )
        }
        prefs.edit().putString(KEY_ATTESTATIONS, arr.toString()).apply()
    }

    private companion object {
        const val KEY_API_BASE_URL = "api_base_url"
        const val KEY_WALLET_PUBKEY = "wallet_pubkey"
        const val KEY_WALLET_AUTH_TOKEN = "wallet_auth_token"
        const val KEY_WALLET_LABEL = "wallet_label"
        const val KEY_WALLET_DEMO = "wallet_demo"
        const val KEY_WATCHLIST = "watchlist_alerts"
        const val KEY_ATTESTATIONS = "attestation_history"
    }
}
