package com.callguard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.callguard.domain.history.CallHistoryEntry
import com.callguard.domain.history.CallHistoryOutcome
import java.time.*

internal fun dailyCounts(rows: List<CallHistoryEntry>, zone: ZoneId, today: LocalDate) =
    rows.filter { HistoryFilter.BLOCKED.accepts(it.outcome) }
        .map { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
        .filter { !it.isAfter(today) }.groupingBy { it }.eachCount()

@Composable
internal fun WeeklyChart(rows: List<CallHistoryEntry>) {
    var zone by remember { mutableStateOf(ZoneId.systemDefault()) }
    var today by remember { mutableStateOf(LocalDate.now(zone)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val refresh = object : Runnable {
            override fun run() {
                zone = ZoneId.systemDefault()
                today = LocalDate.now(zone)
                val midnight = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                handler.postDelayed(this, (midnight - System.currentTimeMillis()).coerceAtLeast(1L))
            }
        }
        refresh.run()
        onPauseOrDispose { handler.removeCallbacks(refresh) }
    }
    val counts = remember(rows,zone,today) { dailyCounts(rows,zone,today) }
    val week = (6L downTo 0L).map { today.minusDays(it) }
    var selected by remember(today) { mutableStateOf<LocalDate?>(null) }
    val max = week.maxOf { counts[it] ?: 0 }.coerceAtLeast(1)
    val month = counts.filterKeys { it >= today.withDayOfMonth(1) }.values.sum()
    Text("Bloqueadas y silenciadas",style = MaterialTheme.typography.labelMedium)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        week.forEach { date ->
            val n = counts[date] ?: 0
            Column(modifier = Modifier.weight(1f).clickable { selected = if (date == selected) null else date }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Text(n.toString(),style = MaterialTheme.typography.labelSmall)
                Box(Modifier.height(46.dp),contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.width(14.dp).height((46f*n/max).dp)
                        .background(if (selected == date) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,RoundedCornerShape(4.dp)))
                }
                Text(date.dayOfMonth.toString(),style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    selected?.let { date ->
        val events = rows.filter { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() == date }
        Text("$date · Bloqueadas ${events.count { it.outcome == CallHistoryOutcome.BLOCKED }} · Silenciadas ${events.count { it.outcome == CallHistoryOutcome.SILENCED }}")
    }
    Text("Hoy ${counts[today] ?: 0} · 7 días ${week.sumOf { counts[it] ?: 0 }} · Mes $month",
        style = MaterialTheme.typography.bodySmall)
}
