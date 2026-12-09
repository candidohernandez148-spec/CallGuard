package com.callguard

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.TelecomManager
import android.util.Log

/** Android invokes this service for fast, local incoming-call decisions. */
class CallGuardScreeningService : CallScreeningService() {
    private val nativeFilter by lazy { NativeFilter() }

    override fun onScreenCall(details: Call.Details) {
        val number = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            details.handlePresentation != TelecomManager.PRESENTATION_ALLOWED
        ) null else details.handle?.schemeSpecificPart?.takeIf { it.isNotBlank() }

        val policy = CallPolicy(this)
        var allow = true // Fail open if Android or the contacts provider reports an error.
        var reason = "policy inactive"

        try {
            if (details.callDirection == Call.Details.DIRECTION_INCOMING && policy.isFilteringNow()) {
                val mode = policy.allowMode()
                allow = when {
                    mode == CallPolicy.AllowMode.NOBODY -> false
                    number == null -> false
                    mode == CallPolicy.AllowMode.SAVED_LIST ->
                        nativeFilter.nativeShouldAllow(number, CallGuardPreferences(this).getAllowedNumbers().toTypedArray())
                    checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED -> true
                    else -> nativeFilter.nativeShouldAllow(
                        number,
                        (ContactsRepository.getPhoneNumbers(this) +
                            CallGuardPreferences(this).getAllowedNumbers()).distinct().toTypedArray()
                    )
                }
                reason = if (allow) "allowed" else "not in allowlist"
                if (!allow && mode != CallPolicy.AllowMode.NOBODY && number != null && policy.isRepeated(number)) {
                    allow = true
                    reason = "repeat caller"
                }
            }
        } catch (error: Exception) {
            Log.e(TAG, "Call screening policy failed; allowing call", error)
            allow = true
            reason = "policy error"
        }

        val response = if (allow) CallResponse.Builder().build() else CallResponse.Builder()
            .setDisallowCall(true).setRejectCall(true)
            .setSkipCallLog(false).setSkipNotification(false).build()
        respondToCall(details, response)

        if (!allow) runCatching { policy.addBlocked(number) }
            .onFailure { Log.w(TAG, "Unable to persist blocked-call event", it) }
        Log.i(TAG, "Call decision: $reason")
    }

    private companion object { const val TAG = "CallGuardScreening" }
}
