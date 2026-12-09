package com.callguard

import android.content.Context
import android.telephony.TelephonyManager
import java.util.Locale

/** Offline country calling-code lookup. Unknown SIM/network country means no international blocking. */
internal object CountryCode {
    private val callingCodes = mapOf(
        "us" to "1", "ca" to "1", "gb" to "44", "mx" to "52", "es" to "34",
        "fr" to "33", "de" to "49", "it" to "39", "pt" to "351", "br" to "55",
        "ar" to "54", "cl" to "56", "co" to "57", "pe" to "51", "ve" to "58",
        "ec" to "593", "gt" to "502", "cr" to "506", "pa" to "507", "do" to "1",
        "pr" to "1", "au" to "61", "nz" to "64", "jp" to "81", "kr" to "82",
        "cn" to "86", "in" to "91", "ru" to "7", "za" to "27", "ch" to "41",
        "nl" to "31", "be" to "32", "ie" to "353", "se" to "46", "no" to "47",
        "dk" to "45", "fi" to "358", "pl" to "48", "tr" to "90", "ae" to "971",
        "sa" to "966", "il" to "972", "eg" to "20", "ng" to "234", "ph" to "63",
        "id" to "62", "my" to "60", "sg" to "65", "th" to "66", "vn" to "84"
    )

    fun ownCallingCode(context: Context): String? = runCatching {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        val iso = listOf(telephony?.simCountryIso, telephony?.networkCountryIso)
            .firstOrNull { !it.isNullOrBlank() && callingCodes.containsKey(it.lowercase(Locale.ROOT)) }
            ?: return@runCatching null
        callingCodes[iso.lowercase(Locale.ROOT)]
    }.getOrNull()

    /** Only explicit international formats (+ or 00) are classified; local numbers are never guessed. */
    fun isForeign(number: String, ownCode: String): Boolean {
        val value = number.filter { it.isDigit() || it == '+' }
        val international = when {
            value.startsWith("+") -> value.drop(1)
            value.startsWith("00") -> value.drop(2)
            else -> return false
        }
        return international.isNotEmpty() && !international.startsWith(ownCode)
    }
}
