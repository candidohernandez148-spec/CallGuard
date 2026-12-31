package com.callguard.data

import android.content.Context
import com.callguard.BlockedCallNotifier
import com.callguard.CallPolicy
import com.callguard.GuardWidget
import com.callguard.Health
import com.callguard.HistoryCleanup
import com.callguard.NativeFilter
import com.callguard.Vault
import com.callguard.domain.settings.AppDiagnostics
import com.callguard.domain.settings.AppSettings
import com.callguard.domain.settings.AppTheme
import com.callguard.domain.settings.Profile
import com.callguard.domain.settings.SettingsRepository
import com.callguard.domain.settings.WindowRule
import com.callguard.domain.settings.scheduledProfile
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal class AndroidSettingsRepository(context: Context) : SettingsRepository {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("callguard_policy", 0)

    init { Health.version(app) }

    override suspend fun openStorage() = withContext(Dispatchers.IO) {
        runCatching { Vault.of(app).get("blocked_history") }.isSuccess
    }

    override fun diagnostics() = app.policyChanges { true }.map {
        AppDiagnostics(
            warnings = Health.warnings(app, CallPolicy(app)),
            reviewRequired = prefs.getBoolean("storage_recovered", false) || prefs.getBoolean("system_changed", false),
            latency = prefs.getLong("latency", -1),
            error = prefs.getString("errors", null)
        )
    }.flowOn(Dispatchers.IO)

    override fun markReviewed() {
        prefs.edit().remove("storage_recovered").remove("system_changed").apply()
    }

    override fun current(): AppSettings {
        val base = Profile.read(prefs.getString("profile", null))
        val windows = prefs.windows()
        val scheduled = windows.scheduledProfile(LocalDateTime.now())
        return AppSettings(
            profile = scheduled ?: base,
            baseProfile = base,
            scheduled = scheduled != null,
            profiles = prefs.profiles(),
            windows = windows,
            accent = prefs.getInt("accent", 0),
            theme = AppTheme.entries.find { it.name == prefs.getString("theme", "") } ?: AppTheme.AMOLED,
            lock = prefs.getBoolean("app_lock", false),
            days = prefs.getInt("retention", 0)
        )
    }

    override fun selectProfile(profile: Profile) = prefs.edit().putString("profile", profile.name).apply()

    override fun addProfile(profile: Profile) {
        val profiles = prefs.profiles().drop(Profile.entries.size) + profile
        prefs.edit().putString("custom_profiles", profiles.joinToString("\n") { it.name })
            .putString("profile", profile.name).apply()
    }

    override fun setWindows(rules: List<WindowRule>) =
        prefs.edit().putString("windows", rules.joinToString("\n") { it.encode() }).apply()

    override fun setTheme(theme: AppTheme) = prefs.edit().putString("theme", theme.name).apply()
    override fun setAccent(index: Int) = prefs.edit().putInt("accent", index).apply()
    override fun setRetention(days: Int) = prefs.edit().putInt("retention", days).apply()

    override fun setLock(enabled: Boolean) {
        prefs.edit().putBoolean("app_lock", enabled).apply()
        BlockedCallNotifier.clear(app)
        GuardWidget.refresh(app)
    }

    override fun scheduleCleanup() {
        HistoryCleanup.schedule(app, prefs.getInt("retention", 0) > 0 || prefs.getBoolean("automatic_copy", false))
    }

    override suspend fun pruneHistory() {
        withContext(Dispatchers.IO) { CallPolicy(app).pruneHistory() }
    }

    override suspend fun checkEngine() = withContext(Dispatchers.Default) {
        runCatching {
            NativeFilter().nativeShouldAllow("+529981234567", arrayOf("+529981234567"))
        }.getOrDefault(false)
    }
}
