package com.smartsaver.core.connectors

import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.CartLineItem
import com.smartsaver.core.model.CartQuote
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.model.ProviderCartHandle
import com.smartsaver.core.model.ShadowCartLedger
import kotlinx.serialization.Serializable

@Serializable
data class DeliveryPin(
    val addressId: String,
    val label: String,
    val lat: Double,
    val lng: Double,
    val pincode: String,
    val formattedAddress: String = "",
    val city: String = "",
)

@Serializable
data class StoreContext(
    val platformId: PlatformId,
    val addressId: String,
    val darkStoreId: String? = null,
    val isServiceable: Boolean = true,
    val etaMinutes: Int? = null,
    val minOrderPaise: Long = 0L,
    val providerMetadata: Map<String, String> = emptyMap(),
)

@Serializable
data class AccountPreferences(
    val isSignedIn: Boolean = false,
    val manualMembershipTier: String? = null,
    val includeWalletCredit: Boolean = false,
)

@Serializable
data class StoreProductDetails(
    val imageUrls: List<String> = emptyList(),
    val description: String? = null,
    val returnPolicy: String? = null,
    val highlights: Map<String, String> = emptyMap(),
)

@Serializable
data class StoreOffer(
    val platformId: PlatformId,
    val catalogId: String,
    val title: String,
    val brand: String? = null,
    val packText: String = "",
    val pricePaise: Long,
    val mrpPaise: Long,
    val inStock: Boolean,
    val imageUrl: String? = null,
    val cartHandle: ProviderCartHandle,
    val imageUrls: List<String> = emptyList(),
    val description: String? = null,
    val returnPolicy: String? = null,
    val highlights: Map<String, String> = emptyMap(),
)

@Serializable
data class DesiredCartItem(
    val catalogId: String,
    val title: String,
    val quantity: Int,
    val unitPricePaise: Long,
    val mrpPaise: Long,
    val cartHandle: ProviderCartHandle,
    val imageUrl: String? = null,
    val packText: String = "",
)

@Serializable
data class PreExistingCartItem(
    val catalogId: String,
    val title: String,
    val quantity: Int,
    val cartHandle: ProviderCartHandle? = null,
)

@Serializable
data class CheckoutSyncResult(
    val synced: Boolean,
    val quote: CartQuote? = null,
    val existingCartItems: List<PreExistingCartItem> = emptyList(),
    val appliedPolicy: PreExistingCartPolicy = PreExistingCartPolicy.UNTOUCHED,
    val shareCartUrl: String? = null,
    val localStoragePayload: Map<String, String> = emptyMap(),
    val requiresIndexedDbClear: Boolean = false,
    val updatedLedger: ShadowCartLedger? = null,
    val errorMessage: String? = null,
)

@Serializable
data class CheckoutHandoffDescriptor(
    val platformId: PlatformId,
    val checkoutUrl: String,
    val appHandoffSupport: AppHandoffSupport,
    val appHandoffNote: String? = null,
    val shareCartDeeplink: String? = null,
    val localStoragePreload: Map<String, String> = emptyMap(),
    val clearIndexedDbBeforeLoad: Boolean = false,
)

interface StoreConnector {
    val platformId: PlatformId
    suspend fun checkServiceabilityAndEta(pin: DeliveryPin): StoreContext
    suspend fun search(query: String, context: StoreContext, pin: DeliveryPin): List<StoreOffer>
    suspend fun fetchLiveBill(
        items: List<DesiredCartItem>,
        account: AccountPreferences,
        context: StoreContext,
        pin: DeliveryPin,
    ): CartQuote?
    suspend fun readExistingCart(context: StoreContext, pin: DeliveryPin): List<PreExistingCartItem> = emptyList()
    suspend fun syncCheckoutCart(
        items: List<DesiredCartItem>,
        policy: PreExistingCartPolicy,
        ledger: ShadowCartLedger?,
        context: StoreContext,
        pin: DeliveryPin,
    ): CheckoutSyncResult
    suspend fun revertShadowCart(ledger: ShadowCartLedger, context: StoreContext, pin: DeliveryPin): Boolean = true
    fun buildCheckoutHandoff(
        syncResult: CheckoutSyncResult,
        context: StoreContext,
    ): CheckoutHandoffDescriptor
    suspend fun signOut()

    suspend fun fetchProductDetails(
        catalogId: String,
        cartHandle: ProviderCartHandle,
        context: StoreContext,
        pin: DeliveryPin,
    ): StoreProductDetails? = null
}
