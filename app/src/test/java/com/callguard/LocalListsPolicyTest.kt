package com.callguard

import com.callguard.domain.screening.AllowMode
import com.callguard.domain.screening.CallDecision
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalListsPolicyTest {
    @Test
    fun manualBlocklistOverridesContactsAndAllowlist() {
        assertFalse(
            CallDecision.shouldAllowWithLists(
                mode = AllowMode.CONTACTS,
                filteringNow = true,
                hasNumber = true,
                onBlocklist = true,
                onAllowlist = true,
                blockedByFavorites = false,
                foreignUnknown = false,
                inContacts = true,
                recentlyCalled = false,
                repeatedCaller = true
            )
        )
    }

    @Test
    fun allowlistOverridesFavoritesAndInternationalFilterExceptNobodyMode() {
        assertTrue(
            CallDecision.shouldAllowWithLists(
                mode = AllowMode.CONTACTS,
                filteringNow = true,
                hasNumber = true,
                onBlocklist = false,
                onAllowlist = true,
                blockedByFavorites = true,
                foreignUnknown = true,
                inContacts = false,
                recentlyCalled = false,
                repeatedCaller = false
            )
        )
        assertFalse(
            CallDecision.shouldAllowWithLists(
                mode = AllowMode.NOBODY,
                filteringNow = true,
                hasNumber = true,
                onBlocklist = false,
                onAllowlist = true,
                blockedByFavorites = false,
                foreignUnknown = false,
                inContacts = false,
                recentlyCalled = false,
                repeatedCaller = false
            )
        )
    }

    @Test
    fun favoritesOnlyBlocksNonFavoritesOnlyWhileFilteringIsActive() {
        assertTrue(CallDecision.shouldBlockByFavorites(true, true, false))
        assertFalse(CallDecision.shouldBlockByFavorites(true, true, true))
        assertFalse(CallDecision.shouldBlockByFavorites(false, true, false))
        assertFalse(CallDecision.shouldBlockByFavorites(true, false, false))
    }

    @Test
    fun favoritesFilterRequiresContactsPermission() {
        assertTrue(
            CallDecision.requiresContactsPermission(
                AllowMode.SAVED_LIST,
                blockForeignNumbers = false,
                favoritesOnly = true
            )
        )
        assertFalse(
            CallDecision.requiresContactsPermission(
                AllowMode.SAVED_LIST,
                blockForeignNumbers = false
            )
        )
    }

    @Test
    fun inactiveProtectionDoesNotApplyManualLists() {
        assertTrue(
            CallDecision.shouldAllowWithLists(
                mode = AllowMode.CONTACTS,
                filteringNow = false,
                hasNumber = true,
                onBlocklist = true,
                onAllowlist = false,
                blockedByFavorites = true,
                foreignUnknown = true,
                inContacts = false,
                recentlyCalled = false,
                repeatedCaller = false
            )
        )
    }

    @Test
    fun blocklistIsAppliedBeforeAllOtherRules() {
        for (mode in AllowMode.values()) {
            assertFalse(
                CallDecision.shouldAllowWithLists(
                    mode = mode,
                    filteringNow = true,
                    hasNumber = true,
                    onBlocklist = true,
                    onAllowlist = false,
                    blockedByFavorites = false,
                    foreignUnknown = false,
                    inContacts = true,
                    recentlyCalled = true,
                    repeatedCaller = true
                )
            )
        }
    }
}
