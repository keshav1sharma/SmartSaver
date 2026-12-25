package com.smartsaver.core.domain

import com.smartsaver.core.connectors.AccountPreferences
import com.smartsaver.core.connectors.CheckoutHandoffDescriptor
import com.smartsaver.core.connectors.CheckoutSyncResult
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.DesiredCartItem
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.connectors.StoreOffer
import com.smartsaver.core.model.AddressSyncMode
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.AuthSignals
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.model.ProviderCapabilities
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.RateLimits
import com.smartsaver.core.model.ShadowCartLedger
import com.smartsaver.core.model.WarmMode
import com.smartsaver.core.model.WebViewRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CheckoutHandoffCoordinatorTest {

    @Test
    fun buildsBlinkitModeBShareCartAndModeAPreload() {
        val blinkitConfig = configFor(
            platformId = PlatformId.BLINKIT,
            origin = "https://blinkit.com",
            cartTransferMode = CartTransferMode.SHARE_CART_DEEPLINK,
            handoffSupport = AppHandoffSupport.DIRECT_CART,
            checkoutCandidates = listOf("https://blinkit.com/cart"),
            fallbackUrl = "https://blinkit.com/checkout",
            androidPackages = listOf("com.grofers.customerapp"),
        )
        val coordinator = CheckoutHandoffCoordinator(
            connectors = mapOf(
                PlatformId.BLINKIT to StubHandoffConnector(
                    CheckoutHandoffDescriptor(
                        platformId = PlatformId.BLINKIT,
                        checkoutUrl = "https://blinkit.com/checkout",
                        appHandoffSupport = AppHandoffSupport.DIRECT_CART,
                        shareCartDeeplink = "https://blinkit.com/share/cart/xyz",
                        localStoragePreload = mapOf("cart" to """{"items":[1]}"""),
                    ),
                ),
            ),
            configsByPlatform = mapOf(PlatformId.BLINKIT to blinkitConfig),
        )

        val modeB = coordinator.buildHandoff(
            PlatformId.BLINKIT,
            CheckoutSyncResult(synced = true),
            StoreContext(PlatformId.BLINKIT, "addr-1"),
            CheckoutHandoffMode.MODE_B_NATIVE_APP,
        )
        assertIs<CheckoutHandoffResult.NativeReady>(modeB)
        assertEquals("https://blinkit.com/share/cart/xyz", modeB.payload.launchCandidates.first())
        assertEquals(listOf("com.grofers.customerapp"), modeB.payload.androidPackages)

        val modeA = coordinator.buildHandoff(
            PlatformId.BLINKIT,
            CheckoutSyncResult(synced = true),
            StoreContext(PlatformId.BLINKIT, "addr-1"),
            CheckoutHandoffMode.MODE_A_WEBVIEW,
        )
        assertIs<CheckoutHandoffResult.WebViewReady>(modeA)
        assertEquals(mapOf("cart" to """{"items":[1]}"""), modeA.payload.localStoragePreload)
        assertEquals(listOf("https", "upi"), modeA.payload.allowedNavigationSchemes)
    }

    @Test
    fun enforcesZeptoModeAOnlyAndInstamartClearIndexedDb() {
        val zeptoConfig = configFor(
            platformId = PlatformId.ZEPTO,
            origin = "https://www.zepto.com",
            cartTransferMode = CartTransferMode.LOCAL_STORAGE_PRELOAD,
            handoffSupport = AppHandoffSupport.UNSUPPORTED,
            handoffNote = "Checkout in SmartSaver WebView",
            fallbackUrl = "https://www.zepto.com/cart",
        )
        val instamartConfig = configFor(
            platformId = PlatformId.INSTAMART,
            origin = "https://www.swiggy.com",
            cartTransferMode = CartTransferMode.SERVER_REST,
            handoffSupport = AppHandoffSupport.CLEAR_FIRST_TIP,
            fallbackUrl = "https://www.swiggy.com/instamart/checkout",
        )
        val coordinator = CheckoutHandoffCoordinator(
            connectors = mapOf(
                PlatformId.ZEPTO to StubHandoffConnector(
                    CheckoutHandoffDescriptor(
                        platformId = PlatformId.ZEPTO,
                        checkoutUrl = "https://www.zepto.com/cart",
                        appHandoffSupport = AppHandoffSupport.UNSUPPORTED,
                        localStoragePreload = mapOf("cart-store" to "{}"),
                    ),
                ),
                PlatformId.INSTAMART to StubHandoffConnector(
                    CheckoutHandoffDescriptor(
                        platformId = PlatformId.INSTAMART,
                        checkoutUrl = "https://www.swiggy.com/instamart/checkout",
                        appHandoffSupport = AppHandoffSupport.CLEAR_FIRST_TIP,
                        clearIndexedDbBeforeLoad = true,
                    ),
                ),
            ),
            configsByPlatform = mapOf(
                PlatformId.ZEPTO to zeptoConfig,
                PlatformId.INSTAMART to instamartConfig,
            ),
        )

        val zeptoNative = coordinator.buildHandoff(
            PlatformId.ZEPTO,
            CheckoutSyncResult(synced = true),
            StoreContext(PlatformId.ZEPTO, "addr-1"),
            CheckoutHandoffMode.MODE_B_NATIVE_APP,
        )
        assertIs<CheckoutHandoffResult.Rejected>(zeptoNative)
        assertTrue(zeptoNative.reason.contains("WebView"))

        val instamartWeb = coordinator.buildHandoff(
            PlatformId.INSTAMART,
            CheckoutSyncResult(synced = true),
            StoreContext(PlatformId.INSTAMART, "addr-1"),
            CheckoutHandoffMode.MODE_A_WEBVIEW,
        )
        assertIs<CheckoutHandoffResult.WebViewReady>(instamartWeb)
        assertTrue(instamartWeb.payload.clearIndexedDbBeforeLoad)
    }

    @Test
    fun excludesDisallowedShareCartDeeplinkSchemesAndOrigins() {
        val config = configFor(
            platformId = PlatformId.BLINKIT,
            origin = "https://blinkit.com",
            cartTransferMode = CartTransferMode.SHARE_CART_DEEPLINK,
            handoffSupport = AppHandoffSupport.DIRECT_CART,
            fallbackUrl = "https://blinkit.com/cart",
        )
        listOf("javascript:alert(1)", "intent://evil/#Intent;end", "https://evil.example/share/1").forEach { badLink ->
            val coordinator = CheckoutHandoffCoordinator(
                connectors = mapOf(
                    PlatformId.BLINKIT to StubHandoffConnector(
                        CheckoutHandoffDescriptor(
                            platformId = PlatformId.BLINKIT,
                            checkoutUrl = "https://blinkit.com/cart",
                            appHandoffSupport = AppHandoffSupport.DIRECT_CART,
                            shareCartDeeplink = badLink,
                        ),
                    ),
                ),
                configsByPlatform = mapOf(PlatformId.BLINKIT to config),
            )
            val result = coordinator.buildHandoff(
                PlatformId.BLINKIT,
                CheckoutSyncResult(synced = true),
                StoreContext(PlatformId.BLINKIT, "addr-1"),
                CheckoutHandoffMode.MODE_B_NATIVE_APP,
            )
            assertIs<CheckoutHandoffResult.NativeReady>(result)
            assertTrue(badLink !in result.payload.launchCandidates)
        }
    }

    @Test
    fun rejectsNonAllowlistedCheckoutUrl() {
        val config = configFor(
            platformId = PlatformId.BLINKIT,
            origin = "https://blinkit.com",
            cartTransferMode = CartTransferMode.SHARE_CART_DEEPLINK,
            handoffSupport = AppHandoffSupport.DIRECT_CART,
            fallbackUrl = "https://blinkit.com/cart",
        )
        val coordinator = CheckoutHandoffCoordinator(
            connectors = mapOf(
                PlatformId.BLINKIT to StubHandoffConnector(
                    CheckoutHandoffDescriptor(
                        platformId = PlatformId.BLINKIT,
                        checkoutUrl = "https://evil-phish.example/checkout",
                        appHandoffSupport = AppHandoffSupport.DIRECT_CART,
                    ),
                ),
            ),
            configsByPlatform = mapOf(PlatformId.BLINKIT to config),
        )

        val result = coordinator.buildHandoff(
            PlatformId.BLINKIT,
            CheckoutSyncResult(synced = true),
            StoreContext(PlatformId.BLINKIT, "addr-1"),
            CheckoutHandoffMode.MODE_A_WEBVIEW,
        )
        assertIs<CheckoutHandoffResult.Rejected>(result)
    }

    private fun configFor(
        platformId: PlatformId,
        origin: String,
        cartTransferMode: CartTransferMode,
        handoffSupport: AppHandoffSupport,
        handoffNote: String? = null,
        checkoutCandidates: List<String> = emptyList(),
        fallbackUrl: String,
        androidPackages: List<String> = emptyList(),
    ) = ProviderConfig(
        schemaVersion = 1,
        platformId = platformId,
        publishSeq = 1L,
        minClientVersion = "1.0.0",
        enabled = true,
        allowedOrigins = listOf(origin),
        capabilities = ProviderCapabilities(
            guestSearch = true,
            warmMode = WarmMode.NONE,
            addressSyncMode = AddressSyncMode.HEADER,
            cartTransferMode = cartTransferMode,
            appHandoffSupport = handoffSupport,
            appHandoffNote = handoffNote,
        ),
        feeSlabs = FeeSlabs(9900, 19900, 2500, 9900, 1500, 400),
        rateLimits = RateLimits(2, 60_000, 600_000),
        authSignals = AuthSignals(),
        webviewRules = WebViewRules(allowNavigationSchemes = listOf("https", "upi", "intent")),
        deepLinks = DeepLinks(
            androidPackages = androidPackages,
            checkoutCandidates = checkoutCandidates,
            fallbackWebUrl = fallbackUrl,
        ),
    )

    private class StubHandoffConnector(
        private val descriptor: CheckoutHandoffDescriptor,
    ) : StoreConnector {
        override val platformId: PlatformId = descriptor.platformId
        override suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext =
            StoreContext(platformId, pin.addressId)

        override suspend fun search(query: String, context: StoreContext, pin: DeliveryPin): List<StoreOffer> = emptyList()

        override suspend fun fetchLiveBill(
            items: List<DesiredCartItem>,
            account: AccountPreferences,
            context: StoreContext,
            pin: DeliveryPin,
        ): CartQuote? = null

        override suspend fun syncCheckoutCart(
            items: List<DesiredCartItem>,
            policy: PreExistingCartPolicy,
            ledger: ShadowCartLedger?,
            context: StoreContext,
            pin: DeliveryPin,
        ): CheckoutSyncResult = CheckoutSyncResult(synced = true)

        override fun buildCheckoutHandoff(
            syncResult: CheckoutSyncResult,
            context: StoreContext,
        ): CheckoutHandoffDescriptor = descriptor

        override suspend fun signOut() = Unit
    }
}
