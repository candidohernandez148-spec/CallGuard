package com.callguard

import com.callguard.domain.PhoneNumbers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumbersTest {
    @Test fun legacyMexicanMobilePrefix() {
        assertEquals("+529981234567", PhoneNumbers.toE164("+52 1 998 123 4567","MX"))
        assertFalse(PhoneNumbers.matches("+52 1 998 123 4567","+52 999 123 4567","MX"))
    }
    @Test fun mexicanNationalAndInternationalFormsMatch() {
        assertTrue(PhoneNumbers.matches("+52 998 123 4567", "9981234567", "MX"))
    }

    @Test fun formattingDifferencesDoNotChangeIdentity() {
        assertTrue(PhoneNumbers.matches("+52 (998) 123-4567", "+52 998-123-4567", "MX"))
    }

    @Test fun differentAreaCodeWithSameSuffixDoesNotMatch() {
        assertFalse(PhoneNumbers.matches("+52 998 123 4567", "+52 999 123 4567", "MX"))
    }

    @Test fun differentCountryCodesDoNotMatchBySuffix() {
        assertFalse(PhoneNumbers.matches("+1 305 555 1234", "+52 305 555 1234", "MX"))
    }

    @Test fun malformedValuesNeverMatchByCoincidentalDigits() {
        assertFalse(PhoneNumbers.matches("private-1234567", "unknown 1234567", "MX"))
        assertFalse(PhoneNumbers.matches("abc1234567890", "1234567890", "MX"))
    }

    @Test fun exactFullNationalDigitsCanMatchWhenRegionIsUnavailable() {
        assertTrue(PhoneNumbers.matches("9981234567", "998-123-4567"))
        assertFalse(PhoneNumbers.matches("123456", "123456"))
    }

    @Test fun alphabeticAndShortValuesAreNotValidPhoneNumbers() {
        assertFalse(PhoneNumbers.isValidPhoneNumber("private-1234567", "MX"))
        assertFalse(PhoneNumbers.isValidPhoneNumber("123", "MX"))
        assertTrue(PhoneNumbers.isValidPhoneNumber("+52 998 123 4567", "MX"))
    }

    @Test fun savedNumbersAreCanonicalizedToE164() {
        assertEquals("+529981234567", PhoneNumbers.toE164("998 123 4567", "MX"))
        assertEquals("+529981234567", PhoneNumbers.toE164("+52 (998) 123-4567", "MX"))
        assertEquals("+529981234567", PhoneNumbers.toE164("+52 998 123 4567", null))
    }

    @Test fun toE164RejectsInvalidAndMalformedText() {
        assertNull(PhoneNumbers.toE164("123", "MX"))
        assertNull(PhoneNumbers.toE164("private-1234567", "MX"))
        assertNull(PhoneNumbers.toE164("", "MX"))
        assertNull(PhoneNumbers.toE164("998 123 4567", null)) // national format needs a region
    }

    @Test fun canonicalFormKeepsItsMeaningWhenTheRegionChanges() {
        val stored = PhoneNumbers.toE164("998 123 4567", "MX")!!
        assertTrue(PhoneNumbers.matches("+52 998 123 4567", stored, "US"))
        assertTrue(PhoneNumbers.matches("+52 998 123 4567", stored, null))
    }

    @Test fun displayFormatFallsBackToStoredTextForLegacyEntries() {
        assertEquals("+52 998 123 4567", PhoneNumbers.displayFormat("+529981234567"))
        assertEquals("998 123 4567", PhoneNumbers.displayFormat("998 123 4567"))
    }

    @Test fun blankNumbersNeverMatch() {
        assertFalse(PhoneNumbers.matches("", "", "MX"))
        assertFalse(PhoneNumbers.isValidPhoneNumber("", "MX"))
    }
}
