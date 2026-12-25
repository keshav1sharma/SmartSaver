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
        val match = PACK_REGEX.find(packText.lowercase().trim()) ?: return null
        val qty = match.groupValues[1].toDoubleOrNull() ?: return null
        if (qty <= 0.0) return null
        val unit = match.groupValues[2]

        val (baseUnits, label) = when (unit) {
            "kg" -> (qty * 10.0) to "100g"
            "g", "gm", "gms" -> (qty / 100.0) to "100g"
            "l", "ltr", "litre" -> (qty * 10.0) to "100ml"
            "ml" -> (qty / 100.0) to "100ml"
            "pc", "pcs", "pack" -> qty to "pc"
            else -> return null
        }
        if (baseUnits <= 0.0) return null
        val perUnitPaise = (pricePaise / baseUnits).roundToLong()
        return "${formatInr(perUnitPaise)}/$label"
    }

    private val PACK_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(kg|gms|gm|g|ltr|litre|l|ml|pcs|pc|pack)""")
}
