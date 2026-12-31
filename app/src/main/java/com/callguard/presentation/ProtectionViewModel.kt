package com.callguard.presentation

import androidx.lifecycle.viewModelScope
import com.callguard.domain.PhoneNumbers
import com.callguard.domain.protection.NumberList
import com.callguard.domain.protection.NumberListRepository
import com.callguard.domain.protection.ProtectionChange
import com.callguard.domain.protection.ProtectionRepository
import com.callguard.domain.protection.ProtectionSettings
import com.callguard.domain.screening.ScreeningStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

internal class ProtectionViewModel(
    private val repository: ProtectionRepository,
    numbers: NumberListRepository
) : ObservingViewModel<ProtectionSettings>(
    // Keep controls mounted when returning from a system permission dialog. Number lists
    // and history use a separate, non-retaining sharing policy.
    repository.observe(), SharingStarted.WhileSubscribed()
) {
    val contactCount = repository.contactCount().stateIn(viewModelScope, whileVisible, 0)
    val allowed = NumberListModel(viewModelScope, numbers, NumberList.ALLOWED)
    val blocked = NumberListModel(viewModelScope, numbers, NumberList.BLOCKED)

    fun update(change: ProtectionChange) = repository.update(change)

    suspend fun permissionWarning(input: String, region: String?): String? {
        val number = PhoneNumbers.toE164(input, region) ?: return null
        return try {
            if (repository.hasPermissionFor(number)) {
                "La lista negra anulará un permiso existente."
            } else null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "No se pudieron comprobar los permisos del número."
        }
    }
}

internal fun ProtectionSettings.statusText(roleGranted: Boolean, contactsGranted: Boolean) = when {
    !roleGranted -> "Configuración pendiente"
    status == ScreeningStatus.DISABLED -> "Protección desactivada"
    status == ScreeningStatus.PAUSED -> "Protección pausada"
    status == ScreeningStatus.OUTSIDE_SCHEDULE -> "Fuera de horario"
    !contactsGranted && contactsRequired -> "Protección limitada"
    else -> "Protección activa"
}
