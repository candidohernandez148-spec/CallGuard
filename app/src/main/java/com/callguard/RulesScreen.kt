package com.callguard

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.callguard.domain.PhoneNumbers
import com.callguard.domain.protection.ProtectionChange
import com.callguard.domain.protection.ProtectionSettings
import com.callguard.presentation.ProtectionViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RulesScreen(state: ProtectionSettings, vm: ProtectionViewModel) {
    val context = LocalContext.current
    val (scheduled, startMinute, endMinute) = state.schedule
    val region = state.region
    var canNotify by remember { mutableStateOf(BlockedCallNotifier.canNotify(context)) }
    val permissionPrefs = remember {
        context.getSharedPreferences("callguard_permission_prompts", android.content.Context.MODE_PRIVATE)
    }
    var notificationPromptAttempted by remember {
        mutableStateOf(permissionPrefs.getBoolean("notification_prompt_attempted", false))
    }
    val denied = rememberNumberList(vm.blocked)
    var blockedInput by remember { mutableStateOf("") }
    var blockedInputError by remember { mutableStateOf<String?>(null) }
    val blockedNumbers = denied.rows

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationPromptAttempted = true
        permissionPrefs.edit().putBoolean("notification_prompt_attempted", true).apply()
        canNotify = BlockedCallNotifier.canNotify(context)
        vm.update(ProtectionChange.Notify(granted))
    }


    androidx.lifecycle.compose.LifecycleResumeEffect(context) {
        canNotify = BlockedCallNotifier.canNotify(context)
        onPauseOrDispose {}
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PolicyGroup(title = "Lista negra", modifier = Modifier.fillMaxWidth()) {
            Text(
                "También bloquea a tus contactos.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            NumberEntry { inputModifier ->
                OutlinedTextField(
                    value = blockedInput,
                    onValueChange = { blockedInput = it; blockedInputError = null },
                    label = { Text("Número") },
                    modifier = inputModifier,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true,
                    isError = blockedInputError != null,
                    supportingText = blockedInputError?.let { error -> { Text(error) } },
                    shape = RoundedCornerShape(15.dp)
                )
                Button(
                    onClick = {
                        if (!PhoneNumbers.isValidPhoneNumber(blockedInput, region)) {
                            blockedInputError = "Introduce un número válido"
                        } else {
                            val input = blockedInput
                            denied.change(input, true) {
                                if (input == blockedInput) blockedInput = ""
                                blockedInputError = null
                            }
                        }
                    },
                    enabled = !denied.busy && blockedInput.any(Char::isDigit)
                ) { Text("Añadir") }
            }
            var warning by remember(blockedInput, region) { mutableStateOf<String?>(null) }
            LaunchedEffect(blockedInput, region) {
                warning = vm.permissionWarning(blockedInput, region)
            }
            warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            var expanded by remember { mutableStateOf(false) }
            if (blockedNumbers.isNotEmpty()) {
                androidx.compose.material3.TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Ocultar lista" else "Ver lista (" + blockedNumbers.size + ")")
                }
            }
            denied.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (expanded) NumberPage(denied, state.masked)
            if (denied.loaded && blockedNumbers.isEmpty()) {
                Text("Lista vacía.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        PolicyGroup(title = "Protección avanzada", modifier = Modifier.fillMaxWidth()) {
            PolicySwitchRow(
                icon = Icons.Rounded.Contacts,
                accent = AccentGreen,
                title = "Solo favoritos",
                subtitle = if (state.favoritesOnly && context.checkSelfPermission(Manifest.permission.READ_CONTACTS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED)
                    "Sin acceso a contactos también se bloquean las devoluciones."
                    else null,
                checked = state.favoritesOnly,
                onCheckedChange = { vm.update(ProtectionChange.Favorites(it)) }
            )
            PolicyDivider()
            PolicySwitchRow(
                icon = Icons.Rounded.Public,
                accent = AccentOrange,
                title = "Bloquear llamadas del extranjero",
                subtitle = if (region == null) "No se detectó tu país" else "Solo desconocidos. Tu país: $region",
                checked = state.blockForeign,
                enabled = region != null,
                onCheckedChange = { vm.update(ProtectionChange.Foreign(it)) }
            )
            PolicyDivider()
            PolicySwitchRow(
                icon = Icons.AutoMirrored.Rounded.VolumeOff,
                accent = AccentPurple,
                title = "Silenciar bloqueadas",
                subtitle = "Se muestran sin sonar",
                checked = state.silenceBlocked,
                onCheckedChange = { vm.update(ProtectionChange.Silence(it)) }
            )
            PolicyDivider()
            PolicySwitchRow(
                icon = Icons.Rounded.NotificationsNone,
                accent = AccentPink,
                title = "Avisos de bloqueo",
                subtitle = if (!canNotify && (notificationPromptAttempted || state.notifyBlocked))
                    "Actívalos en Ajustes" else null,
                checked = state.notifyBlocked && canNotify,
                onCheckedChange = { value ->
                    if (!value) {
                        vm.update(ProtectionChange.Notify(false))
                    } else if (Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        if (!notificationPromptAttempted) {
                            permissionPrefs.edit().putBoolean("notification_prompt_attempted", true).apply()
                            notificationPromptAttempted = true
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                }
                            )
                        }
                    } else if (!canNotify) {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        })
                    } else {
                        vm.update(ProtectionChange.Notify(true))
                    }
                }
            )
        }
        ExtraControls()
        Fold("Horario") {
            PolicySwitchRow(
                icon = Icons.Rounded.Schedule,
                accent = AccentBlue,
                title = "Programar protección",
                subtitle = if (scheduled) null else "Todo el día",
                checked = scheduled,
                onCheckedChange = { vm.update(ProtectionChange.Hours(state.schedule.copy(enabled = it))) }
            )
            if (scheduled) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            TimePickerDialog(context, { _, hour, minute ->
                                vm.update(ProtectionChange.Hours(state.schedule.copy(start = hour * 60 + minute)))
                            }, startMinute / 60, startMinute % 60, true).show()
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) { Text("Desde %02d:%02d".format(startMinute / 60, startMinute % 60)) }
                    OutlinedButton(
                        onClick = {
                            TimePickerDialog(context, { _, hour, minute ->
                                vm.update(ProtectionChange.Hours(state.schedule.copy(end = hour * 60 + minute)))
                            }, endMinute / 60, endMinute % 60, true).show()
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) { Text("Hasta %02d:%02d".format(endMinute / 60, endMinute % 60)) }
                }
            }
        }
    }
}
