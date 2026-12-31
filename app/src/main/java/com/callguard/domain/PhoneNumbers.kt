package com.callguard.domain

import com.google.i18n.phonenumbers.PhoneNumberUtil
import java.util.Locale

/** Strict offline matching; malformed text never matches by coincidental digits. */
internal object PhoneNumbers {
    private val util: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }

    fun isValidPhoneNumber(number: String, region: String? = null): Boolean {
        val raw = normalizeMexico(number)
        if (!isPhoneText(raw)) return false
        val defaultRegion = normalizedRegion(region)
        return runCatching {
            val parsed = util.parse(raw, defaultRegion)
            util.isValidNumber(parsed)
        }.getOrDefault(false)
    }

    /**
     * Canonical E.164 form (for example +529981234567), or null when the text is not a valid
     * number. Stored numbers use this form so they keep their meaning if the SIM region changes.
     */
    fun toE164(number: String, region: String? = null): String? {
        val raw = normalizeMexico(number)
        if (!isPhoneText(raw)) return null
        return runCatching {
            val parsed = util.parse(raw, normalizedRegion(region))
            if (util.isValidNumber(parsed)) {
                util.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
            } else null
        }.getOrNull()
    }

    /** Readable form for lists; legacy national-format entries are shown as stored. */
    fun displayFormat(stored: String): String = runCatching {
        val parsed = util.parse(stored.trim(), "ZZ")
        if (util.isValidNumber(parsed)) {
            util.format(parsed, PhoneNumberUtil.PhoneNumberFormat.INTERNATIONAL)
        } else stored
    }.getOrDefault(stored)

    fun matches(first: String, second: String, region: String? = null): Boolean {
        val a = normalizeMexico(first)
        val b = normalizeMexico(second)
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
            defaultRegion == "ZZ" && !a.startsWith('+') && !b.startsWith('+') &&
                leftDigits.length in 7..15 && leftDigits == b.filter(Char::isDigit)
        }
    }

    // Legacy Mexican mobile IDs carried an extra 1 after +52. Leave ten-digit NSNs intact.
    internal fun normalizeMexico(input: String): String {
        val raw = input.trim()
        if (!raw.startsWith("+") || !isPhoneText(raw)) return raw
        val digits = raw.filter(Char::isDigit)
        return if (digits.length == 13 && digits.startsWith("521")) "+52" + digits.drop(3) else raw
    }

    private fun isPhoneText(value: String): Boolean =
        value.isNotEmpty() && value.any(Char::isDigit) && value.lastIndexOf('+') <= 0 &&
            value.all { it.isDigit() || it.isWhitespace() || it in "+-()./" }

    private fun normalizedRegion(region: String?): String =
        region?.trim()?.uppercase(Locale.ROOT)
            ?.takeIf { it.length == 2 && util.getCountryCodeForRegion(it) > 0 }
            ?: "ZZ"
}
