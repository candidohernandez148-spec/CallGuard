package com.callguard

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.util.Log
import com.callguard.data.AdvancedRules
import com.callguard.data.Verdict
import com.callguard.domain.history.CallHistoryDirection
import com.callguard.domain.history.CallHistoryOutcome
import com.callguard.domain.screening.CallDecision
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Android wakes this service for a call; all decisions are local and time-bounded. */
class CallGuardScreeningService : CallScreeningService() {


    override fun onScreenCall(details: Call.Details) {
        val screeningStartedAt = SystemClock.elapsedRealtime()
        val incoming = details.callDirection == Call.Details.DIRECTION_INCOMING
        val guard = ScreeningGuard()
        val signal = CancellationSignal()
        fun allowOnFailure() {
            if (incoming && guard.claim()) {
                respondToCall(details, CallResponse.Builder().build())
                Diagnostics.record(this, SystemClock.elapsedRealtime() - screeningStartedAt, "Error o tiempo agotado")
            }
        }

        val timeout = if (incoming) timer.schedule({
            allowOnFailure()
            signal.cancel()
        }, 3500L, TimeUnit.MILLISECONDS) else null
        try {
            workers.execute {
                try {
                    if (!guard.isAnswered()) screen(details, screeningStartedAt, guard, signal)
                } catch (error: Exception) {
                    Log.e(TAG, "Screening failed", error)
                } finally {
                    allowOnFailure()
                    timeout?.cancel(false)
                }
            }
        } catch (error: RejectedExecutionException) {
            allowOnFailure()
            timeout?.cancel(false)
        }
    }

    private fun screen(
        details: Call.Details,
        screeningStartedAt: Long,
        guard: ScreeningGuard,
        signal: CancellationSignal
    ) {
        val account = runCatching { details.accountHandle }.getOrNull()
        // Finish a pending rollback before reading profile, privacy or callback settings.
        if (getSharedPreferences("callguard_policy", 0).contains("restore_pending")) {
            synchronized(Vault.of(this)) { /* wait for any concurrent import to finish */ }
        }
        val policy = CallPolicy(this, account)
        var numberReadFailed = false
        val number = try {
            phoneNumber(details)
        } catch (error: Exception) {
            numberReadFailed = true
            Log.w(TAG, "Unable to read call number; allowing the call", error)
            null
        }

        // Android reports outgoing calls to the selected screening role. Keep the callback
        // exception and the visible local call history as separate records.
        if (details.callDirection == Call.Details.DIRECTION_OUTGOING) {
            runCatching {
                if (numberReadFailed || policy.privateMode()) return@runCatching
                if (number != null && policy.recentCallbacksAllowed()) runCatching {
                    val rules = AdvancedRules(this)
                    val line = rules.line(account, false)
                    val mode = line?.let(rules::mode) ?: policy.allowMode()
                    if (CallDecision.exceptionsEnabled(mode, policy.strictContacts())) {
                        policy.rememberOutgoing(number, line)
                    }
                }.onFailure { Log.w(TAG, "Unable to save callback exception", it) }
                val displayName = if (
                    number != null &&
                    checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                ) optionalName(number) else null
                runCatching { CallIdentity.show(this, policy, CallHistoryDirection.OUTGOING, displayName, number) }
                policy.recordCall(
                    timestamp = details.creationTimeMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    number = number,
                    displayName = displayName,
                    direction = CallHistoryDirection.OUTGOING,
                    outcome = CallHistoryOutcome.OUTGOING_DETECTED
                )
            }.onFailure { Log.w(TAG, "Unable to record outgoing call", it) }
            return
        }
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) return

        var detectedLine: String? = null
        val verdict = try {
            if (numberReadFailed) Verdict(true, "Datos no disponibles") else {
                val rules = AdvancedRules(this)
                val line = rules.line(account, false)
                detectedLine = line
                rules.decide(this, policy, number, signal, line)
            }
        } catch (error: Exception) {
            Verdict(true, "Error al evaluar")
        } catch (error: LinkageError) {
            Verdict(true, "Error del motor")
        }
        if (guard.isAnswered()) return
        val allow = verdict.allowed
        val reason = verdict.reason
        val caller = verdict.caller
        val silence = verdict.silencedBy(policy)

