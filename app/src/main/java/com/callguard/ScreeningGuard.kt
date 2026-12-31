package com.callguard

import java.util.concurrent.atomic.AtomicBoolean

/** Each call has one winner between the policy worker and the timeout. */
internal class ScreeningGuard {
    private val answered = AtomicBoolean()
    fun claim(): Boolean = answered.compareAndSet(false, true)
    fun isAnswered(): Boolean = answered.get()
}
