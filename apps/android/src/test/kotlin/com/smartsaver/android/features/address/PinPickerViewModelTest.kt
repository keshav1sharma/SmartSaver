package com.smartsaver.android.features.address

import com.smartsaver.android.data.DemoCatalogConnector
import com.smartsaver.android.data.IndianLocalities
import com.smartsaver.android.data.LocalPlacesAutocompleteClient
import com.smartsaver.android.data.PlaceSuggestion
import com.smartsaver.android.data.PlacesAutocompleteClient
import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PinPickerViewModelTest {
    @Test
    fun selectingPresetUpdatesActivePinAndStoreEtas() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val connectors = mapOf(
            PlatformId.BLINKIT to DemoCatalogConnector(PlatformId.BLINKIT),
            PlatformId.ZEPTO to DemoCatalogConnector(PlatformId.ZEPTO),
            PlatformId.INSTAMART to DemoCatalogConnector(PlatformId.INSTAMART),
            PlatformId.BBNOW to DemoCatalogConnector(PlatformId.BBNOW),
        )
        val vm = PinPickerViewModel(
            placesClient = LocalPlacesAutocompleteClient(),
            connectors = connectors,
            scope = scope,
        )
        advanceUntilIdle()

        val initialToken = vm.uiState.value.sessionToken
        val bandra = IndianLocalities.presets.first { it.pincode == "400050" }
        vm.selectPin(bandra)
        advanceUntilIdle()

        assertEquals("400050", vm.uiState.value.selectedPin.pincode)
        assertNotEquals(initialToken, vm.uiState.value.sessionToken)
        assertEquals(11, vm.uiState.value.storeContexts[PlatformId.BLINKIT]?.etaMinutes)
    }

    @Test
    fun autocompleteDebouncesBy400msAndPreservesSessionToken() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val vm = PinPickerViewModel(
            placesClient = LocalPlacesAutocompleteClient(),
            connectors = emptyMap(),
            scope = scope,
            debounceMs = 400L,
        )
        advanceUntilIdle()

        val sessionToken = vm.uiState.value.sessionToken
        vm.onQueryChanged("ban")
        advanceTimeBy(200L)
        assertTrue(vm.uiState.value.suggestions.isEmpty())

        advanceTimeBy(250L)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.suggestions.size)
        assertEquals("400050", vm.uiState.value.suggestions.first().resolvedPin.pincode)
        assertEquals(sessionToken, vm.uiState.value.suggestions.first().sessionToken)
    }

    @Test
    fun autocompleteSkipsShortQueriesAndDedupesTrailingWhitespace() = runTest {
        val calls = AtomicInteger(0)
        val countingClient = object : PlacesAutocompleteClient {
            override suspend fun autocomplete(query: String, sessionToken: String): List<PlaceSuggestion> {
                calls.incrementAndGet()
                return LocalPlacesAutocompleteClient().autocomplete(query, sessionToken)
            }
        }
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val vm = PinPickerViewModel(
            placesClient = countingClient,
            connectors = emptyMap(),
            scope = scope,
            debounceMs = 500L,
        )
        advanceUntilIdle()

        vm.onQueryChanged("ba")
        advanceTimeBy(600L)
        advanceUntilIdle()
        assertEquals(0, calls.get())

        vm.onQueryChanged("ban")
        advanceTimeBy(550L)
        advanceUntilIdle()
        assertEquals(1, calls.get())

        vm.onQueryChanged("ban   ")
        advanceTimeBy(600L)
        advanceUntilIdle()
        assertEquals(1, calls.get())

        vm.onQueryChanged("")
        assertTrue(vm.uiState.value.suggestions.isEmpty())
    }
}
