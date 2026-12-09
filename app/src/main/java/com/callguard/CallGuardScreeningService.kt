package com.callguard

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log

/**
 * Android invokes this service for incoming calls after the user grants
 * CallGuard the Call Screening role.
 */
class CallGuardScreeningService : CallScreeningService() {
    private val nativeFilter by lazy { NativeFilter() }

    override fun onScreenCall(details: Call.Details) {
        val number = details.handle?.schemeSpecificPart
        val contactsNumbers = ContactsRepository.getPhoneNumbers(this).toTypedArray()

        // If contacts cannot be read, fail closed rather than allowing unknown callers.
        val shouldAllow = runCatching {
            nativeFilter.nativeShouldAllow(number, contactsNumbers)
        }.getOrElse { error ->
            Log.e(TAG, "Native contacts check failed", error)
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