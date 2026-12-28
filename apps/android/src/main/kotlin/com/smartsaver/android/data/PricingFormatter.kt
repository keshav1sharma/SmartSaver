package com.smartsaver.android.data

import kotlin.math.roundToLong

object PricingFormatter {
    fun formatInr(paise: Long): String {
        val isNegative = paise < 0L
        val absPaise = kotlin.math.abs(paise)
        val rupees = absPaise / 100L
        val remainder = absPaise % 100L
        val prefix = if (isNegative) "-₹" else "₹"
        return if (remainder == 0L) {
            "$prefix$rupees"
        } else {
            val decimals = remainder.toString().padStart(2, '0')
            "$prefix$rupees.$decimals"
        }
    }

    fun formatSavings(mrpPaise: Long, sellingPricePaise: Long): String? {
        val saved = mrpPaise - sellingPricePaise
        if (saved <= 0L) return null
        return "Save ${formatInr(saved)}"
    }

    fun formatUnitPrice(pricePaise: Long, packText: String): String? {
        val parsed = parseNormalizedPack(packText) ?: return null
        val (baseUnits, label) = when (parsed.unit) {
            "g" -> (parsed.totalQty / 100.0) to "100g"
            "ml" -> (parsed.totalQty / 100.0) to "100ml"
            "pc" -> parsed.totalQty to "pc"
            else -> return null
        }
        if (baseUnits <= 0.0) return null
        val perUnitPaise = (pricePaise / baseUnits).roundToLong()
        return "${formatInr(perUnitPaise)}/$label"
    }

    fun areEquivalentPacks(packA: String, packB: String): Boolean {
        val a = parseNormalizedPack(packA) ?: return false
        val b = parseNormalizedPack(packB) ?: return false
        return a.unit == b.unit && kotlin.math.abs(a.totalQty - b.totalQty) < 0.01
    }

    private data class NormalizedPack(val totalQty: Double, val unit: String)

    private fun parseNormalizedPack(raw: String): NormalizedPack? {
        val cleaned = raw.lowercase().trim()
        if (cleaned.isEmpty()) return null

        val leadingPack = LEADING_MULTIPACK_REGEX.find(cleaned)
        if (leadingPack != null) {
            val count = leadingPack.groupValues[1].toDoubleOrNull() ?: return null
            val qty = leadingPack.groupValues[2].toDoubleOrNull() ?: return null
            val unit = leadingPack.groupValues[3]
            return normalize(qty * count, unit)
        }

        val trailingPack = TRAILING_MULTIPACK_REGEX.find(cleaned)
        if (trailingPack != null) {
            val qty = trailingPack.groupValues[1].toDoubleOrNull() ?: return null
            val unit = trailingPack.groupValues[2]
            val count = trailingPack.groupValues[3].toDoubleOrNull() ?: return null
            return normalize(qty * count, unit)
        }

        val single = PACK_REGEX.find(cleaned) ?: return null
        val qty = single.groupValues[1].toDoubleOrNull() ?: return null
        return normalize(qty, single.groupValues[2])
    }

    private fun normalize(qty: Double, rawUnit: String): NormalizedPack? {
        if (qty <= 0.0) return null
        return when (rawUnit) {
            "kg" -> NormalizedPack(qty * 1000.0, "g")
            "g", "gm", "gms" -> NormalizedPack(qty, "g")
            "l", "ltr", "litre", "litres", "liter", "liters" -> NormalizedPack(qty * 1000.0, "ml")
            "ml" -> NormalizedPack(qty, "ml")
            "pc", "pcs", "pack", "packs" -> NormalizedPack(qty, "pc")
            else -> null
        }
    }

    private val LEADING_MULTIPACK_REGEX = Regex("""(\d+)\s*[x×]\s*(\d+(?:\.\d+)?)\s*(kg|gms|gm|g|litres|litre|liters|liter|ltr|l|ml|packs|pack|pcs|pc)""")
    private val TRAILING_MULTIPACK_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(kg|gms|gm|g|litres|litre|liters|liter|ltr|l|ml|packs|pack|pcs|pc)\s*[x×]\s*(\d+)""")
    private val PACK_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(kg|gms|gm|g|litres|litre|liters|liter|ltr|l|ml|packs|pack|pcs|pc)""")
}
