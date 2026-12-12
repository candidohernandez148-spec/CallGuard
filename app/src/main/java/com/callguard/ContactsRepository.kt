package com.callguard

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log

/**
 * Reads contacts directly from the device address book.
 * Nothing is copied to a server or persisted by CallGuard.
 */
internal object ContactsRepository {
    /**
     * Looks up only the incoming number. PhoneLookup performs Android's
     * region-aware phone-number matching without loading the whole address book.
     * Provider and permission errors are propagated so screening can fail open.
     */
    fun isNumberInContactsStrict(context: Context, number: String): Boolean {
        if (number.isBlank()) return false
        val lookupUri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(number)
        )
        return try {
            val projection = arrayOf(ContactsContract.PhoneLookup._ID)
            val cursor = context.contentResolver.query(
                lookupUri,
                projection,
                null,
                null,
                null
            ) ?: throw IllegalStateException("Contacts provider returned no lookup cursor")
            cursor.use { it.moveToFirst() }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to look up incoming number in contacts", error)
            throw error
        }
    }

    /** Checks the STARRED flag for only the incoming number; requires READ_CONTACTS. */
    fun isNumberFavorite(context: Context, number: String): Boolean {
        if (number.isBlank()) return false
        val lookupUri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(number)
        )
        val cursor = context.contentResolver.query(
            lookupUri,
            arrayOf(ContactsContract.PhoneLookup.STARRED),
            null,
            null,
            null
        ) ?: throw IllegalStateException("Contacts provider returned no favorite lookup cursor")
        return cursor.use { it.moveToFirst() && it.getInt(0) == 1 }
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
