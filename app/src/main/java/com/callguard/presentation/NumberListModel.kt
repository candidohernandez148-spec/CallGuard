package com.callguard.presentation

import com.callguard.domain.protection.NumberList
import com.callguard.domain.protection.NumberListRepository
import com.callguard.domain.protection.NumberRows
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

internal data class NumberListUiState(
    val numbers: NumberRows? = null,
    val busy: Boolean = false,
    val error: String? = null
)

internal class NumberListModel(
    scope: CoroutineScope,
    private val repository: NumberListRepository,
    private val list: NumberList
) {
    private val busy = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)
    private val numbers = repository.observe(list).map { NumberListUiState(it) }
        .catch { emit(NumberListUiState(error = "No se pudo leer la lista.")) }

    val uiState = combine(numbers, busy, error) { data, writing, failure ->
        data.copy(busy = writing, error = failure ?: data.error)
    }.stateIn(scope, whileVisible, NumberListUiState())

    suspend fun change(number: String, add: Boolean): Boolean {
        if (!busy.compareAndSet(false, true)) return false
        error.value = null
        return try {
            if (add && !repository.add(list, number)) {
                error.value = "Número inválido o ya registrado"
                false
            } else {
                if (!add) repository.remove(list, number)
                true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error.value = "No se pudo guardar la lista. Vuelve a intentarlo."
            false
        } finally {
            busy.value = false
        }
    }
}
