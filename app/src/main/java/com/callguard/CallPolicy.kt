package com.callguard

import android.content.Context
import java.util.Calendar
import android.util.Base64

/** One locally stored filtered-call record. */
internal data class BlockedCallEntry(
    val timestamp: Long,
    val displayName: String?,
    val phoneNumber: String,
    val silenced: Boolean
)

internal enum class CallHistoryDirection { INCOMING, OUTGOING }
internal enum class CallHistoryOutcome { INCOMING_DETECTED, OUTGOING_DETECTED, ALLOWED, BLOCKED, SILENCED, PLACED }

internal data class CallHistoryEntry(
    val timestamp: Long,
    val displayName: String?,
    val phoneNumber: String,
    val direction: CallHistoryDirection,
    val outcome: CallHistoryOutcome,
    val reason: String = ""
)

/** Local call policy and minimal on-device history. */
internal class CallPolicy(context: Context, private val account: android.telecom.PhoneAccountHandle? = null) {
    private val appContext = context.applicationContext
    private val vault by lazy { Vault.of(appContext) }
    private val prefs = appContext.getSharedPreferences("callguard_policy", Context.MODE_PRIVATE)
    val ownRegion by lazy { CountryCode.ownRegion(appContext, account) }

    private val profile = Profile.read(prefs.getString("profile",null))
    private fun option(key: String) = profile.prefix + key
    fun rotatingProtection() = prefs.getBoolean(option("rotating"), false)
    fun setRotating(value: Boolean) { prefs.edit().putBoolean(option("rotating"),value).apply() }

    enum class AllowMode { CONTACTS, SAVED_LIST, NOBODY }

    fun isEnabled() = prefs.getBoolean("enabled", true)
    fun setEnabled(value: Boolean) { prefs.edit().putBoolean("enabled", value).apply(); GuardWidget.refresh(appContext) }
    fun allowMode() = AllowMode.values().getOrElse(
        prefs.getInt(option("allow_mode"), 0).coerceIn(0, AllowMode.values().lastIndex)
    ) { AllowMode.CONTACTS }
    fun setAllowMode(mode: AllowMode) { prefs.edit().putInt(option("allow_mode"), mode.ordinal).apply() }

    fun isScheduleEnabled() = prefs.getBoolean(option("schedule_enabled"), false)
    fun scheduleStart() = prefs.getInt(option("schedule_start"), 20 * 60)
    fun scheduleEnd() = prefs.getInt(option("schedule_end"), 6 * 60)
    fun setSchedule(enabled: Boolean, startMinute: Int, endMinute: Int) {
        prefs.edit().putBoolean(option("schedule_enabled"), enabled)
            .putInt(option("schedule_start"), startMinute.coerceIn(0, 1439))
            .putInt(option("schedule_end"), endMinute.coerceIn(0, 1439)).apply()
    }

    fun pausedUntil() = prefs.getLong("paused_until", 0L)
    fun isPaused() = CallDecision.isPauseActive(pausedUntil(), System.currentTimeMillis(), MAX_PAUSE_MS)
    fun pauseForMinutes(minutes: Int) {
        require(minutes == 30 || minutes == 60 || minutes == 120)
        prefs.edit().putLong("paused_until", System.currentTimeMillis() + minutes * 60_000L).apply()
    }
    fun resume() { prefs.edit().putLong("paused_until", 0L).apply() }

    fun isFilteringNow(now: Calendar = Calendar.getInstance()): Boolean {
        if (!isEnabled() || isPaused()) return false
        if (!isScheduleEnabled()) return true
        val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        return CallDecision.isWithinSchedule(minute, scheduleStart(), scheduleEnd())
    }

    fun strictContacts() = prefs.getBoolean(option("strict_contacts"), true)
    fun setStrictContacts(value: Boolean) { prefs.edit().putBoolean(option("strict_contacts"), value).apply() }

    fun repeatedAllowed() = prefs.getBoolean(option("allow_repeated"), false)
    fun setRepeatedAllowed(value: Boolean) { prefs.edit().putBoolean(option("allow_repeated"), value).apply() }

