package com.callguard

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProtectionScreen() {
    val context = LocalContext.current
    val policy = remember { CallPolicy(context) }
    var mode by remember { mutableIntStateOf(policy.allowMode().ordinal) }
    var strictContacts by remember { mutableStateOf(policy.strictContacts()) }
    var repeated by remember { mutableStateOf(policy.repeatedAllowed()) }
    var allowRecent by remember { mutableStateOf(policy.recentCallbacksAllowed()) }
    var pausedUntil by remember { mutableStateOf(policy.pausedUntil()) }
    LaunchedEffect(pausedUntil) {
        val remaining = pausedUntil - System.currentTimeMillis()
        if (remaining > 0L) delay(remaining)
        if (pausedUntil > 0L && policy.pausedUntil() <= System.currentTimeMillis()) {
            pausedUntil = 0L
        }
    }
    val allowlist = remember { CallGuardPreferences(context) }
    var numberInput by remember { mutableStateOf("") }
    var numberInputError by remember { mutableStateOf<String?>(null) }
    var savedNumbers by remember { mutableStateOf(allowlist.getAllowedNumbers()) }

    DisposableEffect(context) {
        val prefs = context.getSharedPreferences("callguard_policy", 0)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "paused_until") pausedUntil = policy.pausedUntil()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PolicyGroup(title = "Quién puede llamarte", modifier = Modifier.fillMaxWidth()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    CallPolicy.AllowMode.CONTACTS.ordinal to "Contactos",
                    CallPolicy.AllowMode.SAVED_LIST.ordinal to "Mi lista",
                    CallPolicy.AllowMode.NOBODY.ordinal to "Nadie"
                ).forEach { (value, label) ->
                    FilterChip(
                        selected = mode == value,
                        onClick = {
                            mode = value
                            policy.setAllowMode(CallPolicy.AllowMode.values()[value])
                        },
                        label = { Text(label) }
                    )
                }
            }
            if (mode == CallPolicy.AllowMode.CONTACTS.ordinal) {
                PolicySwitchRow(
                    icon = Icons.Rounded.Contacts,
                    accent = AccentGreen,
                    title = "Solo contactos",
                    subtitle = "Sin Mi lista, repeticiones ni devoluciones",
                    checked = strictContacts,
                    onCheckedChange = { strictContacts = it; policy.setStrictContacts(it) }
                )
            }
            if (mode == CallPolicy.AllowMode.SAVED_LIST.ordinal) {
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
                            if (!PhoneNumbers.isValidPhoneNumber(numberInput, CountryCode.ownRegion(context))) {
                                numberInputError = "Introduce un número de teléfono válido"
                            } else if (allowlist.addAllowedNumber(numberInput)) {
                                savedNumbers = allowlist.getAllowedNumbers()
                                numberInput = ""
                                numberInputError = null
                            } else {
                                numberInputError = "Este número ya está en tu lista"
                            }
                        },
                        enabled = numberInput.any(Char::isDigit)
                    ) { Text("Añadir") }
                }
                savedNumbers.forEach { saved ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(PhoneNumbers.displayFormat(saved).masked(policy.mask()), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(onClick = {
                            allowlist.removeAllowedNumber(saved)
                            savedNumbers = allowlist.getAllowedNumbers()
                        }) { Text("Quitar") }
                    }
                }
            }
        }
        if (CallDecision.exceptionsEnabled(CallPolicy.AllowMode.values()[mode], strictContacts)) PolicyGroup(title = "Excepciones", modifier = Modifier.fillMaxWidth()) {
            PolicySwitchRow(
                icon = Icons.Rounded.Replay,
                accent = AccentGreen,
                title = "Llamadas repetidas",
                subtitle = "Permitir si vuelve a llamar en 3 min",
                checked = repeated,
                enabled = mode != CallPolicy.AllowMode.NOBODY.ordinal,
                onCheckedChange = { repeated = it; policy.setRepeatedAllowed(it) }
            )
            PolicyDivider()
            PolicySwitchRow(
                icon = Icons.AutoMirrored.Rounded.CallMade,
                accent = AccentBlue,
                title = "Devoluciones",
                subtitle = "Números que marcaste en los últimos 7 días",
                checked = allowRecent,
                enabled = mode != CallPolicy.AllowMode.NOBODY.ordinal,
                onCheckedChange = { allowRecent = it; policy.setRecentCallbacksAllowed(it) }
            )
        }
        PolicyGroup(title = "Pausa temporal", modifier = Modifier.fillMaxWidth()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60, 120).forEach { minutes ->
                    OutlinedButton(
                        onClick = {
                            policy.pauseForMinutes(minutes)
                            pausedUntil = policy.pausedUntil()
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) { Text(if (minutes == 120) "2 h" else if (minutes == 60) "1 h" else "30 min") }
                }
            }
            if (pausedUntil > System.currentTimeMillis()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PauseCircle, contentDescription = null, tint = AccentOrange)
                    Spacer(Modifier.size(8.dp))
                    Text(
                        "Pausada hasta " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(pausedUntil)),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = { policy.resume(); pausedUntil = 0L }) { Text("Reanudar") }
                }
            }
        }
    }
}
