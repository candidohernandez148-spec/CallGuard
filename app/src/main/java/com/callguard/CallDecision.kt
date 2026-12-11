package com.callguard

/** Pure allow/deny decision and policy predicates for local call screening. */
internal object CallDecision {
    fun isTimestampWithinWindow(timestamp: Long, now: Long, windowMs: Long): Boolean {
        if (windowMs < 0L || timestamp > now) return false
        // Avoid overflow when preferences contain corrupt/extreme timestamps.
        val age = runCatching { Math.subtractExact(now, timestamp) }.getOrNull() ?: return false
        return age in 0L..windowMs
    }

    fun requiresContactsPermission(
        mode: CallPolicy.AllowMode,
        blockForeignNumbers: Boolean
    ): Boolean = mode == CallPolicy.AllowMode.CONTACTS ||
        (mode != CallPolicy.AllowMode.NOBODY && blockForeignNumbers)

    fun isWithinSchedule(minuteOfDay: Int, startMinute: Int, endMinute: Int): Boolean {
        val minute = minuteOfDay.coerceIn(0, 1439)
        val start = startMinute.coerceIn(0, 1439)
        val end = endMinute.coerceIn(0, 1439)
        if (start == end) return true
        return if (start < end) minute in start until end else minute >= start || minute < end
    }

    /**
     * Whether the repeat-caller exception may apply to this call. In SAVED_LIST mode contacts
     * have no special status, so the answer must not depend on whether the contacts provider
     * was queried (it is skipped unless another rule needs it).
     */
    fun isRepeatExceptionApplicable(
        mode: CallPolicy.AllowMode,
        filteringNow: Boolean,
        hasNumber: Boolean,
        onAllowlist: Boolean,
        inContacts: Boolean,
        recentlyCalled: Boolean
    ): Boolean = filteringNow && hasNumber &&
        mode != CallPolicy.AllowMode.NOBODY &&
        !onAllowlist && !recentlyCalled &&
        !(mode == CallPolicy.AllowMode.CONTACTS && inContacts)

    /**
     * A pause is active while its end is in the future, but never for longer than the longest
     * pause the app offers. If the clock was set back, a stale end time would otherwise keep
     * protection off for days.
     */
    fun isPauseActive(pausedUntil: Long, now: Long, maxPauseMs: Long): Boolean {
        if (maxPauseMs < 0L || pausedUntil <= now) return false
        val remaining = runCatching { Math.subtractExact(pausedUntil, now) }.getOrNull() ?: return false
        return remaining <= maxPauseMs
    }

    /** Timestamp of a stored blocked-call entry, in either the v2 or the legacy format. */
    fun blockedEntryTimestamp(entry: String): Long? {
        val parts = entry.split('|')
        return if (parts.firstOrNull() == "v2") parts.getOrNull(1)?.toLongOrNull()
        else parts.firstOrNull()?.toLongOrNull()
    }

    /** A user-reported spam number is blocked unless the caller is explicitly trusted. */
    fun shouldBlockReportedSpam(
        filteringNow: Boolean,
        isReportedSpam: Boolean,
        isTrusted: Boolean
    ): Boolean = filteringNow && isReportedSpam && !isTrusted

    fun shouldBlockForeignNumber(
        filteringNow: Boolean,
        isForeign: Boolean,
        isKnown: Boolean
    ): Boolean = filteringNow && isForeign && !isKnown

    fun shouldAllow(
        mode: CallPolicy.AllowMode,
        filteringNow: Boolean,
        hasNumber: Boolean,
        onAllowlist: Boolean,
        inContacts: Boolean,
        recentlyCalled: Boolean,
        repeatedCaller: Boolean
    ): Boolean = when {
        mode == CallPolicy.AllowMode.NOBODY && filteringNow -> false
        !filteringNow -> true
        !hasNumber -> false
        onAllowlist -> true
        recentlyCalled -> true
        mode == CallPolicy.AllowMode.SAVED_LIST -> repeatedCaller
        inContacts -> true
        repeatedCaller && mode != CallPolicy.AllowMode.NOBODY -> true
        else -> false
    }
}
