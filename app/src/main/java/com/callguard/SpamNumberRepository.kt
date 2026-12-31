package com.callguard

import android.content.Context
import com.callguard.domain.PhoneNumbers

internal enum class SpamCategory(val label: String) {
    SCAM("Posible estafa o fraude"),
    IMPERSONATION("Suplantación de identidad"),
    TELEMARKETING("Ventas y publicidad"),
    ROBOCALL("Llamada automatizada"),
    DEBT_COLLECTION("Cobranza"),
    SURVEY("Encuestas y sondeos"),
    SILENT_CALL("Llamada silenciosa o abandonada"),
    HARASSMENT("Acoso o amenazas"),
    OTHER("Otro motivo no deseado")
}

internal enum class SpamReportSource { MANUAL, HISTORY }

internal data class ReportedSpamNumber(
    val number: String,
    val category: SpamCategory,
    val reportedAtMillis: Long = 0L,
    val source: SpamReportSource = SpamReportSource.MANUAL
)

/**
 * User-maintained spam reputation list. It stays in private app storage and is never synced.
 * E.164 values are indexed separately for constant-time membership checks on the call path.
 */
internal class SpamNumberRepository(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    fun getReportedNumbers(): List<ReportedSpamNumber> = synchronized(storageLock) {
        ensureCurrentSchema()
        readEntries().mapNotNull(SpamNumberRecordCodec::decode)
            .sortedWith(compareBy({ it.category.ordinal }, { it.number }))
    }

    fun addReportedNumber(
        number: String,
        category: SpamCategory,
        region: String?,
        source: SpamReportSource = SpamReportSource.MANUAL
    ): Boolean = synchronized(storageLock) {
        ensureCurrentSchema()
        val canonical = PhoneNumbers.toE164(number, region) ?: return@synchronized false
        val index = readSet(KEY_NUMBER_INDEX)
        if (canonical in index) return@synchronized false

        val now = System.currentTimeMillis().coerceAtLeast(1L)
        val entry = ReportedSpamNumber(canonical, category, now, source)
        val entries = readEntries().toMutableSet()
        entries.add(SpamNumberRecordCodec.encode(entry))
        val updatedIndex = index.toMutableSet().apply { add(canonical) }
        preferences.edit()
            .putStringSet(KEY_REPORTED_NUMBERS, entries)
            .putStringSet(KEY_NUMBER_INDEX, updatedIndex)
            .putInt(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION)
            .apply()
        true
    }

    fun updateCategory(entry: ReportedSpamNumber, category: SpamCategory): Boolean =
        synchronized(storageLock) {
            ensureCurrentSchema()
            val entries = readEntries().toMutableSet()
            val current = entries.mapNotNull(SpamNumberRecordCodec::decode)
                .firstOrNull { it.number == entry.number } ?: return@synchronized false
            if (current.category == category) return@synchronized true
            entries.removeAll { SpamNumberRecordCodec.decode(it)?.number == current.number }
            entries.add(SpamNumberRecordCodec.encode(current.copy(category = category)))
            preferences.edit().putStringSet(KEY_REPORTED_NUMBERS, entries).apply()
            true
        }

    fun removeReportedNumber(entry: ReportedSpamNumber) {
        synchronized(storageLock) {
            ensureCurrentSchema()
            val entries = readEntries().toMutableSet()
            entries.removeAll { SpamNumberRecordCodec.decode(it)?.number == entry.number }
            val index = readSet(KEY_NUMBER_INDEX).toMutableSet().apply { remove(entry.number) }
            preferences.edit()
                .putStringSet(KEY_REPORTED_NUMBERS, entries)
                .putStringSet(KEY_NUMBER_INDEX, index)
                .apply()
        }
    }

    fun isReportedSpam(number: String, region: String?): Boolean = synchronized(storageLock) {
        ensureCurrentSchema()
        val canonical = PhoneNumbers.toE164(number, region) ?: return@synchronized false
        runCatching {
            preferences.getStringSet(KEY_NUMBER_INDEX, emptySet()).orEmpty().contains(canonical)
        }.getOrDefault(false)
    }

    /** Upgrade v1 records once, retaining every valid report and ignoring malformed entries. */
    private fun ensureCurrentSchema() {
        if (runCatching { preferences.getInt(KEY_SCHEMA_VERSION, 0) }.getOrDefault(0) >= CURRENT_SCHEMA_VERSION) return
        val decoded = readEntries().mapNotNull(SpamNumberRecordCodec::decode)
            .distinctBy { it.number }
        val records = decoded.mapTo(mutableSetOf(), SpamNumberRecordCodec::encode)
        val index = decoded.mapTo(mutableSetOf()) { it.number }
        preferences.edit()
            .putStringSet(KEY_REPORTED_NUMBERS, records)
            .putStringSet(KEY_NUMBER_INDEX, index)
            .putInt(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION)
            .apply()
    }

    private fun readEntries(): Set<String> = readSet(KEY_REPORTED_NUMBERS)

    /** SharedPreferences returns a live set on some implementations; always take a defensive copy. */
    private fun readSet(key: String): Set<String> = runCatching {
        preferences.getStringSet(key, emptySet()).orEmpty().toSet()
    }.getOrDefault(emptySet())

    private companion object {
        const val PREFERENCES_NAME = "callguard_spam"
        const val KEY_REPORTED_NUMBERS = "reported_spam_numbers"
        const val KEY_NUMBER_INDEX = "reported_spam_e164_index"
        const val KEY_SCHEMA_VERSION = "spam_schema_version"
        const val CURRENT_SCHEMA_VERSION = 2
        val storageLock = Any()
    }
}
