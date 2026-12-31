package com.callguard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun Dashboard(
    status: String, contacts: String, blocked: Int, enabled: Boolean, ready: Boolean,
    onChange: (Boolean) -> Unit
) {
    val view = androidx.compose.ui.platform.LocalView.current
    val active = status == "Protección activa"
    val accent = when {
        active -> Color(0xFF71E5B1)
        !enabled -> Color(0xFFB9BED0)
        else -> Color(0xFFFFCD80)
    }
    val background = androidx.compose.animation.animateColorAsState(
        if (active) Color(0xFF0D2923) else Color(0xFF191C23), label = "Estado").value
    Column(
        Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.linearGradient(
                listOf(background, if (active) Color(0xFF104944) else Color(0xFF313B50))),
            RoundedCornerShape(24.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(enabled, enabled = ready, role = Role.Switch, onValueChange = {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    onChange(it)
                }),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val size = androidx.compose.animation.core.animateFloatAsState(
                if (active) 1f else 0.82f, animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = 0.55f, stiffness = 180f), label = "Escudo")
            Box(Modifier.size(46.dp).scale(size.value).background(accent.copy(alpha = 0.16f),
                androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Security, null, tint = accent, modifier = Modifier.size(28.dp))
            }
            Text("Protección", Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleMedium)
            Switch(modifier = Modifier.scale(1.14f).padding(horizontal = 4.dp), checked = enabled, onCheckedChange = null, enabled = ready)
        }
        val state = when (status) {
            "Configuración pendiente" -> "Pendiente"
            "Fuera de horario" -> "Fuera de horario"
            else -> status.removePrefix("Protección ").replaceFirstChar { it.uppercase() }
        }
        val metrics = listOf("Contactos" to contacts, "Bloqueos hoy" to blocked.toString(), "Estado" to state)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth.value / LocalDensity.current.fontScale >= 274f) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    metrics.forEach { (label, value) ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label, style = MaterialTheme.typography.labelMedium, color = Color(0xFFD2D6DE))
                            Text(value, color = if (label == "Estado") accent else Color.White,
                                fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    metrics.forEach { (label, value) ->
                        Text("$label · $value", color = if (label == "Estado") accent else Color.White)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SetupGuide(
    role: Boolean, roleAvailable: Boolean, contacts: Boolean, required: Boolean, openSettings: Boolean,
    onActivate: () -> Unit, onContacts: () -> Unit, onRules: () -> Unit
) {
    val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("callguard_policy", 0)
    val done = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(prefs.getBoolean("guide_done", false)) }
    fun dismiss() {
        prefs.edit().putBoolean("guide_done", true).apply()
        done.value = true
    }

    if (!role || !contacts) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (!role) {
                    if (roleAvailable) {
                        SetupAction("Filtro de llamadas", "Activar", onActivate)
                    } else {
                        Text("Este teléfono no admite el filtro de llamadas.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (!role && !contacts) PolicyDivider()
                if (!contacts) {
                    SetupAction(
                        if (required) "Acceso a contactos" else "Mostrar nombres (opcional)",
                        if (openSettings) "Abrir ajustes" else "Permitir", onContacts
                    )
                }
            }
        }
    }
    if (role && (contacts || !required) && !done.value) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ dismiss(); onRules() }, modifier = Modifier.weight(1f)) { Text("Revisar reglas") }
            IconButton(onClick = ::dismiss) { Icon(Icons.Rounded.Close, "Ocultar sugerencia") }
        }
    }
}

@Composable
private fun SetupAction(label: String, action: String, onClick: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth.value / LocalDensity.current.fontScale < 260f
        if (stacked) {
            Column {
                Text(label, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick) { Text(action) }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick) { Text(action) }
            }
        }
    }
}