        val response = CallResponse.Builder().apply {
            if (!allow && silence) {
                setSilenceCall(true)
            } else if (!allow) {
                setDisallowCall(true)
                setRejectCall(true)
                setSkipCallLog(false)
                setSkipNotification(!policy.privateMode() && policy.notificationsEnabled() && BlockedCallNotifier.canNotify(this@CallGuardScreeningService))
            }
        }.build()

        // Measure the synchronous decision path before responding; Android requires a
        // response within five seconds. Optional persistence runs only after this point.
        val decisionElapsedMs = SystemClock.elapsedRealtime() - screeningStartedAt

        // The system response is sent before optional persistence or notifications.
        if (!guard.claim()) return
        respondToCall(details, response)
        if (!policy.privateMode()) {
            Log.i(TAG, "Call decision: $reason (${decisionElapsedMs}ms)")
            Diagnostics.record(this, decisionElapsedMs, reason)
        }

        // The call-screening response has already been sent. Contact lookup and persistence
        // are optional post-response work and cannot delay the incoming call.
        runCatching {
            if (numberReadFailed || policy.privateMode()) return@runCatching
            detectedLine?.let { id -> runCatching { AdvancedRules(this).rememberLine(id) } }
            val timestamp = details.creationTimeMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
            val displayName = if (caller != null) caller.name else if (
                number != null && !signal.isCanceled &&
                checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
            ) optionalName(number) else null
            if (allow) runCatching { CallIdentity.show(this, policy, CallHistoryDirection.INCOMING, displayName, number) }
            policy.recordCall(
                timestamp = timestamp,
                number = number,
                displayName = displayName,
                direction = CallHistoryDirection.INCOMING,
                reason = reason,
                outcome = when {
                    !allow && silence -> CallHistoryOutcome.SILENCED
                    !allow -> CallHistoryOutcome.BLOCKED
                    else -> CallHistoryOutcome.INCOMING_DETECTED
                }
            )
            if (!allow) {
                val saved = policy.addBlocked(number, silenced = silence, displayName = displayName, timestamp = timestamp)
                if (!silence && saved != null) BlockedCallNotifier.show(this, policy, saved)
            }
        }.onFailure { Log.w(TAG, "Unable to record incoming call", it) }
    }

    // A stalled provider must not occupy all screening workers indefinitely.
    private fun optionalName(number: String): String? {
        val cancellation = CancellationSignal()
        val task = try {
            names.submit<String?> { ContactsRepository.lookupDisplayName(applicationContext, number, cancellation) }
        } catch (_: RejectedExecutionException) {
            return null
        }
        return try {
            task.get(400, TimeUnit.MILLISECONDS)
        } catch (failure: Exception) {
            if (failure is InterruptedException) Thread.currentThread().interrupt()
            task.cancel(true)
            cancellation.cancel()
            null
        }
    }

    private fun phoneNumber(details: Call.Details): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            details.handlePresentation != TelecomManager.PRESENTATION_ALLOWED
        ) return null
        val handle = details.handle ?: return null
        if (!PhoneAccount.SCHEME_TEL.equals(handle.scheme, ignoreCase = true)) {
            // sip: and other schemes carry no phone number. That is not a withheld caller ID,
            // so report it as unreadable and let the fail-open path allow the call.
            throw IllegalStateException("Unsupported call handle scheme: ${handle.scheme}")
        }
        return handle.schemeSpecificPart.takeIf { it.isNotBlank() }
    }

    private companion object {
        const val TAG = "CallGuardScreening"
        val timer = ScheduledThreadPoolExecutor(2).apply {
            setRemoveOnCancelPolicy(true)
            setKeepAliveTime(30L, TimeUnit.SECONDS)
            allowCoreThreadTimeOut(true)
        }
        val names = ThreadPoolExecutor(
            0, 2, 30L, TimeUnit.SECONDS, java.util.concurrent.SynchronousQueue<Runnable>()
        )
        val workers = ThreadPoolExecutor(
            3, 3, 30L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(8)
        ).apply { allowCoreThreadTimeOut(true) }
    }
}
