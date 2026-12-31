package com.callguard.domain.settings

import kotlinx.coroutines.flow.Flow

internal data class AppDiagnostics(
    val warnings: List<String> = emptyList(),
    val reviewRequired: Boolean = false,
    val latency: Long = -1,
    val error: String? = null
)

internal data class AppSettings(
    val profile: Profile,
    val baseProfile: Profile,
    val scheduled: Boolean,
    val profiles: List<Profile>,
    val windows: List<WindowRule>,
    val accent: Int,
    val theme: AppTheme,
    val lock: Boolean,
    val days: Int
)

internal interface SettingsRepository {
    suspend fun openStorage(): Boolean
    fun diagnostics(): Flow<AppDiagnostics>
    fun markReviewed()
    fun current(): AppSettings
    fun selectProfile(profile: Profile)
    fun addProfile(profile: Profile)
    fun setWindows(rules: List<WindowRule>)
    fun setTheme(theme: AppTheme)
    fun setAccent(index: Int)
    fun setLock(enabled: Boolean)
    fun setRetention(days: Int)
    fun scheduleCleanup()
    suspend fun pruneHistory()
    suspend fun checkEngine(): Boolean
}
