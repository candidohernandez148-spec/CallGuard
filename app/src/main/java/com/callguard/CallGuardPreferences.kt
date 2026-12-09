package com.callguard

import android.content.Context

internal class CallGuardPreferences(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun getAllowedNumbers(): List<String> =
        preferences.getStringSet(KEY_ALLOWED_NUMBERS, emptySet())
            .orEmpty()
            .toList()
            .sorted()

    fun addAllowedNumber(number: String): Boolean {
        val cleaned = number.trim()
        if (cleaned.isEmpty()) return false

        val current = preferences.getStringSet(KEY_ALLOWED_NUMBERS, emptySet())
            .orEmpty()
            .toMutableSet()
        if (cleaned.none(Char::isDigit)) return false
        val region = CountryCode.ownRegion(appContext)
        val alreadyExists = current.any { PhoneNumbers.matches(it, cleaned, region) }
        if (alreadyExists) return false

        current.add(cleaned)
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

    private companion object {
        const val PREFERENCES_NAME = "callguard_private"
        const val KEY_ALLOWED_NUMBERS = "allowed_numbers"
    }
}
