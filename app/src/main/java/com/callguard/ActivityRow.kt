package com.callguard

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.CallReceived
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.*
import androidx.compose.ui.graphics.luminance

internal enum class HistoryFilter(val label: String) {
    ALL("Todas"), INCOMING("Entrantes"), OUTGOING("Salientes"), BLOCKED("Bloqueadas"), ALLOWED("Permitidas"), SILENCED("Silenciadas");

    fun accepts(outcome: CallHistoryOutcome): Boolean {
        val category = CallClassification.category(outcome)
        return when (this) {
            ALL -> true
            OUTGOING -> category == CallCategory.OUTGOING
            INCOMING -> category != CallCategory.OUTGOING
            BLOCKED -> category == CallCategory.BLOCKED || category == CallCategory.SILENCED
            SILENCED -> category == CallCategory.SILENCED
            ALLOWED -> category == CallCategory.INCOMING
        }
    }
}

@Composable
internal fun ActivityRow(
    entry: CallHistoryEntry, count: Int, onUnblock: () -> Unit, valid: Boolean, blocked: Boolean, canAllow: Boolean,
    onBlock: () -> Unit, onAllow: () -> Unit, onTemporary: () -> Unit = {}, onDetails: () -> Unit = {}
) {
    val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val (label, icon, tint) = when (CallClassification.category(entry.outcome)) {
        CallCategory.BLOCKED -> Triple("Entrante · Bloqueada", Icons.Rounded.PhoneDisabled, if (light) Color(0xFFA21C31) else Color(0xFFFF929B))
        CallCategory.SILENCED -> Triple("Entrante · Silenciada", Icons.AutoMirrored.Rounded.VolumeOff, if (light) Color(0xFF804900) else Color(0xFFFFCD80))
        CallCategory.OUTGOING ->
            Triple("Saliente", Icons.AutoMirrored.Rounded.CallMade, if (light) Color(0xFF1552A0) else Color(0xFF97C7FF))
        CallCategory.INCOMING -> Triple("Entrante", Icons.AutoMirrored.Rounded.CallReceived, if (light) Color(0xFF00634C) else Color(0xFF71E5B1))
    }
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("callguard_policy",0)
    val masked = prefs.getBoolean("mask",false)
    val name = entry.displayName?.takeUnless { masked } ?: entry.phoneNumber.masked(masked)
    val photo by produceState<android.graphics.Bitmap?>(null, entry.phoneNumber, entry.canonicalNumber, masked, valid) {
        value = null
        if (valid && !masked && prefs.getBoolean("photos",false)) {
            value = withContext(Dispatchers.IO) { contactPhoto(context, entry.canonicalNumber ?: entry.phoneNumber) }
        }
    }
    var confirm by remember(entry,blocked) { mutableStateOf(false) }
    if (confirm) AlertDialog(onDismissRequest = {confirm = false},title = {Text(if (blocked) "¿Desbloquear?" else "¿Bloquear?")},
        text = {Text(name)},confirmButton = { Button({
            confirm = false
            if (blocked) onUnblock() else onBlock()
        }) {Text("Confirmar")} },dismissButton = {TextButton({confirm = false}) {Text("Cancelar")}})
    val swipe = if (!valid) Modifier else Modifier.pointerInput(entry,blocked) {
        var travel = 0f
        detectHorizontalDragGestures(onDragStart = {travel = 0f},
            onDragEnd = {if (kotlin.math.abs(travel) > 72.dp.toPx()) confirm = true}) { change, x ->
            change.consume()
            travel += x
        }
    }
    Row(Modifier.fillMaxWidth().then(swipe), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        photo?.takeUnless { masked }?.let {
            androidx.compose.foundation.Image(it.asImageBitmap(),null,
                Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape))
        } ?: Surface(shape = androidx.compose.foundation.shape.CircleShape, color = tint.copy(alpha = 0.12f)) {
            Icon(icon, null, tint = tint, modifier = Modifier.padding(9.dp).size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(if (count > 1) "$name · $count llamadas" else name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            if (!masked && entry.displayName != null && entry.phoneNumber != "Número privado") {
                Text(entry.phoneNumber.masked(masked), style = MaterialTheme.typography.bodySmall)
            }
            val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.timestamp))
            Text(label, color = tint, style = MaterialTheme.typography.labelMedium)
            Text(date, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            if (entry.reason.isNotEmpty()) Text(entry.reason, style = MaterialTheme.typography.labelSmall)
            LocalRisk.explanation(entry.reason)?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            if (blocked) Text("En lista negra", style = MaterialTheme.typography.labelSmall)
        }
        if (valid) {
            var open by remember(entry) { mutableStateOf(false) }
            Box {
                IconButton(onClick = { open = true }) {
                    Icon(Icons.Rounded.MoreVert, "Acciones para $name")
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text("Detalle y estadísticas") },
                        onClick = { open = false; onDetails() })
                    if (!blocked) DropdownMenuItem(text = { Text("Permitir 1 hora") },
                        onClick = { open = false; onTemporary() })
                    DropdownMenuItem(text = { Text(if (blocked) "Desbloquear" else "Bloquear") },
                        onClick = { open = false; if (blocked) onUnblock() else onBlock() })
                    if (!blocked && canAllow) DropdownMenuItem(text = { Text("Añadir a permitidos") },
                        onClick = { open = false; onAllow() })
                }
            }
        }
    }
}

private fun contactPhoto(ctx: android.content.Context, number: String): android.graphics.Bitmap? = runCatching {
    val uri = android.net.Uri.withAppendedPath(android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
        android.net.Uri.encode(number))
    val resolver = ctx.contentResolver
    val value = resolver.query(uri, arrayOf("photo_thumb_uri"),null,null,null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: return@runCatching null
    val thumb = android.net.Uri.parse(value)
    if (thumb.authority != android.provider.ContactsContract.AUTHORITY) return@runCatching null
    resolver.openInputStream(thumb)?.use { android.graphics.BitmapFactory.decodeStream(it) }
}.getOrNull()
