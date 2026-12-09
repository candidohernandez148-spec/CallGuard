package com.callguard

import android.content.Context
import java.util.Calendar

/** Local call policy and minimal on-device history. */
internal class CallPolicy(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("callguard_policy", Context.MODE_PRIVATE)
    private val ownRegion by lazy { CountryCode.ownRegion(appContext) }

    enum class AllowMode { CONTACTS, SAVED_LIST, NOBODY }

    fun isEnabled() = prefs.getBoolean("enabled", true)
    fun setEnabled(value: Boolean) { prefs.edit().putBoolean("enabled", value).apply() }
    fun allowMode() = AllowMode.values().getOrElse(
        prefs.getInt("allow_mode", 0).coerceIn(0, AllowMode.values().lastIndex)
    ) { AllowMode.CONTACTS }
    fun setAllowMode(mode: AllowMode) { prefs.edit().putInt("allow_mode", mode.ordinal).apply() }

    fun isScheduleEnabled() = prefs.getBoolean("schedule_enabled", false)
    fun scheduleStart() = prefs.getInt("schedule_start", 20 * 60)
    fun scheduleEnd() = prefs.getInt("schedule_end", 6 * 60)
    fun setSchedule(enabled: Boolean, startMinute: Int, endMinute: Int) {
        prefs.edit().putBoolean("schedule_enabled", enabled)
            .putInt("schedule_start", startMinute.coerceIn(0, 1439))
            .putInt("schedule_end", endMinute.coerceIn(0, 1439)).apply()
    }

    fun pausedUntil() = prefs.getLong("paused_until", 0L)
    fun isPaused() = pausedUntil() > System.currentTimeMillis()
    fun pauseForMinutes(minutes: Int) {
        require(minutes == 30 || minutes == 60 || minutes == 120)
        prefs.edit().putLong("paused_until", System.currentTimeMillis() + minutes * 60_000L).apply()
    }
    fun resume() { prefs.edit().putLong("paused_until", 0L).apply() }

    fun isFilteringNow(now: Calendar = Calendar.getInstance()): Boolean {
        if (!isEnabled() || isPaused()) return false
        if (!isScheduleEnabled()) return true
        val start = scheduleStart()
        val end = scheduleEnd()
        if (start == end) return true
        val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        return if (start < end) minute in start until end else minute >= start || minute < end
    }

    fun repeatedAllowed() = prefs.getBoolean("allow_repeated", true)
    fun setRepeatedAllowed(value: Boolean) { prefs.edit().putBoolean("allow_repeated", value).apply() }

    fun recentCallbacksAllowed() = prefs.getBoolean("allow_recent", true)
    fun setRecentCallbacksAllowed(value: Boolean) { prefs.edit().putBoolean("allow_recent", value).apply() }

    fun blockForeignEnabled() = prefs.getBoolean("block_foreign", false)
    fun setBlockForeignEnabled(value: Boolean) { prefs.edit().putBoolean("block_foreign", value).apply() }

    fun silenceBlockedEnabled() = prefs.getBoolean("silence_blocked", false)
    fun setSilenceBlockedEnabled(value: Boolean) { prefs.edit().putBoolean("silence_blocked", value).apply() }

    fun notificationsEnabled() = prefs.getBoolean("notify_blocked", false)
    fun setNotificationsEnabled(value: Boolean) { prefs.edit().putBoolean("notify_blocked", value).apply() }

    /** A repeat caller gets through on the second attempt within three minutes. */
    fun isRepeated(number: String): Boolean {
        if (!repeatedAllowed()) return false
        val now = System.currentTimeMillis()
        val entries = prefs.getStringSet(KEY_RECENT_BLOCKED, emptySet()).orEmpty()
        val match = entries.firstOrNull { entry ->
            val split = entry.indexOf('|')
            split > 0 && PhoneNumbers.matches(entry.substring(0, split), number, ownRegion) &&
                entry.substring(split + 1).toLongOrNull()?.let { CallDecision.isTimestampWithinWindow(it, now, REPEAT_WINDOW_MS) } == true
        }
        if (match != null) return true
        val updated = entries.filterTo(mutableSetOf()) { entry ->
            val split = entry.indexOf('|')
            split > 0 && entry.substring(split + 1).toLongOrNull()?.let { CallDecision.isTimestampWithinWindow(it, now, REPEAT_WINDOW_MS) } == true
        }
        updated.add("$number|$now")
        while (updated.size > MAX_RECENT_BLOCKED) {
            updated.minByOrNull { it.substringAfterLast('|').toLongOrNull() ?: Long.MIN_VALUE }?.let(updated::remove)
        }
        prefs.edit().putStringSet(KEY_RECENT_BLOCKED, updated).apply()
        return false
    }

    /** Remember numbers dialed by the user for seven days; outgoing call details are supplied by Telecom. */
    fun rememberOutgoing(number: String) {
        if (!recentCallbacksAllowed()) return
        val now = System.currentTimeMillis()
        val entries = prefs.getStringSet(KEY_OUTGOING, emptySet()).orEmpty()
        val updated = entries.filterTo(mutableSetOf()) { entry ->
            val split = entry.indexOf('|')
            split > 0 && entry.substring(split + 1).toLongOrNull()?.let { CallDecision.isTimestampWithinWindow(it, now, CALLBACK_WINDOW_MS) } == true &&
                !PhoneNumbers.matches(entry.substring(0, split), number, ownRegion)
        }
        updated.add("$number|$now")
        while (updated.size > MAX_OUTGOING) {
            updated.minByOrNull { it.substringAfterLast('|').toLongOrNull() ?: Long.MIN_VALUE }?.let(updated::remove)
        }
        prefs.edit().putStringSet(KEY_OUTGOING, updated).commit()
    }

    fun wasRecentlyCalled(number: String): Boolean {
        if (!recentCallbacksAllowed()) return false
        return prefs.getStringSet(KEY_OUTGOING, emptySet()).orEmpty().any { entry ->
            val split = entry.indexOf('|')
            split > 0 && entry.substringAfterLast('|').toLongOrNull()?.let { CallDecision.isTimestampWithinWindow(it, System.currentTimeMillis(), CALLBACK_WINDOW_MS) } == true &&
                PhoneNumbers.matches(entry.substring(0, split), number, ownRegion)
        }
    }

    fun addBlocked(number: String?, silenced: Boolean = false) {
        val value = number?.takeIf { it.isNotBlank() } ?: "Número privado"
        val old = prefs.getStringSet(KEY_BLOCKED_HISTORY, emptySet()).orEmpty().toMutableSet()
        old.add("${System.currentTimeMillis()}|${if (silenced) "S|" else ""}$value")
        while (old.size > MAX_HISTORY) {
            old.minByOrNull { it.substringBefore('|').toLongOrNull() ?: Long.MAX_VALUE }?.let(old::remove)
        }
        prefs.edit().putStringSet(KEY_BLOCKED_HISTORY, old).commit()
    }

    fun blockedHistory(): List<Pair<Long, String>> =
        prefs.getStringSet(KEY_BLOCKED_HISTORY, emptySet()).orEmpty().mapNotNull { entry ->
            val split = entry.indexOf('|')
            if (split <= 0) null else entry.substring(0, split).toLongOrNull()?.let { timestamp ->
                val value = entry.substring(split + 1)
                timestamp to if (value.startsWith("S|")) "Silenciada · ${value.substring(2)}" else value
            }
        }.sortedByDescending { it.first }

    private companion object {
        const val KEY_RECENT_BLOCKED = "recent_blocked"
        const val KEY_OUTGOING = "outgoing_numbers"
        const val KEY_BLOCKED_HISTORY = "blocked_history"
        const val REPEAT_WINDOW_MS = 180_000L
        const val CALLBACK_WINDOW_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_RECENT_BLOCKED = 100
        const val MAX_OUTGOING = 50
        const val MAX_HISTORY = 100
    }
}
