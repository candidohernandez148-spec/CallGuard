package com.callguard

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import com.callguard.domain.history.BlockedCallEntry
import java.util.Date

/** One quiet, updating notification; no service or polling runs in the background. */
internal object BlockedCallNotifier {
    private const val CHANNEL_ID = "callguard_blocked_calls"
    private const val NOTIFICATION_ID = 4102

    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    @Synchronized fun clear(context: Context) {
        CallIdentity.clear(context)
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    fun show(context: Context, policy: CallPolicy, event: BlockedCallEntry) {
        if (event.silenced || policy.privateMode() || !policy.notificationsEnabled()) return
        // Read storage before taking the notification lock. Cleanup takes these locks in that order.
        val version = policy.blockedHistoryVersion()
        val history = policy.blockedHistory()
        if (history.firstOrNull() != event) return
        publish(context, policy, event, history.size, version)
    }

    @Synchronized private fun publish(
        context: Context, policy: CallPolicy, latest: BlockedCallEntry, count: Int, version: Long
    ) {
        // An intervening clear or newer call invalidates the snapshot. Do not take
        // the storage lock here because clearHistory already holds it when cancelling.
        if (version != policy.blockedHistoryVersion()) return
        if (policy.privateMode() || !policy.notificationsEnabled() || !canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Llamadas filtradas",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Aviso silencioso de llamadas rechazadas o silenciadas por CallGuard"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(true)
            }
        )

        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_ACTIVITY, true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(
            context, 4102, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (latest.silenced) {
            "Llamada silenciada"
        } else {
            "Llamada bloqueada"
        }
        val caller = if (policy.lockEnabled() || policy.mask()) "CallGuard" else latest.displayName ?: latest.phoneNumber
        val body = caller + " · " + DateFormat.getTimeFormat(context).format(Date(latest.timestamp))
        val notification = android.app.Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_callguard)
            .setContentTitle("$title · $count en historial")
            .setContentText(body)
            .setNumber(count)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(android.app.Notification.CATEGORY_STATUS)
            .setVisibility(android.app.Notification.VISIBILITY_PRIVATE)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}