    fun recentCallbacksAllowed() = prefs.getBoolean(option("allow_recent"), false)
    fun setRecentCallbacksAllowed(value: Boolean) { prefs.edit().putBoolean(option("allow_recent"), value).apply() }

    fun blockForeignEnabled() = prefs.getBoolean(option("block_foreign"), false)
    fun setBlockForeignEnabled(value: Boolean) { prefs.edit().putBoolean(option("block_foreign"), value).apply() }

    fun favoritesOnlyEnabled() = prefs.getBoolean(option("favorites_only"), false)
    fun setFavoritesOnlyEnabled(value: Boolean) { prefs.edit().putBoolean(option("favorites_only"), value).apply() }

    fun silenceBlockedEnabled() = prefs.getBoolean(option("silence_blocked"), profile == Profile.REST)
    fun setSilenceBlockedEnabled(value: Boolean) { prefs.edit().putBoolean(option("silence_blocked"), value).apply() }

    fun notificationsEnabled() = prefs.getBoolean("notify_blocked", false)
    fun setNotificationsEnabled(value: Boolean) { prefs.edit().putBoolean("notify_blocked", value).apply() }

    /** A repeat caller gets through on the second attempt within three minutes. */
    fun isRepeated(number: String, preview: Boolean = false): Boolean {
        synchronized(storageLock) {
        if (privateMode() || !repeatedAllowed()) return false
        val now = System.currentTimeMillis()
        val entries = vault.get(KEY_RECENT_BLOCKED)
        val match = entries.firstOrNull { entry ->
            val split = entry.indexOf('|')
            split > 0 && PhoneNumbers.matches(entry.substring(0, split), number, ownRegion) &&
                entry.substring(split + 1).toLongOrNull()?.let { CallDecision.isTimestampWithinWindow(it, now, REPEAT_WINDOW_MS) } == true
        }
        if (match != null) return true
        if (preview) return false
        val updated = entries.filterTo(mutableSetOf()) { entry ->
            val split = entry.indexOf('|')
            split > 0 && entry.substring(split + 1).toLongOrNull()?.let { CallDecision.isTimestampWithinWindow(it, now, REPEAT_WINDOW_MS) } == true
        }
        val normalized = PhoneNumbers.toE164(number, ownRegion) ?: number
        updated.add("$normalized|$now")
        while (updated.size > MAX_RECENT_BLOCKED) {
            updated.minByOrNull { it.substringAfterLast('|').toLongOrNull() ?: Long.MIN_VALUE }?.let(updated::remove)
        }
        vault.put(KEY_RECENT_BLOCKED to updated)
        return false
            }
    }

    /** Remember numbers dialed by the user for seven days; outgoing call details are supplied by Telecom. */
    fun rememberOutgoing(number: String) {
        synchronized(storageLock) {
        if (privateMode() || !recentCallbacksAllowed()) return
        val now = System.currentTimeMillis()
        val entries = vault.get(KEY_OUTGOING)
        val updated = entries.filterTo(mutableSetOf()) { entry ->
            val split = entry.indexOf('|')
            split > 0 && entry.substring(split + 1).toLongOrNull()?.let { CallDecision.isTimestampWithinWindow(it, now, CALLBACK_WINDOW_MS) } == true &&
                !PhoneNumbers.matches(entry.substring(0, split), number, ownRegion)
        }
        val normalized = PhoneNumbers.toE164(number, ownRegion) ?: number
        updated.add("$normalized|$now")
        while (updated.size > MAX_OUTGOING) {
            updated.minByOrNull { it.substringAfterLast('|').toLongOrNull() ?: Long.MIN_VALUE }?.let(updated::remove)
        }
        vault.put(KEY_OUTGOING to updated)
            }
    }

    fun wasRecentlyCalled(number: String): Boolean {
        synchronized(storageLock) {
        if (privateMode() || !recentCallbacksAllowed()) return false
        return vault.get(KEY_OUTGOING).any { entry ->
            val split = entry.indexOf('|')
            split > 0 && entry.substringAfterLast('|').toLongOrNull()?.let { CallDecision.isTimestampWithinWindow(it, System.currentTimeMillis(), CALLBACK_WINDOW_MS) } == true &&
                PhoneNumbers.matches(entry.substring(0, split), number, ownRegion)
        }
            }
    }

