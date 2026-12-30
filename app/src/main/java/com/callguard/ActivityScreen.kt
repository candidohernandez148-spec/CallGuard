package com.callguard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import kotlinx.coroutines.*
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActivityScreen() {
    val context = LocalContext.current
    val policy = remember { CallPolicy(context) }
    val mode = policy.allowMode()
    val strictContacts = policy.strictContacts()
    var historyEntries by remember { mutableStateOf(policy.callHistory()) }
    DisposableEffect(context, policy) {
        val preferences = context.getSharedPreferences("callguard_policy", android.content.Context.MODE_PRIVATE)
        val refreshHistory = { historyEntries = policy.callHistory() }
        val preferencesListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "changed_call_history") refreshHistory()

        }
        val owner = context as? LifecycleOwner
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {

                refreshHistory()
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
    val saved = rememberNumberList(false, policy.ownRegion)
    val denied = rememberNumberList(true, policy.ownRegion)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PolicyGroup(title = "Historial de llamadas", modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(8.dp))
                Text("Total registrado", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(historyEntries.size.toString(), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
            if (historyEntries.isNotEmpty()) {
                val incoming = historyEntries.count { HistoryFilter.INCOMING.accepts(it.outcome) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DirectionTotal("Entrantes", incoming, true)
                    DirectionTotal("Salientes", historyEntries.size - incoming, false)
                }
                WeeklyChart(historyEntries)
            }
            if (historyEntries.isEmpty()) {
                Text(
                    "Sin llamadas registradas. Activa el filtro en Protección y permite el acceso a contactos para ver nombres. El modo privado pausa el historial.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                var selecting by remember { mutableStateOf(false) }
                var selected by remember(historyEntries) { mutableStateOf(emptySet<CallHistoryEntry>()) }
                var deleting by remember { mutableStateOf(false) }
                var undo by remember { mutableStateOf<String?>(null) }
                var details by remember { mutableStateOf<String?>(null) }
                var temporary by remember { mutableStateOf<String?>(null) }
                var feedback by remember { mutableStateOf("") }
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                fun write(success: String, action: () -> Unit) {
                    scope.launch {
                        feedback = try {
                            withContext(Dispatchers.IO) { action() }
                            success
                        } catch (_: Exception) { "No se pudo guardar el cambio" }
                    }
                }
                if (feedback.isNotEmpty()) Text(feedback)
                undo?.let { n ->
                    if (n in denied.index) OutlinedButton({
                        denied.change(n, false) { undo = null }
                    }, enabled = !denied.busy) { Text("Deshacer último bloqueo") }
                }
                details?.let { n ->
                    val calls = historyEntries.filter { it.identity(policy.ownRegion) == n }
                    val country = LocalRisk.region(n)?.let(LocalRisk::country) ?: "País desconocido"
                    androidx.compose.material3.AlertDialog(onDismissRequest = { details = null },
                        title = { Text(n.masked(policy.mask())) },
                        text = { Column {
                            if (!policy.mask()) Text(country)
                            Text("Llamadas registradas · ${calls.size}")
                            Text("Bloqueadas · " + calls.count { it.outcome == CallHistoryOutcome.BLOCKED })
                            Text("Silenciadas · " + calls.count { it.outcome == CallHistoryOutcome.SILENCED })
                            calls.map { it.reason }.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
                                .entries.sortedByDescending { it.value }.take(5).forEach { Text("${it.key} · ${it.value}") }
                        } }, confirmButton = { Button({ details = null }) { Text("Cerrar") } })
                }
                temporary?.let { n ->
                    androidx.compose.material3.AlertDialog(onDismissRequest = { temporary = null },
                        title = { Text("¿Permitir durante una hora?") },
                        text = { Text(n.masked(policy.mask()) + " · Nadie, lista negra, países, prefijos y patrones tienen prioridad.") },
                        confirmButton = { Button({
                            temporary = null
                            write("Permiso temporal guardado") { AdvancedRules(context).allowHour(n) }
                        }) { Text("Permitir") } },
                        dismissButton = { OutlinedButton({ temporary = null }) { Text("Cancelar") } })
                }
                if (deleting) androidx.compose.material3.AlertDialog(onDismissRequest = { deleting = false },
                    title = { Text("¿Eliminar ${selected.size} eventos locales?") },
                    text = { Text("Se mantienen las excepciones recientes y el historial de Android.") },
                    confirmButton = { Button({
                        val events = selected
                        deleting = false
                        selecting = false
                        selected = emptySet()
                        write("Selección eliminada") { policy.deleteEvents(events) }
                    }) { Text("Eliminar") } },
                    dismissButton = { OutlinedButton({ deleting = false }) { Text("Cancelar") } })
                var visible by remember { mutableIntStateOf(20) }
                var confirmClear by remember { mutableStateOf(false) }
                var query by remember { mutableStateOf("") }
                var grouped by remember { mutableStateOf(false) }
                OutlinedTextField(value = query, onValueChange = { query = it; visible = 20 },
                    label = { Text("Buscar nombre o número") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selecting, { selecting = !selecting; selected = emptySet() },
                        label = { Text(if (selecting) "Cancelar selección" else "Seleccionar") })
                    if (selected.isNotEmpty()) Button({ deleting = true }) { Text("Eliminar (${selected.size})") }
                    FilterChip(grouped, { grouped = !grouped; visible = 20 }, label = { Text("Agrupar") })
                    androidx.compose.material3.TextButton(onClick = { confirmClear = true }) { Text("Borrar historial") }
                }
                if (confirmClear) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { confirmClear = false },
                        title = { Text("¿Borrar el historial local?") },
                        text = { Text("Se eliminarán los eventos y las llamadas recientes usadas para excepciones. Tus listas y el historial del teléfono se conservarán.") },
                        confirmButton = {
                            Button(onClick = {
                                confirmClear = false
                                policy.clearHistory()
                            }) { Text("Borrar") }
                        },
                        dismissButton = { OutlinedButton(onClick = { confirmClear = false }) { Text("Cancelar") } }
                    )
                }
                val region = policy.ownRegion
                (denied.error ?: saved.error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                var filter by remember { mutableStateOf(HistoryFilter.ALL) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HistoryFilter.entries.forEach { option ->
                        FilterChip(selected = option == filter, onClick = {
                            filter = option
                            visible = 20
                        }, label = { Text(option.label) })
                    }
                }
                val filtered = remember(historyEntries, filter, grouped, query, region) {
                    historyGroups(historyEntries, filter, query, grouped, region)
                }
                if (filtered.isEmpty()) Text("Sin llamadas en esta categoría")
                filtered.take(visible).forEach { group ->
                    val entry = group.first()
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    val canonical = remember(entry, region) {
                        entry.identity(region)
                    }
                    if (selecting) androidx.compose.material3.Checkbox(group.all { it in selected }, {
                        selected = if (it) selected + group else selected - group.toSet()
                    })
                    ActivityRow(
                        entry = entry,
                        count = group.size,
                        onUnblock = {
                            canonical?.let { denied.index[it] }?.let { denied.change(it, false) }
                        },
                        valid = canonical != null && denied.loaded && !denied.busy,
                        blocked = canonical != null && canonical in denied.index,
                        canAllow = saved.loaded && !saved.busy && canonical != null && canonical !in saved.index &&
                            CallDecision.exceptionsEnabled(mode, strictContacts),
                        onBlock = { canonical?.let { n -> denied.change(n, true) { undo = n } } },
                        onDetails = { details = canonical },
                        onTemporary = { temporary = canonical },
                        onAllow = { canonical?.let { saved.change(it, true) } }
                    )
                }
                if (visible < filtered.size) {
                    OutlinedButton(onClick = { visible += 20 }) { Text("Ver más") }
                }
            }
        }
    }
}

