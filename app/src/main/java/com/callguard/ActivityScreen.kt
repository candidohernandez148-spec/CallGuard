package com.callguard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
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
    var mode by remember { mutableIntStateOf(policy.allowMode().ordinal) }
    var strictContacts by remember { mutableStateOf(policy.strictContacts()) }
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
    val allowlist = remember { CallGuardPreferences(context) }
    var savedNumbers by remember { mutableStateOf(allowlist.getAllowedNumbers()) }
    var blockedNumbers by remember { mutableStateOf(allowlist.getBlockedNumbers()) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PolicyGroup(title = "Historial de llamadas", modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(8.dp))
                Text("Eventos registrados", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(historyEntries.size.toString(), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
            if (historyEntries.isNotEmpty()) {
                WeeklyChart(historyEntries)
                val rejected = historyEntries.count { it.outcome == CallHistoryOutcome.BLOCKED }
                val silent = historyEntries.count { it.outcome == CallHistoryOutcome.SILENCED }
                val outgoing = historyEntries.count { it.direction == CallHistoryDirection.OUTGOING }
                Text("$rejected bloqueadas · $silent silenciadas · $outgoing salientes",
                    style = MaterialTheme.typography.bodySmall)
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
                var query by remember { mutableStateOf("") }
                var grouped by remember { mutableStateOf(false) }
                OutlinedTextField(value = query, onValueChange = { query = it; visible = 20 },
                    label = { Text("Buscar nombre o número") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    val canonical = remember(entry.phoneNumber, region) {
                        PhoneNumbers.toE164(entry.phoneNumber, region)
                    }
                    ActivityRow(
                        entry = entry,
                        count = group.size,
                        onUnblock = {
                            val stored = blockedNumbers.firstOrNull { PhoneNumbers.toE164(it, region) == canonical }
                            if (stored != null) allowlist.removeBlockedNumber(stored)
                            blockedNumbers = allowlist.getBlockedNumbers()
                        },
                        valid = canonical != null,
                        blocked = canonical != null && canonical in blockedIndex,
                        canAllow = canonical != null && canonical !in savedIndex &&
                            CallDecision.exceptionsEnabled(CallPolicy.AllowMode.values()[mode], strictContacts),
                        onBlock = {
                            if (allowlist.addBlockedNumber(entry.phoneNumber)) blockedNumbers = allowlist.getBlockedNumbers()
                        },
                        onAllow = {
                            if (allowlist.addAllowedNumber(entry.phoneNumber)) savedNumbers = allowlist.getAllowedNumbers()
                        }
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
        PhoneNumbers.toE164(entry.phoneNumber, region) ?: "unknown-$index"
    }.values.map { group -> group.map { it.value } }
}
