package com.callguard

import com.callguard.domain.screening.AllowMode
import com.callguard.domain.screening.CallDecision
import com.callguard.domain.screening.ContactMatch
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class ScreeningGuardTest {
    @Test fun strictContactsIgnoreAllExceptions() {
        val mode = AllowMode.CONTACTS
        assertFalse(CallDecision.exceptionsEnabled(mode, true))
        assertTrue(CallDecision.exceptionsEnabled(mode, false))
        for (strict in listOf(true, false)) {
            assertTrue(CallDecision.exceptionsEnabled(AllowMode.SAVED_LIST, strict))
            assertFalse(CallDecision.exceptionsEnabled(AllowMode.NOBODY, strict))
        }
    }

    @Test fun sharedNumberCanHaveFavoriteInAnyRow() {
        fun match(vararg flags: Boolean): ContactMatch {
            val rows = flags.iterator()
            return ContactMatch.read { if (rows.hasNext()) rows.next() else null }
        }
        assertEquals(ContactMatch.NONE, match())
        assertEquals(ContactMatch.CONTACT, match(false, false))
        assertEquals(ContactMatch.FAVORITE, match(false, true))
        assertEquals(ContactMatch.FAVORITE, match(true, false))
    }

    @Test fun timeoutAndWorkerCannotBothRespond() {
        val guard = ScreeningGuard()
        val start = CountDownLatch(1)
        val answers = AtomicInteger()
        val jobs = List(2) { thread {
            start.await()
            if (guard.claim()) answers.incrementAndGet()
        } }
        start.countDown()
        jobs.forEach { it.join() }
        assertEquals(1, answers.get())
        assertTrue(guard.isAnswered())
        assertFalse(guard.claim())
    }
}
