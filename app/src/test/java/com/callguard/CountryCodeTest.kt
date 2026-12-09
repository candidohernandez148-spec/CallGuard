package com.callguard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CountryCodeTest {
    @Test fun nationalAndOwnInternationalPrefixesAreNotForeign() {
        assertFalse(CountryCode.isForeign("+525512345678", "52"))
        assertFalse(CountryCode.isForeign("00525512345678", "52"))
        assertFalse(CountryCode.isForeign("5512345678", "52"))
    }

    @Test fun otherInternationalPrefixIsForeign() {
        assertTrue(CountryCode.isForeign("+14155550123", "52"))
        assertTrue(CountryCode.isForeign("00442079460000", "52"))
    }

    @Test fun localNumbersAreNotGuessedAsForeign() {
        assertFalse(CountryCode.isForeign("555-0100", "52"))
    }
}
