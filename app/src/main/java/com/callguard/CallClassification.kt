package com.callguard

import com.callguard.domain.history.CallHistoryOutcome

// Wire codes match rust/src/identity.rs. Stored history still uses the original enum names.
internal enum class CallCategory(val code: Int) {
    INCOMING(1), OUTGOING(2), BLOCKED(3), SILENCED(4)
}

internal enum class AlertContent(val code: Int) {
    SUPPRESS(0), GENERIC(1), CONTACT(2), NUMBER(3), WITHHELD(4)
}

internal object CallClassification {
    private val engine by lazy {
        try { NativeFilter() } catch (_: LinkageError) { null }
    }

    // Resolve the six stable outcomes once, outside the per-row rendering path.
    private val categories by lazy {
        CallHistoryOutcome.entries.associateWith { outcome ->
            val (code, fallback) = when (outcome) {
                CallHistoryOutcome.INCOMING_DETECTED -> 1 to CallCategory.INCOMING
                CallHistoryOutcome.OUTGOING_DETECTED -> 2 to CallCategory.OUTGOING
                CallHistoryOutcome.BLOCKED -> 3 to CallCategory.BLOCKED
                CallHistoryOutcome.SILENCED -> 4 to CallCategory.SILENCED
                CallHistoryOutcome.ALLOWED -> 5 to CallCategory.INCOMING
                CallHistoryOutcome.PLACED -> 6 to CallCategory.OUTGOING
            }
            val result = try { engine?.nativeClassify(code) } catch (_: LinkageError) { null }
            CallCategory.entries.find { it.code == result } ?: fallback
        }
    }

    fun category(outcome: CallHistoryOutcome) = categories.getValue(outcome)

    fun alert(enabled: Boolean, privateMode: Boolean, hidden: Boolean,
              hasName: Boolean, hasNumber: Boolean): AlertContent {
        val result = try {
            engine?.nativeAlert(enabled, privateMode, hidden, hasName, hasNumber)
        } catch (_: LinkageError) { null }
        return when {
            !enabled || privateMode -> AlertContent.SUPPRESS
            hidden -> AlertContent.GENERIC
            result != null -> AlertContent.entries.find { it.code == result } ?: AlertContent.SUPPRESS
            hasName -> AlertContent.CONTACT
            hasNumber -> AlertContent.NUMBER
            else -> AlertContent.WITHHELD
        }
    }
}
