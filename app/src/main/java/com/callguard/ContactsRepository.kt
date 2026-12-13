package com.callguard

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log

internal object ContactsRepository {
    fun lookupMatch(context: Context, number: String, signal: android.os.CancellationSignal): ContactMatch {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        val cursor = context.contentResolver.query(
            uri, arrayOf(ContactsContract.PhoneLookup.STARRED), null, null, null, signal
        ) ?: throw IllegalStateException("Contacts provider returned no lookup cursor")
        return cursor.use {
            ContactMatch.read { if (it.moveToNext()) it.getInt(0) == 1 else null }
        }
    }

    /** Returns the matching contact's display name without scanning the address book. */
    fun lookupDisplayName(context: Context, number: String): String? {
        if (number.isBlank()) return null
        val lookupUri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(number)
        )
        return runCatching {
            context.contentResolver.query(
                lookupUri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(cursor.getColumnIndexOrThrow(ContactsContract.PhoneLookup.DISPLAY_NAME))
                        ?.trim()?.takeIf(String::isNotEmpty)
                } else null
            }
        }.onFailure { Log.w(TAG, "Unable to resolve caller display name", it) }.getOrNull()
    }

    /** Counts unique contacts with at least one phone number, without loading their details. */
    fun getContactCount(context: Context): Int = runCatching {
        val projection = arrayOf(ContactsContract.Contacts._ID)
        val cursor = context.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            projection,
            "${ContactsContract.Contacts.HAS_PHONE_NUMBER} = ?",
            arrayOf("1"),
            null
        ) ?: throw IllegalStateException("Contacts provider returned no count cursor")
        cursor.use { it.count }
    }.onFailure { error ->
        Log.e(TAG, "Unable to count device contacts", error)
    }.getOrDefault(0)

    private const val TAG = "CallGuardContacts"
}
