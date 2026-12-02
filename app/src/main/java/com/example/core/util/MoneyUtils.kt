package com.example.core.util

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/**
 * Exact integer paise monetary arithmetic for Indian Rupee (INR / ₹).
 * 1 Rupee = 100 Paise.
 * Floating-point types (Float/Double) are never used for financial calculations.
 */
object MoneyUtils {
    const val PAISE_PER_RUPEE = 100L
    const val MAX_SAFE_PAISE = 1_000_000_000_00L // ₹1000 Crore upper safety cap

    /**
     * Parses a user-entered rupee string (e.g., "1234.50", "500", "1,200.5") into integer paise.
     * Returns null if invalid, negative (unless allowNegative is true), or out of safe bounds.
     */
    fun parseRupeesToPaise(input: String, allowNegative: Boolean = false): Long? {
        val cleaned = input.trim().replace(",", "").replace("₹", "").trim()
        if (cleaned.isEmpty()) return null
        return try {
            val bd = BigDecimal(cleaned)
            val scaled = bd.movePointRight(2)
            if (scaled.stripTrailingZeros().scale() > 0) {
                // More than 2 decimal places: round half up cleanly
                val rounded = scaled.setScale(0, RoundingMode.HALF_UP).longValueExact()
                validateBounds(rounded, allowNegative)
            } else {
                val exact = scaled.longValueExact()
                validateBounds(exact, allowNegative)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun validateBounds(paise: Long, allowNegative: Boolean): Long? {
        if (!allowNegative && paise < 0L) return null
        if (abs(paise) > MAX_SAFE_PAISE) return null
        return paise
    }

    /**
     * Formats paise as Indian numbering system INR string, e.g., ₹1,23,456.78 or -₹500.00.
     */
    fun formatInr(paise: Long, includeSymbol: Boolean = true, showDecimals: Boolean = true): String {
        val negative = paise < 0L
        val absPaise = if (paise == Long.MIN_VALUE) Long.MAX_VALUE else abs(paise)
        val rupees = absPaise / PAISE_PER_RUPEE
        val remPaise = (absPaise % PAISE_PER_RUPEE).toInt()

        val formattedRupees = formatIndianInteger(rupees)
        val amountPart = if (showDecimals || remPaise != 0) {
            "$formattedRupees.${remPaise.toString().padStart(2, '0')}"
        } else {
            formattedRupees
        }
        val prefix = buildString {
            if (negative) append("-")
            if (includeSymbol) append("₹")
        }
        return "$prefix$amountPart"
    }

    /**
     * Formats plain decimal rupees (without currency symbol or commas) for text fields and CSV/XLSX.
     */
    fun formatPlainDecimal(paise: Long): String {
        val negative = paise < 0L
        val absPaise = abs(paise)
        val rupees = absPaise / PAISE_PER_RUPEE
        val remPaise = (absPaise % PAISE_PER_RUPEE).toInt()
        val sign = if (negative) "-" else ""
        return "$sign$rupees.${remPaise.toString().padStart(2, '0')}"
    }

    private fun formatIndianInteger(value: Long): String {
        val str = value.toString()
        if (str.length <= 3) return str
        val lastThree = str.substring(str.length - 3)
        val rest = str.substring(0, str.length - 3)
        val sb = StringBuilder()
        var count = 0
        for (i in rest.length - 1 downTo 0) {
            sb.append(rest[i])
            count++
            if (count % 2 == 0 && i != 0) {
                sb.append(',')
            }
        }
        return "${sb.reverse()},$lastThree"
    }

    /**
     * Computes percentage of [basePaise] in basis points (1% = 100 bps, e.g., 18% = 1800 bps)
     * using exact integer half-up rounding.
     */
    fun calculatePercentBps(basePaise: Long, basisPoints: Int): Long {
        if (basePaise == 0L || basisPoints == 0) return 0L
        val numerator = BigDecimal.valueOf(basePaise).multiply(BigDecimal.valueOf(basisPoints.toLong()))
        return numerator.divide(BigDecimal.valueOf(10_000L), 0, RoundingMode.HALF_UP).longValueExact()
    }

    /**
     * Computes line total for [quantityMillis] (where 1.000 unit = 1000L) and [unitPricePaise]
     * with half-up integer rounding.
     */
    fun calculateLineAmount(quantityMillis: Long, unitPricePaise: Long): Long {
        if (quantityMillis == 0L || unitPricePaise == 0L) return 0L
        val numerator = BigDecimal.valueOf(quantityMillis).multiply(BigDecimal.valueOf(unitPricePaise))
        return numerator.divide(BigDecimal.valueOf(1000L), 0, RoundingMode.HALF_UP).longValueExact()
    }

    /**
     * Formats quantity stored as thousandths (1000 = 1, 1500 = 1.5, 250 = 0.25).
     */
    fun formatQuantity(quantityMillis: Long): String {
        val negative = quantityMillis < 0L
        val absVal = abs(quantityMillis)
        val whole = absVal / 1000L
        val frac = (absVal % 1000L).toInt()
        val sign = if (negative) "-" else ""
        if (frac == 0) return "$sign$whole"
        val fracStr = frac.toString().padStart(3, '0').trimEnd('0')
        return "$sign$whole.$fracStr"
    }

    /**
     * Parses a user-entered quantity string (e.g., "2", "1.5", "0.250") into thousandths.
     */
    fun parseQuantityToMillis(input: String, allowZero: Boolean = false): Long? {
        val cleaned = input.trim()
        if (cleaned.isEmpty()) return null
        return try {
            val bd = BigDecimal(cleaned)
            val scaled = bd.movePointRight(3).setScale(0, RoundingMode.HALF_UP).longValueExact()
            if (scaled < 0L) return null
            if (!allowZero && scaled == 0L) return null
            if (scaled > 1_000_000_000L) return null
            scaled
        } catch (_: Exception) {
            null
        }
    }
}
