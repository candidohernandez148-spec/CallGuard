package com.callguard

import com.callguard.domain.screening.CallDecision
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SchedulePolicyTest {
    @Test
    fun daytimeScheduleIncludesStartAndExcludesEnd() {
        val start = 8 * 60
        val end = 17 * 60

        assertFalse(CallDecision.isWithinSchedule(start - 1, start, end))
        assertTrue(CallDecision.isWithinSchedule(start, start, end))
        assertTrue(CallDecision.isWithinSchedule(12 * 60, start, end))
        assertFalse(CallDecision.isWithinSchedule(end, start, end))
    }

    @Test
    fun overnightScheduleSpansMidnight() {
        val start = 20 * 60
        val end = 6 * 60

        assertFalse(CallDecision.isWithinSchedule(start - 1, start, end))
        assertTrue(CallDecision.isWithinSchedule(start, start, end))
        assertTrue(CallDecision.isWithinSchedule(23 * 60, start, end))
        assertTrue(CallDecision.isWithinSchedule(5 * 60 + 59, start, end))
        assertFalse(CallDecision.isWithinSchedule(end, start, end))
    }

    @Test
    fun equalStartAndEndMeansAllDay() {
        assertTrue(CallDecision.isWithinSchedule(0, 480, 480))
        assertTrue(CallDecision.isWithinSchedule(720, 480, 480))
        assertTrue(CallDecision.isWithinSchedule(1439, 480, 480))
    }
}
