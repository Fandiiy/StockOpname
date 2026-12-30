package com.example.data

/**
 * Compact, human-readable, offline-friendly QR Code payload codec for StokOpname.
 *
 * Format when location metadata is embedded:
 *   SO1|<itemCode>|<gudang>|<location>
 * Backslash (`\`) and pipe (`|`) inside field values are escaped so any Item Code
 * or warehouse name round-trips losslessly while staying well under QrCodeGenerator's
 * 106-byte (Version 6, EC Level M) limit.
 *
 * Plain barcodes and legacy QR codes (without the SO1| prefix) pass through unchanged.
 */
object QrPayloadHelper {

    const val PREFIX = "SO1|"
    const val MAX_QR_UTF8_BYTES = 106

    data class ParsedQrPayload(
        val itemCode: String,
        val gudang: String = "",
        val location: String = "",
        val isStructured: Boolean = false
    )

    data class EncodedQrPayload(
        val text: String,
        val isStructured: Boolean,
        val fellBackToPlain: Boolean
    )

    /**
     * Encodes a Master Item into either a plain Item Code QR or a structured
     * `SO1|itemCode|gudang|location` QR payload. Automatically falls back to
     * plain Item Code if the structured payload exceeds [MAX_QR_UTF8_BYTES].
     */
    fun encodeItemPayload(
        itemCode: String,
        gudang: String = "",
        location: String = "",
        includeLocation: Boolean = true
    ): EncodedQrPayload {
        val cleanCode = BarcodeGenerator.sanitizeItemCode(itemCode)
        val cleanGudang = gudang.trim().take(80)
        val cleanLocation = location.trim().take(60)
        if (!includeLocation || cleanCode.isEmpty() || (cleanGudang.isEmpty() && cleanLocation.isEmpty())) {
            return EncodedQrPayload(text = cleanCode, isStructured = false, fellBackToPlain = false)
        }
        val candidate = buildString {
            append(PREFIX)
            append(escape(cleanCode))
            append('|')
            append(escape(cleanGudang))
            append('|')
            append(escape(cleanLocation))
        }
        val byteLen = candidate.toByteArray(Charsets.UTF_8).size
        return if (byteLen <= MAX_QR_UTF8_BYTES) {
            EncodedQrPayload(text = candidate, isStructured = true, fellBackToPlain = false)
        } else {
            EncodedQrPayload(text = cleanCode, isStructured = false, fellBackToPlain = true)
        }
    }

    /**
     * Parses a scanned QR Code or 1D barcode string.
     * Supports StokOpname `SO1|...` payloads and plain legacy codes.
     */
    fun parse(raw: String): ParsedQrPayload {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(PREFIX)) {
            return ParsedQrPayload(itemCode = trimmed, isStructured = false)
        }
        val body = trimmed.substring(PREFIX.length)
        val parts = splitEscaped(body)
        val itemCode = parts.getOrNull(0).orEmpty().trim()
        if (itemCode.isEmpty()) {
            return ParsedQrPayload(itemCode = trimmed, isStructured = false)
        }
        val gudang = parts.getOrNull(1).orEmpty().trim()
        val location = parts.getOrNull(2).orEmpty().trim()
        return ParsedQrPayload(
            itemCode = itemCode,
            gudang = gudang,
            location = location,
            isStructured = true
        )
    }

    /**
     * Resolves matching Master Items from a scanned QR/barcode string.
     * - If the QR carries `gudang` or `location` metadata, prioritizes an exact
     *   `(itemCode, gudang, location)` match so duplicate item codes across
     *   warehouses resolve immediately without forcing a manual picker dialog.
     * - Otherwise falls back to all items sharing `itemCode` (case-insensitive).
     */
    fun findMatchingMasters(
        raw: String,
        masterItems: List<MasterItem>
    ): List<MasterItem> {
        val parsed = parse(raw)
        if (parsed.itemCode.isBlank()) return emptyList()
        val byCode = masterItems.filter {
            it.itemCode.trim().equals(parsed.itemCode, ignoreCase = true)
        }
        if (byCode.isEmpty()) return emptyList()
        if (parsed.isStructured && (parsed.gudang.isNotEmpty() || parsed.location.isNotEmpty())) {
            val exact = byCode.filter { item ->
                val whMatches = parsed.gudang.isEmpty() ||
                    item.gudang.trim().equals(parsed.gudang, ignoreCase = true)
                val locMatches = parsed.location.isEmpty() ||
                    item.location.trim().equals(parsed.location, ignoreCase = true)
                whMatches && locMatches
            }
            if (exact.isNotEmpty()) return exact
        }
        return byCode
    }

    private fun escape(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            if (ch == '\\' || ch == '|') {
                sb.append('\\')
            }
            sb.append(ch)
        }
        return sb.toString()
    }

    private fun splitEscaped(input: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var escaped = false
        for (ch in input) {
            when {
                escaped -> {
                    current.append(ch)
                    escaped = false
                }
                ch == '\\' -> escaped = true
                ch == '|' -> {
                    result.add(current.toString())
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
        }
        if (escaped) current.append('\\')
        result.add(current.toString())
        return result
    }
}
