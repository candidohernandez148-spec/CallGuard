package com.callguard.domain.protection

import com.callguard.domain.screening.AllowMode
import com.callguard.domain.screening.CallDecision
import com.callguard.domain.screening.ScreeningStatus
import kotlinx.coroutines.flow.Flow

internal data class ProtectionSchedule(val enabled: Boolean, val start: Int, val end: Int)

internal data class ProtectionSettings(
    val status: ScreeningStatus,
    val mode: AllowMode,
    val strictContacts: Boolean,
    val repeated: Boolean,
    val allowRecent: Boolean,
    val pausedUntil: Long,
    val schedule: ProtectionSchedule,
    val blockForeign: Boolean,
    val favoritesOnly: Boolean,
    val silenceBlocked: Boolean,
    val notifyBlocked: Boolean,
    val contactsRequired: Boolean,
    val blockedToday: Int,
    val region: String?,
    val masked: Boolean,
    val privateMode: Boolean,
    val photos: Boolean
) {
    val enabled get() = status != ScreeningStatus.DISABLED
    val exceptionsEnabled get() = CallDecision.exceptionsEnabled(mode, strictContacts)
}

/** Write just the field the user edited. Other controls and the widget may change concurrently. */
internal sealed interface ProtectionChange {
    data class Enable(val value: Boolean) : ProtectionChange
    data class Mode(val value: AllowMode) : ProtectionChange
    data class Strict(val value: Boolean) : ProtectionChange
    data class Repeated(val value: Boolean) : ProtectionChange
    data class Recent(val value: Boolean) : ProtectionChange
    data class Pause(val minutes: Int) : ProtectionChange
    data object Resume : ProtectionChange
    data class Hours(val value: ProtectionSchedule) : ProtectionChange
    data class Foreign(val value: Boolean) : ProtectionChange
    data class Favorites(val value: Boolean) : ProtectionChange
    data class Silence(val value: Boolean) : ProtectionChange
    data class Notify(val value: Boolean) : ProtectionChange
}

internal interface ProtectionRepository {
    fun observe(): Flow<ProtectionSettings>
    fun contactCount(): Flow<Int>
    fun update(change: ProtectionChange)
    suspend fun hasPermissionFor(canonicalNumber: String): Boolean
}
