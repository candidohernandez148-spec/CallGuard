package com.callguard

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
    @org.junit.After fun closeDatabase() = Vault.closeForTests()
    @org.junit.Before fun useTestKey() { Vault.keyProvider = { javax.crypto.spec.SecretKeySpec(ByteArray(32){42}, "AES") } }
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

    @Test fun setupActionsAreDirectAndReadableAtLargeSize() {
        val role = androidx.compose.runtime.mutableStateOf(false)
        val contacts = androidx.compose.runtime.mutableStateOf(false)
        var rulesOpened = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                MaterialTheme {
                    Column(Modifier.width(300.dp)) {
                        SetupGuide(
                            role = role.value, roleAvailable = true, contacts = contacts.value,
                            required = true, openSettings = false,
                            onActivate = { role.value = true },
                            onContacts = { contacts.value = true },
                            onRules = { rulesOpened = true }
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Revisar reglas").assertDoesNotExist()
        compose.onNodeWithText("Activar").assertIsDisplayed().performClick()
        compose.onNodeWithText("Activar").assertDoesNotExist()
        compose.onNodeWithText("Permitir").assertIsDisplayed().performClick()
        compose.onNodeWithText("Permitir").assertDoesNotExist()
        compose.onNodeWithText("Revisar reglas").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(rulesOpened) }
        compose.onNodeWithText("Revisar reglas").assertDoesNotExist()
    }

    @Test fun emptyHistoryExplainsPrivateModeWithoutShowingStats() {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("callguard_policy", 0)
            .edit().putBoolean("private_mode", true).apply()
        section(CallGuardSection.ACTIVITY)
        compose.onNodeWithText("Historial en pausa por el modo privado.").assertIsDisplayed()
        compose.onNodeWithText("Resumen", substring = true).assertDoesNotExist()
    }

    @Test fun threeColumnsAtStandardSize() {
        render(1f)
        val columns = listOf("Contactos", "Bloqueos hoy", "Estado").map {
            compose.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        assertTrue(columns.zipWithNext().all { (a,b) -> a.right <= b.left && a.top == b.top })
        compose.onNodeWithText("Activa").assertIsDisplayed()
    }

    @Test fun enlargedTextStacksMetrics() {
        render(1.6f)
        val rows = listOf("Contactos · 1234", "Bloqueos hoy · 12", "Estado · Activa").map {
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

    private fun section(section: CallGuardSection) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                MaterialTheme {
                    val scroll = androidx.compose.foundation.rememberScrollState()
                    Box(Modifier.width(328.dp).verticalScroll(scroll)) { CallPolicyControls(section) }
                }
            }
        }
    }

    @Test fun rulesExpandAndCollapseAtLargeSize() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        assertTrue(CallGuardPreferences(context).addBlockedNumber("+529981234567"))
        section(CallGuardSection.RULES)
        compose.onNodeWithText("Ver lista (1)").performScrollTo().performClick()
        compose.onNodeWithText("Quitar").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Ocultar lista").performScrollTo().performClick()
        compose.onNodeWithText("Quitar").assertDoesNotExist()
    }

    @Test fun activityFiltersRenderedEventsAtLargeSize() {
        val policy = CallPolicy(org.robolectric.RuntimeEnvironment.getApplication())
        policy.recordCall(100L, "+529981234567", "Ejemplo A", CallHistoryDirection.INCOMING,
            CallHistoryOutcome.BLOCKED)
        policy.recordCall(200L, "+529991234567", "Ejemplo B", CallHistoryDirection.INCOMING,
            CallHistoryOutcome.INCOMING_DETECTED)
        section(CallGuardSection.ACTIVITY)
        compose.onNodeWithText("Bloqueadas y silenciadas").assertDoesNotExist()
        compose.onNodeWithText("Resumen (2)").performScrollTo().performClick()
        compose.onNodeWithText("Bloqueadas y silenciadas").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Resumen (2)").performScrollTo().performClick()
        compose.onNodeWithText("Bloqueadas y silenciadas").assertDoesNotExist()
        compose.onNodeWithText("Bloqueadas").performScrollTo().performClick()
        compose.onNodeWithText("Ejemplo A").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Ejemplo B").assertDoesNotExist()
        compose.onNodeWithText("Permitidas").performScrollTo().performClick()
        compose.onNodeWithText("Ejemplo B").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Ejemplo A").assertDoesNotExist()
    }

    @Test fun settingsSwitchThemeAndRequireRetentionConfirmation() {
        val vm = CallGuardViewModel(org.robolectric.RuntimeEnvironment.getApplication())
        compose.setContent {
            CallGuardTheme(vm.theme) {
                val scroll = androidx.compose.foundation.rememberScrollState()
                androidx.compose.foundation.layout.Column(Modifier.width(328.dp).verticalScroll(scroll)) {
                    SettingsScreen(vm, "Protección activa", true, true, true) {}
                }
            }
        }
        compose.onNodeWithText("Claro").performClick()
        compose.runOnIdle { assertEquals(AppTheme.LIGHT, vm.theme) }
        compose.onNodeWithText("7 días").performScrollTo().performClick()
        compose.onNodeWithText("Cancelar").performClick()
        compose.runOnIdle { assertEquals(0, vm.days) }
        compose.onNodeWithText("15 días").performScrollTo().performClick()
        compose.onNodeWithText("Aplicar").performClick()
        compose.runOnIdle { assertEquals(15, vm.days) }
        compose.onNodeWithText("Diagnóstico").performScrollTo().assertIsDisplayed()
    }

    @Test fun silencedFilterAndSelectionRequireConfirmation() {
        val policy = CallPolicy(org.robolectric.RuntimeEnvironment.getApplication())
        policy.recordCall(100L, "+529981234567", "Silencio", CallHistoryDirection.INCOMING,
            CallHistoryOutcome.SILENCED)
        policy.recordCall(200L, "+529991234567", "Bloqueo", CallHistoryDirection.INCOMING,
            CallHistoryOutcome.BLOCKED)
        section(CallGuardSection.ACTIVITY)
        compose.onNodeWithText("Silenciadas").performScrollTo().performClick()
        compose.onNodeWithText("Silencio").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Bloqueo").assertDoesNotExist()
        compose.onNodeWithText("Seleccionar").performScrollTo().performClick()
        compose.onNode(isToggleable()).performScrollTo().performClick()
        compose.onNodeWithText("Eliminar (1)").performScrollTo().performClick()
        compose.onNodeWithText("Cancelar").performClick()
        assertEquals(2,policy.callHistory().size)
    }
}
