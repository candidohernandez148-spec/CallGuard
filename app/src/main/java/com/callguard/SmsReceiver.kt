package com.callguard

import android.Manifest
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.util.Log
import java.util.concurrent.Executors

/**
 * Observes incoming SMS without becoming the default SMS application.
 * Android still delivers and stores the message in the user's SMS app.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!SmsSilencingPreferences(context).isEnabled()) return

        val pendingResult = goAsync()
        executor.execute {
            try {
                val contactsGranted = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) ==
                    PackageManager.PERMISSION_GRANTED
                if (!contactsGranted) {
                    pendingResult.finish()
                    return@execute
                }

                val sender = Telephony.Sms.Intents.getMessagesFromIntent(intent)
                    .firstOrNull()
                    ?.originatingAddress
                val contacts = ContactsRepository.getPhoneNumbers(context).toTypedArray()

                // Fail open on an internal error: never silence messages if classification fails.
                val isContact = runCatching {
                    NativeFilter().nativeShouldAllow(sender, contacts)
                }.onFailure { Log.e(TAG, "Unable to classify incoming SMS", it) }
                    .getOrDefault(true)

                if (isContact) {
                    pendingResult.finish()
                } else {
                    SmsSilenceController.silenceBriefly(context, pendingResult)
                }
            } catch (error: Exception) {
                Log.e(TAG, "Unable to process incoming SMS", error)
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "CallGuardSms"
        val executor = Executors.newSingleThreadExecutor()
    }
}

/**
 * Temporarily applies a contacts-only priority notification policy while an
 * unknown SMS notification is posted, then restores the user's previous policy.
 *
 * Existing Do Not Disturb sessions are never changed. The window is short because
 * Android does not let non-default SMS apps reject or remove incoming SMS.
 */
private object SmsSilenceController {
    private const val SILENCE_WINDOW_MS = 5_000L
    private val handler = Handler(Looper.getMainLooper())
    private var previousFilter: Int? = null
    private var previousPolicy: NotificationManager.Policy? = null
    private var restoreRunnable: Runnable? = null
    private val pendingResults = mutableListOf<BroadcastReceiver.PendingResult>()

    fun silenceBriefly(context: Context, pendingResult: BroadcastReceiver.PendingResult) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager == null || !manager.isNotificationPolicyAccessGranted) {
            pendingResult.finish()
            return
        }

        synchronized(this) {
            try {
                val currentFilter = manager.currentInterruptionFilter
                if (previousFilter == null) {
                    // Do not interfere with a Do Not Disturb mode the user already enabled.
                    if (currentFilter != NotificationManager.INTERRUPTION_FILTER_ALL) {
                        pendingResult.finish()
                        return
                    }

                    previousFilter = currentFilter
                    previousPolicy = manager.notificationPolicy
                    manager.setNotificationPolicy(contactsOnlyMessagesPolicy())
                    manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                } else if (currentFilter != NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
                    pendingResult.finish()
                    return
                }

                pendingResults += pendingResult
                restoreRunnable?.let(handler::removeCallbacks)
                val restore = Runnable { restore(context) }
                restoreRunnable = restore
                handler.postDelayed(restore, SILENCE_WINDOW_MS)
            } catch (error: Exception) {
                Log.e("CallGuardSms", "Unable to apply temporary notification filter", error)
                restore(context)
                pendingResult.finish()
            }
        }
    }

    private fun restore(context: Context) {
        synchronized(this) {
            val manager = context.getSystemService(NotificationManager::class.java)
            try {
                if (manager != null &&
                    manager.isNotificationPolicyAccessGranted &&
                    manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY
                ) {
                    previousPolicy?.let(manager::setNotificationPolicy)
                    previousFilter?.let(manager::setInterruptionFilter)
                }
            } catch (error: Exception) {
                Log.e("CallGuardSms", "Unable to restore notification policy", error)
            } finally {
                previousFilter = null
                previousPolicy = null
                restoreRunnable = null
                pendingResults.toList().forEach { it.finish() }
                pendingResults.clear()
            }
        }
    }

    private fun contactsOnlyMessagesPolicy() = NotificationManager.Policy(
        NotificationManager.Policy.PRIORITY_CATEGORY_CALLS or
            NotificationManager.Policy.PRIORITY_CATEGORY_MESSAGES or
            NotificationManager.Policy.PRIORITY_CATEGORY_REMINDERS or
            NotificationManager.Policy.PRIORITY_CATEGORY_EVENTS or
            NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS or
            NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA or
            NotificationManager.Policy.PRIORITY_CATEGORY_SYSTEM,
        NotificationManager.Policy.PRIORITY_SENDERS_ANY,
        NotificationManager.Policy.PRIORITY_SENDERS_CONTACTS
    )
}
