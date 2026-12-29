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

private class FakeAccountSessionStore(
    initialGenerations: Map<PlatformId, Long> = emptyMap(),
    initialSignedIn: Set<PlatformId> = emptySet(),
    var savedPhone: String? = null,
) : AccountSessionStore {
    val generations = initialGenerations.toMutableMap()
    val signedIn = initialSignedIn.toMutableSet()
    val clearedPlatforms = mutableListOf<PlatformId>()

    override suspend fun getSessionGeneration(platformId: PlatformId): Long =
        generations[platformId] ?: 0L

    override suspend fun incrementSessionGeneration(platformId: PlatformId): Long {
        val next = (generations[platformId] ?: 0L) + 1L
        generations[platformId] = next
        return next
    }

    override suspend fun clearCookies(platformId: PlatformId) {
        signedIn.remove(platformId)
        clearedPlatforms.add(platformId)
    }

    override suspend fun isSignedIn(platformId: PlatformId): Boolean = platformId in signedIn

    override suspend fun getSavedPhoneNumber(): String? = savedPhone

    override suspend fun savePhoneNumber(phone: String) {
        savedPhone = phone
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AccountsViewModelTest {
    @Test
    fun connectAndDisconnectFlowResetsSessionGenerationAndClearsCookies() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val sessionStore = FakeAccountSessionStore(initialGenerations = mapOf(PlatformId.ZEPTO to 2L))
        val vm = AccountsViewModel(sessionStore = sessionStore, scope = scope)
        advanceUntilIdle()

        assertEquals(2L, vm.uiState.value.accounts.getValue(PlatformId.ZEPTO).sessionGeneration)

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

        var disconnectedObservedInCallback = false
        vm.disconnect(PlatformId.ZEPTO) {
            disconnectedObservedInCallback = !vm.uiState.value.accounts.getValue(PlatformId.ZEPTO).isConnected
        }
        advanceUntilIdle()

        val zeptoState = vm.uiState.value.accounts.getValue(PlatformId.ZEPTO)
        assertTrue(disconnectedObservedInCallback)
        assertFalse(zeptoState.isConnected)
        assertFalse(zeptoState.includeWalletCredit)
        assertEquals(3L, zeptoState.sessionGeneration)
        assertEquals(listOf(PlatformId.ZEPTO), sessionStore.clearedPlatforms)
    }

    @Test
    fun quickOtpFlowHydratesSessionSavesPhoneAndSupportsFallbackToWebView() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val sessionStore = FakeAccountSessionStore(
            initialSignedIn = setOf(PlatformId.INSTAMART),
            savedPhone = "9876543210",
        )
        val vm = AccountsViewModel(sessionStore = sessionStore, scope = scope)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.accounts.getValue(PlatformId.INSTAMART).isConnected)
        assertEquals("9876543210", vm.uiState.value.savedPhoneNumber)

        vm.openCoachingSheet(PlatformId.BLINKIT)
        vm.proceedToQuickOtpSignIn()
        assertEquals(PlatformId.BLINKIT, vm.uiState.value.quickOtpSignInStore)

        vm.switchQuickOtpToWebViewSignIn()
        assertEquals(null, vm.uiState.value.quickOtpSignInStore)
        assertEquals(PlatformId.BLINKIT, vm.uiState.value.signInStore)

        vm.savePhoneNumber("+91 91234 56789")
        advanceUntilIdle()
        assertEquals("9123456789", vm.uiState.value.savedPhoneNumber)
        assertEquals("9123456789", sessionStore.savedPhone)

        vm.confirmSignedIn(PlatformId.BLINKIT)
        assertTrue(vm.uiState.value.accounts.getValue(PlatformId.BLINKIT).isConnected)
        assertEquals(null, vm.uiState.value.signInStore)
    }
}
