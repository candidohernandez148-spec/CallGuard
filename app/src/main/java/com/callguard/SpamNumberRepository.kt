package com.callguard

import android.content.Context

internal enum class SpamCategory(val label: String) {
    SCAM("Fraude / estafa"),
    TELEMARKETING("Telemarketing"),
    ROBOCALL("Llamada automática"),
    OTHER("Otro")
}

internal data class ReportedSpamNumber(
    val number: String,
    val category: SpamCategory
)

/**
 * User-maintained spam reputation list. It is stored only on this device and never synced.
 * Numbers are canonicalized to E.164 before storage to avoid formatting duplicates.
 */
internal class SpamNumberRepository(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    fun getReportedNumbers(): List<ReportedSpamNumber> =
        preferences.getStringSet(KEY_REPORTED_NUMBERS, emptySet())
            .orEmpty()
            .mapNotNull(::parse)
            .sortedWith(compareBy({ it.category.ordinal }, { it.number }))

    fun addReportedNumber(number: String, category: SpamCategory, region: String?): Boolean {
        val canonical = PhoneNumbers.toE164(number, region) ?: return false
        val entries = preferences.getStringSet(KEY_REPORTED_NUMBERS, emptySet())
            .orEmpty()
            .toMutableSet()
        if (entries.mapNotNull(::parse).any { PhoneNumbers.matches(it.number, canonical, region) }) {
            return false
        }
        entries.add("v1|$category|$canonical")
        preferences.edit().putStringSet(KEY_REPORTED_NUMBERS, entries).apply()
        return true
    }

    fun removeReportedNumber(entry: ReportedSpamNumber) {
        val entries = preferences.getStringSet(KEY_REPORTED_NUMBERS, emptySet())
            .orEmpty()
            .toMutableSet()
        entries.remove("v1|${entry.category}|${entry.number}")
        preferences.edit().putStringSet(KEY_REPORTED_NUMBERS, entries).apply()
    }

    fun isReportedSpam(number: String, region: String?): Boolean {
        val canonical = PhoneNumbers.toE164(number, region) ?: return false
        // The stored list is already canonical E.164, so compare exact values on the
        // screening path instead of reparsing every entry during an incoming call.
        return preferences.getStringSet(KEY_REPORTED_NUMBERS, emptySet())
            .orEmpty()
            .any { value ->
                val parts = value.split('|', limit = 3)
                parts.size == 3 &&
                    parts[0] == "v1" &&
                    runCatching { SpamCategory.valueOf(parts[1]) }.isSuccess &&
                    parts[2] == canonical
            }
    }

    private fun parse(value: String): ReportedSpamNumber? {
        val parts = value.split('|', limit = 3)
        if (parts.size != 3 || parts[0] != "v1") return null
        val category = runCatching { SpamCategory.valueOf(parts[1]) }.getOrNull() ?: return null
        val number = parts[2]
        if (!number.startsWith("+") || !PhoneNumbers.isValidPhoneNumber(number)) return null
        return ReportedSpamNumber(number, category)
    }

    private companion object {
        const val PREFERENCES_NAME = "callguard_spam"
        const val KEY_REPORTED_NUMBERS = "reported_spam_numbers"
    }
}
