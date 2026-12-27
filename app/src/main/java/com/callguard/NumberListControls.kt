package com.callguard

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal class NumberListState(
    private val scope: CoroutineScope,
    private val lists: CallGuardPreferences,
    private val blocked: Boolean,
    private val region: String?
) {
    var rows by mutableStateOf(emptyList<String>())
        private set
    var index by mutableStateOf(emptyMap<String, String>())
        private set
    var busy by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var revision by mutableIntStateOf(0)
    fun refresh() {
        val request = ++revision
        scope.launch {
            try {
                val (numbers, lookup) = withContext(Dispatchers.Default) {
                    val values = if (blocked) lists.getBlockedNumbers() else lists.getAllowedNumbers()
                    val keys = buildMap<String, String> {
                        for (value in values) {
                            val canonical = PhoneNumbers.toE164(value, region) ?: continue
                            put(canonical, value)
                        }
                    }
                    values to keys
                }
                if (request == revision) {
                    rows = numbers
                    index = lookup
                    loaded = true
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                if (request == revision) error = "No se pudo leer la lista."
            }
        }
    }

    fun change(value: String, add: Boolean, success: () -> Unit = {}) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val changed = withContext(Dispatchers.IO) {
                    when {
                        add && blocked -> lists.addBlockedNumber(value)
                        add -> lists.addAllowedNumber(value)
                        else -> {
                            if (blocked) lists.removeBlockedNumber(value) else lists.removeAllowedNumber(value)
                            true
                        }
                    }
                }
                if (changed) success() else error = "Número inválido o ya registrado"
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                error = "No se pudo guardar la lista. Vuelve a intentarlo."
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun rememberNumberList(blocked: Boolean, region: String?): NumberListState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember(context, blocked, region) {
        NumberListState(scope, CallGuardPreferences(context), blocked, region)
    }
    DisposableEffect(state) {
        val prefs = context.getSharedPreferences("callguard_policy", 0)
        val key = if (blocked) "changed_blocked_numbers" else "changed_allowed_numbers"
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == key) state.refresh()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        state.refresh()
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return state
}

@Composable
internal fun NumberPage(state: NumberListState, masked: Boolean) {
    var page by remember { mutableIntStateOf(0) }
    val last = (state.rows.size - 1).coerceAtLeast(0) / 20
    val current = page.coerceAtMost(last)
    val start = current * 20
    for (value in state.rows.subList(start, minOf(start + 20, state.rows.size))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(PhoneNumbers.displayFormat(value).masked(masked),
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { state.change(value, false) }, enabled = !state.busy) { Text("Quitar") }
        }
    }
    if (last > 0) {
        Text("Página ${current + 1} de ${last + 1}", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { page = current - 1 }, enabled = current > 0) { Text("Anterior") }
            TextButton(onClick = { page = current + 1 }, enabled = current < last) { Text("Siguiente") }
        }
    }
}
