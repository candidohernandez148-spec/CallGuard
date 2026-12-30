package com.callguard

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.provider.Settings
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RulesScreen() {
    val context = LocalContext.current
    val policy = remember { CallPolicy(context) }
    var scheduled by remember { mutableStateOf(policy.isScheduleEnabled()) }
    var blockForeign by remember { mutableStateOf(policy.blockForeignEnabled()) }
    var silenceBlocked by remember { mutableStateOf(policy.silenceBlockedEnabled()) }
    var canNotify by remember { mutableStateOf(BlockedCallNotifier.canNotify(context)) }
    var notifyBlocked by remember { mutableStateOf(policy.notificationsEnabled()) }
    val permissionPrefs = remember {
        context.getSharedPreferences("callguard_permission_prompts", android.content.Context.MODE_PRIVATE)
    }
    var notificationPromptAttempted by remember {
        mutableStateOf(permissionPrefs.getBoolean("notification_prompt_attempted", false))
    }
    var startMinute by remember { mutableIntStateOf(policy.scheduleStart()) }
    var endMinute by remember { mutableIntStateOf(policy.scheduleEnd()) }
    val denied = rememberNumberList(true, policy.ownRegion)
    val regionForInput = policy.ownRegion
    var blockedInput by remember { mutableStateOf("") }
    var blockedInputError by remember { mutableStateOf<String?>(null) }
    val blockedNumbers = denied.rows
    var favoritesOnly by remember { mutableStateOf(policy.favoritesOnlyEnabled()) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationPromptAttempted = true
        permissionPrefs.edit().putBoolean("notification_prompt_attempted", true).apply()
        canNotify = BlockedCallNotifier.canNotify(context)
        notifyBlocked = granted
        policy.setNotificationsEnabled(granted)
    }


    androidx.lifecycle.compose.LifecycleResumeEffect(context) {
        canNotify = BlockedCallNotifier.canNotify(context)
        onPauseOrDispose {}
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PolicyGroup(title = "Lista negra", modifier = Modifier.fillMaxWidth()) {
            Text(
                "Tiene prioridad sobre tus contactos.",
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
                        if (!PhoneNumbers.isValidPhoneNumber(blockedInput, regionForInput)) {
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
            PhoneNumbers.toE164(blockedInput, regionForInput)?.let { n ->
                val vault = Vault.of(context)
                if (n in vault.get("allowed_numbers") || n in vault.get("emergency") ||
                    AdvancedRules(context).temporary().any { it.startsWith("$n|") })
                    Text("La lista negra anulará un permiso existente.", color = MaterialTheme.colorScheme.error)
            }
            var expanded by remember { mutableStateOf(false) }
            if (blockedNumbers.isNotEmpty()) {
                androidx.compose.material3.TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Ocultar lista" else "Ver lista (" + blockedNumbers.size + ")")
                }
            }
            denied.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (expanded) NumberPage(denied, policy.mask())
            if (denied.loaded && blockedNumbers.isEmpty()) {
                Text("Todavía no tienes números bloqueados manualmente.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        PolicyGroup(title = "Protección avanzada", modifier = Modifier.fillMaxWidth()) {
            var region by remember { mutableStateOf(CountryCode.ownRegion(context)) }
            DisposableEffect(context) {
                val owner = context as? LifecycleOwner
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) region = CountryCode.ownRegion(context)
                }
                owner?.lifecycle?.addObserver(observer)
                onDispose { owner?.lifecycle?.removeObserver(observer) }
            }
            PolicySwitchRow(
                icon = Icons.Rounded.Contacts,
                accent = AccentGreen,
                title = "Solo favoritos",
                subtitle = if (favoritesOnly && context.checkSelfPermission(Manifest.permission.READ_CONTACTS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED)
                    "Sin contactos no se pueden verificar favoritos. Se bloquean también las devoluciones."
                    else "Bloquear números que no estén marcados como favoritos",
                checked = favoritesOnly,
                onCheckedChange = {
                    favoritesOnly = it
                    policy.setFavoritesOnlyEnabled(it)
                }
            )
            PolicyDivider()
            PolicySwitchRow(
                icon = Icons.Rounded.Public,
                accent = AccentOrange,
                title = "Números internacionales",
                subtitle = if (region == null) "País de SIM/red no detectado" else "Bloquear números de otros países · $region",
                checked = blockForeign,
                enabled = region != null,
                onCheckedChange = { blockForeign = it; policy.setBlockForeignEnabled(it) }
            )
            PolicyDivider()
            PolicySwitchRow(
                icon = Icons.AutoMirrored.Rounded.VolumeOff,
                accent = AccentPurple,
                title = "Silenciar bloqueadas",
                subtitle = "La llamada sigue apareciendo",
                checked = silenceBlocked,
                onCheckedChange = { silenceBlocked = it; policy.setSilenceBlockedEnabled(it) }
            )
            PolicyDivider()
            PolicySwitchRow(
                icon = Icons.Rounded.NotificationsNone,
                accent = AccentPink,
                title = "Avisos de bloqueo",
                subtitle = if (!canNotify && (notificationPromptAttempted || notifyBlocked))
                    "Avisos desactivados · abrir Ajustes" else "Notificación local",
                checked = notifyBlocked && canNotify,
                onCheckedChange = { value ->
                    if (!value) {
                        notifyBlocked = false
                        policy.setNotificationsEnabled(false)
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
                        notifyBlocked = true
                        policy.setNotificationsEnabled(true)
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
                subtitle = if (scheduled) "Activa dentro del horario" else "Todo el día",
                checked = scheduled,
                onCheckedChange = {
                    scheduled = it
                    policy.setSchedule(it, startMinute, endMinute)
                }
            )
            if (scheduled) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            TimePickerDialog(context, { _, hour, minute ->
                                startMinute = hour * 60 + minute
                                policy.setSchedule(true, startMinute, endMinute)
                            }, startMinute / 60, startMinute % 60, true).show()
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) { Text("Desde %02d:%02d".format(startMinute / 60, startMinute % 60)) }
                    OutlinedButton(
                        onClick = {
                            TimePickerDialog(context, { _, hour, minute ->
                                endMinute = hour * 60 + minute
                                policy.setSchedule(true, startMinute, endMinute)
                            }, endMinute / 60, endMinute % 60, true).show()
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) { Text("Hasta %02d:%02d".format(endMinute / 60, endMinute % 60)) }
                }
            }
        }
    }
}
