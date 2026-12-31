package com.callguard

import com.callguard.domain.screening.AllowMode
import com.callguard.domain.screening.CallDecision
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AllowlistPolicyTest {
    @Test
    fun savedListModeAllowsRepeatCallerButStillBlocksOtherUnknownNumbers() {
        val mode = AllowMode.SAVED_LIST
        assertTrue(decide(mode, repeated = true))
        assertFalse(decide(mode, repeated = false))
    }

    @Test
    fun savedListModeAllowsRecentCallbacksWhenEnabled() {
        assertTrue(decide(AllowMode.SAVED_LIST, recentlyCalled = true))
        assertFalse(decide(AllowMode.SAVED_LIST, recentlyCalled = false))
    }

    @Test
    fun nobodyModeNeverAllowsRepeatCallerDuringProtection() {
        assertFalse(decide(AllowMode.NOBODY, repeated = true))
    }

    @Test
    fun contactsModeAllowsContactsButBlocksUnknownCallers() {
        assertTrue(decide(AllowMode.CONTACTS, inContacts = true))
        assertFalse(decide(AllowMode.CONTACTS))
    }

    @Test
    fun disabledScheduleAllowsCallsRegardlessOfAllowMode() {
        assertTrue(decide(AllowMode.SAVED_LIST, filtering = false))
        assertTrue(decide(AllowMode.NOBODY, filtering = false))
    }

    @Test
    fun numbersWithoutCallerIdAreRejectedInFilteringModes() {
        assertFalse(decide(AllowMode.SAVED_LIST, hasNumber = false))
        assertFalse(decide(AllowMode.CONTACTS, hasNumber = false))
    }

    @Test
    fun contactsPermissionIsRequiredForContactModeAndForeignContactExceptions() {
        assertTrue(CallDecision.requiresContactsPermission(AllowMode.CONTACTS, false))
        assertFalse(CallDecision.requiresContactsPermission(AllowMode.SAVED_LIST, false))
        assertFalse(CallDecision.requiresContactsPermission(AllowMode.NOBODY, false))
        assertTrue(CallDecision.requiresContactsPermission(AllowMode.SAVED_LIST, true))
    }

    @Test
    fun foreignNumbersAreNotBlockedOutsideTheActiveSchedule() {
        assertFalse(CallDecision.shouldBlockForeignNumber(
            filteringNow = false,
            isForeign = true,
            isKnown = false
        ))
    }

    @Test
    fun foreignNumbersAreBlockedOnlyWhenUnknownAndFilteringIsActive() {
        assertTrue(CallDecision.shouldBlockForeignNumber(
            filteringNow = true,
            isForeign = true,
            isKnown = false
        ))
        assertFalse(CallDecision.shouldBlockForeignNumber(
            filteringNow = true,
            isForeign = true,
            isKnown = true
        ))
        assertFalse(CallDecision.shouldBlockForeignNumber(
            filteringNow = true,
            isForeign = false,
            isKnown = false
        ))
    }

    @Test
    fun callExceptionWindowsRejectFutureAndExpiredTimestamps() {
        assertTrue(CallDecision.isTimestampWithinWindow(900L, 1_000L, 200L))
        assertTrue(CallDecision.isTimestampWithinWindow(800L, 1_000L, 200L))
        assertFalse(CallDecision.isTimestampWithinWindow(799L, 1_000L, 200L))
        assertFalse(CallDecision.isTimestampWithinWindow(1_001L, 1_000L, 200L))
    }

    private fun decide(
        mode: AllowMode,
        filtering: Boolean = true,
        hasNumber: Boolean = true,
        inContacts: Boolean = false,
        repeated: Boolean = false,
        recentlyCalled: Boolean = false
    ) = CallDecision.shouldAllow(
        mode = mode,
        filteringNow = filtering,
        hasNumber = hasNumber,
        onAllowlist = false,
        inContacts = inContacts,
        recentlyCalled = recentlyCalled,
        repeatedCaller = repeated
    )
}
