package com.callguard

/** Rust is an exact-digit fast path; libphonenumber resolves regional formats safely. */
internal class NumberMatcher {
    private val nativeFilter by lazy { NativeFilter() }

    fun matches(incoming: String, candidates: List<String>, region: String? = null): Boolean {
        if (!PhoneNumbers.isValidPhoneNumber(incoming, region) || candidates.isEmpty()) return false
        val validCandidates = candidates.filter { PhoneNumbers.isValidPhoneNumber(it, region) }
        if (validCandidates.isEmpty()) return false

        val nativeMatch = runCatching {
            nativeFilter.nativeShouldAllow(incoming, validCandidates.toTypedArray())
        }.getOrDefault(false)
        if (nativeMatch) return true
        return validCandidates.any { PhoneNumbers.matches(incoming, it, region) }
    }
}
