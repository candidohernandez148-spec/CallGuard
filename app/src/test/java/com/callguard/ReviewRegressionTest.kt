package com.callguard

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import android.os.CancellationSignal
import android.telephony.TelephonyManager
import com.callguard.data.AdvancedRules
import com.callguard.domain.PhoneNumbers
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 30, 34, 36])
class ReviewRegressionTest {
    @org.junit.After fun closeDatabase() = Vault.closeForTests()
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = app.getSharedPreferences("callguard_policy", 0)
    private val number = "+529981234567"

    @Before fun useTestKeys() {
        Vault.keyProvider = { SecretKeySpec(ByteArray(32) { 42 }, "AES") }
        Vault.recoveryKeyProvider = { SecretKeySpec(ByteArray(32) { 43 }, "AES") }
    }

    private fun restartVault() {
        Vault.closeForTests()
    }

    @Test fun interruptedRestoreUsesRecoveredProfileOnFirstCall() {
        assertTrue(CallGuardPreferences(app).addAllowedNumber(number))
        restartVault()
        prefs.edit().putString("profile", "WORK").putString("restore_pending", "pending")
            .putString("restore_before", """{"profile":"HOME","allow_mode":2,"work_allow_mode":1}""").commit()
        val first = CallPolicy(app)
        val rules = AdvancedRules(app)
        assertEquals("HOME", prefs.getString("profile", null))
        assertEquals(AllowMode.NOBODY, CallPolicy(app).allowMode())
        fun decide(p: CallPolicy) = rules.decide(app, p, number, CancellationSignal(), null)
        assertEquals(decide(CallPolicy(app)), decide(first))
        assertFalse(decide(first).allowed)
    }

