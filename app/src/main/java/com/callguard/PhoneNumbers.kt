package com.callguard

import com.google.i18n.phonenumbers.PhoneNumberUtil
import java.util.Locale

/** Strict offline matching; malformed text never matches by coincidental digits. */
internal object PhoneNumbers {
    private val util: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }

    fun isValidPhoneNumber(number: String, region: String? = null): Boolean {
        val raw = number.trim()
        if (!isPhoneText(raw)) return false
        val defaultRegion = normalizedRegion(region)
        return runCatching {
            val parsed = util.parse(raw, defaultRegion)
            util.isValidNumber(parsed)
        }.getOrDefault(false)
    }

    fun matches(first: String, second: String, region: String? = null): Boolean {
        val a = first.trim()
        val b = second.trim()
        if (!isPhoneText(a) || !isPhoneText(b)) return false
        val defaultRegion = normalizedRegion(region)
        return try {
            val left = util.parse(a, defaultRegion)
            val right = util.parse(b, defaultRegion)
            if (!util.isValidNumber(left) || !util.isValidNumber(right)) {
                false
            } else {
                when (util.isNumberMatch(left, right)) {
                    PhoneNumberUtil.MatchType.EXACT_MATCH,
                    PhoneNumberUtil.MatchType.NSN_MATCH -> true
                    else -> false
                }
            }
        } catch (_: Exception) {
            // With no region, two identical complete national numbers can still be compared
            // exactly. Never use suffix matching or accept alphabetic/malformed text.
            val leftDigits = a.filter(Char::isDigit)
            leftDigits.length >= 7 && leftDigits == b.filter(Char::isDigit)
        }
    }

    private fun isPhoneText(value: String): Boolean =
        value.isNotEmpty() && value.any(Char::isDigit) &&
            value.all { it.isDigit() || it.isWhitespace() || it in "+-()./" }

    private fun normalizedRegion(region: String?): String =
        region?.trim()?.uppercase(Locale.ROOT)
            ?.takeIf { it.length == 2 && util.getCountryCodeForRegion(it) > 0 }
            ?: "ZZ"
}
