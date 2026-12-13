package com.callguard

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.provider.Settings
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallMade
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PhoneDisabled
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay

private val AccentGreen = Color(0xFF67C99A)
private val AccentBlue = Color(0xFF5798F2)
private val AccentOrange = Color(0xFFE9A04B)
private val AccentPurple = Color(0xFFAB83E8)
private val AccentPink = Color(0xFFE17BA5)

internal enum class CallGuardSection { PROTECTION, RULES, ACTIVITY }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CallPolicyControls(section: CallGuardSection) {
    val context = LocalContext.current
    val policy = remember { CallPolicy(context) }
    var mode by remember { mutableIntStateOf(policy.allowMode().ordinal) }
    var scheduled by remember { mutableStateOf(policy.isScheduleEnabled()) }
    var strictContacts by remember { mutableStateOf(policy.strictContacts()) }
    var repeated by remember { mutableStateOf(policy.repeatedAllowed()) }
    var allowRecent by remember { mutableStateOf(policy.recentCallbacksAllowed()) }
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
    var pausedUntil by remember { mutableStateOf(policy.pausedUntil()) }
    var historyEntries by remember { mutableStateOf(policy.callHistory()) }

    LaunchedEffect(pausedUntil) {
        val remaining = pausedUntil - System.currentTimeMillis()
        if (remaining > 0L) delay(remaining)
        if (pausedUntil > 0L && policy.pausedUntil() <= System.currentTimeMillis()) {
            pausedUntil = 0L
        }
    }