    @Test fun privateModeSuppressesInFlightBlockedNotification() {
        if (Build.VERSION.SDK_INT >= 33) shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val p = CallPolicy(app)
        p.setNotificationsEnabled(true)
        val event = requireNotNull(p.addBlocked(number, displayName = "Anterior"))
        val manager = app.getSystemService(NotificationManager::class.java)!!
        BlockedCallNotifier.show(app, p, event)
        assertEquals(1, manager.activeNotifications.size)
        prefs.edit().putBoolean("private_mode", true).apply()
        BlockedCallNotifier.clear(app)
        assertNull(p.addBlocked("+12025550123"))
        BlockedCallNotifier.show(app, p, event)
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun clearingHistoryInvalidatesThePreviousAlert() {
        if (Build.VERSION.SDK_INT >= 33) shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val policy = CallPolicy(app)
        policy.setNotificationsEnabled(true)
        val event = requireNotNull(policy.addBlocked(number, displayName = "Anterior"))
        val version = policy.blockedHistoryVersion()
        val manager = app.getSystemService(NotificationManager::class.java)!!
        BlockedCallNotifier.show(app, policy, event)
        assertEquals(1, manager.activeNotifications.size)
        policy.clearHistory()
        assertNotEquals(version, policy.blockedHistoryVersion())
        assertTrue(manager.activeNotifications.isEmpty())
        BlockedCallNotifier.show(app, policy, event)
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun identityAlertsShowDirectionAndRespectPrivacy() {
        if (Build.VERSION.SDK_INT >= 33) shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val policy = CallPolicy(app)
        val manager = app.getSystemService(NotificationManager::class.java)!!
        prefs.edit().putBoolean(CallIdentity.KEY, true).apply()
        fun expectAlert(title: String, text: String) {
            val extras = manager.activeNotifications.single().notification.extras
            assertEquals(title, extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
            assertEquals(text, extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        }
        CallIdentity.show(app, policy, CallHistoryDirection.INCOMING, "Contacto", number)
        expectAlert("Llamada entrante", "Contacto")
        CallIdentity.show(app, policy, CallHistoryDirection.OUTGOING, null, number)
        expectAlert("Llamada saliente", number)
        prefs.edit().putBoolean("mask", true).apply()
        CallIdentity.show(app, policy, CallHistoryDirection.OUTGOING, "Contacto", number)
        expectAlert("Llamada saliente", "CallGuard")
        prefs.edit().putBoolean("private_mode", true).apply()
        CallIdentity.clear(app)
        CallIdentity.show(app, policy, CallHistoryDirection.INCOMING, "Contacto", number)
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun oldSpamReportSurvivesMigration() {
        app.getSharedPreferences("callguard_spam", 0).edit()
            .putStringSet("reported_spam_numbers", setOf("v1|SCAM|$number")).commit()
        val repo = SpamNumberRepository(app)
        assertTrue(repo.isReportedSpam(number, null))
        val report = repo.getReportedNumbers().single()
        assertEquals(number, report.number)
        assertEquals(0L, report.reportedAtMillis)
        assertTrue(repo.updateCategory(report, SpamCategory.OTHER))
        assertEquals(SpamCategory.OTHER, repo.getReportedNumbers().single().category)
    }

    @Test fun maskingHidesFourthDigit() {
        assertEquals("••• 234", "1234".masked(true))
        assertEquals("1234", "1234".masked(false))
        assertEquals("Número privado", "Número privado".masked(true))
    }

    @Test fun internationalFilterRecognizesLegacyMexicanNumber() {
        val old = "+5219981234567"
        assertEquals(number, PhoneNumbers.toE164(old, "US"))
        shadowOf(app).denyPermissions(Manifest.permission.READ_CONTACTS)
        shadowOf(app.getSystemService(TelephonyManager::class.java)!!).setSimCountryIso("us")
        val policy = CallPolicy(app)
        policy.setAllowMode(AllowMode.SAVED_LIST)
        policy.setBlockForeignEnabled(true)
        policy.setRepeatedAllowed(true)
        val rules = AdvancedRules(app)
        for (n in listOf(number, old, old)) {
            val verdict = rules.decide(app, policy, n, CancellationSignal(), null)
            assertFalse(verdict.allowed)
            assertEquals("Internacional desconocido", verdict.reason)
        }
    }

    @Test fun outgoingHistoryKeepsItsRegionAndDoesNotMixWithIncoming() {
        val raw = "4155550123"
        val us = requireNotNull(PhoneNumbers.toE164(raw, "US"))
        val mx = requireNotNull(PhoneNumbers.toE164(raw, "MX"))
        assertNotEquals(us, mx)
        shadowOf(app.getSystemService(TelephonyManager::class.java)!!).setSimCountryIso("us")
        val p = CallPolicy(app)
        p.recordCall(1, raw, null, CallHistoryDirection.INCOMING, CallHistoryOutcome.BLOCKED)
        p.recordCall(2, mx, null, CallHistoryDirection.INCOMING, CallHistoryOutcome.BLOCKED)
        p.recordCall(3, raw, null, CallHistoryDirection.OUTGOING, CallHistoryOutcome.OUTGOING_DETECTED)
        val rows = p.callHistory()
        assertEquals(raw, rows.first().phoneNumber)
        assertEquals(us, rows.first().identity("MX"))
        assertEquals(2, historyGroups(rows, HistoryFilter.INCOMING, "", true, "MX").size)
        assertEquals(3, historyGroups(rows, HistoryFilter.ALL, "", true, "MX").size)
    }

    @Test fun oldNationalHistoryDoesNotAssumeCurrentSimCountry() {
        val encoded = android.util.Base64.encodeToString("4155550123".toByteArray(), android.util.Base64.NO_WRAP)
        Vault.of(app).put("call_history" to setOf("v1|42|INCOMING|BLOCKED||$encoded"))
        val row = CallPolicy(app).callHistory().single()
        assertEquals("4155550123", row.phoneNumber)
        assertNull(row.identity("MX"))
    }

    @Test fun favoritesCannotBeOverriddenByCallbacksWithoutPermission() {
        shadowOf(app).denyPermissions(Manifest.permission.READ_CONTACTS)
        val p = CallPolicy(app)
        p.setAllowMode(AllowMode.SAVED_LIST)
        p.setFavoritesOnlyEnabled(true)
        p.setRecentCallbacksAllowed(true)
        p.rememberOutgoing(number)
        val rules = AdvancedRules(app)
        fun decision() = rules.decide(app, p, number, CancellationSignal(), null)
        assertFalse(decision().allowed)
        p.setFavoritesOnlyEnabled(false)
        assertTrue(decision().allowed)
    }

    @Test fun lineOverridesAffectPermissionStatus() {
        val p = CallPolicy(app)
        p.setAllowMode(AllowMode.SAVED_LIST)
        val rules = AdvancedRules(app)
        rules.rememberLine("one")
        assertFalse(p.needsContacts())
        rules.setMode("one", AllowMode.CONTACTS)
        assertTrue(p.needsContacts())
        rules.setMode("one", null)
        assertFalse(p.needsContacts())
    }

    @Test fun restoreFromVerifiedBackupRetainsDamagedDatabase() {
        val pass = "synthetic-only-backup"
        val lists = CallGuardPreferences(app)
        assertTrue(lists.addBlockedNumber(number))
        val file = Backup.export(app, pass)
        lists.removeBlockedNumber(number)
        val vault = Vault.of(app)
        vault.put("call_history" to emptySet())
        for (table in listOf("collections", "mirror")) {
            vault.writableDatabase.execSQL("UPDATE $table SET payload = X'00' WHERE name='call_history'")
        }
        restartVault()
        assertTrue(runCatching { Vault.of(app) }.isFailure)
        assertTrue(runCatching { Backup.restore(app, "incorrect password", file, true) }.isFailure)
        assertFalse(prefs.contains("active_guard_db"))
        Backup.restore(app, pass, file, recoverDamaged = true)
        assertTrue(app.getDatabasePath("guard.db").exists())
        restartVault()
        assertEquals(listOf(number), CallGuardPreferences(app).getBlockedNumbers())
        assertTrue(CallPolicy(app).callHistory().isEmpty())
    }
}
