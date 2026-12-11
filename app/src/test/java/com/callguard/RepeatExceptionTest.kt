package com.callguard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatExceptionTest {
    private fun applicable(
        mode: CallPolicy.AllowMode,
        filteringNow: Boolean = true,
        hasNumber: Boolean = true,
        onAllowlist: Boolean = false,
        inContacts: Boolean = false,
        recentlyCalled: Boolean = false
    ) = CallDecision.isRepeatExceptionApplicable(
        mode, filteringNow, hasNumber, onAllowlist, inContacts, recentlyCalled
    )

    @Test
    fun savedListModeTreatsContactsLikeAnyOtherUnknownCaller() {
        // Whether the contacts provider was queried must not change the outcome.
        assertTrue(applicable(CallPolicy.AllowMode.SAVED_LIST, inContacts = false))
        assertTrue(applicable(CallPolicy.AllowMode.SAVED_LIST, inContacts = true))
    }

    @Test
    fun contactsModeDoesNotTrackCallersThatAreAlreadyContacts() {
        assertTrue(applicable(CallPolicy.AllowMode.CONTACTS))
        assertFalse(applicable(CallPolicy.AllowMode.CONTACTS, inContacts = true))
    }

    @Test
    fun nobodyModeNeverAppliesTheException() {
        assertFalse(applicable(CallPolicy.AllowMode.NOBODY))
    }

    @Test
    fun strongerRulesAndInactiveFilteringSkipTheException() {
        for (mode in listOf(CallPolicy.AllowMode.CONTACTS, CallPolicy.AllowMode.SAVED_LIST)) {
            assertFalse(applicable(mode, onAllowlist = true))
            assertFalse(applicable(mode, recentlyCalled = true))
            assertFalse(applicable(mode, filteringNow = false))
            assertFalse(applicable(mode, hasNumber = false))
        }
    }

    @Test
    fun savedListDecisionIsTheSameWithOrWithoutTheContactsLookup() {
        for (inContacts in listOf(false, true)) {
            val repeated = applicable(CallPolicy.AllowMode.SAVED_LIST, inContacts = inContacts)
            assertTrue(
                CallDecision.shouldAllow(
                    mode = CallPolicy.AllowMode.SAVED_LIST,
                    filteringNow = true,
                    hasNumber = true,
                    onAllowlist = false,
                    inContacts = inContacts,
                    recentlyCalled = false,
                    repeatedCaller = repeated
                )
            )
        }
    }
}
