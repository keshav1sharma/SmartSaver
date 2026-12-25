package com.smartsaver.android.features.accounts

import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class FakeAccountSessionStore : AccountSessionStore {
    val generations = mutableMapOf<PlatformId, Long>()
    val clearedPlatforms = mutableListOf<PlatformId>()

    override suspend fun incrementSessionGeneration(platformId: PlatformId): Long {
        val next = (generations[platformId] ?: 0L) + 1L
        generations[platformId] = next
        return next
    }

    override suspend fun clearCookies(platformId: PlatformId) {
        clearedPlatforms.add(platformId)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AccountsViewModelTest {
    @Test
    fun connectAndDisconnectFlowResetsSessionGenerationAndClearsCookies() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val sessionStore = FakeAccountSessionStore()
        val vm = AccountsViewModel(sessionStore = sessionStore, scope = scope)

        vm.openCoachingSheet(PlatformId.ZEPTO)
        assertEquals(PlatformId.ZEPTO, vm.uiState.value.coachingStore)

        vm.proceedToWebViewSignIn()
        assertEquals(PlatformId.ZEPTO, vm.uiState.value.signInStore)

        vm.confirmSignedIn(PlatformId.ZEPTO)
        assertTrue(vm.uiState.value.accounts.getValue(PlatformId.ZEPTO).isConnected)

        vm.setMembershipTier(PlatformId.ZEPTO, "Zepto Pass")
        vm.toggleWalletCredit(PlatformId.ZEPTO, true)
        assertEquals("Zepto Pass", vm.uiState.value.preferencesByPlatform().getValue(PlatformId.ZEPTO).manualMembershipTier)
        assertTrue(vm.uiState.value.preferencesByPlatform().getValue(PlatformId.ZEPTO).includeWalletCredit)

        vm.disconnect(PlatformId.ZEPTO)
        advanceUntilIdle()

        val zeptoState = vm.uiState.value.accounts.getValue(PlatformId.ZEPTO)
        assertFalse(zeptoState.isConnected)
        assertFalse(zeptoState.includeWalletCredit)
        assertEquals(1L, zeptoState.sessionGeneration)
        assertEquals(listOf(PlatformId.ZEPTO), sessionStore.clearedPlatforms)
    }
}
