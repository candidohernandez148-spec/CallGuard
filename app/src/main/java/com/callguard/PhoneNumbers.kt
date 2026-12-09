package com.callguard

import com.google.i18n.phonenumbers.PhoneNumberUtil
import java.util.Locale

/** Strict offline matching; never equates numbers merely because their last seven digits match. */
internal object PhoneNumbers {
    private val util: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }

    fun matches(first: String, second: String, region: String? = null): Boolean {
        val a = first.trim()
        val b = second.trim()
        if (a.isEmpty() || b.isEmpty()) return false
        val defaultRegion = region?.trim()?.uppercase(Locale.ROOT)
            ?.takeIf { it.length == 2 && util.getCountryCodeForRegion(it) > 0 }
            ?: PhoneNumberUtil.UNKNOWN_REGION
        val parsed = runCatching {
            val left = util.parse(a, defaultRegion)
            val right = util.parse(b, defaultRegion)
            when (util.isNumberMatch(left, right)) {
                PhoneNumberUtil.MatchType.EXACT_MATCH,
                PhoneNumberUtil.MatchType.NSN_MATCH -> true
                else -> false
            }
        }.getOrNull()
        return parsed ?: (digits(a).isNotEmpty() && digits(a) == digits(b))
    }

    private fun digits(value: String) = value.filter(Char::isDigit)
}
