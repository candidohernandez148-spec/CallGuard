package com.callguard.domain.screening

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
