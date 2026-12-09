package com.callguard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CountryCodeTest {
    @Test fun mexicanNumbersRemainDomestic() {
        assertFalse(CountryCode.isForeign("+525512345678", "MX"))
        assertFalse(CountryCode.isForeign("00525512345678", "MX"))
        assertFalse(CountryCode.isForeign("5512345678", "MX"))
    }

    @Test fun internationalNumbersAreComparedByRegionNotOnlyCallingCode() {
        assertTrue(CountryCode.isForeign("+14155550123", "MX"))
        assertTrue(CountryCode.isForeign("00442079460000", "MX"))
    }

    @Test fun sharedCallingCodeUsesActualRegion() {
        assertTrue(CountryCode.isForeign("+14155550123", "CA"))
        assertFalse(CountryCode.isForeign("+16045550123", "CA"))
    }

    @Test fun internationalDialingPrefixUsesTheDetectedRegionsIddRules() {
        // The US uses 011 as its international dialing prefix, not 00.
        assertTrue(CountryCode.isForeign("011442079460000", "US"))
        assertFalse(CountryCode.isForeign("0015417540000", "US"))
    }

    @Test fun localMalformedAndUnknownNumbersAreNeverGuessedForeign() {
        assertFalse(CountryCode.isForeign("555-0100", "MX"))
        assertFalse(CountryCode.isForeign("+999123456789", "MX"))
        assertFalse(CountryCode.isForeign("001234", "MX"))
        assertFalse(CountryCode.isForeign("+14155550123", ""))
    }
}
