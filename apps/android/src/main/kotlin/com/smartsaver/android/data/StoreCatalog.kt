package com.smartsaver.android.data

import com.smartsaver.core.config.BundledProviderConfigs
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderConfig

data class StoreMetadata(
    val platformId: PlatformId,
    val displayName: String,
    val shortName: String,
    val loginUrl: String,
    val accentColorHex: Long,
    val containerColorHex: Long,
    val membershipOptions: List<String>,
    val defaultEtaMinutes: Int,
)

object StoreCatalog {
    val activeM1Platforms: List<PlatformId> = listOf(
        PlatformId.BLINKIT,
        PlatformId.ZEPTO,
        PlatformId.INSTAMART,
        PlatformId.BBNOW,
    )

    val allPlatforms: List<PlatformId> = listOf(
        PlatformId.BLINKIT,
        PlatformId.ZEPTO,
        PlatformId.INSTAMART,
        PlatformId.BBNOW,
        PlatformId.FLIPKART_MINUTES,
        PlatformId.AMAZON_NOW,
        PlatformId.JIOMART,
    )

    val metadataByPlatform: Map<PlatformId, StoreMetadata> = mapOf(
        PlatformId.BLINKIT to StoreMetadata(
            platformId = PlatformId.BLINKIT,
            displayName = "Blinkit",
            shortName = "BLK",
            loginUrl = "https://blinkit.com/",
            accentColorHex = 0xFFCA8A04,
            containerColorHex = 0xFFFEF9C3,
            membershipOptions = listOf("None", "Blinkit Gold"),
            defaultEtaMinutes = 9,
        ),
        PlatformId.ZEPTO to StoreMetadata(
            platformId = PlatformId.ZEPTO,
            displayName = "Zepto",
            shortName = "ZEP",
            loginUrl = "https://www.zepto.com/",
            accentColorHex = 0xFF7C3AED,
            containerColorHex = 0xFFF3E8FF,
            membershipOptions = listOf("None", "Zepto Pass"),
            defaultEtaMinutes = 11,
        ),
        PlatformId.INSTAMART to StoreMetadata(
            platformId = PlatformId.INSTAMART,
            displayName = "Instamart",
            shortName = "INS",
            loginUrl = "https://www.swiggy.com/instamart",
            accentColorHex = 0xFFEA580C,
            containerColorHex = 0xFFFFEDD5,
            membershipOptions = listOf("None", "Swiggy One", "Swiggy One BLCK"),
            defaultEtaMinutes = 14,
        ),
        PlatformId.BBNOW to StoreMetadata(
            platformId = PlatformId.BBNOW,
            displayName = "BB Now",
            shortName = "BBN",
            loginUrl = "https://www.bigbasket.com/",
            accentColorHex = 0xFF15803D,
            containerColorHex = 0xFFDCFCE7,
            membershipOptions = listOf("None", "BB Star"),
            defaultEtaMinutes = 17,
        ),
        PlatformId.FLIPKART_MINUTES to StoreMetadata(
            platformId = PlatformId.FLIPKART_MINUTES,
            displayName = "Flipkart Minutes",
            shortName = "FKM",
            loginUrl = "https://www.flipkart.com/flipkart-minutes-store?marketplace=HYPERLOCAL",
            accentColorHex = 0xFF1D4ED8,
            containerColorHex = 0xFFDBEAFE,
            membershipOptions = listOf("None", "Flipkart VIP"),
            defaultEtaMinutes = 12,
        ),
        PlatformId.AMAZON_NOW to StoreMetadata(
            platformId = PlatformId.AMAZON_NOW,
            displayName = "Amazon Now",
            shortName = "AMZ",
            loginUrl = "https://www.amazon.in/tez/browse",
            accentColorHex = 0xFFB45309,
            containerColorHex = 0xFFFEF3C7,
            membershipOptions = listOf("None", "Prime"),
            defaultEtaMinutes = 15,
        ),
        PlatformId.JIOMART to StoreMetadata(
            platformId = PlatformId.JIOMART,
            displayName = "JioMart",
            shortName = "JIO",
            loginUrl = "https://www.jiomart.com/?tab=groceries",
            accentColorHex = 0xFF0369A1,
            containerColorHex = 0xFFE0F2FE,
            membershipOptions = listOf("None"),
            defaultEtaMinutes = 20,
        ),
    )

    val defaultConfigs: Map<PlatformId, ProviderConfig>
        get() = BundledProviderConfigs.all

    fun metadata(platformId: PlatformId): StoreMetadata =
        metadataByPlatform.getValue(platformId)
}
