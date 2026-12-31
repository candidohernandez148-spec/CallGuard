package com.callguard

import android.os.CancellationSignal
import com.callguard.data.AdvancedRules
import com.callguard.domain.screening.AllowMode
import com.callguard.domain.screening.NumberRule
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29,30,31,32,33,34,35,36])
class Release050Test {
    @org.junit.After fun closeDatabase() = Vault.closeForTests()
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val n = "+529981234567"
    @org.junit.Before fun key() { Vault.keyProvider = { SecretKeySpec(ByteArray(32){42},"AES") } }

    @Test fun profilesAndPriority() {
        val home = CallPolicy(ctx)
        home.setAllowMode(AllowMode.SAVED_LIST)
        val prefs = ctx.getSharedPreferences("callguard_policy",0)
        prefs.edit().putString("profile","REST").apply()
        val rest = CallPolicy(ctx)
        assertEquals(AllowMode.CONTACTS,rest.allowMode())
        assertTrue(rest.silenceBlockedEnabled())
        assertEquals(AllowMode.SAVED_LIST,home.allowMode())
        val r = AdvancedRules(ctx)
        fun decision() = r.decide(ctx,rest,n,CancellationSignal(),null,true)
        val range = "+529981234500-+529981234599"
        assertTrue(NumberRule.valid(range))
        assertFalse(NumberRule.valid("+529981234599-+529981234500"))
        assertTrue(NumberRule.matches("+52998???????",n))
        r.replace("patterns",setOf(range))
        assertFalse(decision().allowed)
        r.replace("emergency",setOf(n))
        assertTrue(decision().allowed)
        assertTrue(CallGuardPreferences(ctx).addBlockedNumber(n))
        assertFalse(decision().allowed)
    }

    @Test fun damagedCollectionAndInterruptedImport() {
        val vault = Vault.of(ctx)
        vault.put("blocked_numbers" to setOf(n))
        vault.writableDatabase.execSQL("UPDATE collections SET payload = X'00' WHERE name='blocked_numbers'")
        vault.verify()
        assertEquals(setOf(n),vault.get("blocked_numbers"))
        assertTrue(runCatching {
            vault.commitSets(listOf("blocked_numbers" to emptySet<String>())) { error("interrupted") }
        }.isFailure)
        vault.verify()
        assertEquals(setOf(n),vault.get("blocked_numbers"))
        val prefs = ctx.getSharedPreferences("callguard_policy",0)
        prefs.edit().putString("restore_pending","pending").putString("restore_before","""{"enabled":true}""")
            .putBoolean("enabled",false).commit()
        Backup.recover(ctx,vault)
        assertTrue(prefs.getBoolean("enabled",false))
        assertFalse(prefs.contains("restore_pending"))
    }
}
