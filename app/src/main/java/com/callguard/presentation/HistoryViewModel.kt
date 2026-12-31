package com.callguard.presentation

import androidx.lifecycle.viewModelScope
import com.callguard.domain.history.CallHistoryEntry
import com.callguard.domain.history.HistoryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class HistoryViewModel(private val repository: HistoryRepository) :
    ObservingViewModel<List<CallHistoryEntry>>(repository.observe()) {

    private val message = MutableStateFlow<String?>(null)
    val feedback = message.asStateFlow()

    fun delete(entries: Set<CallHistoryEntry>) = write("Selección eliminada") { repository.delete(entries) }
    fun clear() = write(null) { repository.clear() }
    fun allowHour(number: String) = write("Permiso temporal guardado") { repository.allowHour(number) }
    fun dismissFeedback() { message.value = null }

    private fun write(success: String?, action: suspend () -> Unit) {
        viewModelScope.launch {
            message.value = try {
                action()
                success
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "No se pudo guardar el cambio"
            }
        }
    }
}
