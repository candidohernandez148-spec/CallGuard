package com.callguard

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneDisabled
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import androidx.compose.ui.graphics.luminance

internal enum class HistoryFilter(val label: String) {
    ALL("Todas"), BLOCKED("Bloqueadas"), ALLOWED("Permitidas");

    fun accepts(outcome: CallHistoryOutcome) = when (this) {
        ALL -> true
        BLOCKED -> outcome == CallHistoryOutcome.BLOCKED || outcome == CallHistoryOutcome.SILENCED
        ALLOWED -> outcome == CallHistoryOutcome.ALLOWED || outcome == CallHistoryOutcome.INCOMING_DETECTED
    }
}

@Composable
internal fun ActivityRow(
    entry: CallHistoryEntry, count: Int, onUnblock: () -> Unit, valid: Boolean, blocked: Boolean, canAllow: Boolean,
    onBlock: () -> Unit, onAllow: () -> Unit
) {
    val (label, icon, tint) = when (entry.outcome) {
        CallHistoryOutcome.BLOCKED -> Triple("Bloqueada", Icons.Rounded.PhoneDisabled, Color(0xFFFF929B))
        CallHistoryOutcome.SILENCED -> Triple("Silenciada", Icons.AutoMirrored.Rounded.VolumeOff, Color(0xFFFFCD80))
        CallHistoryOutcome.PLACED, CallHistoryOutcome.OUTGOING_DETECTED ->
            Triple("Saliente", Icons.AutoMirrored.Rounded.CallMade, Color(0xFF97C7FF))
        else -> Triple("Entrante", Icons.Rounded.Call, Color(0xFF71E5B1))
    }
    val name = entry.displayName ?: entry.phoneNumber
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(if (count > 1) "$name · $count llamadas" else name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            if (entry.displayName != null && entry.phoneNumber != "Número privado") {
                Text(entry.phoneNumber, style = MaterialTheme.typography.bodySmall)
            }
            val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.timestamp))
            Text("$label · $date", color = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) Color(0xFF32455E) else tint, style = MaterialTheme.typography.labelMedium)
            if (blocked) Text("En lista negra", style = MaterialTheme.typography.labelSmall)
        }
        if (valid) {
            var open by remember(entry) { mutableStateOf(false) }
            Box {
                IconButton(onClick = { open = true }) {
                    Icon(Icons.Rounded.MoreVert, "Acciones para $name")
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text(if (blocked) "Desbloquear" else "Bloquear") },
                        onClick = { open = false; if (blocked) onUnblock() else onBlock() })
                    if (!blocked && canAllow) DropdownMenuItem(text = { Text("Añadir a permitidos") },
                        onClick = { open = false; onAllow() })
                }
            }
        }
    }
}
