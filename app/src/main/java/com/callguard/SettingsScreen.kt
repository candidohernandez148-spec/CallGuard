package com.callguard

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callguard.domain.settings.AppTheme
import com.callguard.presentation.CallGuardViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(vm: CallGuardViewModel, status: String, role: Boolean, contacts: Boolean,
                            required: Boolean, authenticate: (Boolean) -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val nativeReady by vm.nativeReady.collectAsStateWithLifecycle()
    var pending by remember { mutableIntStateOf(0) }
    Automation(vm)
    LocalProtection()
    PolicyGroup("Llamadas") {
        IdentityControl()
        if (!role) Text("Activa el filtro en Protección.")
        if (!contacts) Text("Los nombres requieren acceso a contactos.")
    }
    PolicyGroup("Apariencia") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppTheme.entries.forEach { theme ->
                FilterChip(state.theme == theme, { vm.select(theme) }, label = { Text(theme.label) })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("Original","Menta","Violeta","Ámbar").forEachIndexed { i, label ->
                FilterChip(selected = state.accent == i, onClick = { vm.setAccentColor(i) }, label = { Text(label) })
            }
        }
        if (state.theme == AppTheme.SYSTEM && android.os.Build.VERSION.SDK_INT >= 31 && state.accent == 0) {
            Text("Colores del teléfono", style = MaterialTheme.typography.bodySmall)
        }
    }
    PolicyGroup("Privacidad") {
        PolicySwitchRow(Icons.Rounded.Security, MaterialTheme.colorScheme.primary, "Bloquear CallGuard",
            "Pide desbloqueo al volver", state.lock, onCheckedChange = authenticate)
        PrivacyControls()
        PolicyDivider()
        Text("Borrado automático")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0,7,15,30).forEach { n ->
                FilterChip(state.days == n, {
                    if (n == 0) vm.retain(0) else if (state.days != n) pending = n
                }, label = { Text(if (n == 0) "Nunca" else "$n días") })
            }
        }
        if (pending > 0) AlertDialog(onDismissRequest = { pending = 0 },
            title = { Text("¿Activar el borrado diario?") },
            text = { Text("Se borrarán ahora los registros de más de $pending días. Tus listas se conservan.") },
            confirmButton = { Button({ vm.retain(pending); pending = 0 }) { Text("Aplicar") } },
            dismissButton = { TextButton({ pending = 0 }) { Text("Cancelar") } })
    }
    PolicyGroup("Diagnóstico") {
        val diagnostics by vm.diagnostics.collectAsStateWithLifecycle()
        diagnostics.warnings.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
        if (diagnostics.reviewRequired) {
            TextButton(onClick = vm::markReviewed) { Text("Marcar como revisado") }
        }
        if (diagnostics.latency >= 0) Text("Última decisión · ${diagnostics.latency} ms")
        diagnostics.error?.let { Text(it) }
        Text(status, color = MaterialTheme.colorScheme.primary)
        if (!role) Text("Activa el filtro en Protección.")
        if (required && !contacts) Text("Falta acceso a contactos.")
        if (nativeReady == false) Text("Motor de respaldo activo.")
    }
    BackupControls(vm)
}
