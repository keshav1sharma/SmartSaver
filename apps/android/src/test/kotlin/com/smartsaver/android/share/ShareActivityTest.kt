package com.smartsaver.android.share

import com.smartsaver.core.model.PlatformId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ShareActivityTest {
    @Test
    fun extractsCleanTitlesFromRealStoreShareStrings() {
        val blinkitShare = "Check out Amul Taaza Toned Milk (500 ml) on Blinkit! https://blinkit.com/prn/amul-taaza/prid/12345"
        assertEquals("Amul Taaza Toned Milk (500 ml)", ShareTitleParser.extractTitle(blinkitShare))

        val zeptoShare = "Hey! Check out Fortune Sunlite Refined Sunflower Oil 1L on Zepto at just ₹129 https://zepto.app.link/xyz123"
        assertEquals("Fortune Sunlite Refined Sunflower Oil 1L", ShareTitleParser.extractTitle(zeptoShare))

        val instamartShare = "Order Aashirvaad Shudh Chakki Atta 5 kg - ₹249 only on Swiggy Instamart. Delivered in 10 mins https://swig.gy/im/abc"
        assertEquals("Aashirvaad Shudh Chakki Atta 5 kg", ShareTitleParser.extractTitle(instamartShare))

        val bigBasketShare = "Buy Tata Salt Vacuum Evaporated 1 kg | BigBasket https://www.bigbasket.com/pd/241600/tata-salt/"
        assertEquals("Tata Salt Vacuum Evaporated 1 kg", ShareTitleParser.extractTitle(bigBasketShare))

        val shortLinkOnly = "Check this out on Blinkit https://blinkit.onelink.me/1234/abcd"
        assertNull(ShareTitleParser.extractTitle(shortLinkOnly))
    }

    @Test
    fun stripsPromoAndPriceTailsWithoutUrlUnshortening() {
        val withPriceAndCta = "Brooke Bond Red Label Tea 500 g - Rs. 259 only! Tap to buy https://www.zepto.com/pn/tea"
        assertEquals("Brooke Bond Red Label Tea 500 g", ShareTitleParser.extractTitle(withPriceAndCta))

        val quotedTitle = "\"Maggi 2-Minute Masala Noodles 280 g\" on BigBasket https://bb.bz/maggi"
        assertEquals("Maggi 2-Minute Masala Noodles 280 g", ShareTitleParser.extractTitle(quotedTitle))
    }

    @Test
    fun mapsAndroidAppReferrersToSourcePlatform() {
        assertEquals(PlatformId.BLINKIT, ShareTitleParser.platformFromReferrer("android-app://com.grofers.customerapp"))
        assertEquals(PlatformId.ZEPTO, ShareTitleParser.platformFromReferrer("android-app://com.zeptoconsumerapp"))
        assertEquals(PlatformId.INSTAMART, ShareTitleParser.platformFromReferrer("android-app://in.swiggy.android.instamart"))
        assertEquals(PlatformId.INSTAMART, ShareTitleParser.platformFromReferrer("android-app://in.swiggy.android"))
        assertEquals(PlatformId.BBNOW, ShareTitleParser.platformFromReferrer("android-app://com.bigbasket.mobileapp"))
        assertEquals(PlatformId.FLIPKART_MINUTES, ShareTitleParser.platformFromReferrer("android-app://com.flipkart.minutes.android"))
        assertEquals(PlatformId.AMAZON_NOW, ShareTitleParser.platformFromReferrer("android-app://in.amazon.mShop.android.shopping"))
        assertEquals(PlatformId.JIOMART, ShareTitleParser.platformFromReferrer("android-app://com.jpl.jiomart"))
        assertNull(ShareTitleParser.platformFromReferrer("https://blinkit.com"))
        assertNull(ShareTitleParser.platformFromReferrer(null))
    }

    @Test
    fun parseCombinesCleanQueryAndReferrerHint() {
        val parsed = ShareTitleParser.parse(
            sharedText = "Check out Farm Fresh White Eggs 6 pcs on Blinkit https://blinkit.com/prn/eggs",
            referrerUri = "android-app://com.grofers.customerapp",
        )
        assertNotNull(parsed)
        assertEquals("Farm Fresh White Eggs 6 pcs", parsed.query)
        assertEquals(PlatformId.BLINKIT, parsed.sourcePlatform)
    }
}