    DisposableEffect(context, policy) {
        val preferences = context.getSharedPreferences("callguard_policy", android.content.Context.MODE_PRIVATE)
        val refreshHistory = { historyEntries = policy.callHistory() }
        val preferencesListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "call_history") refreshHistory()
            if (key == "paused_until") pausedUntil = policy.pausedUntil()
        }
        val owner = context as? LifecycleOwner
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canNotify = BlockedCallNotifier.canNotify(context)
                refreshHistory()
                pausedUntil = policy.pausedUntil()
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(preferencesListener)
        owner?.lifecycle?.addObserver(lifecycleObserver)
        refreshHistory()
        onDispose {
            preferences.unregisterOnSharedPreferenceChangeListener(preferencesListener)
            owner?.lifecycle?.removeObserver(lifecycleObserver)
        }
    }
    var startMinute by remember { mutableIntStateOf(policy.scheduleStart()) }
    var endMinute by remember { mutableIntStateOf(policy.scheduleEnd()) }
    val allowlist = remember { CallGuardPreferences(context) }
    var numberInput by remember { mutableStateOf("") }
    var numberInputError by remember { mutableStateOf<String?>(null) }
    var savedNumbers by remember { mutableStateOf(allowlist.getAllowedNumbers()) }
    var blockedInput by remember { mutableStateOf("") }
    var blockedInputError by remember { mutableStateOf<String?>(null) }
    var blockedNumbers by remember { mutableStateOf(allowlist.getBlockedNumbers()) }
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

    BoxWithConstraints {
        val moduleWidth = maxWidth
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (section == CallGuardSection.PROTECTION) PolicyModule(title = "PROTECCIÓN", width = moduleWidth) {
PolicyGroup(title = "Quién puede llamarte", modifier = Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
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
                        label = { Text(label, maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (mode == CallPolicy.AllowMode.CONTACTS.ordinal) {
                PolicySwitchRow(
                    icon = Icons.Rounded.Contacts,
                    accent = AccentGreen,
                    title = "Solo contactos",
                    subtitle = "Ignorar Mi lista, llamadas repetidas y devoluciones",
                    checked = strictContacts,
                    onCheckedChange = { strictContacts = it; policy.setStrictContacts(it) }
                )
            }
            if (mode == CallPolicy.AllowMode.SAVED_LIST.ordinal) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = numberInput,
                        onValueChange = {
                            numberInput = it
                            numberInputError = null
                        },
                        label = { Text("Número") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        isError = numberInputError != null,
                        supportingText = { numberInputError?.let { Text(it) } },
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
                        Text(PhoneNumbers.displayFormat(saved), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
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
                icon = Icons.Rounded.CallMade,
                accent = AccentBlue,
                title = "Devoluciones",
                subtitle = "Permitir llamadas de los últimos 7 días",
                checked = allowRecent,
                enabled = mode != CallPolicy.AllowMode.NOBODY.ordinal,
                onCheckedChange = { allowRecent = it; policy.setRecentCallbacksAllowed(it) }
            )
        }
        PolicyGroup(title = "Pausa temporal", modifier = Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60, 120).forEach { minutes ->
                    OutlinedButton(
                        onClick = {
                            policy.pauseForMinutes(minutes)
                            pausedUntil = policy.pausedUntil()
                        },
                        modifier = Modifier.weight(1f)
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
            if (section == CallGuardSection.RULES) PolicyModule(title = "REGLAS", width = moduleWidth) {
PolicyGroup(title = "Lista negra", modifier = Modifier.fillMaxWidth()) {
            Text(
                "Estos números se bloquean aunque estén guardados en tus contactos. La lista permanece solo en este teléfono.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = blockedInput,
                    onValueChange = { blockedInput = it; blockedInputError = null },
                    label = { Text("Número") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    isError = blockedInputError != null,
                    supportingText = { blockedInputError?.let { Text(it) } },
                    shape = RoundedCornerShape(15.dp)
                )
                Button(
                    onClick = {
                        if (!PhoneNumbers.isValidPhoneNumber(blockedInput, CountryCode.ownRegion(context))) {
                            blockedInputError = "Introduce un número válido"
                        } else if (allowlist.addBlockedNumber(blockedInput)) {
                            blockedNumbers = allowlist.getBlockedNumbers()
                            blockedInput = ""
                            blockedInputError = null
                        } else {
                            blockedInputError = "Número inválido o ya registrado"
                        }
                    },
                    enabled = blockedInput.any(Char::isDigit)
                ) { Text("Añadir") }
            }
            blockedNumbers.forEach { blocked ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        PhoneNumbers.displayFormat(blocked),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(onClick = {
                        allowlist.removeBlockedNumber(blocked)
                        blockedNumbers = allowlist.getBlockedNumbers()
                    }) { Text("Quitar") }
                }
            }
            if (blockedNumbers.isEmpty()) {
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
                subtitle = "Bloquear números que no estén marcados como favoritos",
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
                icon = Icons.Rounded.VolumeOff,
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
PolicyGroup(title = "Horario", modifier = Modifier.fillMaxWidth()) {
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            TimePickerDialog(context, { _, hour, minute ->
                                startMinute = hour * 60 + minute
                                policy.setSchedule(true, startMinute, endMinute)
                            }, startMinute / 60, startMinute % 60, true).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Desde %02d:%02d".format(startMinute / 60, startMinute % 60)) }
                    OutlinedButton(
                        onClick = {
                            TimePickerDialog(context, { _, hour, minute ->
                                endMinute = hour * 60 + minute
                                policy.setSchedule(true, startMinute, endMinute)
                            }, endMinute / 60, endMinute % 60, true).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Hasta %02d:%02d".format(endMinute / 60, endMinute % 60)) }
                }
            }
        }
            }
            if (section == CallGuardSection.ACTIVITY) PolicyModule(title = "ACTIVIDAD", width = moduleWidth) {
PolicyGroup(title = "Historial de llamadas", modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(8.dp))
                Text("Eventos registrados", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(historyEntries.size.toString(), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
            if (historyEntries.isEmpty()) {
                Text(
                    "Todavía no hay llamadas registradas",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                var visible by remember { mutableIntStateOf(20) }
                var confirmClear by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { confirmClear = true }) { Text("Borrar historial") }
                if (confirmClear) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { confirmClear = false },
                        title = { Text("¿Borrar el historial local?") },
                        text = { Text("Se eliminarán los eventos y las llamadas recientes usadas para excepciones. Tus listas y el historial del teléfono se conservarán.") },
                        confirmButton = {
                            Button(onClick = {
                                confirmClear = false
                                policy.clearHistory()
                                BlockedCallNotifier.clear(context)
                            }) { Text("Borrar") }
                        },
                        dismissButton = { OutlinedButton(onClick = { confirmClear = false }) { Text("Cancelar") } }
                    )
                }
                val region = CountryCode.ownRegion(context)
                val blockedIndex = remember(blockedNumbers, region) {
                    blockedNumbers.mapNotNull { PhoneNumbers.toE164(it, region) }.toHashSet()
                }
                val savedIndex = remember(savedNumbers, region) {
                    savedNumbers.mapNotNull { PhoneNumbers.toE164(it, region) }.toHashSet()
                }
                historyEntries.take(visible).forEach { entry ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            entry.displayName ?: entry.phoneNumber,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (entry.displayName != null && entry.phoneNumber != "Número privado") {
                            Text(
                                entry.phoneNumber,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
                                    .format(Date(entry.timestamp)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                when (entry.outcome) {
                                    CallHistoryOutcome.BLOCKED -> "Bloqueada"
                                    CallHistoryOutcome.SILENCED -> "Silenciada"
                                    CallHistoryOutcome.OUTGOING_DETECTED, CallHistoryOutcome.PLACED -> "Saliente detectada"
                                    CallHistoryOutcome.INCOMING_DETECTED, CallHistoryOutcome.ALLOWED -> "Entrante detectada"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        val canonical = remember(entry.phoneNumber, region) {
                            PhoneNumbers.toE164(entry.phoneNumber, region)
                        }
                        if (canonical != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val blocked = canonical in blockedIndex
                                if (blocked) {
                                    Text("En lista negra", style = MaterialTheme.typography.labelMedium)
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            if (allowlist.addBlockedNumber(entry.phoneNumber)) {
                                                blockedNumbers = allowlist.getBlockedNumbers()
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Bloquear") }
                                }
                                if (!blocked && canonical !in savedIndex &&
                                    CallDecision.exceptionsEnabled(CallPolicy.AllowMode.values()[mode], strictContacts)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            if (allowlist.addAllowedNumber(entry.phoneNumber)) {
                                                savedNumbers = allowlist.getAllowedNumbers()
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Añadir a permitidos") }
                                }
                            }
                        }

                    }
                }
                if (visible < historyEntries.size) {
                    OutlinedButton(onClick = { visible += 20 }) { Text("Ver más") }
                }
            }
        }
            }
        }
    }
}

@Composable
private fun PolicyModule(
    title: String,
    width: androidx.compose.ui.unit.Dp,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier.width(width),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        content()
    }
}
@Composable
private fun PolicyGroup(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
    }
}

@Composable
private fun PolicySwitchRow(
    icon: ImageVector,
    accent: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun PolicyDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
}
