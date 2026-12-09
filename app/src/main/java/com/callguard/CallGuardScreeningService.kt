package com.callguard

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log

/**
 * Android's system invokes this service for incoming calls after the user grants
 * CallGuard the Call Screening role.
 */
class CallGuardScreeningService : CallScreeningService() {
    private val nativeFilter by lazy { NativeFilter() }

    override fun onScreenCall(details: Call.Details) {
        val number = details.handle?.schemeSpecificPart
        val allowedNumbers = CallGuardPreferences(this).getAllowedNumbers().toTypedArray()

        val shouldAllow = runCatching {
            nativeFilter.nativeShouldAllow(number, allowedNumbers)
        }.getOrElse { error ->
            // Fail closed: if the native filter fails, do not accidentally allow
            // a number that is not on the user's allowlist.
            Log.e(TAG, "Native allowlist check failed", error)
            false
        }

        val response = if (shouldAllow) {
            CallResponse.Builder().build()
        } else {
            CallResponse.Builder()
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSkipCallLog(false)
                .setSkipNotification(false)
                .build()
        }

        respondToCall(details, response)
    }

    private companion object {
        const val TAG = "CallGuardScreening"
    }
}
