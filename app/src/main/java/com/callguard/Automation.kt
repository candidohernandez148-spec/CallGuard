package com.callguard

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callguard.domain.settings.Profile
import com.callguard.domain.settings.WindowRule
import com.callguard.presentation.CallGuardViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Automation(vm: CallGuardViewModel) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val rules = state.windows
    val profiles = state.profiles
    var label by remember { mutableStateOf("") }
    var target by remember { mutableStateOf(state.profile) }
    var days by remember { mutableStateOf("12345") }
    var start by remember { mutableStateOf("09:00") }
    var end by remember { mutableStateOf("18:00") }
    var first by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    Fold("Perfiles y automatización") {
        Text("Perfil activo · ${state.profile.label}")
        Text("Perfil base · " + state.baseProfile.label)
        OutlinedTextField(label, { label = it.take(32) }, singleLine = true, label = { Text("Nuevo perfil") })
        OutlinedButton({
            target = vm.createProfile(label)
            label = ""
        }, enabled = label.isNotBlank() && label.none(Char::isISOControl) && profiles.none { it.label.equals(label.trim(), true) }) { Text("Crear perfil") }
        Text("Si se solapan, se usa el primer horario.")
        rules.forEachIndexed { i, rule ->
            Text(Profile.read(rule.target).label + " · " + rule.days + " · " + rule.start + " – " + rule.end +
                " · " + (rule.first ?: "Inicio") + " / " + (rule.last ?: "Sin fin"))
            TextButton({ vm.setWindows(rules.filterIndexed { index, _ -> index != i }) }) { Text("Eliminar horario") }
        }
        Text("Programar perfil", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            profiles.forEach { p -> FilterChip(target == p, { target = p }, label = { Text(p.label) }) }
        }
        FlowRow {
            listOf("L","M","X","J","V","S","D").forEachIndexed { i, name ->
                val d = (i + 1).toString()
                FilterChip(d in days, { days = if (d in days) days.replace(d, "") else days + d }, label = { Text(name) })
            }
        }
        Row {
            OutlinedTextField(start, { start = it }, Modifier.weight(1f), label = { Text("Desde HH:mm") })
            OutlinedTextField(end, { end = it }, Modifier.weight(1f), label = { Text("Hasta HH:mm") })
        }
        Text("Horas iguales cubren todo el día. Fechas opcionales (AAAA-MM-DD).")
        OutlinedTextField(first, { first = it }, label = { Text("Primer día") })
        OutlinedTextField(last, { last = it }, label = { Text("Último día") })
        val rule = runCatching { WindowRule.parse(listOf(target.name, days, start, end, first, last).joinToString("|")) }.getOrNull()
        Button({ rule?.let { vm.setWindows(listOf(it) + rules) } }, enabled = rule != null && rule !in rules) {
            Text("Añadir al principio")
        }
    }
}
