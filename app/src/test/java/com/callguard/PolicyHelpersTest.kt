package com.callguard

import com.callguard.domain.screening.CallDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyHelpersTest {
    private val max = 120L * 60_000L

    @Test fun pauseIsActiveOnlyInsideTheMaximumWindow() {
        val now = 1_000_000L
        assertTrue(CallDecision.isPauseActive(now + 1, now, max))
        assertTrue(CallDecision.isPauseActive(now + max, now, max))
        assertFalse(CallDecision.isPauseActive(now, now, max))
        assertFalse(CallDecision.isPauseActive(0L, now, max))
    }

    @Test fun pauseFromAClockThatWasSetBackIsIgnored() {
        val now = 1_000_000L
        assertFalse(CallDecision.isPauseActive(now + max + 1, now, max))
        assertFalse(CallDecision.isPauseActive(now + 30L * 24 * 60 * 60_000L, now, max))
    }

    @Test fun blockedEntryTimestampReadsCurrentAndLegacyFormats() {
        assertEquals(1700L, CallDecision.blockedEntryTimestamp("v2|1700|B|bmFtZQ|MTIz"))
        assertEquals(1700L, CallDecision.blockedEntryTimestamp("1700|S|+5299"))
        assertEquals(1700L, CallDecision.blockedEntryTimestamp("1700|+5299"))
    }

    @Test fun blockedEntryTimestampRejectsGarbage() {
        assertNull(CallDecision.blockedEntryTimestamp("v2|abc|B|x|y"))
        assertNull(CallDecision.blockedEntryTimestamp("nonsense"))
        assertNull(CallDecision.blockedEntryTimestamp(""))
    }
}
