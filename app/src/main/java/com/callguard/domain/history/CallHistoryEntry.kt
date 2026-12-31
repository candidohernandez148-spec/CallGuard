package com.callguard.domain.history

import com.callguard.domain.PhoneNumbers

/** One locally stored filtered-call record. */
internal data class BlockedCallEntry(
    val timestamp: Long,
    val displayName: String?,
    val phoneNumber: String,
    val silenced: Boolean
)

internal enum class CallHistoryDirection { INCOMING, OUTGOING }
internal enum class CallHistoryOutcome { INCOMING_DETECTED, OUTGOING_DETECTED, ALLOWED, BLOCKED, SILENCED, PLACED }

internal data class CallHistoryEntry(
    val timestamp: Long,
    val displayName: String?,
    val phoneNumber: String,
    val direction: CallHistoryDirection,
    val outcome: CallHistoryOutcome,
    val reason: String = "",
    // Null for old entries without sufficient information to select a country.
    val canonicalNumber: String? = null,
    val fromStorage: Boolean = false
) {
    fun identity(region: String?): String? =
        canonicalNumber ?: PhoneNumbers.toE164(phoneNumber, if (fromStorage) null else region)
}
