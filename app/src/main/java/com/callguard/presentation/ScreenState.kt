package com.callguard.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

internal data class ScreenState<T>(val data: T? = null, val failed: Boolean = false)

// Stop observers and drop sensitive data when the last visible screen goes away.
internal val whileVisible = SharingStarted.WhileSubscribed(replayExpirationMillis = 0)

internal abstract class ObservingViewModel<T>(
    source: Flow<T>,
    sharing: SharingStarted = whileVisible
) : ViewModel() {
    private val attempts = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState = attempts.flatMapLatest {
        source.map { ScreenState(it) }
            .catch { emit(ScreenState(failed = true)) }
    }.stateIn(viewModelScope, sharing, ScreenState())

    fun retry() { attempts.value++ }
}
