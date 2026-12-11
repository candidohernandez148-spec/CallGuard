package com.callguard

/** Rust is an exact-digit fast path; libphonenumber resolves regional formats safely. */
internal class NumberMatcher {
    private val nativeFilter by lazy { NativeFilter() }

    fun matches(incoming: String, candidates: List<String>, region: String? = null): Boolean {
        if (incoming.isBlank() || candidates.isEmpty()) return false
        val nativeMatch = runCatching {
            nativeFilter.nativeShouldAllow(incoming, candidates.toTypedArray())
        }.getOrDefault(false)
        if (nativeMatch) return true
        return candidates.any { PhoneNumbers.matches(incoming, it, region) }
    }
}