    /** Store a normal incoming or outgoing call without changing the screening decision. */
    fun recordCall(
        timestamp: Long,
        number: String?,
        displayName: String?,
        direction: CallHistoryDirection,
        outcome: CallHistoryOutcome,
        reason: String = ""
    ) {
        synchronized(storageLock) {
        if (privateMode()) return
        val value = number?.takeIf { it.isNotBlank() } ?: "Número privado"
        val name = displayName?.trim()?.takeIf { it.isNotEmpty() && it != value }.orEmpty()
        val entries = vault.get(KEY_CALL_HISTORY).toMutableSet()
        val prefix = "v1|" + timestamp.coerceAtLeast(0L) + "|" + direction.name + "|"
        val encoded = encodeHistoryField(value)
        if (entries.any { it.startsWith(prefix) && it.substringAfterLast('|') == encoded }) return
        entries.add(listOf(
            "v1", timestamp.coerceAtLeast(0L).toString(), direction.name, outcome.name,
            encodeHistoryField(name), encodeHistoryField(reason), encodeHistoryField(value)
        ).joinToString("|"))
        while (entries.size > MAX_CALL_HISTORY) {
            entries.minByOrNull { it.split('|').getOrNull(1)?.toLongOrNull() ?: Long.MAX_VALUE }
                ?.let(entries::remove)
        }
        vault.put(KEY_CALL_HISTORY to entries)
            }
    }

    fun privateMode() = prefs.getBoolean("private_mode", false)
    fun mask() = prefs.getBoolean("mask", false)
    fun lockEnabled() = prefs.getBoolean("app_lock", false)

    fun todayBlocked(): Int = synchronized(storageLock) {
        val now = System.currentTimeMillis()
        val start = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        vault.get(KEY_BLOCKED_HISTORY).count {
            (CallDecision.blockedEntryTimestamp(it) ?: 0L) in start..now
        }
    }

    fun pruneHistory(now: Long = System.currentTimeMillis()) = synchronized(storageLock) {
        val days = prefs.getInt("retention", 0)
        if (days !in listOf(7,15,30)) return@synchronized
        val updates = mutableListOf<Pair<String, Set<String>>>()
        var changed = false
        for (key in listOf(KEY_CALL_HISTORY, KEY_BLOCKED_HISTORY, KEY_RECENT_BLOCKED, KEY_OUTGOING, "bursts")) {
            val entries = vault.get(key)
            val cutoff = now - when (key) {
                KEY_RECENT_BLOCKED, "bursts" -> REPEAT_WINDOW_MS
                KEY_OUTGOING -> CALLBACK_WINDOW_MS
                else -> days * 86_400_000L
            }
            val kept = entries.filterTo(mutableSetOf()) { line ->
                val ts = when (key) {
                    KEY_CALL_HISTORY -> line.split('|', limit = 3).getOrNull(1)?.toLongOrNull()
                    KEY_BLOCKED_HISTORY -> CallDecision.blockedEntryTimestamp(line)
                    else -> line.substringAfterLast('|').toLongOrNull()
                }
                ts != null && ts >= cutoff
            }
            if (kept.size != entries.size) {
                changed = true
                updates.add(key to kept)
            }
        }
        if (changed) {
            vault.put(*updates.toTypedArray())
            if (blockedHistory().isEmpty()) BlockedCallNotifier.clear(appContext)
        }
    }

    fun clearHistory() = synchronized(storageLock) {
        prefs.edit().remove("latency").remove("errors").apply()
        vault.put(KEY_CALL_HISTORY to emptySet(), KEY_BLOCKED_HISTORY to emptySet(),
            KEY_RECENT_BLOCKED to emptySet(), KEY_OUTGOING to emptySet(), "bursts" to emptySet())
    }

