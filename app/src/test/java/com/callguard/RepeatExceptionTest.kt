package com.callguard

import com.callguard.domain.screening.AllowMode
import com.callguard.domain.screening.CallDecision
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatExceptionTest {
    private fun applicable(
        mode: AllowMode,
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
        assertTrue(applicable(AllowMode.SAVED_LIST, inContacts = false))
        assertTrue(applicable(AllowMode.SAVED_LIST, inContacts = true))
    }

    @Test
    fun contactsModeDoesNotTrackCallersThatAreAlreadyContacts() {
        assertTrue(applicable(AllowMode.CONTACTS))
        assertFalse(applicable(AllowMode.CONTACTS, inContacts = true))
    }

    @Test
    fun nobodyModeNeverAppliesTheException() {
        assertFalse(applicable(AllowMode.NOBODY))
    }

    @Test
    fun strongerRulesAndInactiveFilteringSkipTheException() {
        for (mode in listOf(AllowMode.CONTACTS, AllowMode.SAVED_LIST)) {
            assertFalse(applicable(mode, onAllowlist = true))
            assertFalse(applicable(mode, recentlyCalled = true))
            assertFalse(applicable(mode, filteringNow = false))
            assertFalse(applicable(mode, hasNumber = false))
        }
    }

    @Test
    fun savedListDecisionIsTheSameWithOrWithoutTheContactsLookup() {
        for (inContacts in listOf(false, true)) {
            val repeated = applicable(AllowMode.SAVED_LIST, inContacts = inContacts)
            assertTrue(
                CallDecision.shouldAllow(
                    mode = AllowMode.SAVED_LIST,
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
