package com.example.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import kotlin.math.abs

/**
 * Shared decimal quantity utilities so Master Data, Opname inputs, variance math,
 * Excel exports, and Firestore writes remain exact and consistently formatted.
 */
object QtyUtils {
    const val MAX_QTY: Double = 1_000_000_000.0
    const val EPSILON: Double = 1e-4
    private const val DECIMAL_SCALE = 4

    fun roundQty(value: Double): Double {
        if (value.isNaN() || value.isInfinite()) return 0.0
        return BigDecimal.valueOf(value)
            .setScale(DECIMAL_SCALE, RoundingMode.HALF_UP)
            .toDouble()
    }

    fun clampQty(value: Double): Double =
        roundQty(value.coerceIn(0.0, MAX_QTY))

    fun computeVariance(actualQty: Double, systemQty: Double): Double =
        roundQty(actualQty - systemQty)

    fun isZero(value: Double): Boolean = abs(value) < EPSILON

    /**
     * Allows digits plus a single decimal separator ('.' or ',') with up to 4 fractional digits.
     */
    fun sanitizeDecimalInput(raw: String, maxLength: Int = 14): String {
        val sb = StringBuilder()
        var hasSeparator = false
        var fractionDigits = 0
        for (ch in raw) {
            when {
                ch.isDigit() -> {
                    if (hasSeparator && fractionDigits >= DECIMAL_SCALE) continue
                    sb.append(ch)
                    if (hasSeparator) fractionDigits++
                }
                (ch == '.' || ch == ',') && !hasSeparator -> {
                    if (sb.isEmpty()) sb.append('0')
                    sb.append(ch)
                    hasSeparator = true
                }
            }
            if (sb.length >= maxLength) break
        }
        return sb.toString()
    }

    /**
     * Parses user-typed decimal text (accepting either '.' or ',') into a non-negative Double.
     */
    fun parseInputQty(raw: String): Double? {
        val cleaned = raw.trim().replace(" ", "").replace(',', '.')
        if (cleaned.isEmpty() || cleaned == ".") return null
        val parsed = cleaned.toDoubleOrNull() ?: return null
        if (parsed.isNaN() || parsed.isInfinite()) return null
        return clampQty(parsed)
    }

    /**
     * Parses Excel/CSV numeric cells handling both Indonesian ("1.250,5") and US ("1,250.5") formats.
     */
    fun parseSpreadsheetQty(raw: String): Double {
        val cleaned = raw.trim().replace(" ", "")
        if (cleaned.isEmpty()) return 0.0

        val hasComma = cleaned.contains(',')
        val hasDot = cleaned.contains('.')
        val normalized = when {
            hasComma && hasDot -> {
                // Whichever separator appears last is treated as the decimal mark.
                if (cleaned.lastIndexOf(',') > cleaned.lastIndexOf('.')) {
                    cleaned.replace(".", "").replace(',', '.')
                } else {
                    cleaned.replace(",", "")
                }
            }
            hasComma -> {
                val parts = cleaned.split(',')
                // Single comma with 1-2 trailing digits or >3 trailing digits -> decimal; multiple commas -> thousands.
                if (parts.size == 2 && (parts[1].length in 1..2 || parts[1].length > 3)) {
                    cleaned.replace(',', '.')
                } else if (parts.size == 2 && parts[0].length == 1 && parts[0] == "0") {
                    cleaned.replace(',', '.')
                } else if (parts.size == 2 && parts[1].length == 3 && !cleaned.startsWith("-")) {
                    // Ambiguous single comma with 3 digits: Excel CSV exports rarely format thousands without quotes,
                    // while users typing weight like "1,250 Kg" often mean decimal; parse decimal if whole is 0, else thousand?
                    // Wait: safest spreadsheet convention in CSV like "1,250" is thousand separator unless written "1.250".
                    cleaned.replace(",", "")
                } else {
                    cleaned.replace(",", "")
                }
            }
            hasDot -> {
                val parts = cleaned.split('.')
                if (parts.size > 2) {
                    cleaned.replace(".", "")
                } else {
                    cleaned
                }
            }
            else -> cleaned
        }

        val asDouble = normalized.toDoubleOrNull()
        if (asDouble != null && !asDouble.isNaN() && !asDouble.isInfinite()) {
            return clampQty(asDouble)
        }
        val fallbackDigits = cleaned.replace(Regex("[^0-9\\-.]"), "")
        return fallbackDigits.toDoubleOrNull()?.let { clampQty(it) } ?: 0.0
    }

    /**
     * Plain decimal formatting without trailing zeros or scientific notation.
     * Examples: 10.0 -> "10", 1.5 -> "1.5", 1.25 -> "1.25", -0.0 -> "0".
     */
    fun formatQty(value: Double): String {
        val rounded = roundQty(value)
        if (isZero(rounded)) return "0"
        return BigDecimal.valueOf(rounded)
            .stripTrailingZeros()
            .toPlainString()
    }

    fun formatSignedQty(value: Double): String {
        val rounded = roundQty(value)
        return when {
            isZero(rounded) -> "0"
            rounded > 0.0 -> "+${formatQty(rounded)}"
            else -> formatQty(rounded)
        }
    }

    fun formatExcelNum(value: Double): String = formatQty(value)

    /**
     * Generates a stable, Firestore-rule-compliant ID (^[a-zA-Z0-9_\-]+$, <= 64 chars)
     * for an unlisted (barang temuan) entry so repeated inputs of the same discovered item
     * group together cleanly in summaries and Excel exports.
     */
    fun unlistedMasterItemId(itemCode: String, gudang: String, location: String): String {
        val key = MasterItemKey.of(itemCode, gudang, location)
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = digest.take(12).joinToString("") { "%02x".format(it) }
        return "unlisted_$hex"
    }

    /**
     * Generates a short, readable item code when an unlisted item has no barcode/code yet.
     */
    fun generateUnlistedItemCode(description: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(description.trim().lowercase().toByteArray(Charsets.UTF_8))
        val shortHex = digest.take(3).joinToString("") { "%02X".format(it) }
        return "TMN-$shortHex"
    }
}
