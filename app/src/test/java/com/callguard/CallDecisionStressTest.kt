package com.callguard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic high-volume tests for policy invariants and hostile timestamp boundaries.
 * These are JVM simulations; they do not place calls or invoke Android Telecom.
 */
class CallDecisionStressTest {
    @Test
    fun timestampWindowsRejectOverflowAndFutureValues() {
        assertFalse(CallDecision.isTimestampWithinWindow(Long.MIN_VALUE, Long.MAX_VALUE, Long.MAX_VALUE))
        assertFalse(CallDecision.isTimestampWithinWindow(Long.MIN_VALUE, 0L, Long.MAX_VALUE))
        assertFalse(CallDecision.isTimestampWithinWindow(101L, 100L, 10L))
        assertFalse(CallDecision.isTimestampWithinWindow(100L, 100L, -1L))
        assertTrue(CallDecision.isTimestampWithinWindow(100L, 100L, 0L))
        assertTrue(CallDecision.isTimestampWithinWindow(90L, 100L, 10L))
    }

    @Test
    fun spamPriorityAndTrustBoundariesRemainStableAcrossLargeDecisionMatrix() {
        val modes = CallPolicy.AllowMode.values()
        var cases = 0
        for (mode in modes) {
            for (filtering in listOf(false, true)) {
                for (hasNumber in listOf(false, true)) {
                    for (trusted in listOf(false, true)) {
                        for (spam in listOf(false, true)) {
                            for (recent in listOf(false, true)) {
                                for (repeat in listOf(false, true)) {
                                    val spamBlocked = CallDecision.shouldBlockReportedSpam(
                                        filteringNow = filtering,
                                        isReportedSpam = spam,
                                        isTrusted = trusted
                                    )
                                    if (filtering && spam && !trusted) assertTrue(spamBlocked)
                                    if (!filtering || !spam || trusted) assertFalse(spamBlocked)

                                    val allowed = CallDecision.shouldAllow(
                                        mode = mode,
                                        filteringNow = filtering,
                                        hasNumber = hasNumber,
                                        onAllowlist = trusted,
                                        inContacts = false,
                                        recentlyCalled = recent,
                                        repeatedCaller = repeat
                                    )
                                    if (mode == CallPolicy.AllowMode.NOBODY && filtering) {
                                        assertFalse(allowed)
                                    }
                                    if (!filtering) assertTrue(allowed)
                                    if (filtering && !hasNumber && mode != CallPolicy.AllowMode.NOBODY) {
                                        assertFalse(allowed)
                                    }
                                    cases++
                                }
                            }
                        }
                    }
                }
            }
        }
        assertTrue("Expected a broad decision matrix", cases >= 150)
    }

    @Test
    fun pauseValidationRejectsExtremeAndStaleEndTimes() {
        assertFalse(CallDecision.isPauseActive(Long.MAX_VALUE, Long.MIN_VALUE, 120L))
        assertFalse(CallDecision.isPauseActive(99L, 100L, 120L))
        assertFalse(CallDecision.isPauseActive(221L, 100L, 120L))
        assertTrue(CallDecision.isPauseActive(220L, 100L, 120L))
    }
}
