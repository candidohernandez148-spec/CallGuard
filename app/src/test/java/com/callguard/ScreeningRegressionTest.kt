package com.callguard

import com.callguard.domain.PhoneNumbers
import com.callguard.domain.screening.AllowMode
import com.callguard.domain.screening.CallDecision
import org.junit.Assert.*
import org.junit.Test

class ScreeningRegressionTest {
    @Test fun finalListDecisionsSkipTheProvider() {
        for (mode in AllowMode.values()) {
            assertFalse(CallDecision.needsCallerLookup(mode, true, false))
            assertFalse(CallDecision.needsCallerLookup(mode, true, true))
            assertFalse(CallDecision.needsCallerLookup(mode, false, true))
        }
        assertTrue(CallDecision.needsCallerLookup(AllowMode.CONTACTS, false, false))
    }

    @Test fun nobodyDoesNotRequireContactsEvenWithFavorites() {
        assertFalse(CallDecision.requiresContactsPermission(AllowMode.NOBODY, true, true))
        assertFalse(CallDecision.needsCallerLookup(AllowMode.NOBODY, false, false))
    }

    @Test fun invalidPrefixesCannotMatchSavedNumbers() {
        val saved = listOf("+529981234567")
        val matcher = NumberMatcher()
        assertTrue(matcher.matches("9981234567", saved, "MX"))
        assertFalse(matcher.matches("52+9981234567", saved, "MX"))
        assertFalse(matcher.matches("++529981234567", saved, "MX"))
        assertFalse(PhoneNumbers.matches("529981234567", saved.first(), null))
        assertFalse(PhoneNumbers.matches("1234567890123456", "1234567890123456"))
    }
}
