package com.callguard

import org.junit.Assert.*
import org.junit.Test

class ScreeningRegressionTest {
    @Test fun finalListDecisionsSkipTheProvider() {
        for (mode in CallPolicy.AllowMode.values()) {
            assertFalse(CallDecision.needsCallerLookup(mode, true, false))
            assertFalse(CallDecision.needsCallerLookup(mode, true, true))
            assertFalse(CallDecision.needsCallerLookup(mode, false, true))
        }
        assertTrue(CallDecision.needsCallerLookup(CallPolicy.AllowMode.CONTACTS, false, false))
    }

    @Test fun nobodyDoesNotRequireContactsEvenWithFavorites() {
        assertFalse(CallDecision.requiresContactsPermission(CallPolicy.AllowMode.NOBODY, true, true))
        assertFalse(CallDecision.needsCallerLookup(CallPolicy.AllowMode.NOBODY, false, false))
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
