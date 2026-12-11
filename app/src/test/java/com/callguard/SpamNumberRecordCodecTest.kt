package com.callguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpamNumberRecordCodecTest {
    @Test fun versionTwoRoundTripsCategoryTimestampAndSource() {
        val entry = ReportedSpamNumber(
            number = "+529981234567",
            category = SpamCategory.TELEMARKETING,
            reportedAtMillis = 1_800_000_000_000L,
            source = SpamReportSource.HISTORY
        )
        assertEquals(entry, SpamNumberRecordCodec.decode(SpamNumberRecordCodec.encode(entry)))
    }

    @Test fun legacyVersionOneRecordRemainsReadable() {
        assertEquals(
            ReportedSpamNumber(
                number = "+529981234567",
                category = SpamCategory.SCAM,
                reportedAtMillis = 0L,
                source = SpamReportSource.MANUAL
            ),
            SpamNumberRecordCodec.decode("v1|SCAM|+529981234567")
        )
    }

    @Test fun malformedOrUnknownRecordsAreIgnored() {
        assertNull(SpamNumberRecordCodec.decode("v3|SCAM|1800000000000|MANUAL|+529981234567"))
        assertNull(SpamNumberRecordCodec.decode("v2|UNKNOWN|1800000000000|MANUAL|+529981234567"))
        assertNull(SpamNumberRecordCodec.decode("v2|SCAM|not-a-time|MANUAL|+529981234567"))
        assertNull(SpamNumberRecordCodec.decode("v2|SCAM|1800000000000|UNKNOWN|+529981234567"))
        assertNull(SpamNumberRecordCodec.decode("v2|SCAM|1800000000000|MANUAL|private-123"))
        assertNull(SpamNumberRecordCodec.decode("v1|SCAM|+529981234567|extra"))
    }

    @Test fun nonCanonicalOrNationalNumbersCannotEnterTheIndex() {
        assertNull(SpamNumberRecordCodec.canonicalE164("9981234567"))
        assertNull(SpamNumberRecordCodec.canonicalE164("+52 998 123 4567"))
        assertEquals("+529981234567", SpamNumberRecordCodec.canonicalE164("+529981234567"))
    }

    @Test fun categoryChangeCanPreserveOriginalReportMetadata() {
        val original = ReportedSpamNumber(
            "+529981234567", SpamCategory.OTHER, 1_800_000_000_000L, SpamReportSource.MANUAL
        )
        val changed = original.copy(category = SpamCategory.SCAM)
        assertEquals(original.reportedAtMillis, changed.reportedAtMillis)
        assertEquals(original.source, changed.source)
        assertTrue(changed.category == SpamCategory.SCAM)
    }
}
