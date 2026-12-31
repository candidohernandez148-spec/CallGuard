package com.callguard.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.callguard.domain.settings.AppDiagnostics
import com.callguard.domain.settings.AppTheme
import com.callguard.domain.settings.Profile
import com.callguard.domain.settings.SettingsRepository
import com.callguard.domain.settings.WindowRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal data class PendingFile(val uri: String, val importing: Boolean)

internal class CallGuardViewModel(private val repository: SettingsRepository) : ViewModel() {
    private val settings = MutableStateFlow(repository.current())
    val uiState = settings.asStateFlow()
    private val engine = MutableStateFlow<Boolean?>(null)
    val nativeReady = engine.asStateFlow()
    val diagnostics = repository.diagnostics()
        .catch { emit(AppDiagnostics(error = "No se pudo leer el diagnóstico.")) }
        .stateIn(viewModelScope, whileVisible, AppDiagnostics())
    private val file = MutableStateFlow<PendingFile?>(null)
    val pendingFile = file.asStateFlow()

    init {
        viewModelScope.launch { engine.value = repository.checkEngine() }
        cleanup()
    }

    suspend fun openStorage(): Boolean {
        val ready = repository.openStorage()
        if (ready) reloadPreferences()
        return ready
    }

    fun markReviewed() = repository.markReviewed()

    fun selectFile(uri: String?, importing: Boolean = false) {
        file.value = uri?.let { PendingFile(it, importing) }
    }

    fun reloadPreferences() { settings.value = repository.current() }

    fun switchProfile(value: Profile) {
        repository.selectProfile(value)
        reloadPreferences()
    }

    fun createProfile(label: String): Profile {
        val profile = Profile.custom(label.trim())
        repository.addProfile(profile)
        reloadPreferences()
        return profile
    }

    fun setWindows(rules: List<WindowRule>) {
        repository.setWindows(rules)
        reloadPreferences()
    }

    fun setAccentColor(index: Int) {
        require(index in 0..3)
        repository.setAccent(index)
        reloadPreferences()
    }

    fun select(value: AppTheme) {
        repository.setTheme(value)
        reloadPreferences()
    }

    fun changeLock(value: Boolean) {
        repository.setLock(value)
        reloadPreferences()
    }

    fun retain(value: Int) {
        require(value in listOf(0, 7, 15, 30))
        repository.setRetention(value)
        reloadPreferences()
        cleanup()
    }

    private fun cleanup() {
        repository.scheduleCleanup()
        if (settings.value.days > 0) viewModelScope.launch {
            try {
                repository.pruneHistory()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Scheduled cleanup retries if the vault is unavailable during startup.
            }
        }
    }
}