internal fun historyGroups(entries: List<CallHistoryEntry>, filter: HistoryFilter, query: String,
                           grouped: Boolean, region: String?): List<List<CallHistoryEntry>> {
    val text = query.trim()
    val digits = text.filter(Char::isDigit)
    val matches = entries.filter {
        filter.accepts(it.outcome) && (text.isEmpty() || it.displayName?.contains(text, true) == true ||
            it.phoneNumber.contains(text, true) || (digits.isNotEmpty() && text.none(Char::isLetter) &&
                it.phoneNumber.filter(Char::isDigit).contains(digits)))
    }
    if (!grouped) return matches.map { listOf(it) }
    return matches.withIndex().groupBy { (index, entry) ->
        val number = entry.identity(region) ?: "unknown-$index"
        Triple(number, entry.direction, CallClassification.category(entry.outcome))
    }.values.map { group -> group.map { it.value } }
}

@Composable
private fun DirectionTotal(label: String, count: Int, incoming: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium,
        color = if (incoming) colors.primaryContainer else colors.secondaryContainer) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(if (incoming) Icons.AutoMirrored.Rounded.CallReceived else Icons.AutoMirrored.Rounded.CallMade,
                contentDescription = null, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(count.toString(), fontWeight = FontWeight.Bold)
        }
    }
}
