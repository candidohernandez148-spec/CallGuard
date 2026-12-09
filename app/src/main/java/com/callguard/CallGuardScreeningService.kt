package com.callguard

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.TelecomManager
import android.util.Log

/** Android wakes this service for a call; all decisions are local and time-bounded. */
class CallGuardScreeningService : CallScreeningService() {
    private val numberMatcher by lazy { NumberMatcher() }

    override fun onScreenCall(details: Call.Details) {
        val policy = CallPolicy(this)
        val number = phoneNumber(details)

        // Android also reports outgoing calls. Record them for the seven-day callback exception.
        if (details.callDirection == Call.Details.DIRECTION_OUTGOING) {
            if (number != null) runCatching { policy.rememberOutgoing(number) }
                .onFailure { Log.w(TAG, "Unable to remember outgoing call", it) }
            return
        }
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) return

        var allow = true
        var reason = "protection inactive"
        var silence = false

        try {
            if (policy.isEnabled() && !policy.isPaused()) {
                val mode = policy.allowMode()
                val contactsPermission = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                val needsContacts = contactsPermission &&
                    (mode == CallPolicy.AllowMode.CONTACTS || policy.blockForeignEnabled())
                // Strict read: provider errors throw and the outer catch lets the call through.
                val contacts = if (needsContacts) ContactsRepository.getPhoneNumbersStrict(this) else emptyList()
                val allowedNumbers = CallGuardPreferences(this).getAllowedNumbers()
                val onAllowlist = number != null && numberMatcher.matches(number, allowedNumbers)
                val inContacts = number != null && contacts.isNotEmpty() &&
                    numberMatcher.matches(number, contacts)
                val recentlyCalled = number != null && policy.wasRecentlyCalled(number)
                val known = onAllowlist || recentlyCalled || inContacts ||
                    (mode == CallPolicy.AllowMode.CONTACTS && !contactsPermission) ||
                    (policy.blockForeignEnabled() && !contactsPermission)

                // International blocking is independent of the schedule, but never overrides
                // a contact, a saved number or a recent outgoing-call relationship.
                val ownCode = if (policy.blockForeignEnabled()) CountryCode.ownCallingCode(this) else null
                val foreignUnknown = number != null && ownCode != null &&
                    CountryCode.isForeign(number, ownCode) && !known

                val filteringNow = policy.isFilteringNow()
                val repeatedCaller = filteringNow &&
                    mode != CallPolicy.AllowMode.NOBODY &&
                    number != null && !onAllowlist && !inContacts && !recentlyCalled &&
                    policy.allowRepeatedFor(number, mode)

                allow = if (foreignUnknown) {
                    false
                } else {
                    CallDecision.shouldAllow(
                        mode = mode,
                        filteringNow = filteringNow,
                        hasNumber = number != null,
                        onAllowlist = onAllowlist,
                        contactsPermission = contactsPermission,
                        inContacts = inContacts,
                        recentlyCalled = recentlyCalled,
                        repeatedCaller = repeatedCaller
                    )
                }
                reason = when {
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

        // The system response is sent before optional persistence or notifications.
        respondToCall(details, response)

        if (!allow) {
            runCatching {
                policy.addBlocked(number, silenced = silence)
                if (!silence) BlockedCallNotifier.show(this, policy)
            }.onFailure { Log.w(TAG, "Unable to record blocked call", it) }
        }
        Log.i(TAG, "Call decision: $reason")
    }

    private fun phoneNumber(details: Call.Details): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            details.handlePresentation != TelecomManager.PRESENTATION_ALLOWED
        ) return null
        return details.handle?.schemeSpecificPart?.takeIf { it.isNotBlank() }
    }

    private fun CallPolicy.allowRepeatedFor(number: String, mode: CallPolicy.AllowMode): Boolean {
        return mode != CallPolicy.AllowMode.NOBODY && isRepeated(number)
    }

    private companion object { const val TAG = "CallGuardScreening" }
}
