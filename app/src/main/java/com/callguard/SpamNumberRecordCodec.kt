package com.callguard

import com.callguard.domain.PhoneNumbers

/** Pure versioned storage codec for private spam reports; malformed and legacy data are handled safely. */
internal object SpamNumberRecordCodec {
    fun encode(entry: ReportedSpamNumber): String =
        listOf("v2", entry.category.name, entry.reportedAtMillis.toString(), entry.source.name, entry.number)
            .joinToString("|")

    fun decode(value: String): ReportedSpamNumber? {
        val parts = value.split('|', limit = 5)
        if (parts.firstOrNull() == "v1" && parts.size == 3) {
            val category = runCatching { SpamCategory.valueOf(parts[1]) }.getOrNull() ?: return null
            val number = canonicalE164(parts[2]) ?: return null
            // Legacy entries predate report timestamps and source tracking.
            return ReportedSpamNumber(number, category, 0L, SpamReportSource.MANUAL)
        }
        if (parts.firstOrNull() != "v2" || parts.size != 5) return null
        val category = runCatching { SpamCategory.valueOf(parts[1]) }.getOrNull() ?: return null
        // v1 reports were migrated with 0 to represent an unknown time.
        val timestamp = parts[2].toLongOrNull()?.takeIf { it >= 0L } ?: return null
        val source = runCatching { SpamReportSource.valueOf(parts[3]) }.getOrNull() ?: return null
        val number = canonicalE164(parts[4]) ?: return null
        return ReportedSpamNumber(number, category, timestamp, source)
    }

    fun canonicalE164(number: String): String? {
        if (!number.startsWith("+")) return null
        return PhoneNumbers.toE164(number)?.takeIf { it == number }
    }
}
