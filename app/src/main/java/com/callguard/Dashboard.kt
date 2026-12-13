package com.callguard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
        Modifier.fillMaxWidth().background(background,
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
            androidx.compose.animation.Crossfade(targetState = active, label = "Protección") { on ->
                Icon(Icons.Rounded.Security, null, tint = if (on) Color(0xFF71E5B1) else accent,
                    modifier = Modifier.size(if (on) 30.dp else 24.dp))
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
