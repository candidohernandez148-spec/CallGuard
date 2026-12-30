package com.callguard

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class CallGuardViewModel(app: Application) : AndroidViewModel(app) {
    var pendingFile by mutableStateOf<Pair<android.net.Uri,Boolean>?>(null)
    private val prefs = app.getSharedPreferences("callguard_policy", 0)
    var profile by mutableStateOf(prefs.activeProfile())
        private set
    var accent by mutableIntStateOf(prefs.getInt("accent",0))
        private set
    fun switchProfile(value: Profile) {
        prefs.edit().putString("profile",value.name).apply()
        profile = prefs.activeProfile()
    }
    fun setAccentColor(index: Int) {
        require(index in 0..3)
        accent = index
        prefs.edit().putInt("accent",index).apply()
    }
    var theme by mutableStateOf(AppTheme.entries.firstOrNull { it.name == prefs.getString("theme", "") } ?: AppTheme.AMOLED)
        private set
    var lock by mutableStateOf(prefs.getBoolean("app_lock", false))
        private set
    var days by mutableIntStateOf(prefs.getInt("retention", 0))
        private set
    var nativeReady by mutableStateOf<Boolean?>(null)
        private set

    init {
        Health.version(app)
        viewModelScope.launch {
            nativeReady = withContext(Dispatchers.Default) {
                runCatching { NativeFilter().nativeShouldAllow("+529981234567", arrayOf("+529981234567")) }.getOrDefault(false)
            }
        }
        cleanup()
    }

    fun reloadPreferences() {
        profile = prefs.activeProfile()
        accent = prefs.getInt("accent", 0)
        theme = AppTheme.entries.firstOrNull { it.name == prefs.getString("theme", "") } ?: AppTheme.AMOLED
    }

    fun select(value: AppTheme) {
        theme = value
        prefs.edit().putString("theme", value.name).apply()
    }

    fun changeLock(value: Boolean) {
        lock = value
        prefs.edit().putBoolean("app_lock", value).apply()
        BlockedCallNotifier.clear(getApplication())
        GuardWidget.refresh(getApplication())
    }

    fun retain(value: Int) {
        require(value in listOf(0, 7, 15, 30))
        days = value
        prefs.edit().putInt("retention", value).apply()
        cleanup()
    }

    fun cleanup() {
        val app = getApplication<Application>()
        HistoryCleanup.schedule(app, days > 0 || prefs.getBoolean("automatic_copy", false))
        if (days > 0) viewModelScope.launch(Dispatchers.IO) { runCatching { CallPolicy(app).pruneHistory() } }
    }
}
