package com.callguard.domain.settings

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

internal data class WindowRule(val target: String, val days: String, val start: LocalTime,
                               val end: LocalTime, val first: LocalDate?, val last: LocalDate?) {
    init {
        require(days.matches(Regex("[1-7]{1,7}")))
        require(first == null || last == null || first <= last)
    }
    fun applies(now: LocalDateTime): Boolean {
        val time = now.toLocalTime()
        val day = if (start > end && time < end) now.minusDays(1) else now
        if (day.dayOfWeek.value.toString() !in days) return false
        if (first != null && day.toLocalDate() < first || last != null && day.toLocalDate() > last) return false
        return if (start < end) time >= start && time < end else time >= start || time < end
    }
    fun encode() = listOf(target, days, start, end, first ?: "", last ?: "").joinToString("|")
    companion object {
        fun parse(raw: String): WindowRule {
            val p = raw.split('|')
            require(p.size == 6)
            require(p[2].length == 5 && p[3].length == 5)
            return WindowRule(p[0], p[1], LocalTime.parse(p[2]), LocalTime.parse(p[3]),
                p[4].takeIf(String::isNotBlank)?.let(LocalDate::parse),
                p[5].takeIf(String::isNotBlank)?.let(LocalDate::parse))
        }
    }
}

internal fun List<WindowRule>.scheduledProfile(now: LocalDateTime): Profile? =
    firstOrNull { it.applies(now) }?.let { Profile.read(it.target) }
