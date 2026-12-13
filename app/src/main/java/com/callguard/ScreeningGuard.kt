package com.callguard

import java.util.concurrent.atomic.AtomicBoolean

/** Each call has one winner between the policy worker and the timeout. */
internal class ScreeningGuard {
    private val answered = AtomicBoolean()
    fun claim(): Boolean = answered.compareAndSet(false, true)
    fun isAnswered(): Boolean = answered.get()
}

internal enum class ContactMatch {
    NONE, CONTACT, FAVORITE;

    companion object {
        /** Null marks the end of the cursor. A shared number can have several owners. */
        fun read(nextStarred: () -> Boolean?): ContactMatch {
            var found = NONE
            while (true) {
                when (nextStarred()) {
                    null -> return found
                    true -> return FAVORITE
                    false -> found = CONTACT
                }
            }
        }
    }
}
