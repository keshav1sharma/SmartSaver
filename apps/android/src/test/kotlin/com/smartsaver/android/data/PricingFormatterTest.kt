package com.smartsaver.android.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

    @Test
    fun formatUnitPriceHandlesSingleAndMultipacks() {
        assertEquals("₹7.60/100ml", PricingFormatter.formatUnitPrice(3_800L, "500 ml"))
        assertEquals("₹7.60/100ml", PricingFormatter.formatUnitPrice(7_600L, "500 ml x 2"))
        assertEquals("₹7.60/100ml", PricingFormatter.formatUnitPrice(7_600L, "2 x 500 ml"))
        assertEquals("₹8.60/100ml", PricingFormatter.formatUnitPrice(103_200L, "1 ltr x 12"))
        assertEquals("₹5.70/100g", PricingFormatter.formatUnitPrice(5_700L, "1 kg"))
    }

    @Test
    fun areEquivalentPacksNormalizesMetricAliases() {
        assertTrue(PricingFormatter.areEquivalentPacks("1 L", "1000 ml"))
        assertTrue(PricingFormatter.areEquivalentPacks("1 ltr", "1000 ml"))
        assertTrue(PricingFormatter.areEquivalentPacks("1 kg", "1000 g"))
        assertTrue(PricingFormatter.areEquivalentPacks("500 ml x 2", "2 x 500 ml"))
        assertFalse(PricingFormatter.areEquivalentPacks("450 ml", "500 ml"))
    }
}
