package com.callguard

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.callguard.data.AdvancedRules
import kotlinx.coroutines.*

/** Only query the address book after an explicit request. */
@Composable
internal fun RulePreview(title: String, matches: (String) -> Boolean,
                         dismiss: () -> Unit, applyRule: () -> Unit) {
    val context = LocalContext.current
    val policy = remember { CallPolicy(context) }
    val vault = remember { Vault.of(context) }
    val scope = rememberCoroutineScope()
    var preview by remember(title) { mutableStateOf("") }
    var busy by remember(title) { mutableStateOf(false) }
    var conflicts by remember(title) { mutableStateOf<Int?>(null) }
    LaunchedEffect(title) {
        conflicts = withContext(Dispatchers.Default) {
            val emergency = vault.get("emergency")
            (vault.get("allowed_numbers") + AdvancedRules(context).temporary().map { it.substringBefore('|') })
                .count { it !in emergency && matches(it) }
        }
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("También se bloquearán contactos. Se respetan las excepciones de emergencia.")
            Text(conflicts?.let { "Permisos afectados · $it" } ?: "Revisando permisos…")
            TextButton({
                busy = true
                scope.launch {
                    preview = withContext(Dispatchers.IO) {
                        runCatching {
                            val emergency = vault.get("emergency")
                            val rows = previewContacts(context) { it !in emergency && matches(it) }
                            "Números de contactos afectados · ${rows.size}\n" +
                                rows.take(20).joinToString("\n") { it.masked(policy.mask()) }
                        }.getOrDefault("No se pudo consultar la agenda. Revisa el permiso de contactos.")
                    }
                    busy = false
                }
            }, enabled = !busy) { Text("Ver contactos afectados") }
            if (busy) LinearProgressIndicator()
            Text(preview)
        } },
        confirmButton = { Button({ dismiss(); applyRule() }, enabled = !busy && conflicts != null) { Text("Bloquear") } },
        dismissButton = { TextButton(dismiss) { Text("Cancelar") } })
}