    fun callHistory(): List<CallHistoryEntry> = synchronized(storageLock) {
        vault.get(KEY_CALL_HISTORY).mapNotNull(::parseCallHistoryEntry)
            .sortedByDescending { it.timestamp }
    }

    private fun parseCallHistoryEntry(entry: String): CallHistoryEntry? {
        val parts = entry.split('|')
        if (parts.size !in 6..7 || parts[0] != "v1") return null
        val timestamp = parts[1].toLongOrNull() ?: return null
        val direction = runCatching { CallHistoryDirection.valueOf(parts[2]) }.getOrNull() ?: return null
        val outcome = runCatching { CallHistoryOutcome.valueOf(parts[3]) }.getOrNull() ?: return null
        val name = decodeHistoryField(parts[4]).takeIf(String::isNotBlank)
        val number = decodeHistoryField(parts.last()).ifBlank { "Número privado" }
        return CallHistoryEntry(timestamp, name, number, direction, outcome, if (parts.size == 7) decodeHistoryField(parts[5]) else "")
    }

    fun addBlocked(number: String?, silenced: Boolean = false, displayName: String? = null, timestamp: Long = System.currentTimeMillis()) {
        synchronized(storageLock) {
        if (privateMode()) return
        val value = number?.takeIf { it.isNotBlank() } ?: "Número privado"
        val name = displayName?.trim()?.takeIf { it.isNotEmpty() && it != value }.orEmpty()
        val old = vault.get(KEY_BLOCKED_HISTORY).toMutableSet()
        if (old.any { it.startsWith("v2|$timestamp|") && it.substringAfterLast('|') == encodeHistoryField(value) }) return
        old.add(listOf(
            "v2",
            timestamp.toString(),
            if (silenced) "S" else "B",
            encodeHistoryField(name),
            encodeHistoryField(value)
        ).joinToString("|"))
        while (old.size > MAX_HISTORY) {
            old.minByOrNull { CallDecision.blockedEntryTimestamp(it) ?: Long.MIN_VALUE }?.let(old::remove)
        }
        vault.put(KEY_BLOCKED_HISTORY to old)
            }
    }

    fun blockedHistory(): List<BlockedCallEntry> = synchronized(storageLock) {
        vault.get(KEY_BLOCKED_HISTORY).mapNotNull(::parseHistoryEntry)
            .sortedByDescending { it.timestamp }
    }

    private fun parseHistoryEntry(entry: String): BlockedCallEntry? {
        val parts = entry.split('|')
        if (parts.size >= 5 && parts[0] == "v2") {
            val timestamp = parts[1].toLongOrNull() ?: return null
            val silenced = parts[2] == "S"
            val name = decodeHistoryField(parts[3]).takeIf(String::isNotBlank)
            val number = decodeHistoryField(parts[4]).ifBlank { "Número privado" }
            return BlockedCallEntry(timestamp, name, number, silenced)
        }
        // Preserve records created by previous app versions.
        if (parts.size >= 2) {
            val timestamp = parts[0].toLongOrNull() ?: return null
            val legacy = entry.substringAfter('|')
            val silenced = legacy.startsWith("S|")
            val number = if (silenced) legacy.substring(2) else legacy
            return BlockedCallEntry(timestamp, null, number.ifBlank { "Número privado" }, silenced)
        }
        return null
    }

    private fun encodeHistoryField(value: String): String =
        Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun decodeHistoryField(value: String): String = runCatching {
        String(Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8)
    }.getOrDefault("")

    private companion object {
        val storageLock = Any()
        const val KEY_RECENT_BLOCKED = "recent_blocked"
        const val KEY_OUTGOING = "outgoing_numbers"
        const val KEY_BLOCKED_HISTORY = "blocked_history"
        const val KEY_CALL_HISTORY = "call_history"
        const val REPEAT_WINDOW_MS = 180_000L
        const val CALLBACK_WINDOW_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_PAUSE_MS = 120L * 60_000L
        const val MAX_RECENT_BLOCKED = 100
        const val MAX_OUTGOING = 50
        const val MAX_HISTORY = 100
        const val MAX_CALL_HISTORY = 200
    }
}
