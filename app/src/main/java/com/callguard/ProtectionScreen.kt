package com.callguard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.callguard.domain.PhoneNumbers
import com.callguard.domain.protection.ProtectionChange
import com.callguard.domain.protection.ProtectionSettings
import com.callguard.domain.screening.AllowMode
import com.callguard.presentation.ProtectionViewModel
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProtectionScreen(state: ProtectionSettings, vm: ProtectionViewModel) {
    val mode = state.mode
    val pausedUntil = state.pausedUntil
    val saved = rememberNumberList(vm.allowed)
    var numberInput by remember { mutableStateOf("") }
    var numberInputError by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PolicyGroup(title = "¿Quién puede llamarte?", modifier = Modifier.fillMaxWidth()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    AllowMode.CONTACTS to "Contactos",
                    AllowMode.SAVED_LIST to "Mi lista",
                    AllowMode.NOBODY to "Nadie"
                ).forEach { (value, label) ->
                    FilterChip(
                        selected = mode == value,
                        onClick = { vm.update(ProtectionChange.Mode(value)) },
                        label = { Text(label) }
                    )
                }
            }
            if (mode == AllowMode.CONTACTS) {
                PolicySwitchRow(
                    icon = Icons.Rounded.Contacts,
                    accent = AccentGreen,
                    title = "Solo contactos",
                    subtitle = "Sin Mi lista, repeticiones ni devoluciones",
                    checked = state.strictContacts,
                    onCheckedChange = { vm.update(ProtectionChange.Strict(it)) }
                )
            }
            if (mode == AllowMode.SAVED_LIST) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                NumberEntry { inputModifier ->
                    OutlinedTextField(
                        value = numberInput,
                        onValueChange = {
                            numberInput = it
                            numberInputError = null
                        },
                        label = { Text("Número") },
                        modifier = inputModifier,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true,
                        isError = numberInputError != null,
                        supportingText = numberInputError?.let { error -> { Text(error) } },
                        shape = RoundedCornerShape(15.dp)
                    )
                    Button(
                        onClick = {
                            if (!PhoneNumbers.isValidPhoneNumber(numberInput, state.region)) {
                                numberInputError = "Número no válido"
                            } else {
                                val input = numberInput
                                saved.change(input, true) {
                                    if (input == numberInput) numberInput = ""
                                    numberInputError = null
                                }
                            }
                        },
                        enabled = !saved.busy && numberInput.any(Char::isDigit)
                    ) { Text("Añadir") }
                }
                saved.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                NumberPage(saved, state.masked)
            }
        }
        if (state.exceptionsEnabled) PolicyGroup(title = "Excepciones", modifier = Modifier.fillMaxWidth()) {
            PolicySwitchRow(
                icon = Icons.Rounded.Replay,
                accent = AccentGreen,
                title = "Llamadas repetidas",
                subtitle = "Si vuelve a llamar en 3 min",
                checked = state.repeated,
                enabled = mode != AllowMode.NOBODY,
                onCheckedChange = { vm.update(ProtectionChange.Repeated(it)) }
            )
            PolicyDivider()
            PolicySwitchRow(
                icon = Icons.AutoMirrored.Rounded.CallMade,
                accent = AccentBlue,
                title = "Devoluciones",
                subtitle = "Si llamaste en los últimos 7 días",
                checked = state.allowRecent,
                enabled = mode != AllowMode.NOBODY,
                onCheckedChange = { vm.update(ProtectionChange.Recent(it)) }
            )
        }
        PolicyGroup(title = "Pausar filtro", modifier = Modifier.fillMaxWidth()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60, 120).forEach { minutes ->
                    OutlinedButton(
                        onClick = { vm.update(ProtectionChange.Pause(minutes)) },
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) { Text(if (minutes == 120) "2 h" else if (minutes == 60) "1 h" else "30 min") }
                }
            }
            if (pausedUntil > 0L) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PauseCircle, contentDescription = null, tint = AccentOrange)
                    Spacer(Modifier.size(8.dp))
                    Text(
                        "Pausada hasta " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(pausedUntil)),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = { vm.update(ProtectionChange.Resume) }) { Text("Reanudar") }
                }
            }
        }
    }
}
