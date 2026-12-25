package com.smartsaver.core.domain

import com.smartsaver.core.connectors.StoreOffer
import com.smartsaver.core.db.JvmDatabaseDriverFactory
import com.smartsaver.core.db.SmartSaverDatabase
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.model.ProviderCartHandle
import com.smartsaver.core.model.ShadowCartLedger
import com.smartsaver.core.model.ShadowCartState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SqlDelightDomainPersistenceTest {

    @Test
    fun persistsLocalStoreOffersAndQueriesPendingShadowLedgers() {
        val db = SmartSaverDatabase(JvmDatabaseDriverFactory(inMemory = true).createDriver())
        val q = db.smartSaverQueries

        q.upsertPlatformAccount("instamart", "connected", 1L, null, false, 100L, null)
        q.upsertDeliveryAddress("addr-1", "Home", "Indiranagar", 12.97, 77.64, "560038", "8861892513fffff", true)
        q.upsertStoreContext("instamart", "addr-1", 1L, "p1", "[]", null, true, 12, 9900, null, "fp", 100L, 100L)

        val offerStore = SqlDelightLocalOfferStore(db)
        offerStore.saveOffers(
            platformId = PlatformId.INSTAMART,
            addressId = "addr-1",
            sessionGeneration = 1L,
            offers = listOf(
                StoreOffer(
                    platformId = PlatformId.INSTAMART,
                    catalogId = "im-1",
                    title = "Amul Milk",
                    pricePaise = 2800L,
                    mrpPaise = 2900L,
                    inStock = true,
                    cartHandle = ProviderCartHandle.Instamart("p1", "i1", "s1", "st1"),
                ),
            ),
            observedAtEpochMs = 200L,
        )

        val persistedOffers = q.selectStoreOffersForContext("instamart", "addr-1", 1L).executeAsList()
        assertEquals(1, persistedOffers.size)
        assertEquals(2800L, persistedOffers.single().selling_price_paise)
        assertTrue(persistedOffers.single().cart_handle_json.contains("instamart"))

        q.upsertBasket("b-1", "blinkit", "hash-1", null)
        val ledgerStore = SqlDelightShadowCartLedgerStore(db)
        ledgerStore.save(
            ShadowCartLedger(
                basketId = "b-1",
                platformId = PlatformId.INSTAMART,
                preExistingCartPolicy = PreExistingCartPolicy.REPLACED,
                preExistingItemsSnapshot = "[]",
                state = ShadowCartState.PENDING_REVERT,
            ),
        )
        ledgerStore.save(
            ShadowCartLedger(
                basketId = "b-1",
                platformId = PlatformId.BBNOW,
                preExistingCartPolicy = PreExistingCartPolicy.UNTOUCHED,
                preExistingItemsSnapshot = "[]",
                state = ShadowCartState.SYNCED,
            ),
        )

        val pending = ledgerStore.getPendingReverts()
        assertEquals(1, pending.size)
        assertEquals(PlatformId.INSTAMART, pending.single().platformId)
        assertEquals(ShadowCartState.PENDING_REVERT, pending.single().state)
    }
}
