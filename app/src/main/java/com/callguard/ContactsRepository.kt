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
    fun getPhoneNumbers(context: Context): List<String> = runCatching {
        getPhoneNumbersStrict(context)
    }.getOrDefault(emptyList())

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

    /** Retained for the settings screen's local contact count only. */
    fun getPhoneNumbersStrict(context: Context): List<String> {
        val numbers = linkedSetOf<String>()
        return try {
            val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val cursor = context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null
            ) ?: throw IllegalStateException("Contacts provider returned no cursor")
            cursor.use {
                val numberColumn =
                    it.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (it.moveToNext()) {
                    it.getString(numberColumn)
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
