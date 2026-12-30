package com.callguard

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(vm: CallGuardViewModel, status: String, role: Boolean, contacts: Boolean,
                            required: Boolean, authenticate: (Boolean) -> Unit) {
    var pending by remember { mutableIntStateOf(0) }
    Automation(vm)
    LocalProtection()
    PolicyGroup("Identificación de llamadas") {
        IdentityControl()
        if (!role) Text("Activa el filtro en Protección.")
        if (!contacts) Text("Permite el acceso a contactos para mostrar nombres.")
    }
    PolicyGroup("Apariencia") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppTheme.entries.forEach { theme ->
                FilterChip(vm.theme == theme, { vm.select(theme) }, label = { Text(theme.label) })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("Original","Menta","Violeta","Ámbar").forEachIndexed { i, label ->
                FilterChip(selected = vm.accent == i, onClick = { vm.setAccentColor(i) }, label = { Text(label) })
            }
        }
        Text("Sistema usa los colores del teléfono desde Android 12.", style = MaterialTheme.typography.bodySmall)
    }
    PolicyGroup("Privacidad") {
        PolicySwitchRow(Icons.Rounded.Security, MaterialTheme.colorScheme.primary, "Bloquear CallGuard",
            "Biometría o desbloqueo del teléfono al volver", vm.lock, onCheckedChange = authenticate)
        PrivacyControls()
        PolicyDivider()
        Text("Borrar historial después de")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0,7,15,30).forEach { n ->
                FilterChip(vm.days == n, {
                    if (n == 0) vm.retain(0) else if (vm.days != n) pending = n
                }, label = { Text(if (n == 0) "Nunca" else "$n días") })
            }
        }
        if (pending > 0) AlertDialog(onDismissRequest = { pending = 0 },
            title = { Text("¿Aplicar la limpieza?") },
            text = { Text("Se borrarán ahora los registros de CallGuard con más de $pending días y se programará una revisión diaria. Tus listas se conservan.") },
            confirmButton = { Button({ vm.retain(pending); pending = 0 }) { Text("Aplicar") } },
            dismissButton = { TextButton({ pending = 0 }) { Text("Cancelar") } })
    }
    PolicyGroup("Diagnóstico") {
        val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("callguard_policy",0)
        val ctx = androidx.compose.ui.platform.LocalContext.current
        var reviewed by remember { mutableStateOf(false) }
        val warnings = Health.warnings(ctx, CallPolicy(ctx))
        warnings.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!reviewed && (prefs.getBoolean("storage_recovered",false) || prefs.getBoolean("system_changed",false))) {
            TextButton({
                prefs.edit().remove("storage_recovered").remove("system_changed").apply()
                reviewed = true
            }) { Text("Marcar como revisado") }
        }
        val latency = prefs.getLong("latency",-1)
        if (latency >= 0) Text("Última decisión · $latency ms")
        prefs.getString("errors",null)?.let { Text(it) }
        Text(status, color = MaterialTheme.colorScheme.primary)
        Text("Estado de la configuración. Las llamadas dependen de Android.", style = MaterialTheme.typography.bodySmall)
        if (!role) Text("Activa el filtro de Android en Protección.")
        if (required && !contacts) Text("Falta acceso a contactos. Revisa Protección.")
        if (vm.nativeReady == false) Text("Rust no disponible. Se usa el comparador de Kotlin.")
        if (warnings.isEmpty() && role && (!required || contacts) && vm.nativeReady == true) Text("Filtro y permisos configurados · Rust disponible")
    }
    BackupControls(vm)
}
