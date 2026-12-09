package com.callguard

import android.content.Context

internal class CallGuardPreferences(context: Context) {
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
        val normalized = cleaned.filter(Char::isDigit)
        if (normalized.isEmpty()) return false

        val alreadyExists = current.any { it.filter(Char::isDigit) == normalized }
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
