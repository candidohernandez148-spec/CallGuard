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

/** Android wakes this service for a call; all decisions are local and time-bounded. */
class CallGuardScreeningService : CallScreeningService() {
    private val numberMatcher by lazy { NumberMatcher() }

    override fun onScreenCall(details: Call.Details) {
        val screeningStartedAt = SystemClock.elapsedRealtime()
        val policy = try {
            CallPolicy(this)
        } catch (error: Exception) {
            Log.e(TAG, "Unable to initialize call policy; allowing incoming call", error)
            if (details.callDirection == Call.Details.DIRECTION_INCOMING) {
                respondToCall(details, CallResponse.Builder().build())
            }
            return
        }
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
                if (number != null) policy.rememberOutgoing(number)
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
                val contactsPermission =
                    checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                val needsContacts = contactsPermission &&
                    CallDecision.requiresContactsPermission(mode, policy.blockForeignEnabled())

                // Query only this caller, rather than scanning every contact on every call.
                // Provider errors reach the outer fail-open handler.
                val inContacts = number != null && needsContacts &&
                    ContactsRepository.isNumberInContactsStrict(this, number)
                val allowedNumbers = CallGuardPreferences(this).getAllowedNumbers()
                val ownRegion = CountryCode.ownRegion(this)
                val onAllowlist = number != null && numberMatcher.matches(number, allowedNumbers, ownRegion)
                val recentlyCalled = number != null && policy.wasRecentlyCalled(number)
                // Android withholds calls from saved contacts unless READ_CONTACTS is granted.
                // Calls delivered without that permission are unknown; never mark them all trusted.
                val known = onAllowlist || recentlyCalled || inContacts
                // A manually reported spam number takes priority over repeat-caller and
                // recent-callback exceptions. Explicit contacts and allowlist entries remain trusted.
                val isReportedSpam = number != null &&
                    SpamNumberRepository(this).isReportedSpam(number, ownRegion)
                val reportedSpamBlocked = CallDecision.shouldBlockReportedSpam(
                    filteringNow = filteringNow,
                    isReportedSpam = isReportedSpam,
                    isTrusted = onAllowlist ||
                        (mode == CallPolicy.AllowMode.CONTACTS && inContacts)
                )

                // The master switch, pause and active schedule govern every blocking rule.
                // International blocking never overrides a known contact or saved exception.
                val isForeign = number != null && policy.blockForeignEnabled() && ownRegion != null &&
                    CountryCode.isForeign(number, ownRegion)
                val foreignUnknown = CallDecision.shouldBlockForeignNumber(
                    filteringNow = filteringNow,
                    isForeign = isForeign,
                    isKnown = known
                )

                val repeatedCaller = number != null &&
                    CallDecision.isRepeatExceptionApplicable(
                        mode = mode,
                        filteringNow = filteringNow,
                        hasNumber = true,
                        onAllowlist = onAllowlist,
                        inContacts = inContacts,
                        recentlyCalled = recentlyCalled
                    ) &&
                    policy.allowRepeatedFor(number, mode)

                allow = if (reportedSpamBlocked || foreignUnknown) {
                    false
                } else {
                    CallDecision.shouldAllow(
                        mode = mode,
                        filteringNow = filteringNow,
                        hasNumber = number != null,
                        onAllowlist = onAllowlist,
                        inContacts = inContacts,
                        recentlyCalled = recentlyCalled,
                        repeatedCaller = repeatedCaller
                    )
                }
                reason = when {
                    reportedSpamBlocked -> "user-reported spam"
                    allow && recentlyCalled -> "recent callback"
                    allow && inContacts -> "contact"
                    allow && onAllowlist -> "allowlist"
                    allow -> "allowed by policy"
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
        respondToCall(details, response)

        // Optional community lookup is strictly post-response and opt-in. The result is
        // advisory only; it is never fed back into this call's allow/reject decision.
        if (number != null && CommunityReputationClient(this).isEnabled()) {
            Thread({
                CommunityReputationClient(this).lookup(number)
            }, "CallGuardCommunityLookup").apply {
                isDaemon = true
                start()
            }
        }

        // The call-screening response has already been sent. Contact lookup and persistence
        // are optional post-response work and cannot delay the incoming call.
        runCatching {
            if (numberReadFailed) return@runCatching
            val displayName = if (
                number != null &&
                checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
            ) ContactsRepository.lookupDisplayName(this, number) else null
            policy.recordCall(
                timestamp = details.creationTimeMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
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
                policy.addBlocked(number, silenced = silence, displayName = displayName)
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

    private companion object { const val TAG = "CallGuardScreening" }
}
