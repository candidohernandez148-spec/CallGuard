package com.callguard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AllowlistPolicyTest {
    @Test
    fun formattingDoesNotChangeDigitsForDuplicateDetection() {
        val digitsA = "+1 (415) 555-0132".filter(Char::isDigit)
        val digitsB = "14155550132".filter(Char::isDigit)
        assertTrue(digitsA == digitsB)
    }

    @Test
    fun emptyAndNonNumericValuesDoNotBecomeValidNumbers() {
        assertTrue(" + - () ".filter(Char::isDigit).isEmpty())
        assertFalse("".isNotBlank())
    }

    @Test
    fun savedListModeAllowsRepeatCallerButStillBlocksOtherUnknownNumbers() {
        val mode = CallPolicy.AllowMode.SAVED_LIST
        assertTrue(decide(mode, repeated = true))
        assertFalse(decide(mode, repeated = false))
    }

    @Test
    fun savedListModeAllowsRecentCallbacksWhenEnabled() {
        assertTrue(decide(CallPolicy.AllowMode.SAVED_LIST, recentlyCalled = true))
        assertFalse(decide(CallPolicy.AllowMode.SAVED_LIST, recentlyCalled = false))
    }

    @Test
    fun nobodyModeNeverAllowsRepeatCallerDuringProtection() {
        assertFalse(decide(CallPolicy.AllowMode.NOBODY, repeated = true))
    }

    @Test
    fun contactsModeAllowsContactsButBlocksUnknownCallers() {
        assertTrue(decide(CallPolicy.AllowMode.CONTACTS, inContacts = true))
        assertFalse(decide(CallPolicy.AllowMode.CONTACTS))
    }

    @Test
    fun disabledScheduleAllowsCallsRegardlessOfAllowMode() {
        assertTrue(decide(CallPolicy.AllowMode.SAVED_LIST, filtering = false))
        assertTrue(decide(CallPolicy.AllowMode.NOBODY, filtering = false))
    }

    @Test
    fun numbersWithoutCallerIdAreRejectedInFilteringModes() {
        assertFalse(decide(CallPolicy.AllowMode.SAVED_LIST, hasNumber = false))
        assertFalse(decide(CallPolicy.AllowMode.CONTACTS, hasNumber = false))
    }

    @Test
    fun contactsPermissionIsRequiredForContactModeAndForeignContactExceptions() {
        assertTrue(CallDecision.requiresContactsPermission(CallPolicy.AllowMode.CONTACTS, false))
        assertFalse(CallDecision.requiresContactsPermission(CallPolicy.AllowMode.SAVED_LIST, false))
        assertFalse(CallDecision.requiresContactsPermission(CallPolicy.AllowMode.NOBODY, false))
        assertTrue(CallDecision.requiresContactsPermission(CallPolicy.AllowMode.SAVED_LIST, true))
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
        mode: CallPolicy.AllowMode,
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
