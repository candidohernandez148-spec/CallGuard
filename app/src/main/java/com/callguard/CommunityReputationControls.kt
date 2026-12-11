package com.callguard

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

@Composable
internal fun CommunityReputationControls() {
    val context = LocalContext.current
    val client = remember { CommunityReputationClient(context) }
    var enabled by remember { mutableStateOf(client.isEnabled()) }
    var latest by remember { mutableStateOf(client.latestResult()) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Text(
                "Reputación comunitaria",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Consultar números recibidos", modifier = Modifier.weight(1f))
                Switch(
                    checked = enabled,
                    onCheckedChange = {
                        client.setEnabled(it)
                        enabled = it
                    }
                )
            }
            Text(
                if (enabled) {
                    "Activado: después de responder cada llamada, CallGuard puede enviar el número en formato internacional al servidor para consultar reportes agregados. La consulta nunca retrasa ni bloquea una llamada."
                } else {
                    "Desactivado. Los números permanecen en el teléfono y no se consultan en el servidor. Actívalo solo si aceptas compartir el número de llamadas recibidas para esta consulta."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "La señal es orientativa; un resultado desconocido no significa que el número sea seguro. Se necesitan al menos 3 reportes y un 60% de coincidencia en el mismo motivo para mostrar consenso. Esto genera una advertencia, no un bloqueo automático.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (latest != null) {
                val result = latest!!
                val summary = when (result.signal) {
                    "reported_spam" -> "Coincidencia comunitaria"
                    "insufficient_consensus" -> "Reportes recibidos, sin consenso suficiente"
                    else -> "Sin reportes comunitarios"
                }
                Text("Última consulta: $summary", fontWeight = FontWeight.SemiBold)
                if (result.leadingCategory != null) {
                    Text(
                        "MOTIVO PRINCIPAL · ${communityCategoryLabel(result.leadingCategory)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    "${result.number} · ${result.reportCount} ${if (result.reportCount == 1) "reporte" else "reportes"}",
                    style = MaterialTheme.typography.bodySmall
                )
                val warning = when (result.signal) {
                    "reported_spam" -> "Advertencia: varios usuarios coinciden en que podría ser una llamada no deseada. Es una señal comunitaria, no una verificación del hecho."
                    "insufficient_consensus" -> "Advertencia: existen reportes, pero no alcanzan el consenso requerido. No se debe tratar este número como spam confirmado."
                    else -> "Sin datos comunitarios. Esto no significa que el número sea seguro."
                }
                Text(
                    warning,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    "Consultado: ${DateFormat.getDateTimeInstance().format(Date(result.checkedAtMillis))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("${CommunityReputationClient.API_BASE}/report")
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Reportar un número")
            }
            Text(
                "Los reportes se envían voluntariamente mediante el formulario web y su verificación antiabuso. Consulta la política de privacidad antes de enviarlos.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun communityCategoryLabel(category: String): String = when (category) {
    "SCAM" -> "Posible estafa o fraude"
    "IMPERSONATION" -> "Suplantación de identidad"
    "TELEMARKETING" -> "Ventas y publicidad"
    "ROBOCALL" -> "Llamada automatizada"
    "DEBT_COLLECTION" -> "Cobranza"
    "SURVEY" -> "Encuestas y sondeos"
    "SILENT_CALL" -> "Llamada silenciosa o abandonada"
    "HARASSMENT" -> "Acoso o amenazas"
    "OTHER" -> "Otro motivo no deseado"
    else -> "Motivo no identificado"
}
