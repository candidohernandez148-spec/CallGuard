package com.callguard

import android.content.Context
import java.util.Calendar

/** Local, synchronous policy storage for fast Android call-screening decisions. */
internal class CallPolicy(context: Context) {
    private val prefs = context.getSharedPreferences("callguard_policy", Context.MODE_PRIVATE)

    enum class AllowMode { CONTACTS, SAVED_LIST, NOBODY }

    fun isEnabled(): Boolean = prefs.getBoolean("enabled", true)
    fun setEnabled(value: Boolean) { prefs.edit().putBoolean("enabled", value).apply() }

    fun allowMode(): AllowMode = AllowMode.values().getOrElse(
        prefs.getInt("allow_mode", 0).coerceIn(0, AllowMode.values().lastIndex)
    ) { AllowMode.CONTACTS }

    fun setAllowMode(mode: AllowMode) { prefs.edit().putInt("allow_mode", mode.ordinal).apply() }
    fun isScheduleEnabled(): Boolean = prefs.getBoolean("schedule_enabled", false)
    fun scheduleStart(): Int = prefs.getInt("schedule_start", 20 * 60)
    fun scheduleEnd(): Int = prefs.getInt("schedule_end", 6 * 60)
    fun pausedUntil(): Long = prefs.getLong("paused_until", 0L)
    fun setRepeatedAllowed(value: Boolean) { prefs.edit().putBoolean("allow_repeated", value).apply() }
    fun repeatedAllowed(): Boolean = prefs.getBoolean("allow_repeated", true)

    fun setSchedule(enabled: Boolean, startMinute: Int, endMinute: Int) {
        prefs.edit().putBoolean("schedule_enabled", enabled)
            .putInt("schedule_start", startMinute.coerceIn(0, 1439))
            .putInt("schedule_end", endMinute.coerceIn(0, 1439)).apply()
    }

    fun isFilteringNow(now: Calendar = Calendar.getInstance()): Boolean {
        if (!isEnabled()) return false
        if (prefs.getLong("paused_until", 0L) > System.currentTimeMillis()) return false
        if (!prefs.getBoolean("schedule_enabled", false)) return true
        val start = prefs.getInt("schedule_start", 20 * 60)
        val end = prefs.getInt("schedule_end", 6 * 60)
        if (start == end) return true
        val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        return if (start < end) minute in start until end else minute >= start || minute < end
    }

    fun pauseForMinutes(minutes: Int) {
        require(minutes == 30 || minutes == 60 || minutes == 120)
        prefs.edit().putLong("paused_until", System.currentTimeMillis() + minutes * 60_000L).apply()
    }
    fun resume() { prefs.edit().putLong("paused_until", 0L).apply() }

    /** A second call from the same number within three minutes is allowed. */
    fun isRepeated(number: String): Boolean {
        if (!prefs.getBoolean("allow_repeated", true)) return false
        val normalized = number.filter(Char::isDigit)
        if (normalized.isEmpty()) return false
        val now = System.currentTimeMillis()
        val entries = prefs.getStringSet("recent_blocked", emptySet()).orEmpty()
        val match = entries.firstOrNull { entry ->
            val split = entry.lastIndexOf('|')
            split > 0 && entry.substring(0, split) == normalized &&
                entry.substring(split + 1).toLongOrNull()?.let { now - it in 0..180_000L } == true
        }
        if (match != null) return true
        val updated = entries.filter { entry ->
            val split = entry.lastIndexOf('|')
            split > 0 && entry.substring(split + 1).toLongOrNull()?.let { now - it < 180_000L } == true
        }.toMutableSet()
        updated.add("$normalized|$now")
        prefs.edit().putStringSet("recent_blocked", updated).apply()
        return false
    }

    fun addBlocked(number: String?) {
        val value = number?.takeIf { it.isNotBlank() } ?: "Número privado"
        val old = prefs.getStringSet("blocked_history", emptySet()).orEmpty().toMutableSet()
        old.add("${System.currentTimeMillis()}|$value")
        while (old.size > 100) old.minByOrNull { it.substringBefore('|').toLongOrNull() ?: Long.MAX_VALUE }?.let(old::remove)
        prefs.edit().putStringSet("blocked_history", old).apply()
    }

    fun blockedHistory(): List<Pair<Long, String>> =
        prefs.getStringSet("blocked_history", emptySet()).orEmpty().mapNotNull { entry ->
            val split = entry.indexOf('|')
            if (split <= 0) null else entry.substring(0, split).toLongOrNull()?.let {
                it to entry.substring(split + 1)
            }
        }.sortedByDescending { it.first }
}
