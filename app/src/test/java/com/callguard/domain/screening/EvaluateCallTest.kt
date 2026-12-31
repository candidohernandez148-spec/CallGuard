package com.callguard.domain.screening

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EvaluateCallTest {
    private class Call : ScreeningSession {
        override var status = ScreeningStatus.ACTIVE
        override var mode = AllowMode.CONTACTS
        override var hasNumber = true
        override var strictContacts = false
        override var options = ScreeningOptions(
            contactsPermission = true, favoritesOnly = false, blockForeign = false,
            meeting = false, trackBursts = false
        )
        val rules = mutableSetOf<String>()
        val reads = mutableListOf<String>()
        private fun matches(key: String): Boolean {
            reads += key
            return key in rules
        }
        override fun blocked() = matches("blocked")
        override fun emergency() = matches("emergency")
        override fun blockedCountry() = matches("country")
        override fun blockedPattern() = matches("pattern")
        override fun blockedPrefix() = matches("prefix")
        override fun temporary() = matches("temporary")
        override fun allowed() = matches("allowed")
        override fun spam() = matches("spam")
        override fun contact(lookup: Boolean) =
            if (lookup && matches("contacts")) ContactMatch.CONTACT else ContactMatch.NONE
        override fun recent() = matches("recent")
        override fun foreign() = matches("foreign")
        override fun burstReason(preview: Boolean) =
            if (matches("burst/$preview")) "Llamada insistente" else null
        override fun repeated(preview: Boolean) = matches("repeat/$preview")
    }

    @Test fun earlyDecisionsDoNotTouchListsOrContacts() {
        val call = Call()
        call.hasNumber = false
        call.mode = AllowMode.NOBODY
        call.status = ScreeningStatus.PAUSED
        assertEquals(Decision(true, "Pausa temporal"), EvaluateCall(call))
        call.status = ScreeningStatus.ACTIVE
        assertEquals(Decision(false, "Modo Nadie"), EvaluateCall(call))
        call.mode = AllowMode.CONTACTS
        assertEquals(Decision(false, "Número oculto"), EvaluateCall(call))
        assertTrue(call.reads.isEmpty())
    }

    @Test fun explicitBlocksAndEmergencyWinBeforeAddressBookAccess() {
        val call = Call()
        call.rules.addAll(listOf("blocked", "emergency", "country", "temporary", "contacts"))
        assertEquals(Decision(false, "Lista negra"), EvaluateCall(call))
        assertEquals(listOf("blocked"), call.reads)
        call.rules.remove("blocked")
        assertEquals(Decision(true, "Contacto de emergencia"), EvaluateCall(call))
        call.rules.remove("emergency")
        assertEquals(Decision(false, "País bloqueado"), EvaluateCall(call))
        assertFalse("contacts" in call.reads)
    }

    @Test fun previewIsForwardedToBothStatefulChecks() {
        val call = Call()
        call.options = call.options.copy(trackBursts = true)
        call.rules += "repeat/true"
        assertEquals(Decision(true, "Repetición permitida"), EvaluateCall(call, preview = true))
        assertTrue("burst/true" in call.reads)
        assertFalse(call.reads.any { it.endsWith("/false") })
        call.rules += "burst/false"
        assertEquals(Decision(false, "Llamada insistente"), EvaluateCall(call))
        assertFalse("repeat/false" in call.reads)
    }

    @Test fun missingPermissionDoesNotProveThatACallerIsUnknown() {
        val call = Call()
        call.options = call.options.copy(contactsPermission = false, meeting = true, trackBursts = true)
        call.rules.addAll(listOf("spam", "burst/false"))
        assertEquals(Decision(false, "Sin acceso a contactos"), EvaluateCall(call))
        assertFalse("contacts" in call.reads)
        assertFalse("burst/false" in call.reads)
    }

    @Test fun meetingDoesNotSilenceStrongerBlocks() {
        val call = Call()
        call.options = call.options.copy(meeting = true, blockForeign = true)
        assertEquals(Decision(false, "Reunión", silence = true), EvaluateCall(call))
        call.rules += "foreign"
        assertEquals(Decision(false, "Internacional desconocido"), EvaluateCall(call))
    }
}
