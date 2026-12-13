package com.callguard

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.util.Log
import android.os.CancellationSignal
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Android wakes this service for a call; all decisions are local and time-bounded. */
class CallGuardScreeningService : CallScreeningService() {
    private val numberMatcher by lazy { NumberMatcher() }

    override fun onScreenCall(details: Call.Details) {
        val screeningStartedAt = SystemClock.elapsedRealtime()
        val incoming = details.callDirection == Call.Details.DIRECTION_INCOMING
        val guard = ScreeningGuard()
        val signal = CancellationSignal()
        fun allowOnFailure() {
            if (incoming && guard.claim()) {
                respondToCall(details, CallResponse.Builder().build())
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
        val policy = CallPolicy(this, runCatching { details.accountHandle }.getOrNull())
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
                if (numberReadFailed) return@runCatching
                if (number != null && CallDecision.exceptionsEnabled(policy.allowMode(), policy.strictContacts())) {
                    policy.rememberOutgoing(number)
                }
                val displayName = if (
                    number != null &&
                    checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                ) ContactsRepository.lookupDisplayName(this, number) else null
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

        var caller: ContactsRepository.Caller? = null
        var allow = true
        var reason = "protection inactive"
        var silence = false

        try {
            if (numberReadFailed) {
                reason = "call details unavailable"
            } else {
                reason = if (policy.isEnabled() && !policy.isPaused()) "outside schedule" else "protection inactive"
            }
            if (!numberReadFailed && policy.isFilteringNow()) {
                val mode = policy.allowMode()
                val filteringNow = true
                val exceptions = CallDecision.exceptionsEnabled(mode, policy.strictContacts())
                val localLists = CallGuardPreferences(this)
                val ownRegion = policy.ownRegion
                val onBlocklist = mode != CallPolicy.AllowMode.NOBODY && number != null &&
                    localLists.isBlockedNumber(number, numberMatcher, ownRegion)
                val onAllowlist = !onBlocklist && exceptions && number != null &&
                    localLists.isAllowedNumber(number, numberMatcher, ownRegion)
                val needsLookup = CallDecision.needsCallerLookup(mode, onBlocklist, onAllowlist)
                val contactsPermission = needsLookup &&
                    checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                val needsContactMembership = contactsPermission &&
                    CallDecision.requiresContactsPermission(mode, policy.blockForeignEnabled())
                val favoritesOnly = policy.favoritesOnlyEnabled()
                val canCheckFavorites = contactsPermission && favoritesOnly

                // Query only this caller, never scan the address book on the screening path.
                // Provider errors reach the outer fail-open handler.
                val match = if (number != null && (needsContactMembership || canCheckFavorites)) {
                    ContactsRepository.lookupMatch(this, number, signal).also { caller = it }.match
                } else ContactMatch.NONE
                if (guard.isAnswered()) return
                val inContacts = match != ContactMatch.NONE
                val isFavorite = match == ContactMatch.FAVORITE
                val recentlyCalled = needsLookup && exceptions && number != null && policy.wasRecentlyCalled(number)
                // Without READ_CONTACTS, contact/favorite checks are unavailable, but
                // independent local lists continue to work normally.
                val known = onAllowlist || recentlyCalled || inContacts || isFavorite
                // The master switch, pause and active schedule govern every blocking rule.
                // International blocking never overrides a known contact or saved exception.
                val isForeign = needsLookup && number != null && policy.blockForeignEnabled() && ownRegion != null &&
                    CountryCode.isForeign(number, ownRegion)
                val foreignUnknown = CallDecision.shouldBlockForeignNumber(
                    filteringNow = filteringNow,
                    isForeign = isForeign,
                    isKnown = known
                )

                val repeatedCaller = needsLookup && exceptions && number != null &&
                    CallDecision.isRepeatExceptionApplicable(
                        mode = mode,
                        filteringNow = filteringNow,
                        hasNumber = true,
                        onAllowlist = onAllowlist,
                        inContacts = inContacts,
                        recentlyCalled = recentlyCalled
                    ) &&
                    policy.allowRepeatedFor(number, mode)

                val blockedByFavorites = number != null &&
                    CallDecision.shouldBlockByFavorites(
                        filteringNow = filteringNow,
                        favoritesOnly = canCheckFavorites,
                        isFavorite = isFavorite
                    )
                allow = CallDecision.shouldAllowWithLists(
                    mode = mode,
                    filteringNow = filteringNow,
                    hasNumber = number != null,
                    onBlocklist = onBlocklist,
                    onAllowlist = onAllowlist,
                    blockedByFavorites = blockedByFavorites,
                    foreignUnknown = foreignUnknown,
                    inContacts = inContacts,
                    recentlyCalled = recentlyCalled,
                    repeatedCaller = repeatedCaller
                )
                reason = when {
                    onBlocklist -> "manual blocklist"
                    allow && onAllowlist -> "allowlist"
                    allow && recentlyCalled -> "recent callback"
                    allow && inContacts -> "contact"
                    allow && isFavorite -> "favorite contact"
                    allow -> "allowed by policy"
                    blockedByFavorites -> "not a favorite contact"
                    foreignUnknown -> "international number"
                    number == null -> "private number"
                    else -> "not on allowlist"
                }
                silence = !allow && policy.silenceBlockedEnabled()
            }
        } catch (error: Exception) {
            Log.e(TAG, "Call screening policy failed; allowing call", error)
            allow = true
            silence = false
            reason = "policy error"
        } catch (error: LinkageError) {
            // A missing native library must never leave an incoming call unanswered.
            Log.e(TAG, "Native filter unavailable; allowing call", error)
            allow = true
            silence = false
            reason = "native filter unavailable"
        }

        val response = CallResponse.Builder().apply {
            if (!allow && silence) {
                setSilenceCall(true)
            } else if (!allow) {
                setDisallowCall(true)
                setRejectCall(true)
                setSkipCallLog(false)
                setSkipNotification(policy.notificationsEnabled() && BlockedCallNotifier.canNotify(this@CallGuardScreeningService))
            }
        }.build()

        // Measure the synchronous decision path before responding; Android requires a
        // response within five seconds. Optional persistence runs only after this point.
        val decisionElapsedMs = SystemClock.elapsedRealtime() - screeningStartedAt
        Log.i(TAG, "Call decision: $reason (${decisionElapsedMs}ms)")
        // The system response is sent before optional persistence or notifications.
        if (!guard.claim()) return
        respondToCall(details, response)

        // The call-screening response has already been sent. Contact lookup and persistence
        // are optional post-response work and cannot delay the incoming call.
        runCatching {
            if (numberReadFailed) return@runCatching
            val timestamp = details.creationTimeMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
            val displayName = if (caller != null) caller?.name else if (
                number != null && !signal.isCanceled &&
                checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
            ) ContactsRepository.lookupDisplayName(this, number) else null
            policy.recordCall(
                timestamp = timestamp,
                number = number,
                displayName = displayName,
                direction = CallHistoryDirection.INCOMING,
                outcome = when {
                    !allow && silence -> CallHistoryOutcome.SILENCED
                    !allow -> CallHistoryOutcome.BLOCKED
                    else -> CallHistoryOutcome.INCOMING_DETECTED
                }
            )
            if (!allow) {
                policy.addBlocked(number, silenced = silence, displayName = displayName, timestamp = timestamp)
                if (!silence) BlockedCallNotifier.show(this, policy)
            }
        }.onFailure { Log.w(TAG, "Unable to record incoming call", it) }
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

    private fun CallPolicy.allowRepeatedFor(number: String, mode: CallPolicy.AllowMode): Boolean {
        return mode != CallPolicy.AllowMode.NOBODY && isRepeated(number)
    }

    private companion object {
        const val TAG = "CallGuardScreening"
        val timer = ScheduledThreadPoolExecutor(2).apply { setRemoveOnCancelPolicy(true) }
        val workers = ThreadPoolExecutor(
            3, 3, 30L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(8)
        ).apply { allowCoreThreadTimeOut(true) }
    }
}
