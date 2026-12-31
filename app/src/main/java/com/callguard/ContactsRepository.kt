package com.callguard

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import com.callguard.domain.PhoneNumbers
import com.callguard.domain.screening.ContactMatch

internal object ContactsRepository {
    data class Caller(val match: ContactMatch, val name: String?)

    private val cache = android.util.LruCache<String, Pair<Long,Caller>>(128)
    private var watching = false
    private var generation = 0
    @Synchronized fun invalidate() {
        generation++
        cache.evictAll()
    }
    @Synchronized private fun watch(ctx: Context): Int {
        if (!watching) {
            ctx.applicationContext.contentResolver.registerContentObserver(
                ContactsContract.Contacts.CONTENT_URI, true,
                object : android.database.ContentObserver(null) {
                    override fun onChange(selfChange: Boolean) = invalidate()
                })
            watching = true
        }
        return generation
    }

    private fun lookupNumber(number: String): String =
        if (number.startsWith("+521")) PhoneNumbers.toE164(number, "MX") ?: number else number

    fun lookupMatch(context: Context, number: String, signal: android.os.CancellationSignal): Caller {
        val version = runCatching { watch(context) }.getOrNull()
        val now = android.os.SystemClock.elapsedRealtime()
        val privateMode = context.getSharedPreferences("callguard_policy",0).getBoolean("private_mode", false)
        if (version != null && !privateMode) cache.get(number)?.let { if (now - it.first in 0..15000L) return it.second }
        val lookup = lookupNumber(number)
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(lookup))
        val cursor = context.contentResolver.query(
            uri, arrayOf(ContactsContract.PhoneLookup.STARRED, ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null, signal
        ) ?: throw IllegalStateException("Contacts provider returned no lookup cursor")
        return cursor.use {
            var name: String? = null
            val match = ContactMatch.read {
                if (!it.moveToNext()) null else {
                    val starred = it.getInt(0) == 1
                    if (name == null || starred) name = it.getString(1) ?: name
                    starred
                }
            }
            Caller(match, name).also { result ->
                synchronized(this) {
                    if (!privateMode && version == generation) cache.put(number, now to result)
                }
            }

        }
    }

    /** Returns the matching contact's display name without scanning the address book. */
    fun lookupDisplayName(context: Context, number: String, signal: android.os.CancellationSignal): String? {
        if (number.isBlank()) return null
        val lookupUri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(lookupNumber(number))
        )
        return runCatching {
            context.contentResolver.query(
                lookupUri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null, null, null, signal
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
