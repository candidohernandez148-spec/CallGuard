package com.callguard

import android.Manifest
import android.app.TimePickerDialog
import android.os.Build

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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

@Composable
internal fun CallPolicyControls() {
    val context = LocalContext.current
    val policy = remember { CallPolicy(context) }
    var enabled by remember { mutableStateOf(policy.isEnabled()) }
    var mode by remember { mutableIntStateOf(policy.allowMode().ordinal) }
    var scheduled by remember { mutableStateOf(policy.isScheduleEnabled()) }
    var repeated by remember { mutableStateOf(policy.repeatedAllowed()) }
    var allowRecent by remember { mutableStateOf(policy.recentCallbacksAllowed()) }
    var blockForeign by remember { mutableStateOf(policy.blockForeignEnabled()) }
    var silenceBlocked by remember { mutableStateOf(policy.silenceBlockedEnabled()) }
    var notifyBlocked by remember { mutableStateOf(policy.notificationsEnabled()) }
    var pausedUntil by remember { mutableStateOf(policy.pausedUntil()) }
    var history by remember { mutableIntStateOf(policy.blockedHistory().size) }
    var startMinute by remember { mutableIntStateOf(policy.scheduleStart()) }
    var endMinute by remember { mutableIntStateOf(policy.scheduleEnd()) }
    val allowlist = remember { CallGuardPreferences(context) }
    var numberInput by remember { mutableStateOf("") }
    var savedNumbers by remember { mutableStateOf(allowlist.getAllowedNumbers()) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifyBlocked = granted
        policy.setNotificationsEnabled(granted)
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Control inteligente de llamadas", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Protección")
                    Text(if (enabled) "Filtro activado" else "Todas las llamadas pasan",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = enabled, onCheckedChange = {
                    policy.setEnabled(it); enabled = it
                    if (!it) { policy.resume(); pausedUntil = 0L }
                })
            }
            Text("Quién puede llamarte", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = {
                    mode = CallPolicy.AllowMode.CONTACTS.ordinal
                    policy.setAllowMode(CallPolicy.AllowMode.CONTACTS)
                }, modifier = Modifier.weight(1f)) { Text("Contactos") }
                OutlinedButton(onClick = {
                    mode = CallPolicy.AllowMode.SAVED_LIST.ordinal
                    policy.setAllowMode(CallPolicy.AllowMode.SAVED_LIST)
                }, modifier = Modifier.weight(1f)) { Text("Mi lista") }
                OutlinedButton(onClick = {
                    mode = CallPolicy.AllowMode.NOBODY.ordinal
                    policy.setAllowMode(CallPolicy.AllowMode.NOBODY)
                }, modifier = Modifier.weight(1f)) { Text("Nadie") }
            }
            OutlinedTextField(
                value = numberInput,
                onValueChange = { numberInput = it },
                label = { Text("Añadir número permitido") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Button(onClick = {
                if (allowlist.addAllowedNumber(numberInput)) {
                    savedNumbers = allowlist.getAllowedNumbers()
                    numberInput = ""
                }
            }, enabled = numberInput.any(Char::isDigit), modifier = Modifier.fillMaxWidth()) {
                Text("Guardar número")
            }
            savedNumbers.forEach { saved ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(saved, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        allowlist.removeAllowedNumber(saved)
                        savedNumbers = allowlist.getAllowedNumbers()
                    }) { Text("Quitar") }
                }
            }
            Text("Modo actual: " + when (mode) {
                1 -> "Solo números de tu lista permitida"
                2 -> "Rechaza todas las llamadas entrantes"
                else -> "Contactos y números de tu lista"
            }, style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Permitir llamadas insistentes")
                    Text("La segunda llamada del mismo número en 3 minutos pasa.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = repeated, enabled = mode != CallPolicy.AllowMode.NOBODY.ordinal, onCheckedChange = {
                    repeated = it; policy.setRepeatedAllowed(it)
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Permitir devoluciones de llamada")
                    Text("Si llamaste a un número en los últimos 7 días, podrá devolverte la llamada.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = allowRecent, enabled = mode != CallPolicy.AllowMode.NOBODY.ordinal, onCheckedChange = {
                    allowRecent = it; policy.setRecentCallbacksAllowed(it)
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bloquear números internacionales")
                    val code = remember { CountryCode.ownCallingCode(context) }
                    Text(if (code == null) "No se detectó el país de la SIM; la regla no bloqueará números."
                        else "Bloquea números desconocidos con prefijo distinto de +" + code + ", incluso fuera del horario.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = blockForeign, onCheckedChange = {
                    blockForeign = it; policy.setBlockForeignEnabled(it)
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Silenciar en lugar de rechazar")
                    Text("La llamada seguirá llegando, pero sin tono. Podrás contestarla si estás mirando el teléfono.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = silenceBlocked, onCheckedChange = {
                    silenceBlocked = it; policy.setSilenceBlockedEnabled(it)
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Notificar llamadas bloqueadas")
                    Text("Aviso silencioso con el número y la hora.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = notifyBlocked, onCheckedChange = { value ->
                    if (!value) {
                        notifyBlocked = false
                        policy.setNotificationsEnabled(false)
                    } else if (Build.VERSION.SDK_INT >= 33 &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        notifyBlocked = true
                        policy.setNotificationsEnabled(true)
                    }
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Programar protección")
                    Text("El filtro solo se aplica dentro del horario elegido.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = scheduled, onCheckedChange = {
                    scheduled = it; policy.setSchedule(it, startMinute, endMinute)
                })
            }
            if (scheduled) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        TimePickerDialog(context, { _, hour, minute ->
                            startMinute = hour * 60 + minute
                            policy.setSchedule(true, startMinute, endMinute)
                        }, startMinute / 60, startMinute % 60, true).show()
                    }, modifier = Modifier.weight(1f)) {
                        Text("Desde %02d:%02d".format(startMinute / 60, startMinute % 60))
                    }
                    OutlinedButton(onClick = {
                        TimePickerDialog(context, { _, hour, minute ->
                            endMinute = hour * 60 + minute
                            policy.setSchedule(true, startMinute, endMinute)
                        }, endMinute / 60, endMinute % 60, true).show()
                    }, modifier = Modifier.weight(1f)) {
                        Text("Hasta %02d:%02d".format(endMinute / 60, endMinute % 60))
                    }
                }
            }
            Text("Pausa temporal", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60, 120).forEach { minutes ->
                    OutlinedButton(onClick = {
                        policy.pauseForMinutes(minutes)
                        pausedUntil = policy.pausedUntil()
                    }, modifier = Modifier.weight(1f)) { Text("${minutes} min") }
                }
            }
            if (pausedUntil > System.currentTimeMillis()) {
                Text("Protección pausada hasta " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(pausedUntil)))
                Button(onClick = { policy.resume(); pausedUntil = 0L }, modifier = Modifier.fillMaxWidth()) {
                    Text("Reanudar protección")
                }
            }
            Text("Historial de llamadas bloqueadas ($history)", style = MaterialTheme.typography.labelLarge)
            policy.blockedHistory().take(5).forEach { (timestamp, caller) ->
                Text(
                    caller + " · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestamp)),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            OutlinedButton(onClick = { history = policy.blockedHistory().size }, modifier = Modifier.fillMaxWidth()) {
                Text("Actualizar historial")
            }
        }
    }
}
