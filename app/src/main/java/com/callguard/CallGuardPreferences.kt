package com.callguard

import android.content.Context

internal class CallGuardPreferences(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun getAllowedNumbers(): List<String> =
        preferences.getStringSet(KEY_ALLOWED_NUMBERS, emptySet())
            .orEmpty()
            .toList()
            .sorted()

    fun addAllowedNumber(number: String): Boolean {
        val region = CountryCode.ownRegion(appContext)
        // Store E.164 so a saved national-format number keeps its meaning if the SIM changes.
        // Older entries saved as typed still match through PhoneNumbers.matches().
        val canonical = PhoneNumbers.toE164(number, region) ?: return false

        val current = preferences.getStringSet(KEY_ALLOWED_NUMBERS, emptySet())
            .orEmpty()
            .toMutableSet()
        val alreadyExists = current.any { PhoneNumbers.matches(it, canonical, region) }
        if (alreadyExists) return false

        current.add(canonical)
        preferences.edit().putStringSet(KEY_ALLOWED_NUMBERS, current).apply()
        return true
    }

    fun removeAllowedNumber(number: String) {
        val current = preferences.getStringSet(KEY_ALLOWED_NUMBERS, emptySet())
            .orEmpty()
            .toMutableSet()
        current.remove(number)
        preferences.edit().putStringSet(KEY_ALLOWED_NUMBERS, current).apply()
    }

    /** Independent local blocklist. Numbers are canonicalized before persistence. */
    fun getBlockedNumbers(): List<String> =
        preferences.getStringSet(KEY_BLOCKED_NUMBERS, emptySet())
            .orEmpty()
            .toList()
            .sorted()

    fun addBlockedNumber(number: String): Boolean {
        val canonical = PhoneNumbers.toE164(number, CountryCode.ownRegion(appContext)) ?: return false
        val current = preferences.getStringSet(KEY_BLOCKED_NUMBERS, emptySet())
            .orEmpty()
            .toMutableSet()
        if (current.any { PhoneNumbers.matches(it, canonical, CountryCode.ownRegion(appContext)) }) return false
        current.add(canonical)
        preferences.edit().putStringSet(KEY_BLOCKED_NUMBERS, current).apply()
        return true
    }

    fun removeBlockedNumber(number: String) {
        val current = preferences.getStringSet(KEY_BLOCKED_NUMBERS, emptySet())
            .orEmpty()
            .toMutableSet()
        current.remove(number)
        preferences.edit().putStringSet(KEY_BLOCKED_NUMBERS, current).apply()
    }

    fun isBlockedNumber(number: String, matcher: NumberMatcher, region: String?): Boolean =
        matches(KEY_BLOCKED_NUMBERS, number, matcher, region)

    fun isAllowedNumber(number: String, matcher: NumberMatcher, region: String?): Boolean =
        matches(KEY_ALLOWED_NUMBERS, number, matcher, region)

    private fun matches(key: String, number: String, matcher: NumberMatcher, region: String?): Boolean {
        val entries = preferences.getStringSet(key, emptySet()).orEmpty()
        if (entries.isEmpty()) return false
        val normalized = PhoneNumbers.toE164(number, region)
        if (normalized != null && normalized in entries) return true
        // Only legacy, non-canonical entries need a scan. Never sort during screening.
        val legacy = entries.filterNot { it.startsWith('+') && it.drop(1).all(Char::isDigit) && !it.startsWith("+521") }
        return legacy.isNotEmpty() && matcher.matches(number, legacy, region)
    }

    private companion object {
        const val PREFERENCES_NAME = "callguard_private"
        const val KEY_ALLOWED_NUMBERS = "allowed_numbers"
        const val KEY_BLOCKED_NUMBERS = "blocked_numbers"
    }
}
