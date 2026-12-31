package com.callguard

import com.callguard.domain.history.CallHistoryDirection
import com.callguard.domain.history.CallHistoryEntry
import com.callguard.domain.history.CallHistoryOutcome
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Release030Test {
    @org.junit.After fun closeDatabase() = Vault.closeForTests()
    @org.junit.Before fun useTestKey() { Vault.keyProvider = { javax.crypto.spec.SecretKeySpec(ByteArray(32){42}, "AES") } }
    @Test fun concurrentCallbacksDeduplicateByNumberAndStartTime() {
        val app = RuntimeEnvironment.getApplication()
        val pool = Executors.newFixedThreadPool(6)
        val jobs = (1..60).map { i -> pool.submit {
            val policy = CallPolicy(app)
            val n = "+52998123456" + (i % 5)
            policy.recordCall(900L, n, null, CallHistoryDirection.INCOMING, CallHistoryOutcome.BLOCKED)
            policy.addBlocked(n, timestamp = 900L)
        } }
        pool.shutdown()
        jobs.forEach { it.get(15, TimeUnit.SECONDS) }
        assertEquals(5, CallPolicy(app).callHistory().size)
        assertEquals(5, CallPolicy(app).blockedHistory().size)
    }

    @Test fun retentionPreservesRecentRecordsAndUserLists() {
        val app = RuntimeEnvironment.getApplication()
        val p = CallPolicy(app)
        val now = 100L * 86400000L
        val n = "+529981234567"
        assertTrue(CallGuardPreferences(app).addBlockedNumber(n))
        for (age in listOf(1,9,18,32)) {
            val t = now - age * 86400000L
            p.recordCall(t,n,null,CallHistoryDirection.INCOMING,CallHistoryOutcome.BLOCKED)
            p.addBlocked(n,timestamp=t)
        }
        for ((days,count) in listOf(0 to 4,30 to 3,15 to 2,7 to 1)) {
            app.getSharedPreferences("callguard_policy",0).edit().putInt("retention",days).apply()
            p.pruneHistory(now)
            assertEquals(count,p.callHistory().size)
            assertEquals(count,p.blockedHistory().size)
        }
        assertEquals(listOf(n),CallGuardPreferences(app).getBlockedNumbers())
    }

    @Test fun groupByMexicanNumberAndKeepPrivateCallsSeparate() {
        val rows = listOf("+52 998 123 4567","9981234567","Número privado","Número privado").mapIndexed { i,n ->
            CallHistoryEntry(i.toLong(),if (i==0) "Ana" else null,n,CallHistoryDirection.INCOMING,CallHistoryOutcome.BLOCKED)
        }
        assertEquals(3,historyGroups(rows,HistoryFilter.ALL,"",true,"MX").size)
        assertEquals(2,historyGroups(rows,HistoryFilter.ALL,"998123",false,"MX").size)
        assertEquals(1,historyGroups(rows,HistoryFilter.ALL,"ana",true,"MX").size)
        assertTrue(historyGroups(rows,HistoryFilter.ALLOWED,"",true,"MX").isEmpty())
    }

    @Test fun userListsResolveNationalAndLegacyMexicanFormat() {
        val app = RuntimeEnvironment.getApplication()
        val lists = CallGuardPreferences(app)
        val matcher = NumberMatcher()
        assertTrue(lists.addBlockedNumber("+529981234567"))
        assertTrue(lists.isBlockedNumber("9981234567", matcher, "MX"))
        assertTrue(lists.isBlockedNumber("+5219981234567", matcher, "US"))
        assertFalse(lists.isBlockedNumber("9991234567", matcher, "MX"))
        assertFalse(lists.isAllowedNumber("+529981234567", matcher, "MX"))
    }
}
