package com.callguard

/** Pure allow/deny decision and policy predicates for local call screening. */
internal object CallDecision {
    fun isTimestampWithinWindow(timestamp: Long, now: Long, windowMs: Long): Boolean =
        windowMs >= 0L && timestamp >= now - windowMs && timestamp <= now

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
