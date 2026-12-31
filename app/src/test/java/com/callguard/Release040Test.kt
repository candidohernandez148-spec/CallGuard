package com.callguard

import android.os.CancellationSignal
import com.callguard.data.AdvancedRules
import com.callguard.domain.history.CallHistoryDirection
import com.callguard.domain.history.CallHistoryOutcome
import com.callguard.domain.screening.AllowMode
import java.time.*
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29,34])
class Release040Test {
    @org.junit.After fun closeDatabase() = Vault.closeForTests()
    private val app get() = RuntimeEnvironment.getApplication()
    private val number = "+529981234567"
    @org.junit.Before fun useTestKey() { Vault.keyProvider = { SecretKeySpec(ByteArray(32){42}, "AES") } }

    @Test fun encryptedMigrationAndTamperDetection() {
        val prefs = app.getSharedPreferences("callguard_private",0)
        prefs.edit().putStringSet("blocked_numbers",setOf(number)).commit()
        assertEquals(listOf(number),CallGuardPreferences(app).getBlockedNumbers())
        assertFalse(prefs.contains("blocked_numbers"))
        val bytes = app.getDatabasePath("guard.db").readBytes()
        assertFalse(String(bytes).contains(number))
        val key = Vault.keyProvider()
        val sealed = CipherBox.seal(key,"a",number.toByteArray())
        assertTrue(runCatching { CipherBox.open(key,"b",sealed) }.isFailure)
        sealed[13] = (sealed[13].toInt() xor 1).toByte()
        assertTrue(runCatching { CipherBox.open(key,"a",sealed) }.isFailure)
    }

    @Test fun privateModeSuppressesHistoryAndNewRulesRespectPriority() {
        val p = CallPolicy(app)
        val r = AdvancedRules(app)
        app.getSharedPreferences("callguard_policy",0).edit().putBoolean("private_mode",true).apply()
        p.recordCall(77,number,null,CallHistoryDirection.INCOMING,CallHistoryOutcome.BLOCKED)
        p.addBlocked(number)
        assertTrue(p.callHistory().isEmpty() && p.blockedHistory().isEmpty())
        r.replace("temporary",setOf("$number|${System.currentTimeMillis()+600000}"))
        fun simulate() = r.decide(app,p,number,CancellationSignal(),"a",true)
        assertTrue(simulate().allowed)
        r.setMode("a",AllowMode.NOBODY)
        assertFalse(simulate().allowed)
        r.setMode("a",null)
        r.replace("prefixes",setOf("+52998"))
        assertFalse(simulate().allowed)
        p.setEnabled(false)
        assertTrue(simulate().allowed)
    }

    @Test fun restoreVerifiesPasswordBeforeReplacingData() {
        val lists = CallGuardPreferences(app)
        assertTrue(lists.addBlockedNumber(number))
        val bytes = Backup.export(app,"test password 123")
        lists.removeBlockedNumber(number)
        assertTrue(runCatching { Backup.restore(app,"different password",bytes) }.isFailure)
        assertTrue(lists.getBlockedNumbers().isEmpty())
        Backup.restore(app,"test password 123",bytes)
        assertEquals(listOf(number),lists.getBlockedNumbers())
    }

    @Test fun timezoneAndReasonSurviveHistoryRoundTrip() {
        val p = CallPolicy(app)
        val ts = Instant.parse("2026-12-13T02:00:00Z").toEpochMilli()
        p.recordCall(ts,number,"Nombre",CallHistoryDirection.INCOMING,CallHistoryOutcome.BLOCKED,"Prefijo")
        val rows = p.callHistory()
        assertEquals("Prefijo",rows.single().reason)
        val day = LocalDate.of(2026,12,13)
        assertEquals(1,dailyCounts(rows,ZoneId.of("America/Cancun"),day)[day.minusDays(1)])
        assertEquals(1,dailyCounts(rows,ZoneOffset.UTC,day)[day])
    }
}
