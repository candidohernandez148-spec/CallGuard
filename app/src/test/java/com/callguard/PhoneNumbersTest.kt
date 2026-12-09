package com.callguard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumbersTest {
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
    @Test fun malformedValuesOnlyMatchExactDigits() {
        assertTrue(PhoneNumbers.matches("private-123", "private 123", "MX"))
        assertFalse(PhoneNumbers.matches("5551234567", "5557654567", "MX"))
    }
    @Test fun blankNumbersNeverMatch() {
        assertFalse(PhoneNumbers.matches("", "", "MX"))
    }
}
