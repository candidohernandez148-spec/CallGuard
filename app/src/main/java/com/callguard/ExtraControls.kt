package com.callguard

import android.content.Context
import android.os.CancellationSignal
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal fun String.masked(hide: Boolean) =
    if (hide && count(Char::isDigit) > 3) "••• " + filter(Char::isDigit).takeLast(3) else this

internal object Diagnostics {
    fun record(ctx: Context, ms: Long, reason: String) {
        val prefs = ctx.getSharedPreferences("callguard_policy",0)
        if (prefs.getBoolean("private_mode", false)) return
        val edit = prefs.edit().putLong("latency",ms)
        if (reason.startsWith("Error")) {
            val errors = prefs.getString("errors","").orEmpty().lines().filter { it.isNotBlank() }
            edit.putString("errors", (listOf("$reason · $ms ms") + errors).take(5).joinToString("\n"))
        }
        edit.apply()
    }
}

@Composable
internal fun PrivacyControls() {
    val ctx = LocalContext.current
    val prefs = ctx.getSharedPreferences("callguard_policy",0)
    for ((key,label,hint) in listOf(
        Triple("private_mode","Modo privado","Sin registros nuevos, excepciones por llamadas recientes ni avisos propios"),
        Triple("mask","Ocultar números","Muestra solo los tres últimos dígitos"),
        Triple("photos","Fotos de contactos","Usa fotos locales en Actividad")
    )) {
        var value by remember { mutableStateOf(prefs.getBoolean(key,false)) }
        PolicySwitchRow(Icons.Rounded.Security,MaterialTheme.colorScheme.primary,label,hint,value) {
            value = it
            prefs.edit().putBoolean(key,it).apply()
            ContactsRepository.invalidate()
            BlockedCallNotifier.clear(ctx)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExtraControls() {
    val ctx = LocalContext.current
    val policy = remember { CallPolicy(ctx) }
    val prefs = ctx.getSharedPreferences("callguard_policy",0)
    val rules = remember { AdvancedRules(ctx) }
    var prefixes by remember { mutableStateOf(rules.prefixes()) }
    var temporary by remember { mutableStateOf(rules.temporary()) }
    var prefix by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var minutes by remember { mutableIntStateOf(15) }
    var burst by remember { mutableStateOf(prefs.getBoolean("anti_burst",false)) }
    var message by remember { mutableStateOf("") }
    var runId by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val region = policy.ownRegion
    val lines = rules.accounts()
    var selected by remember { mutableStateOf<String?>(null) }
    PolicyGroup("Bloqueos adicionales") {
        CustomRules(policy)
        PolicySwitchRow(Icons.Rounded.Security,MaterialTheme.colorScheme.primary,"Insistentes",
            "Bloquear repeticiones de desconocidos durante 3 min. Requiere acceso a contactos.",burst,!policy.privateMode()) {
            burst = it
            prefs.edit().putBoolean("anti_burst",it).apply()
            rules.replace("bursts",emptySet())
        }
        Text("Los prefijos también bloquean contactos. Incluye el código de país.",style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(prefix,{ prefix = it.trim() },label = { Text("Prefijo, por ejemplo +52998") },singleLine = true)
        var pendingPrefix by remember { mutableStateOf<String?>(null) }
        pendingPrefix?.let { value ->
            RulePreview("Bloquear prefijo", { it.startsWith(value) }, { pendingPrefix = null }) {
                prefixes = prefixes + value
                rules.replace("prefixes", prefixes)
                prefix = ""
            }
        }
        OutlinedButton({ pendingPrefix = prefix },enabled = prefix.matches(Regex("[+][1-9][0-9]{1,11}"))) { Text("Bloquear prefijo") }
        prefixes.forEach { item ->
            TextButton({ prefixes = prefixes - item; rules.replace("prefixes",prefixes) }) { Text("Quitar " + item.masked(policy.mask())) }
        }
    }
    Fold("Líneas detectadas") {
        if (lines.isEmpty()) Text("Android aún no ha identificado una línea. Se aplica la regla general.")
        lines.forEach { id ->
            var mode by remember(id) { mutableStateOf(rules.mode(id)) }
            Text("Línea · " + id.takeLast(4))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(null, CallPolicy.AllowMode.CONTACTS, CallPolicy.AllowMode.SAVED_LIST, CallPolicy.AllowMode.NOBODY)
                    .forEachIndexed { index, option ->
                        FilterChip(mode == option,{ rules.setMode(id,option); mode = option },
                            label = { Text(listOf("General","Contactos","Mi lista","Nadie")[index]) })
                    }
            }
        }
    }
    PolicyGroup("Simular y permitir") {
        OutlinedTextField(number,{ number = it; message = ""; runId++ },label = { Text("Número") },singleLine = true)
        if (lines.isNotEmpty()) FlowRow {
            FilterChip(selected == null,{selected = null; message = ""; runId++},label = { Text("General") })
            lines.forEach { id -> FilterChip(selected == id,{selected = id; message = ""; runId++},label = { Text(id.takeLast(4)) }) }
        }
        val valid = PhoneNumbers.toE164(number,region)
        Button({
            val input = valid ?: return@Button
            val line = selected
            val request = ++runId
            scope.launch {
                val output = withContext(Dispatchers.IO) {
                    runCatching {
                        val result = rules.decide(ctx, policy, input, CancellationSignal(), line, true)
                        val action = if (result.allowed) "Permitir" else if (result.silencedBy(policy)) "Silenciar" else "Bloquear"
                        "$action · ${result.reason}" + (LocalRisk.explanation(result.reason)?.let { "\n$it" } ?: "")
                    }.getOrDefault("No se pudo consultar la regla")
                }
                if (runId == request) message = output
            }
        },enabled = valid != null) { Text("Simular sin llamar") }
        if (message.isNotEmpty()) Text(message)
        Text("Nadie, lista negra, países, prefijos y patrones prevalecen sobre el permiso temporal.",
            style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(15,30,60,240,1440).forEach { n ->
                FilterChip(minutes == n,{ minutes = n },label = { Text(if(n < 60) "$n min" else "${n/60} h") })
            }
        }
        OutlinedButton({
            if (valid != null) {
                val expiry = System.currentTimeMillis() + minutes * 60000L
                rules.replace("temporary",rules.temporary().filterNot { it.startsWith("$valid|") }.toSet() + "$valid|$expiry")
                temporary = rules.temporary()
                runId++
                number = ""
                message = ""
            }
        },enabled = valid != null) { Text("Permitir temporalmente") }
        LaunchedEffect(temporary) {
            temporary.minOfOrNull { it.substringAfter('|').toLong() }?.let {
                delay((it - System.currentTimeMillis()).coerceAtLeast(1))
                temporary = rules.temporary()
                rules.replace("temporary",temporary.toSet())
            }
        }
        temporary.forEach { item ->
            TextButton({
                temporary = temporary - item
                rules.replace("temporary",temporary.toSet())
            }) {
                val until = java.text.DateFormat.getDateTimeInstance(3,3).format(java.util.Date(item.substringAfter('|').toLong()))
                Text("Quitar " + item.substringBefore('|').masked(policy.mask()) + " · $until")
            }
        }
    }
}
