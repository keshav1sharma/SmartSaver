package com.smartsaver.core.db

import com.smartsaver.core.config.ProviderConfigStore
import com.smartsaver.core.config.VerificationResult
import com.smartsaver.core.model.AddressSyncMode
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.AuthSignals
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.DeepLinks
import com.smartsaver.core.model.FeeSlabs
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderCapabilities
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.RateLimits
import com.smartsaver.core.model.WarmMode
import com.smartsaver.core.model.WebViewRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SmartSaverDatabaseTest {
    private fun newInMemoryDb(): SmartSaverDatabase =
        SmartSaverDatabase(JvmDatabaseDriverFactory(inMemory = true).createDriver())

    @Test
    fun enforcesCompositePrimaryKeysAndSessionGenerationIsolation() {
        val db = newInMemoryDb()
        val q = db.smartSaverQueries

        q.upsertPlatformAccount(
            platform_id = "zepto",
            status = "connected",
            session_generation = 1,
            manual_membership_tier = "zepto_pass",
            include_wallet_credit = false,
            last_verified_at = 1_700_000_000_000L,
            cooldown_until = null,
        )
        q.upsertDeliveryAddress(
            local_id = "addr-home",
            label = "Home",
            formatted_address = "Indiranagar, Bengaluru",
            lat = 12.9716,
            lng = 77.6412,
            pincode = "560038",
            h3_cell_res8 = "8861892513fffff",
            is_active = true,
        )

        q.upsertStoreContext(
            platform_id = "zepto",
            address_local_id = "addr-home",
            session_generation = 1,
            platform_address_id = "zp-addr-1",
            store_ids_json = """["store-a"]""",
            active_dc = null,
            is_serviceable = true,
            eta_minutes = 11,
            min_order_paise = 9900,
            csrf_tokens_json = null,
            location_fingerprint = "12.9716,77.6412,560038,true",
            warmed_at = 1_700_000_000_100L,
            checked_at = 1_700_000_000_200L,
        )
        q.upsertStoreOffer(
            platform_id = "zepto",
            address_local_id = "addr-home",
            session_generation = 1,
            catalog_id = "sku-milk-500",
            canonical_sku_id = "canon-amul-taaza-500",
            selling_price_paise = 2800,
            mrp_paise = 2900,
            in_stock = true,
            max_qty = 6,
            cart_handle_json = """{"type":"zepto","productVariantId":"v1","storeProductId":"sp1","storeId":"store-a"}""",
            observed_at = 1_700_000_000_300L,
        )

        q.incrementSessionGeneration(status = "guest_ready", platform_id = "zepto")
        assertEquals(2L, q.selectPlatformAccount("zepto").executeAsOne().session_generation)

        q.upsertStoreContext(
            platform_id = "zepto",
            address_local_id = "addr-home",
            session_generation = 2,
            platform_address_id = null,
            store_ids_json = """["store-b"]""",
            active_dc = null,
            is_serviceable = true,
            eta_minutes = 14,
            min_order_paise = 9900,
            csrf_tokens_json = null,
            location_fingerprint = "12.9716,77.6412,560038,false",
            warmed_at = null,
            checked_at = 1_700_000_010_000L,
        )

        val gen1Offers = q.selectStoreOffersForContext("zepto", "addr-home", 1).executeAsList()
        val gen2Offers = q.selectStoreOffersForContext("zepto", "addr-home", 2).executeAsList()
        assertEquals(1, gen1Offers.size)
        assertEquals(2800L, gen1Offers.single().selling_price_paise)
        assertTrue(gen2Offers.isEmpty())
    }

    @Test
    fun enforcesForeignKeyConstraintsAndBasketRoundTrip() {
        val db = newInMemoryDb()
        val q = db.smartSaverQueries

        assertFailsWith<Exception> {
            q.upsertStoreContext(
                platform_id = "missing_store",
                address_local_id = "missing_addr",
                session_generation = 0,
                platform_address_id = null,
                store_ids_json = "[]",
                active_dc = null,
                is_serviceable = false,
                eta_minutes = null,
                min_order_paise = null,
                csrf_tokens_json = null,
                location_fingerprint = "0,0,000000,false",
                warmed_at = null,
                checked_at = 1L,
            )
        }

        q.upsertBasket(
            basket_id = "basket-1",
            source_platform = "blinkit",
            source_cart_hash = "a".repeat(64),
            prior_assignment_snapshot_json = null,
        )
        q.upsertCartLane(
            basket_id = "basket-1",
            platform_id = "zepto",
            lane_status = "building",
            last_quote_json = null,
            cart_swaps_json = null,
        )
        q.upsertShadowCartLedger(
            basket_id = "basket-1",
            platform_id = "instamart",
            pre_existing_cart_policy = "replaced",
            pre_existing_items_snapshot = "[]",
            mirrored_mutations = "[]",
            state = "pending_revert",
        )
        q.upsertOrderDetectionHandoff(
            handoff_id = "ho-1",
            platform_id = "zepto",
            basket_id = "basket-1",
            baseline_order_id = "ord-0",
            handoff_started_at = 1_700_000_000_000L,
            handoff_lane_snapshot_json = "{}",
            status = "polling",
        )
        q.upsertDetectedOrder(
            id = "det-1",
            handoff_id = "ho-1",
            platform_id = "zepto",
            external_order_id = "ord-1",
            classification = "RECORDED",
            value_coverage_ratio = 0.98,
            paid_paise = 24500,
            estimated_savings_paise = 3200,
            detected_at = 1_700_000_060_000L,
        )

        assertEquals("pending_revert", q.selectShadowCartLedger("basket-1", "instamart").executeAsOne().state)
        assertEquals(24500L, q.selectDetectedOrdersForHandoff("ho-1").executeAsOne().paid_paise)
    }

    @Test
    fun updatingParentRowsPreservesChildRows() {
        val db = newInMemoryDb()
        val q = db.smartSaverQueries

        q.upsertPlatformAccount("zepto", "connected", 1, null, false, 1L, null)
        q.upsertDeliveryAddress("addr-1", "Home", "Indiranagar", 12.97, 77.64, "560038", "8861892513fffff", true)
        q.upsertStoreContext("zepto", "addr-1", 1, "zp-1", "[]", null, true, 10, 9900, null, "fp-1", null, 10L)
        q.upsertStoreOffer("zepto", "addr-1", 1, "sku-1", null, 2500, 2900, true, 5, "{}", 20L)

        q.upsertStoreContext("zepto", "addr-1", 1, "zp-1", "[]", null, true, 8, 9900, null, "fp-1", 30L, 40L)
        assertEquals(1, q.selectStoreOffersForContext("zepto", "addr-1", 1).executeAsList().size)
        assertEquals(8L, q.selectStoreContext("zepto", "addr-1", 1).executeAsOne().eta_minutes)

        q.upsertBasket("b-1", "blinkit", "hash-1", null)
        q.upsertCartLane("b-1", "zepto", "building", null, null)
        q.upsertBasketItem("i-1", "b-1", "zepto", null, 2, "Milk 500ml", "500ml", null, null)

        q.upsertBasket("b-1", "blinkit", "hash-2", "{}")
        assertEquals(1, q.selectBasketItems("b-1").executeAsList().size)
        assertEquals("building", q.selectCartLane("b-1", "zepto").executeAsOne().lane_status)
        assertEquals("hash-2", q.selectBasket("b-1").executeAsOne().source_cart_hash)
    }

    @Test
    fun providerConfigStorePersistsAndBlocksRollback() {
        val db = newInMemoryDb()
        val store = ProviderConfigStore(db)
        assertNull(store.get(PlatformId.BLINKIT))

        val v1 = ProviderConfig(
            schemaVersion = 1,
            platformId = PlatformId.BLINKIT,
            publishSeq = 5,
            minClientVersion = "1.0.0",
            enabled = true,
            allowedOrigins = listOf("https://blinkit.com"),
            capabilities = ProviderCapabilities(
                guestSearch = true,
                warmMode = WarmMode.HIDDEN_WEBVIEW,
                addressSyncMode = AddressSyncMode.HEADER,
                cartTransferMode = CartTransferMode.SHARE_CART_DEEPLINK,
                appHandoffSupport = AppHandoffSupport.DIRECT_CART,
                supportsOrderHistory = true,
            ),
            feeSlabs = FeeSlabs(
                minOrderPaise = 9900,
                freeDeliveryThresholdPaise = 19900,
                baseDeliveryFeePaise = 2500,
                smallCartThresholdPaise = 9900,
                smallCartFeePaise = 2000,
                handlingFeePaise = 400,
            ),
            rateLimits = RateLimits(2, 60_000, 600_000),
            authSignals = AuthSignals(expiredHttpStatuses = listOf(401), challengedHttpStatuses = listOf(403, 429)),
            webviewRules = WebViewRules(allowNavigationSchemes = listOf("https", "upi")),
            deepLinks = DeepLinks(
                androidPackages = listOf("com.grofers.customerapp"),
                checkoutCandidates = listOf("https://blinkit.com/cart"),
                fallbackWebUrl = "https://blinkit.com/cart",
            ),
        )

        assertIs<VerificationResult.Accepted>(store.saveIfValid(v1, etag = "\"v5\""))
        assertEquals(5L, store.get(PlatformId.BLINKIT)?.publishSeq)

        assertIs<VerificationResult.Rejected>(store.saveIfValid(v1.copy(publishSeq = 4)))
        assertEquals(5L, store.getStoredPublishSeq(PlatformId.BLINKIT))

        assertIs<VerificationResult.Accepted>(store.saveIfValid(v1.copy(publishSeq = 6)))
        assertEquals(6L, store.get(PlatformId.BLINKIT)?.publishSeq)
        assertEquals(1, store.getAll().size)
    }
}
