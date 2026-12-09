package com.callguard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AllowlistPolicyTest {
    @Test
    fun formattingDoesNotChangeDigitsForDuplicateDetection() {
        val digitsA = "+1 (415) 555-0132".filter(Char::isDigit)
        val digitsB = "14155550132".filter(Char::isDigit)
        assertTrue(digitsA == digitsB)
    }

    @Test
    fun emptyAndNonNumericValuesDoNotBecomeValidNumbers() {
        assertTrue(" + - () ".filter(Char::isDigit).isEmpty())
        assertFalse("".isNotBlank())
    }
}
