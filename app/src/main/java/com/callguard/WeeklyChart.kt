package com.callguard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.*

internal fun dailyCounts(rows: List<CallHistoryEntry>, zone: ZoneId, today: LocalDate) =
    rows.filter { HistoryFilter.BLOCKED.accepts(it.outcome) }
        .map { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
        .filter { !it.isAfter(today) }.groupingBy { it }.eachCount()

@Composable
internal fun WeeklyChart(rows: List<CallHistoryEntry>) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val counts = remember(rows,zone,today) { dailyCounts(rows,zone,today) }
    val week = (6L downTo 0L).map { today.minusDays(it) }
    val max = week.maxOf { counts[it] ?: 0 }.coerceAtLeast(1)
    val month = counts.filterKeys { it >= today.withDayOfMonth(1) }.values.sum()
    Text("Bloqueadas y silenciadas · Historial disponible",style = MaterialTheme.typography.labelMedium)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        week.forEach { date ->
            val n = counts[date] ?: 0
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Text(n.toString(),style = MaterialTheme.typography.labelSmall)
                Box(Modifier.height(46.dp),contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.width(14.dp).height((2f+44f*n/max).dp)
                        .background(MaterialTheme.colorScheme.primary,RoundedCornerShape(4.dp)))
                }
                Text(date.dayOfMonth.toString(),style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    Text("Hoy ${counts[today] ?: 0} · 7 días ${week.sumOf { counts[it] ?: 0 }} · Mes $month",
        style = MaterialTheme.typography.bodySmall)
}
