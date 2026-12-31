package com.callguard

import android.app.Notification
import android.app.NotificationManager
import com.callguard.domain.history.CallHistoryDirection
import com.callguard.domain.history.CallHistoryEntry
import com.callguard.domain.history.CallHistoryOutcome
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class CallIdentityTest {
    @Test fun directionFiltersIncludeLegacyEventsAndPreserveResults() {
        val rows = CallHistoryOutcome.entries.map { outcome ->
            val outgoing = outcome in listOf(CallHistoryOutcome.OUTGOING_DETECTED, CallHistoryOutcome.PLACED)
            CallHistoryEntry(1L, "Ana", "+529981234567",
                if (outgoing) CallHistoryDirection.OUTGOING else CallHistoryDirection.INCOMING, outcome)
        }
        fun groups(filter: HistoryFilter) = historyGroups(rows + rows, filter, "ana", true, "MX")
        assertEquals(3, groups(HistoryFilter.INCOMING).size)
        assertEquals(1, groups(HistoryFilter.OUTGOING).size)
        assertEquals(listOf(2, 2, 4, 4), groups(HistoryFilter.ALL).map { it.size }.sorted())
        assertTrue(groups(HistoryFilter.OUTGOING).all { it.first().direction == CallHistoryDirection.OUTGOING })
    }

    @Test fun alertsRequireConsentAndRespectPrivacy() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("callguard_policy", 0)
        val manager = context.getSystemService(NotificationManager::class.java)!!
        val policy = CallPolicy(context)
        fun show(direction: CallHistoryDirection, name: String?) {
            CallIdentity.show(context, policy, direction, name, "+529981234567")
        }
        fun extras() = manager.activeNotifications.single().notification.extras
        show(CallHistoryDirection.INCOMING, "Ana")
        assertTrue(manager.activeNotifications.isEmpty())
        prefs.edit().putBoolean(CallIdentity.KEY, true).apply()
        show(CallHistoryDirection.INCOMING, "Ana")
        assertEquals("Llamada entrante", extras().getString(Notification.EXTRA_TITLE))
        assertEquals("Ana", extras().getString(Notification.EXTRA_TEXT))
        show(CallHistoryDirection.OUTGOING, null)
        assertEquals("Llamada saliente", extras().getString(Notification.EXTRA_TITLE))
        assertEquals("+529981234567", extras().getString(Notification.EXTRA_TEXT))
        for (key in listOf("mask", "app_lock")) {
            prefs.edit().putBoolean(key, true).apply()
            show(CallHistoryDirection.OUTGOING, "Ana")
            assertEquals("CallGuard", extras().getString(Notification.EXTRA_TEXT))
            prefs.edit().remove(key).apply()
        }
        BlockedCallNotifier.clear(context)
        prefs.edit().putBoolean("private_mode", true).apply()
        show(CallHistoryDirection.INCOMING, "Ana")
        assertTrue(manager.activeNotifications.isEmpty())
    }
}
