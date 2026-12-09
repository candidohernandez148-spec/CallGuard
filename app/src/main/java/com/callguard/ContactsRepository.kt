package com.callguard

import android.content.Context
import android.provider.ContactsContract
import android.util.Log

/**
 * Reads phone numbers directly from the device address book.
 * Nothing is copied to a server or persisted by CallGuard.
 */
internal object ContactsRepository {
    fun getPhoneNumbers(context: Context): List<String> {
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
        } catch (error: SecurityException) {
            Log.w(TAG, "Contacts permission is not available", error)
            emptyList()
        } catch (error: Exception) {
            Log.e(TAG, "Unable to read device contacts", error)
            emptyList()
        }
    }

    private const val TAG = "CallGuardContacts"
}