package com.smartsaver.android.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PricingFormatterTest {
    @Test
    fun formatsWholeAndFractionalInrAmounts() {
        assertEquals("₹249", PricingFormatter.formatInr(24_900))
        assertEquals("₹9.90", PricingFormatter.formatInr(990))
        assertEquals("-₹25", PricingFormatter.formatInr(-2_500))
    }

    @Test
    fun computesUnitPricesForWeightVolumeAndCountPacks() {
        assertEquals("₹5.60/100ml", PricingFormatter.formatUnitPrice(2_800, "500 ml"))
        assertEquals("₹4.98/100g", PricingFormatter.formatUnitPrice(24_900, "5 kg"))
        assertEquals("₹8.17/pc", PricingFormatter.formatUnitPrice(4_900, "6 pcs"))
    }

    @Test
    fun formatsSavingsOnlyWhenDiscounted() {
        assertEquals("Save ₹42", PricingFormatter.formatSavings(29_100, 24_900))
        assertNull(PricingFormatter.formatSavings(2_800, 2_800))
    }
}
