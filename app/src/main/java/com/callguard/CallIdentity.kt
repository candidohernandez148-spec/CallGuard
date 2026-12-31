package com.callguard

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.callguard.domain.history.CallHistoryDirection

internal object CallIdentity {
    const val KEY = "identity_alerts"
    const val CHANNEL = "callguard_identity"
    private const val ID = 4103

    @Synchronized fun clear(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(ID)
    }

    fun available(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    @Synchronized fun show(context: Context, policy: CallPolicy, direction: CallHistoryDirection,
             name: String?, number: String?) {
        val content = CallClassification.alert(
            context.getSharedPreferences("callguard_policy", 0).getBoolean(KEY, false),
            policy.privateMode(), policy.mask() || policy.lockEnabled(),
            !name.isNullOrBlank(), !number.isNullOrBlank()
        )
        val body = when (content) {
            AlertContent.SUPPRESS -> return
            AlertContent.GENERIC -> "CallGuard"
            AlertContent.CONTACT -> name?.trim() ?: return
            AlertContent.NUMBER -> number ?: return
            AlertContent.WITHHELD -> "Número privado"
        }
        if (!available(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(
            CHANNEL, "Identificación de llamadas", NotificationManager.IMPORTANCE_LOW
        ).apply { setSound(null, null); setShowBadge(false) })
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_ACTIVITY, true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val title = if (direction == CallHistoryDirection.INCOMING) "Llamada entrante" else "Llamada saliente"
        manager.notify(ID, Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_callguard)
            .setContentTitle(title)
            .setContentText(body)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setContentIntent(PendingIntent.getActivity(context, ID, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .setTimeoutAfter(30_000L)
            .build())
    }
}

@Composable
internal fun IdentityControl() {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("callguard_policy", 0)
    var enabled by remember { mutableStateOf(prefs.getBoolean(CallIdentity.KEY, false)) }
    var available by remember { mutableStateOf(CallIdentity.available(context)) }
    LifecycleResumeEffect(context) {
        available = CallIdentity.available(context)
        onPauseOrDispose { }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        available = CallIdentity.available(context)
    }
    PolicySwitchRow(Icons.Rounded.Call, MaterialTheme.colorScheme.primary, "Identificar llamadas",
        "Aviso silencioso al recibir o hacer llamadas. Se pausa en modo privado.",
        enabled) { checked ->
        enabled = checked
        prefs.edit().putBoolean(CallIdentity.KEY, checked).apply()
        if (!checked) CallIdentity.clear(context)
        else if (!available && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    if (enabled && !available) {
        androidx.compose.material3.TextButton(onClick = {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }) { androidx.compose.material3.Text("Permitir avisos en Android") }
    }
}
