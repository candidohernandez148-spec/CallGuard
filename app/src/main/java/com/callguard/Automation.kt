package com.callguard

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.*

internal data class WindowRule(val target: String, val days: String, val start: LocalTime,
                               val end: LocalTime, val first: LocalDate?, val last: LocalDate?) {
    init {
        require(days.matches(Regex("[1-7]{1,7}")))
        require(first == null || last == null || first <= last)
    }
    fun applies(now: LocalDateTime): Boolean {
        val time = now.toLocalTime()
        val day = if (start > end && time < end) now.minusDays(1) else now
        if (day.dayOfWeek.value.toString() !in days) return false
        if (first != null && day.toLocalDate() < first || last != null && day.toLocalDate() > last) return false
        return if (start < end) time >= start && time < end else time >= start || time < end
    }
    fun encode() = listOf(target, days, start, end, first ?: "", last ?: "").joinToString("|")
    companion object {
        fun parse(raw: String): WindowRule {
            val p = raw.split('|')
            require(p.size == 6)
            require(p[2].length == 5 && p[3].length == 5)
            return WindowRule(p[0], p[1], LocalTime.parse(p[2]), LocalTime.parse(p[3]),
                p[4].takeIf(String::isNotBlank)?.let(LocalDate::parse),
                p[5].takeIf(String::isNotBlank)?.let(LocalDate::parse))
        }
    }
}

internal fun SharedPreferences.windows() = getString("windows", "").orEmpty().lines().filter(String::isNotEmpty)
    .mapNotNull { runCatching { WindowRule.parse(it) }.getOrNull() }

internal fun SharedPreferences.activeProfile(now: LocalDateTime = LocalDateTime.now()): Profile {
    val rule = windows().firstOrNull { it.applies(now) }
    return Profile.read(rule?.target ?: getString("profile", null))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Automation(vm: CallGuardViewModel) {
    val prefs = LocalContext.current.getSharedPreferences("callguard_policy", 0)
    var rules by remember { mutableStateOf(prefs.windows()) }
    var profiles by remember { mutableStateOf(Profile.all(prefs)) }
    var label by remember { mutableStateOf("") }
    var target by remember { mutableStateOf(vm.profile) }
    var days by remember { mutableStateOf("12345") }
    var start by remember { mutableStateOf("09:00") }
    var end by remember { mutableStateOf("18:00") }
    var first by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    fun save(next: List<WindowRule>) {
        rules = next
        prefs.edit().putString("windows", next.joinToString("\n") { it.encode() }).apply()
        vm.reloadPreferences()
    }
    Fold("Perfiles y automatización") {
        Text("Perfil activo · ${vm.profile.label}")
        Text("Perfil base · " + Profile.read(prefs.getString("profile", null)).label)
        OutlinedTextField(label, { label = it.take(32) }, singleLine = true, label = { Text("Nuevo perfil") })
        OutlinedButton({
            val p = Profile.custom(label.trim())
            profiles = profiles + p
            prefs.edit().putString("custom_profiles", profiles.drop(3).joinToString("\n") { it.name }).apply()
            target = p
            vm.switchProfile(p)
            label = ""
        }, enabled = label.isNotBlank() && label.none(Char::isISOControl) && profiles.none { it.label.equals(label.trim(), true) }) { Text("Crear perfil") }
        Text("Se aplica el primer horario coincidente. Fuera de horario vuelve el perfil base.")
        rules.forEachIndexed { i, rule ->
            Text(Profile.read(rule.target).label + " · " + rule.days + " · " + rule.start + " – " + rule.end +
                " · " + (rule.first ?: "Inicio") + " / " + (rule.last ?: "Sin fin"))
            TextButton({ save(rules.filterIndexed { index, _ -> index != i }) }) { Text("Eliminar horario") }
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
        Text("Horas iguales cubren todo el día. Fechas opcionales para vacaciones (AAAA-MM-DD).")
        OutlinedTextField(first, { first = it }, label = { Text("Primer día") })
        OutlinedTextField(last, { last = it }, label = { Text("Último día") })
        val rule = runCatching { WindowRule.parse(listOf(target.name, days, start, end, first, last).joinToString("|")) }.getOrNull()
        Button({ rule?.let { save(listOf(it) + rules) } }, enabled = rule != null && rule !in rules) {
            Text("Añadir con prioridad")
        }
    }
}
