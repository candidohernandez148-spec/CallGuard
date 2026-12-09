package com.callguard

import android.content.Context
import android.provider.ContactsContract
import android.util.Log

/**
 * Reads phone numbers directly from the device address book.
 * Nothing is copied to a server or persisted by CallGuard.
 */
internal object ContactsRepository {
    fun getPhoneNumbers(context: Context): List<String> = runCatching {
        getPhoneNumbersStrict(context)
    }.getOrDefault(emptyList())

    /** Throws on provider/permission errors so call screening can fail open safely. */
    fun getPhoneNumbersStrict(context: Context): List<String> {
        val numbers = linkedSetOf<String>()
        return try {
            val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER)
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val numberColumn =
                    cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    cursor.getString(numberColumn)
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let(numbers::add)
                }
            }
            numbers.toList()
        } catch (error: Exception) {
            Log.e(TAG, "Unable to read device contacts", error)
            throw error
        }
    }

    private const val TAG = "CallGuardContacts"
}