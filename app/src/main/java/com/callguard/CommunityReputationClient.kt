package com.callguard

import android.content.Context
import android.net.Uri
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional, advisory-only community reputation lookup.
 *
 * Caller numbers are transmitted only after the user enables the explicit opt-in.
 * This client is invoked after Telecom has received its screening response, never on
 * the synchronous call-decision path. A community result is never used to block calls.
 */
internal class CommunityReputationClient(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun isEnabled(): Boolean = preferences.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun latestResult(): CommunityReputationResult? {
        val checkedAt = preferences.getLong(KEY_CHECKED_AT, 0L)
        if (checkedAt <= 0L) return null
        val number = preferences.getString(KEY_NUMBER, null) ?: return null
        val signal = preferences.getString(KEY_SIGNAL, null) ?: return null
        return CommunityReputationResult(
            number = number,
            signal = signal,
            reportCount = preferences.getInt(KEY_REPORT_COUNT, 0),
            leadingCategory = preferences.getString(KEY_CATEGORY, null),
            checkedAtMillis = checkedAt
        )
    }

    /** Call from a background thread after respondToCall(). */
    fun lookup(number: String) {
        if (!isEnabled()) return
        val canonical = PhoneNumbers.toE164(number, CountryCode.ownRegion(appContext)) ?: return
        val last = latestResult()
        if (last?.number == canonical && System.currentTimeMillis() - last.checkedAtMillis < CACHE_TTL_MS) return

        var connection: HttpURLConnection? = null
        try {
            val url = URL("$API_BASE/v1/reputation?numbers=${Uri.encode(canonical)}")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-store")
                instanceFollowRedirects = false
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (body.length > MAX_RESPONSE_CHARS) return
            val root = JSONObject(body)
            if (root.optInt("version", -1) != 1) return
            val records = root.optJSONArray("reputation") ?: return
            val record = (0 until records.length())
                .asSequence()
                .mapNotNull { records.optJSONObject(it) }
                .firstOrNull { it.optString("number") == canonical } ?: return
            val signal = record.optString("signal")
            if (signal !in ALLOWED_SIGNALS) return
            val categories = record.optJSONObject("categories") ?: JSONObject()
            val category = CATEGORIES
                .map { it to categories.optInt(it, 0) }
                .maxByOrNull { it.second }
                ?.takeIf { it.second > 0 }
                ?.first
            val count = record.optInt("reportCount", 0).coerceAtLeast(0)

            preferences.edit()
                .putString(KEY_NUMBER, canonical)
                .putString(KEY_SIGNAL, signal)
                .putInt(KEY_REPORT_COUNT, count)
                .putString(KEY_CATEGORY, category)
                .putLong(KEY_CHECKED_AT, System.currentTimeMillis())
                .apply()
        } catch (error: Exception) {
            // Network errors must not affect call screening or produce a false reputation.
            Log.d(TAG, "Community reputation lookup unavailable", error)
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        const val API_BASE = "https://callguard-reputation-api.hernandezcm165.workers.dev"
        private const val TAG = "CallGuardReputation"
        private const val PREFERENCES = "callguard_community_reputation"
        private const val KEY_ENABLED = "lookup_enabled"
        private const val KEY_NUMBER = "latest_number"
        private const val KEY_SIGNAL = "latest_signal"
        private const val KEY_REPORT_COUNT = "latest_report_count"
        private const val KEY_CATEGORY = "latest_category"
        private const val KEY_CHECKED_AT = "latest_checked_at"
        private const val TIMEOUT_MS = 1800
        private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
        private const val MAX_RESPONSE_CHARS = 16_384
        private val ALLOWED_SIGNALS = setOf("reported_spam", "insufficient_consensus", "unknown")
        private val CATEGORIES = listOf("SCAM", "IMPERSONATION", "TELEMARKETING", "ROBOCALL", "DEBT_COLLECTION", "SURVEY", "SILENT_CALL", "HARASSMENT", "OTHER")
    }
}

internal data class CommunityReputationResult(
    val number: String,
    val signal: String,
    val reportCount: Int,
    val leadingCategory: String?,
    val checkedAtMillis: Long
)
