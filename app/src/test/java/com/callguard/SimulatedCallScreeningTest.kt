package com.callguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure, deterministic simulation of incoming-call policy decisions.
 *
 * These tests do not invoke Telecom, CallScreeningService, a modem, a SIM,
 * an emulator, or a physical device.
 */
class SimulatedCallScreeningTest {

    private data class SimulatedIncomingCall(
        val mode: CallPolicy.AllowMode,
        val filteringNow: Boolean = true,
        val hasNumber: Boolean = true,
        val inContacts: Boolean = false,
        val onAllowlist: Boolean = false,
        val recentCallback: Boolean = false,
        val repeatCaller: Boolean = false,
        val foreignNumber: Boolean = false,
        val reportedSpam: Boolean = false
    )

    private fun simulate(call: SimulatedIncomingCall): Boolean {
        val known = call.inContacts || call.onAllowlist || call.recentCallback
        if (CallDecision.shouldBlockReportedSpam(
                filteringNow = call.filteringNow,
                isReportedSpam = call.reportedSpam,
                isTrusted = call.onAllowlist ||
                    (call.mode == CallPolicy.AllowMode.CONTACTS && call.inContacts)
            )
        ) return false
        if (CallDecision.shouldBlockForeignNumber(call.filteringNow, call.foreignNumber, known)) {
            return false
        }
        return CallDecision.shouldAllow(
            mode = call.mode,
            filteringNow = call.filteringNow,
            hasNumber = call.hasNumber,
            onAllowlist = call.onAllowlist,
            inContacts = call.inContacts,
            recentlyCalled = call.recentCallback,
            repeatedCaller = call.repeatCaller
        )
    }

    @Test
    fun contactsModeAllowsSavedContactsAndBlocksUnknownNumbers() {
        assertTrue(simulate(SimulatedIncomingCall(CallPolicy.AllowMode.CONTACTS, inContacts = true)))
        assertFalse(simulate(SimulatedIncomingCall(CallPolicy.AllowMode.CONTACTS)))
    }

    @Test
    fun savedListModeOnlyAllowsExplicitExceptions() {
        assertTrue(simulate(SimulatedIncomingCall(CallPolicy.AllowMode.SAVED_LIST, onAllowlist = true)))
        assertTrue(simulate(SimulatedIncomingCall(CallPolicy.AllowMode.SAVED_LIST, recentCallback = true)))
        assertTrue(simulate(SimulatedIncomingCall(CallPolicy.AllowMode.SAVED_LIST, repeatCaller = true)))
        assertFalse(simulate(SimulatedIncomingCall(CallPolicy.AllowMode.SAVED_LIST, inContacts = true)))
        assertFalse(simulate(SimulatedIncomingCall(CallPolicy.AllowMode.SAVED_LIST)))
    }

    @Test
    fun nobodyModeBlocksAllNumberedCallsDuringProtection() {
        assertFalse(simulate(SimulatedIncomingCall(CallPolicy.AllowMode.NOBODY, onAllowlist = true)))
        assertFalse(simulate(SimulatedIncomingCall(CallPolicy.AllowMode.NOBODY, inContacts = true)))
        assertFalse(simulate(SimulatedIncomingCall(CallPolicy.AllowMode.NOBODY, repeatCaller = true)))
        assertFalse(simulate(SimulatedIncomingCall(CallPolicy.AllowMode.NOBODY, recentCallback = true)))
    }

    @Test
    fun inactiveProtectionAllowsCallsBeforeModeRules() {
        for (mode in CallPolicy.AllowMode.values()) {
            assertTrue(simulate(SimulatedIncomingCall(mode, filteringNow = false)))
        }
    }

    @Test
    fun missingCallerIdIsRejectedOnlyWhenFilteringIsActive() {
        assertFalse(simulate(SimulatedIncomingCall(CallPolicy.AllowMode.CONTACTS, hasNumber = false)))
        assertTrue(simulate(SimulatedIncomingCall(
            CallPolicy.AllowMode.CONTACTS,
            filteringNow = false,
            hasNumber = false
        )))
    }

    @Test
    fun foreignNumberRuleBlocksOnlyUnknownCallersDuringActiveFiltering() {
        assertFalse(simulate(SimulatedIncomingCall(
            CallPolicy.AllowMode.CONTACTS,
            foreignNumber = true
        )))
        assertTrue(simulate(SimulatedIncomingCall(
            CallPolicy.AllowMode.CONTACTS,
            inContacts = true,
            foreignNumber = true
        )))
        assertTrue(simulate(SimulatedIncomingCall(
            CallPolicy.AllowMode.CONTACTS,
            onAllowlist = true,
            foreignNumber = true
        )))
        assertTrue(simulate(SimulatedIncomingCall(
            CallPolicy.AllowMode.CONTACTS,
            foreignNumber = true,
            filteringNow = false
        )))
    }

    @Test
    fun reportedSpamBlocksUnknownCallersEvenWhenTheyRecentlyCalledOrRepeat() {
        assertFalse(simulate(SimulatedIncomingCall(
            CallPolicy.AllowMode.CONTACTS,
            reportedSpam = true,
            recentCallback = true,
            repeatCaller = true
        )))
    }

    @Test
    fun contactsAndAllowlistCanOverrideAReportedSpamEntry() {
        assertTrue(simulate(SimulatedIncomingCall(
            CallPolicy.AllowMode.CONTACTS,
            reportedSpam = true,
            inContacts = true
        )))
        assertTrue(simulate(SimulatedIncomingCall(
            CallPolicy.AllowMode.SAVED_LIST,
            reportedSpam = true,
            onAllowlist = true
        )))
    }

    @Test
    fun savedListModeDoesNotTreatContactMembershipAsSpamOverride() {
        assertFalse(simulate(SimulatedIncomingCall(
            CallPolicy.AllowMode.SAVED_LIST,
            reportedSpam = true,
            inContacts = true
        )))
    }

    @Test
    fun reportedSpamDoesNotBlockWhenProtectionIsInactive() {
        assertTrue(simulate(SimulatedIncomingCall(
            CallPolicy.AllowMode.CONTACTS,
            filteringNow = false,
            reportedSpam = true
        )))
    }

    @Test
    fun callbackAndRepeatWindowsHaveDeterministicBoundaries() {
        val now = 1_000_000L
        val sevenDays = 7L * 24 * 60 * 60 * 1_000
        val threeMinutes = 3L * 60 * 1_000

        assertTrue(CallDecision.isTimestampWithinWindow(now - sevenDays, now, sevenDays))
        assertFalse(CallDecision.isTimestampWithinWindow(now - sevenDays - 1, now, sevenDays))
        assertTrue(CallDecision.isTimestampWithinWindow(now - threeMinutes, now, threeMinutes))
        assertFalse(CallDecision.isTimestampWithinWindow(now - threeMinutes - 1, now, threeMinutes))
        assertFalse(CallDecision.isTimestampWithinWindow(now + 1, now, sevenDays))
    }

    @Test
    fun zeroOrNegativeWindowsCannotAccidentallyMatchPastEvents() {
        val now = 1_000L
        assertFalse(CallDecision.isTimestampWithinWindow(now - 1, now, 0L))
        assertFalse(CallDecision.isTimestampWithinWindow(now, now, -1L))
        assertEquals(true, CallDecision.isTimestampWithinWindow(now, now, 0L))
    }
}
