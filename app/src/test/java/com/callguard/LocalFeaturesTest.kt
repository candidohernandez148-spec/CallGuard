package com.callguard

import android.os.CancellationSignal
import com.callguard.data.AdvancedRules
import com.callguard.data.activeProfile
import com.callguard.domain.history.CallHistoryDirection
import com.callguard.domain.history.CallHistoryOutcome
import com.callguard.domain.screening.AllowMode
import com.callguard.domain.screening.ContactMatch
import com.callguard.domain.settings.Profile
import com.callguard.domain.settings.WindowRule
import java.time.LocalDateTime
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalFeaturesTest {
    @org.junit.After fun closeDatabase() = Vault.closeForTests()
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = app.getSharedPreferences("callguard_policy", 0)
    private val n = "+529981234567"
    @org.junit.Before fun configure() {
        Vault.keyProvider = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        AutomaticCopy.keyProvider = { SecretKeySpec(ByteArray(32) { 8 }, "AES") }
    }

    @Test fun overnightUsesStartingDateAndDay() {
        val rule = WindowRule.parse("REST|1|22:00|06:00|2026-03-02|2026-03-02")
        assertTrue(rule.applies(LocalDateTime.parse("2026-03-03T05:59")))
        assertFalse(rule.applies(LocalDateTime.parse("2026-03-03T06:00")))
        assertFalse(rule.applies(LocalDateTime.parse("2026-03-09T22:00")))
        assertEquals(rule, WindowRule.parse(rule.encode()))
    }

    @Test fun automaticProfileWithFullDayAndFallback() {
        val p = Profile.custom("Familia ñ")
        prefs.edit().putString("profile","WORK").putString("windows",p.name + "|1|00:00|00:00||").apply()
        assertEquals(p, prefs.activeProfile(LocalDateTime.parse("2026-03-02T13:30")))
        assertEquals(Profile.WORK, prefs.activeProfile(LocalDateTime.parse("2026-03-03T13:30")))
    }

    @Test fun localCopyEncryptedAndAuthenticated() {
        val p = Profile.custom("Familia")
        prefs.edit().putString("custom_profiles", p.name).putString("profile", p.name).apply()
        CallPolicy(app).setFavoritesOnlyEnabled(true)
        Vault.of(app).put("spam" to setOf(n), "countries" to setOf("MX"))
        AutomaticCopy.save(app)
        val file = AutomaticCopy.file(app)
        val original = file.readBytes()
        assertFalse(String(original).contains(n))
        CallPolicy(app).setFavoritesOnlyEnabled(false)
        Vault.of(app).put("spam" to emptySet())
        file.writeBytes(original.clone().also { it[17] = (it[17].toInt() xor 1).toByte() })
        assertTrue(runCatching { AutomaticCopy.restore(app, false) }.isFailure)
        assertFalse(CallPolicy(app).favoritesOnlyEnabled())
        file.writeBytes(original)
        AutomaticCopy.restore(app, false)
        assertTrue(CallPolicy(app).favoritesOnlyEnabled())
        assertEquals(setOf(n), Vault.of(app).get("spam"))
        assertEquals(setOf("MX"), Vault.of(app).get("countries"))
    }

    @Test fun localImportAndCampaignRequireDistinctNumbers() {
        assertEquals(setOf(n), LocalRisk.parse("$n\n$n".toByteArray()))
        assertTrue(runCatching { LocalRisk.parse("$n\nbad".toByteArray()) }.isFailure)
        assertFalse(LocalRisk.campaign(n, setOf(n, "+529981234568")))
        assertTrue(LocalRisk.campaign(n, setOf("+529981234568", "+529981234569")))
    }

    @Test fun countryAndTemporaryRespectEmergencyAndBlocklist() {
        val rules = AdvancedRules(app)
        val p = CallPolicy(app)
        fun decide() = rules.decide(app, p, n, CancellationSignal(), null, true)
        rules.allowHour(n)
        assertEquals("Permiso temporal", decide().reason)
        rules.replace("countries",setOf("MX"))
        assertEquals("País bloqueado", decide().reason)
        rules.replace("emergency",setOf(n))
        assertTrue(decide().allowed)
        rules.replace("blocked_numbers",setOf(n))
        assertFalse(decide().allowed)
    }

    @Test fun deletionKeepsOtherEventsAndPermanentRules() {
        val p = CallPolicy(app)
        p.recordCall(20,n,null,CallHistoryDirection.INCOMING,CallHistoryOutcome.SILENCED)
        p.addBlocked(n,true,timestamp = 20)
        p.recordCall(21,n,null,CallHistoryDirection.OUTGOING,CallHistoryOutcome.PLACED)
        Vault.of(app).put("blocked_numbers" to setOf(n))
        val selected = p.callHistory().filter { HistoryFilter.SILENCED.accepts(it.outcome) }
        assertEquals(1, selected.size)
        p.deleteEvents(selected.toSet())
        assertTrue(p.blockedHistory().isEmpty())
        assertEquals(21L,p.callHistory().single().timestamp)
        assertEquals(setOf(n),Vault.of(app).get("blocked_numbers"))
    }

    @Test fun campaignPreviewAndPrivateModeDoNotRecordAttempts() {
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.READ_CONTACTS)
        val policy = CallPolicy(app)
        val rules = AdvancedRules(app) { _, _, _ -> ContactsRepository.Caller(ContactMatch.NONE, null) }
        prefs.edit().putBoolean("campaign",true).apply()
        fun decide(number: String, preview: Boolean = false, line: String = "a") =
            rules.decide(app, policy, number, CancellationSignal(), line, preview)
        decide("+529981234568")
        decide("+529981234569")
        assertEquals("Serie de números similares", decide(n, true).reason)
        assertEquals(2, Vault.of(app).get("bursts").size)
        assertNotEquals("Serie de números similares", decide(n, true, "b").reason)
        prefs.edit().putBoolean("private_mode",true).apply()
        assertNotEquals("Serie de números similares", decide(n).reason)
        assertEquals(2, Vault.of(app).get("bursts").size)
    }

    @Test fun meetingSilencesUnknownOnlyAndRespectsStrongerRules() {
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.READ_CONTACTS)
        val policy = CallPolicy(app)
        prefs.edit().putLong("meeting",System.currentTimeMillis() + 3500000).apply()
        var match = ContactMatch.NONE
        val rules = AdvancedRules(app) { _, _, _ -> ContactsRepository.Caller(match,null) }
        fun decide() = rules.decide(app,policy,n,CancellationSignal(),null,true)
        assertTrue(decide().silencedBy(policy))
        rules.replace("spam",setOf(n))
        assertEquals("Lista local de spam",decide().reason)
        assertFalse(decide().silencedBy(policy))
        match = ContactMatch.CONTACT
        assertTrue(decide().allowed)
        match = ContactMatch.NONE
        rules.replace("spam",emptySet())
        prefs.edit().putLong("meeting",System.currentTimeMillis()-1).apply()
        assertFalse(decide().silencedBy(policy))
    }

    @Test fun antiBurstRequiresContactsBeforeTrackingUnknownCallers() {
        org.robolectric.Shadows.shadowOf(app).denyPermissions(android.Manifest.permission.READ_CONTACTS)
        val policy = CallPolicy(app)
        policy.setAllowMode(AllowMode.SAVED_LIST)
        prefs.edit().putBoolean("anti_burst", true).apply()
        val rules = AdvancedRules(app) { _, _, _ -> ContactsRepository.Caller(ContactMatch.NONE, null) }
        fun decide() = rules.decide(app, policy, n, CancellationSignal(), null)
        decide()
        assertTrue(Vault.of(app).get("bursts").isEmpty())
        assertNotEquals("Llamada insistente", decide().reason)
        assertTrue(policy.needsContacts())
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.READ_CONTACTS)
        assertNotEquals("Llamada insistente", decide().reason)
        assertEquals("Llamada insistente", decide().reason)
    }

    @Test fun meetingDoesNotDowngradeAnExplicitInternationalBlock() {
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.READ_CONTACTS)
        val telephony = app.getSystemService(android.telephony.TelephonyManager::class.java)
        org.robolectric.Shadows.shadowOf(checkNotNull(telephony)).setSimCountryIso("us")
        val policy = CallPolicy(app)
        policy.setBlockForeignEnabled(true)
        prefs.edit().putLong("meeting", System.currentTimeMillis() + 60000).apply()
        val rules = AdvancedRules(app) { _, _, _ -> ContactsRepository.Caller(ContactMatch.NONE, null) }
        val verdict = rules.decide(app, policy, n, CancellationSignal(), null)
        assertEquals("Internacional desconocido", verdict.reason)
        assertFalse(verdict.silencedBy(policy))
    }
}
