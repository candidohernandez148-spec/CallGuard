package com.callguard

import android.telephony.PhoneNumberUtils

/** Rust exact matcher first, Android's region-aware comparison as a compatibility fallback. */
internal class NumberMatcher {
    private val nativeFilter by lazy { NativeFilter() }

    fun matches(incoming: String, candidates: List<String>): Boolean {
        if (candidates.isEmpty()) return false
        val nativeResult = runCatching {
            nativeFilter.nativeShouldAllow(incoming, candidates.toTypedArray())
        }
        if (nativeResult.getOrDefault(false)) return true

        if (candidates.any { PhoneNumberUtils.compare(incoming, it) }) return true

        // If JNI is unavailable and Android cannot establish a match, fail open at the caller.
        nativeResult.exceptionOrNull()?.let {
            throw IllegalStateException("Rust number matcher is unavailable", it)
        }
        return false
    }
}
