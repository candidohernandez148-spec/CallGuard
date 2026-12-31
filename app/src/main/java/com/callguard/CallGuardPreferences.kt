package com.callguard

import android.content.Context
import com.callguard.domain.PhoneNumbers

internal class CallGuardPreferences(context: Context) {
    private val appContext = context.applicationContext
    private val vault by lazy { Vault.of(appContext) }

    fun getAllowedNumbers(): List<String> =
        vault.get(KEY_ALLOWED_NUMBERS)
            .toList()
            .sorted()

    fun addAllowedNumber(number: String): Boolean = synchronized(vault) {
        val region = CountryCode.ownRegion(appContext)
        // Store E.164 so a saved national-format number keeps its meaning if the SIM changes.
        // Older entries saved as typed still match through PhoneNumbers.matches().
        val canonical = PhoneNumbers.toE164(number, region) ?: return@synchronized false

        val current = vault.get(KEY_ALLOWED_NUMBERS)
            .toMutableSet()
        val alreadyExists = canonical in current || vault.legacyNumbers(KEY_ALLOWED_NUMBERS).any { PhoneNumbers.matches(it, canonical, region) }
        if (alreadyExists) return@synchronized false

        current.add(canonical)
        vault.put(KEY_ALLOWED_NUMBERS to current)
        true
    }

    fun removeAllowedNumber(number: String) = synchronized(vault) {
        val current = vault.get(KEY_ALLOWED_NUMBERS)
            .toMutableSet()
        current.remove(number)
        vault.put(KEY_ALLOWED_NUMBERS to current)
    }

    /** Independent local blocklist. Numbers are canonicalized before persistence. */
    fun getBlockedNumbers(): List<String> =
        vault.get(KEY_BLOCKED_NUMBERS)
            .toList()
            .sorted()

    fun addBlockedNumber(number: String): Boolean = synchronized(vault) {
        val region = CountryCode.ownRegion(appContext)
        val canonical = PhoneNumbers.toE164(number, region) ?: return@synchronized false
        val current = vault.get(KEY_BLOCKED_NUMBERS)
            .toMutableSet()
        if (canonical in current || vault.legacyNumbers(KEY_BLOCKED_NUMBERS).any { PhoneNumbers.matches(it, canonical, region) }) return@synchronized false
        current.add(canonical)
        vault.put(KEY_BLOCKED_NUMBERS to current)
        true
    }

    fun removeBlockedNumber(number: String) = synchronized(vault) {
        val current = vault.get(KEY_BLOCKED_NUMBERS)
            .toMutableSet()
        current.remove(number)
        vault.put(KEY_BLOCKED_NUMBERS to current)
    }

    fun isBlockedNumber(number: String, matcher: NumberMatcher, region: String?,
                        normalized: String? = PhoneNumbers.toE164(number, region)): Boolean =
        matches(KEY_BLOCKED_NUMBERS, number, matcher, region, normalized)

    fun isAllowedNumber(number: String, matcher: NumberMatcher, region: String?,
                        normalized: String? = PhoneNumbers.toE164(number, region)): Boolean =
        matches(KEY_ALLOWED_NUMBERS, number, matcher, region, normalized)

    private fun matches(key: String, number: String, matcher: NumberMatcher, region: String?, normalized: String?): Boolean {
        val entries = vault.get(key)
        if (entries.isEmpty()) return false
        if (normalized != null && normalized in entries) return true
        // Only legacy, non-canonical entries need a scan. Never sort during screening.
        val legacy = vault.legacyNumbers(key)
        return legacy.isNotEmpty() && matcher.matches(number, legacy, region)
    }

    private companion object {
        const val KEY_ALLOWED_NUMBERS = "allowed_numbers"
        const val KEY_BLOCKED_NUMBERS = "blocked_numbers"
    }
}
