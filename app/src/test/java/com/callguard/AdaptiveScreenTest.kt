package com.callguard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xxhdpi")
class AdaptiveScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun render(scale: Float) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                MaterialTheme {
                    Box(Modifier.width(328.dp)) {
                        Dashboard("Protección activa", "1234", 12, true, true) {}
                    }
                }
            }
        }
    }

    @Test fun threeColumnsAtStandardSize() {
        render(1f)
        val columns = listOf("Contactos", "Bloqueos", "Estado").map {
            compose.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        assertTrue(columns.zipWithNext().all { (a,b) -> a.right <= b.left && a.top == b.top })
        compose.onNodeWithText("Activa").assertIsDisplayed()
    }

    @Test fun enlargedTextStacksMetrics() {
        render(1.6f)
        val rows = listOf("Contactos · 1234", "Bloqueos · 12", "Estado · Activa").map {
            compose.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        assertTrue(rows.zipWithNext().all { (a,b) -> a.bottom <= b.top })
    }

    @Test fun historyFiltersSeparateOutgoingAndSilenced() {
        for (outcome in CallHistoryOutcome.entries) {
            assertTrue(HistoryFilter.ALL.accepts(outcome))
            assertFalse(HistoryFilter.ALLOWED.accepts(outcome) && HistoryFilter.BLOCKED.accepts(outcome))
        }
        assertTrue(HistoryFilter.BLOCKED.accepts(CallHistoryOutcome.SILENCED))
        assertFalse(HistoryFilter.ALLOWED.accepts(CallHistoryOutcome.OUTGOING_DETECTED))
        assertTrue(HistoryFilter.ALLOWED.accepts(CallHistoryOutcome.INCOMING_DETECTED))
    }
}
