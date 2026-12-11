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

    @Test fun territoriesInTheSameNumberingPlanAreDomestic() {
        // Each number is valid and foreign for a Mexican SIM, so the assertFalse checks are not vacuous.
        assertTrue(CountryCode.isForeign("+17875550123", "MX"))
        assertFalse(CountryCode.isForeign("+17875550123", "US")) // Puerto Rico
        assertFalse(CountryCode.isForeign("+14155550123", "PR")) // US number, Puerto Rican SIM
        assertTrue(CountryCode.isForeign("+441534412345", "MX"))
        assertFalse(CountryCode.isForeign("+441534412345", "GB")) // Jersey
    }

    @Test fun domesticGroupsDoNotMergeRegionsThatOnlyShareACallingCode() {
        assertFalse(CountryCode.isSameDomesticArea("US", "CA"))
        assertTrue(CountryCode.isSameDomesticArea("US", "PR"))
        assertTrue(CountryCode.isSameDomesticArea("MX", "MX"))
    }

    @Test fun localMalformedAndUnknownNumbersAreNeverGuessedForeign() {
        assertFalse(CountryCode.isForeign("555-0100", "MX"))
        assertFalse(CountryCode.isForeign("+999123456789", "MX"))
        assertFalse(CountryCode.isForeign("001234", "MX"))
        assertFalse(CountryCode.isForeign("+14155550123", ""))
    }
}
