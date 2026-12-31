package com.callguard

import android.os.CancellationSignal
import com.callguard.data.AdvancedRules
import com.callguard.domain.history.CallHistoryDirection
import com.callguard.domain.history.CallHistoryOutcome
import com.callguard.domain.screening.AllowMode
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29,34,36])
class Release051Test {
    @org.junit.After fun closeDatabase() = Vault.closeForTests()
    private val app get() = RuntimeEnvironment.getApplication()
    private val number = "+529981234567"
    @Before fun setup() {
        Vault.keyProvider = { SecretKeySpec(ByteArray(32){43}, "AES") }
    }

    @Test fun callbacksAndRepetitionsStayOnTheirOwnProfileAndLine() {
        val home = CallPolicy(app)
        home.setRepeatedAllowed(true)
        home.setRecentCallbacksAllowed(true)
        home.rememberOutgoing(number,"a")
        assertTrue(home.wasRecentlyCalled("+52 998 123 4567","a"))
        assertFalse(home.wasRecentlyCalled(number,"b"))
        assertFalse(home.wasRecentlyCalled(number,null))
        assertFalse(home.isRepeated(number,true,"a"))
        assertFalse(home.isRepeated(number,false,"a"))
        assertTrue(home.isRepeated(number,true,"a"))
        assertFalse(home.isRepeated(number,true,"b"))
        app.getSharedPreferences("callguard_policy",0).edit().putString("profile","WORK").apply()
        val work = CallPolicy(app)
        work.setRepeatedAllowed(true)
        work.setRecentCallbacksAllowed(true)
        assertFalse(work.isRepeated(number,true,"a"))
        assertFalse(work.wasRecentlyCalled(number,"a"))
        work.clearHistory()
        assertFalse(home.wasRecentlyCalled(number,"a"))
        assertFalse(home.isRepeated(number,true,"a"))
    }

    @Test fun unscopedLegacyExceptionsDoNotLeakAndHistorySurvives() {
        val p = CallPolicy(app)
        p.setRecentCallbacksAllowed(true)
        p.setRepeatedAllowed(true)
        val old = setOf("$number|${System.currentTimeMillis()}")
        Vault.of(app).put("outgoing_numbers" to old, "recent_blocked" to old)
        p.recordCall(42,number,null,CallHistoryDirection.OUTGOING,CallHistoryOutcome.OUTGOING_DETECTED)
        assertFalse(p.wasRecentlyCalled(number,"sim"))
        assertFalse(p.isRepeated(number,true,"sim"))
        assertEquals(number,p.callHistory().single().phoneNumber)
    }

    @Test fun repeatedCallerPreviewDoesNotMutateRules() {
        val p = CallPolicy(app)
        val r = AdvancedRules(app)
        p.setAllowMode(AllowMode.SAVED_LIST)
        p.setRepeatedAllowed(true)
        fun checkLine(line: String, preview: Boolean) =
            r.decide(app,p,number,CancellationSignal(),line,preview)
        assertFalse(checkLine("1",true).allowed)
        assertFalse(checkLine("1",false).allowed)
        assertTrue(checkLine("1",true).allowed)
        assertFalse(checkLine("2",true).allowed)
        r.setMode("1",AllowMode.NOBODY)
        assertFalse(checkLine("1",true).allowed)
    }

    @Test fun privateModeDoesNotPersistOrUseRecentNumbers() {
        val p = CallPolicy(app)
        p.setRepeatedAllowed(true)
        p.setRecentCallbacksAllowed(true)
        app.getSharedPreferences("callguard_policy",0).edit().putBoolean("private_mode",true).apply()
        p.rememberOutgoing(number,"a")
        assertFalse(p.isRepeated(number,false,"a"))
        assertTrue(Vault.of(app).get("recent_blocked").isEmpty())
        assertTrue(Vault.of(app).get("outgoing_numbers").isEmpty())
    }
}
