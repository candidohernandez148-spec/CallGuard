package com.callguard

import com.callguard.domain.PhoneNumbers

/** Rust is an exact-digit fast path; libphonenumber resolves regional formats safely. */
internal class NumberMatcher {
    private val nativeFilter by lazy { NativeFilter() }

    fun matches(incoming: String, candidates: List<String>, region: String? = null): Boolean {
        if (incoming.isBlank() || candidates.isEmpty()) return false
        // Canonicalize once. A local number can share all digits with an unrelated international one.
        val canonical = PhoneNumbers.toE164(incoming, region)
        val nativeMatch = canonical != null && runCatching {
            nativeFilter.nativeShouldAllow(canonical, candidates.filter { it.startsWith('+') }.toTypedArray())
        }.getOrDefault(false)
        if (nativeMatch) return true
        return candidates.any {
            if (it.startsWith('+') && !it.startsWith("+521") && it.drop(1).all(Char::isDigit)) canonical == it
            else PhoneNumbers.matches(incoming, it, region)
        }
    }
}
