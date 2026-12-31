package com.callguard

import com.callguard.domain.history.CallHistoryOutcome
import org.junit.Assert.assertEquals
import org.junit.Test

class NativeBridgeTest {
    @Test fun identityDecisionsMatchAcrossTheBridge() {
        // Set CALLGUARD_REQUIRE_JNI=1 when testing with the host Rust library.
        // Direct calls must then succeed even if Kotlin could recover from a missing symbol.
        val native = if (System.getenv("CALLGUARD_REQUIRE_JNI") == "1") NativeFilter() else null
        if (native != null) {
            assertEquals(true, native.nativeShouldAllow("+529981234567", arrayOf("+52 998 123 4567")))
            assertEquals(false, native.nativeShouldAllow("+529981234567", arrayOf("+52 999 123 4567")))
        }
        val outcomes = listOf(CallHistoryOutcome.INCOMING_DETECTED, CallHistoryOutcome.OUTGOING_DETECTED,
            CallHistoryOutcome.BLOCKED, CallHistoryOutcome.SILENCED, CallHistoryOutcome.ALLOWED,
            CallHistoryOutcome.PLACED)
        val codes = listOf(1, 2, 3, 4, 1, 2)
        outcomes.forEachIndexed { index, outcome ->
            native?.let { assertEquals(codes[index], it.nativeClassify(index + 1)) }
            assertEquals(codes[index], CallClassification.category(outcome).code)
        }
        for (bits in 0 until 32) {
            val enabled = bits and 1 != 0
            val privateMode = bits and 2 != 0
            val hidden = bits and 4 != 0
            val name = bits and 8 != 0
            val number = bits and 16 != 0
            val expected = when {
                !enabled || privateMode -> AlertContent.SUPPRESS
                hidden -> AlertContent.GENERIC
                name -> AlertContent.CONTACT
                number -> AlertContent.NUMBER
                else -> AlertContent.WITHHELD
            }
            native?.let { assertEquals(expected.code, it.nativeAlert(enabled, privateMode, hidden, name, number)) }
            assertEquals(expected, CallClassification.alert(enabled, privateMode, hidden, name, number))
        }
    }
}
