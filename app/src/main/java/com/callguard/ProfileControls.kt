package com.callguard

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileSelector(vm: CallGuardViewModel) {
    val prefs = LocalContext.current.getSharedPreferences("callguard_policy", 0)
    if (prefs.windows().any { it.applies(java.time.LocalDateTime.now()) }) {
        Text("Horario activo · ${vm.profile.label}. La selección manual cambia el perfil base.")
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Profile.all(prefs).forEach { profile ->
            FilterChip(selected = vm.profile == profile, onClick = { vm.switchProfile(profile) },
                label = { Text(profile.label) })
        }
    }
}

@Composable
internal fun Fold(title: String, content: @Composable () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text(title, Modifier.weight(1f))
            Text(if (expanded) "Cerrar" else "Ver")
        }
        if (expanded) Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
internal fun CustomRules(policy: CallPolicy) {
    val ctx = LocalContext.current
    val vault = remember { Vault.of(ctx) }
    var rotating by remember { mutableStateOf(policy.rotatingProtection()) }
    PolicySwitchRow(Icons.Rounded.Security, MaterialTheme.colorScheme.primary, "Números distintos",
        "Desde el tercer desconocido distinto en 90 s. Requiere contactos y registro activo.",
        rotating, !policy.privateMode()) { policy.setRotating(it); rotating = it }
    for ((key,title) in listOf("patterns" to "Patrones y rangos","emergency" to "Números de emergencia")) {
        Fold(title) {
            val emergency = key == "emergency"
            var input by remember { mutableStateOf("") }
            var entries by remember { mutableStateOf(vault.get(key)) }
            Text(if (emergency) "Pasan incluso en Solo contactos. Nadie y lista negra tienen prioridad."
                else "Cada ? sustituye un dígito. Ejemplos +52998123???? o +529981234500-+529981234599.",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(input, { input = it.trim() }, singleLine = true,
                label = { Text(if (emergency) "Número de confianza" else "Patrón o rango") })
            val rule = if (emergency) PhoneNumbers.toE164(input, policy.ownRegion) else input.takeIf(NumberRule::valid)
            var pending by remember { mutableStateOf<String?>(null) }
            pending?.let { pattern ->
                RulePreview("Bloquear patrón", { NumberRule.matches(pattern, it) }, { pending = null }) {
                    vault.put(key to (entries + pattern))
                    entries = vault.get(key)
                    input = ""
                }
            }
            if (emergency && rule != null && rule in vault.get("blocked_numbers"))
                Text("La lista negra impedirá esta excepción.", color = MaterialTheme.colorScheme.error)
            Button({
                if (!emergency) pending = rule
                else if (rule != null) {
                    vault.put(key to (entries + rule))
                    entries = vault.get(key)
                    input = ""
                }
            }, enabled = rule != null && rule !in entries) { Text(if (emergency) "Permitir" else "Bloquear") }
            entries.forEach { item ->
                TextButton({
                    vault.put(key to (entries - item))
                    entries = vault.get(key)
                }) { Text("Eliminar " + item.masked(policy.mask())) }
            }
        }
    }
}
