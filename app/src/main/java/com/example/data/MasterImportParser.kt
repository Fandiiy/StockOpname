package com.example.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

data class MasterImportResult(
    val items: List<MasterItemDraft>,
    val matchedColumns: List<String>,
    val ignoredColumnCount: Int,
    val errorHint: String? = null
)

/**
 * Handles clean upload template generation (.xlsx) and smart header-based import
 * for both Excel (.xlsx) and CSV/TSV files.
 *
 * Clean upload format strictly matches the 6 yellow-highlighted headers:
 *   Warehouse | Item | Description | U/M | Location | Location On Hand
 * Any extra non-matching columns (e.g. from raw ERP exports) are ignored automatically.
 */
object MasterImportParser {

    const val TEMPLATE_FILE_NAME = "Template_Master_Data.xlsx"
    const val CSV_TEMPLATE_FILE_NAME = "Template_Master_Data.csv"
    const val MAX_IMPORT_FILE_BYTES = 10 * 1024 * 1024
    const val MAX_ZIP_ENTRIES = 100
    const val MAX_ZIP_ENTRY_BYTES = 20 * 1024 * 1024
    const val MAX_ZIP_TOTAL_BYTES = 30 * 1024 * 1024
    const val MAX_IMPORT_ROWS = 50_000

    val TEMPLATE_HEADERS = listOf(
        "Warehouse",
        "Item",
        "Description",
        "U/M",
        "Location",
        "Customer",
        "Location On Hand"
    )

    fun buildMasterTemplateBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        writeMasterTemplateWorkbook(out)
        return out.toByteArray()
    }

    fun buildMasterTemplateCsv(): String = buildString {
        appendLine(TEMPLATE_HEADERS.joinToString(","))
        appendLine("DPIL,DP-330S-T,330S 50M,RL,PFG,,995")
        appendLine("DPIL,DP-S01L-S,S01L 1050,RL,PFG,,6")
        appendLine("DPIL,DP-MFG-001,CONTOH BARANG MFG,PCS,MFG,PT Contoh Customer,10")
    }

    private fun writeMasterTemplateWorkbook(outputStream: OutputStream) {
        val sheetXml = buildTemplateSheetXml()
        ZipOutputStream(outputStream).use { zip ->
            addZipText(zip, "[Content_Types].xml", contentTypesXml())
            addZipText(zip, "_rels/.rels", rootRelsXml())
            addZipText(zip, "xl/workbook.xml", workbookXml())
            addZipText(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml())
            addZipText(zip, "xl/styles.xml", templateStylesXml())
            addZipText(zip, "xl/worksheets/sheet1.xml", sheetXml)
        }
    }

    private fun buildTemplateSheetXml(): String {
        val sampleRows = listOf(
            listOf("DPIL", "DP-330S-T", "330S 50M", "RL", "PFG", "", "995"),
            listOf("DPIL", "DP-S01L-S", "S01L 1050", "RL", "PFG", "", "6"),
            listOf("DPIL", "DP-MFG-001", "CONTOH BARANG MFG", "PCS", "MFG", "PT Contoh Customer", "10")
        )
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sb.append(
            """<cols>""" +
                """<col min="1" max="1" width="18" customWidth="1"/>""" +
                """<col min="2" max="2" width="22" customWidth="1"/>""" +
                """<col min="3" max="3" width="38" customWidth="1"/>""" +
                """<col min="4" max="4" width="12" customWidth="1"/>""" +
                """<col min="5" max="5" width="16" customWidth="1"/>""" +
                """<col min="6" max="6" width="24" customWidth="1"/>""" +
                """<col min="7" max="7" width="20" customWidth="1"/>""" +
                """</cols>"""
        )
        sb.append("<sheetData>")

        // Row 1: Yellow headers matching the master import template
        sb.append("""<row r="1" ht="22" customHeight="1">""")
        TEMPLATE_HEADERS.forEachIndexed { idx, header ->
            val ref = "${colLetter(idx)}1"
            sb.append("""<c r="$ref" t="inlineStr" s="1"><is><t>${escapeXml(header)}</t></is></c>""")
        }
        sb.append("</row>")

        // Sample rows so user immediately sees expected column values (Customer filled for DPIL + MFG)
        sampleRows.forEachIndexed { rIdx, row ->
            val excelRow = rIdx + 2
            sb.append("""<row r="$excelRow">""")
            row.forEachIndexed { cIdx, value ->
                val ref = "${colLetter(cIdx)}$excelRow"
                if (cIdx == 6) {
                    sb.append("""<c r="$ref" s="3"><v>${value}</v></c>""")
                } else {
                    sb.append("""<c r="$ref" t="inlineStr" s="2"><is><t>${escapeXml(value)}</t></is></c>""")
                }
            }
            sb.append("</row>")
        }

        sb.append("</sheetData>")
        sb.append("</worksheet>")
        return sb.toString()
    }

    fun parseMasterFile(fileName: String, bytes: ByteArray): MasterImportResult {
        if (bytes.isEmpty()) {
            return MasterImportResult(emptyList(), emptyList(), 0, "File kosong atau tidak dapat dibaca.")
        }
        if (bytes.size > MAX_IMPORT_FILE_BYTES) {
            return MasterImportResult(
                items = emptyList(),
                matchedColumns = emptyList(),
                ignoredColumnCount = 0,
                errorHint = "Ukuran file melebihi batas maksimal ${MAX_IMPORT_FILE_BYTES / (1024 * 1024)} MB. Pecah file atau simpan sebagai .csv yang lebih ringkas."
            )
        }
        val lowerName = fileName.lowercase()
        val isZipXlsx = bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()
        val isLegacyBinaryXls = bytes.size >= 8 &&
            bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte() &&
            bytes[2] == 0x11.toByte() && bytes[3] == 0xE0.toByte()

        if (isLegacyBinaryXls) {
            return MasterImportResult(
                items = emptyList(),
                matchedColumns = emptyList(),
                ignoredColumnCount = 0,
                errorHint = "Format Excel lama (.xls) belum didukung langsung. Simpan ulang file di Excel sebagai .xlsx atau .csv lalu upload kembali."
            )
        }

        return if (isZipXlsx || lowerName.endsWith(".xlsx")) {
            parseMasterXlsx(bytes)
        } else {
            val text = decodeTextBytes(bytes)
            parseMasterCsv(text)
        }
    }

    private fun isNeededXlsxEntry(name: String): Boolean {
        return name == "xl/sharedStrings.xml" ||
            (name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml"))
    }

    private fun readZipEntryBounded(
        zip: ZipInputStream,
        remainingTotalBytes: Long
    ): ByteArray? {
        val maxAllowed = minOf(MAX_ZIP_ENTRY_BYTES.toLong(), remainingTotalBytes)
        if (maxAllowed <= 0L) return null
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = zip.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxAllowed) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    fun parseMasterXlsx(bytes: ByteArray): MasterImportResult {
        if (bytes.size > MAX_IMPORT_FILE_BYTES) {
            return MasterImportResult(
                items = emptyList(),
                matchedColumns = emptyList(),
                ignoredColumnCount = 0,
                errorHint = "Ukuran file .xlsx melebihi batas maksimal ${MAX_IMPORT_FILE_BYTES / (1024 * 1024)} MB."
            )
        }
        val entries = mutableMapOf<String, ByteArray>()
        var entryCount = 0
        var totalExtractedBytes = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    entryCount++
                    if (entryCount > MAX_ZIP_ENTRIES) {
                        return MasterImportResult(
                            items = emptyList(),
                            matchedColumns = emptyList(),
                            ignoredColumnCount = 0,
                            errorHint = "Struktur file .xlsx terlalu kompleks (melebihi $MAX_ZIP_ENTRIES entri)."
                        )
                    }
                    val entryName = entry.name
                    if (!entry.isDirectory && isNeededXlsxEntry(entryName)) {
                        val remaining = MAX_ZIP_TOTAL_BYTES.toLong() - totalExtractedBytes
                        val data = readZipEntryBounded(zip, remaining)
                            ?: return MasterImportResult(
                                items = emptyList(),
                                matchedColumns = emptyList(),
                                ignoredColumnCount = 0,
                                errorHint = "Isi file .xlsx terlalu besar saat diekstrak (melebihi batas aman ${MAX_ZIP_TOTAL_BYTES / (1024 * 1024)} MB)."
                            )
                        totalExtractedBytes += data.size
                        entries[entryName] = data
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } catch (_: Exception) {
            return MasterImportResult(
                items = emptyList(),
                matchedColumns = emptyList(),
                ignoredColumnCount = 0,
                errorHint = "File .xlsx rusak atau tidak dapat dibaca dengan aman."
            )
        }

        val sheetBytes = entries["xl/worksheets/sheet1.xml"]
            ?: entries.entries.firstOrNull {
                it.key.startsWith("xl/worksheets/sheet") && it.key.endsWith(".xml")
            }?.value
            ?: return MasterImportResult(
                emptyList(),
                emptyList(),
                0,
                "Sheet Excel tidak ditemukan. Pastikan file adalah workbook .xlsx yang valid."
            )

        val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) }.orEmpty()
        val rows = parseWorksheetRows(sheetBytes, sharedStrings)
        return mapRowsToMasterItems(rows)
    }

    fun parseMasterCsv(rawText: String): MasterImportResult {
        val cleanedText = rawText.removePrefix("\uFEFF")
        val lines = cleanedText.lineSequence()
            .filter { it.isNotBlank() }
            .take(MAX_IMPORT_ROWS + 25)
            .toList()
        if (lines.isEmpty()) {
            return MasterImportResult(emptyList(), emptyList(), 0, "File CSV kosong.")
        }
        if (lines.size > MAX_IMPORT_ROWS + 20) {
            return MasterImportResult(
                items = emptyList(),
                matchedColumns = emptyList(),
                ignoredColumnCount = 0,
                errorHint = "Jumlah baris melebihi batas maksimal $MAX_IMPORT_ROWS baris per unggahan."
            )
        }

        val firstLine = lines.first()
        val delimiter = when {
            firstLine.count { it == '\t' } >= 2 -> '\t'
            firstLine.count { it == ';' } > firstLine.count { it == ',' } -> ';'
            else -> ','
        }

        val rows = lines.map { line ->
            splitDelimitedLine(line, delimiter).map { it.trim().trim('"') }
        }
        return mapRowsToMasterItems(rows)
    }

    private data class ColumnMap(
        val headerRowIndex: Int,
        val warehouseCol: Int?,
        val itemCol: Int?,
        val descriptionCol: Int?,
        val locationCol: Int?,
        val customerCol: Int?,
        val qtyCol: Int?,
        val umCol: Int?,
        val matchedLabels: List<String>,
        val ignoredCount: Int
    )

    private fun mapRowsToMasterItems(rows: List<List<String>>): MasterImportResult {
        val nonEmptyRows = rows.filter { row -> row.any { it.isNotBlank() } }
        if (nonEmptyRows.isEmpty()) {
            return MasterImportResult(emptyList(), emptyList(), 0, "Tidak ada data di dalam file.")
        }

        val headerMap = detectHeaderRow(nonEmptyRows)
        if (headerMap != null) {
            val dataRows = nonEmptyRows.drop(headerMap.headerRowIndex + 1)
            if (dataRows.size > MAX_IMPORT_ROWS) {
                return MasterImportResult(
                    items = emptyList(),
                    matchedColumns = headerMap.matchedLabels,
                    ignoredColumnCount = headerMap.ignoredCount,
                    errorHint = "Jumlah baris data melebihi batas maksimal $MAX_IMPORT_ROWS baris per unggahan."
                )
            }
            val items = dataRows.mapNotNull { row ->
                val itemCode = headerMap.itemCol?.let { row.getOrNull(it) }.orEmpty().trim()
                val description = headerMap.descriptionCol?.let { row.getOrNull(it) }.orEmpty().trim()
                if (itemCode.isBlank() || description.isBlank()) return@mapNotNull null

                val gudang = headerMap.warehouseCol?.let { row.getOrNull(it) }.orEmpty().trim()
                val location = headerMap.locationCol?.let { row.getOrNull(it) }.orEmpty().trim()
                val rawCustomer = headerMap.customerCol?.let { row.getOrNull(it) }.orEmpty().trim()
                val customer = AppConfig.normalizeCustomerForItem(gudang, location, rawCustomer)
                val rawQty = headerMap.qtyCol?.let { row.getOrNull(it) }.orEmpty().trim()
                val qty = parseQty(rawQty)
                val um = headerMap.umCol?.let { row.getOrNull(it) }.orEmpty().trim().ifBlank { "Pcs" }

                MasterItemDraft(
                    itemCode = itemCode,
                    description = description,
                    um = um,
                    location = location,
                    gudang = gudang,
                    qty = qty,
                    customer = customer
                )
            }
            return MasterImportResult(
                items = items,
                matchedColumns = headerMap.matchedLabels,
                ignoredColumnCount = headerMap.ignoredCount,
                errorHint = if (items.isEmpty()) {
                    "Header dikenali (${headerMap.matchedLabels.joinToString(", ")}), tetapi tidak ada baris data Item & Description yang valid."
                } else null
            )
        }

        // Headerless positional fallback:
        // 7+ columns: Warehouse, Item, Description, U/M, Location, Customer, Location On Hand
        // 6 columns:  Warehouse, Item, Description, U/M, Location, Location On Hand
        val fallbackItems = nonEmptyRows.mapNotNull { cols ->
            val gudang = cols.getOrNull(0).orEmpty().trim()
            val itemCode = cols.getOrNull(1).orEmpty().trim()
            val description = cols.getOrNull(2).orEmpty().trim()
            if (itemCode.isBlank() || description.isBlank()) return@mapNotNull null
            val um = cols.getOrNull(3).orEmpty().trim().ifBlank { "Pcs" }
            val location = cols.getOrNull(4).orEmpty().trim()
            val hasCustomerCol = cols.size >= 7
            val rawCustomer = if (hasCustomerCol) cols.getOrNull(5).orEmpty().trim() else ""
            val customer = AppConfig.normalizeCustomerForItem(gudang, location, rawCustomer)
            val qty = parseQty(cols.getOrNull(if (hasCustomerCol) 6 else 5).orEmpty())
            MasterItemDraft(
                itemCode = itemCode,
                description = description,
                um = um,
                location = location,
                gudang = gudang,
                qty = qty,
                customer = customer
            )
        }
        return MasterImportResult(
            items = fallbackItems,
            matchedColumns = if (fallbackItems.isNotEmpty()) {
                TEMPLATE_HEADERS
            } else emptyList(),
            ignoredColumnCount = 0,
            errorHint = if (fallbackItems.isEmpty()) {
                "Format kolom tidak dikenali. Gunakan judul kolom: Warehouse, Item, Description, U/M, Location, Customer (khusus DPIL+MFG), Location On Hand."
            } else null
        )
    }

    private fun detectHeaderRow(rows: List<List<String>>): ColumnMap? {
        val searchLimit = minOf(rows.size, 6)
        for (rowIdx in 0 until searchLimit) {
            val row = rows[rowIdx]
            val normalized = row.map { normalizeHeader(it) }
            val sampleDataRow = rows.getOrNull(rowIdx + 1)

            val itemCol = findFirstIndex(normalized) { it in ITEM_HEADERS }
            val descriptionCol = findFirstIndex(normalized) { it in DESCRIPTION_HEADERS }
            if (itemCol == null || descriptionCol == null) continue

            // For Warehouse: avoid accidentally selecting a duplicate numeric "Warehouse [On Hand]" column
            val warehouseCol = findWarehouseColumn(normalized, sampleDataRow)
            val locationCol = findFirstIndex(normalized) { it in LOCATION_HEADERS }
            val customerCol = findFirstIndex(normalized) { it in CUSTOMER_HEADERS }
            val qtyCol = findQtyColumn(normalized)
            val umCol = findFirstIndex(normalized) { it in UM_HEADERS }

            val matchedIndices = setOfNotNull(warehouseCol, itemCol, descriptionCol, locationCol, customerCol, qtyCol, umCol)
            val matchedLabels = buildList {
                warehouseCol?.let { add(row.getOrNull(it).orEmpty().trim().ifBlank { "Warehouse" }) }
                add(row.getOrNull(itemCol).orEmpty().trim().ifBlank { "Item" })
                add(row.getOrNull(descriptionCol).orEmpty().trim().ifBlank { "Description" })
                umCol?.let { add(row.getOrNull(it).orEmpty().trim().ifBlank { "U/M" }) }
                locationCol?.let { add(row.getOrNull(it).orEmpty().trim().ifBlank { "Location" }) }
                customerCol?.let { add(row.getOrNull(it).orEmpty().trim().ifBlank { "Customer" }) }
                qtyCol?.let { add(row.getOrNull(it).orEmpty().trim().ifBlank { "Location On Hand" }) }
            }
            val nonBlankHeaderCount = row.count { it.isNotBlank() }
            val ignoredCount = (nonBlankHeaderCount - matchedIndices.size).coerceAtLeast(0)

            return ColumnMap(
                headerRowIndex = rowIdx,
                warehouseCol = warehouseCol,
                itemCol = itemCol,
                descriptionCol = descriptionCol,
                locationCol = locationCol,
                customerCol = customerCol,
                qtyCol = qtyCol,
                umCol = umCol,
                matchedLabels = matchedLabels,
                ignoredCount = ignoredCount
            )
        }
        return null
    }

    private fun findWarehouseColumn(
        normalizedHeaders: List<String>,
        sampleRow: List<String>?
    ): Int? {
        val candidates = normalizedHeaders.mapIndexedNotNull { idx, h ->
            if (h in WAREHOUSE_HEADERS) idx else null
        }
        if (candidates.isEmpty()) return null
        if (sampleRow != null) {
            val nonNumericCandidate = candidates.firstOrNull { idx ->
                val v = sampleRow.getOrNull(idx).orEmpty().trim()
                v.isNotEmpty() && !v.matches(Regex("^-?\\d+([.,]\\d+)?$"))
            }
            if (nonNumericCandidate != null) return nonNumericCandidate
        }
        return candidates.first()
    }

    private fun findQtyColumn(normalizedHeaders: List<String>): Int? {
        return findFirstIndex(normalizedHeaders) { it in LOCATION_QTY_EXACT_HEADERS }
            ?: findFirstIndex(normalizedHeaders) { it.startsWith("location o") || it.startsWith("loc o") }
            ?: findFirstIndex(normalizedHeaders) { it in FALLBACK_QTY_HEADERS }
    }

    private fun findFirstIndex(list: List<String>, predicate: (String) -> Boolean): Int? {
        val idx = list.indexOfFirst(predicate)
        return if (idx >= 0) idx else null
    }

    private fun normalizeHeader(raw: String): String =
        raw.trim()
            .lowercase()
            .replace(Regex("[_\\-]+"), " ")
            .replace(Regex("\\s+"), " ")

    private fun parseQty(raw: String): Double = QtyUtils.parseSpreadsheetQty(raw)

    private fun decodeTextBytes(bytes: ByteArray): String {
        return when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> String(bytes, Charsets.UTF_8)
        }
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val doc = newSafeDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
        val siNodes = doc.getElementsByTagName("si")
        val list = ArrayList<String>(siNodes.length)
        for (i in 0 until siNodes.length) {
            val si = siNodes.item(i) as? Element ?: continue
            val tNodes = si.getElementsByTagName("t")
            val text = buildString {
                for (j in 0 until tNodes.length) {
                    append(tNodes.item(j).textContent.orEmpty())
                }
            }
            list.add(text)
        }
        return list
    }

    private fun parseWorksheetRows(
        xmlBytes: ByteArray,
        sharedStrings: List<String>
    ): List<List<String>> {
        val doc = newSafeDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
        val rowNodes = doc.getElementsByTagName("row")
        val rows = ArrayList<List<String>>(rowNodes.length)

        for (i in 0 until rowNodes.length) {
            val rowEl = rowNodes.item(i) as? Element ?: continue
            val cellMap = mutableMapOf<Int, String>()
            var maxCol = -1
            var nextImplicitCol = 0

            val children = rowEl.childNodes
            for (j in 0 until children.length) {
                val node = children.item(j)
                if (node.nodeType != Node.ELEMENT_NODE) continue
                val cellEl = node as Element
                if (cellEl.tagName != "c" && !cellEl.tagName.endsWith(":c")) continue

                val ref = cellEl.getAttribute("r")
                val colIdx = if (ref.isNotBlank()) colIndexFromRef(ref) else nextImplicitCol
                nextImplicitCol = colIdx + 1
                if (colIdx > maxCol) maxCol = colIdx

                val value = extractCellValue(cellEl, sharedStrings)
                cellMap[colIdx] = value
            }

            if (maxCol >= 0) {
                val rowList = List(maxCol + 1) { c -> cellMap[c].orEmpty() }
                rows.add(rowList)
            }
        }
        return rows
    }

    private fun extractCellValue(cellEl: Element, sharedStrings: List<String>): String {
        val type = cellEl.getAttribute("t")
        return when (type) {
            "s" -> {
                val idx = firstChildText(cellEl, "v").trim().toIntOrNull()
                if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
            }
            "inlineStr" -> {
                val isNode = firstChildElement(cellEl, "is") ?: return ""
                val tNodes = isNode.getElementsByTagName("t")
                buildString {
                    for (k in 0 until tNodes.length) {
                        append(tNodes.item(k).textContent.orEmpty())
                    }
                }
            }
            else -> firstChildText(cellEl, "v")
        }
    }

    private fun firstChildElement(parent: Element, localName: String): Element? {
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n.nodeType == Node.ELEMENT_NODE) {
                val el = n as Element
                if (el.tagName == localName || el.tagName.endsWith(":$localName")) return el
            }
        }
        return null
    }

    private fun firstChildText(parent: Element, localName: String): String =
        firstChildElement(parent, localName)?.textContent.orEmpty()

    private fun colIndexFromRef(cellRef: String): Int {
        var col = 0
        for (ch in cellRef) {
            if (ch.isLetter()) {
                col = col * 26 + (ch.uppercaseChar() - 'A' + 1)
            } else {
                break
            }
        }
        return (col - 1).coerceAtLeast(0)
    }

    private fun newSafeDocumentBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        try {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        } catch (_: Exception) {
        }
        try {
            setFeature("http://xml.org/sax/features/external-general-entities", false)
        } catch (_: Exception) {
        }
        try {
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        } catch (_: Exception) {
        }
    }.newDocumentBuilder()

    private fun splitDelimitedLine(line: String, delimiter: Char): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    current.append('"')
                    i++
                }
                ch == '"' -> inQuotes = !inQuotes
                ch == delimiter && !inQuotes -> {
                    result.add(current.toString())
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        result.add(current.toString())
        return result
    }

    private fun addZipText(zip: ZipOutputStream, path: String, content: String) {
        zip.putNextEntry(ZipEntry(path))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun colLetter(zeroBasedIndex: Int): String {
        var idx = zeroBasedIndex
        var result = ""
        while (idx >= 0) {
            result = ('A' + (idx % 26)) + result
            idx = (idx / 26) - 1
        }
        return result
    }

    private fun escapeXml(input: String): String =
        buildString(input.length) {
            for (ch in input) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    '\t', '\n', '\r' -> append(ch)
                    else -> if (ch.code >= 0x20) append(ch)
                }
            }
        }

    private fun contentTypesXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""

    private fun rootRelsXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    private fun workbookXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Master Data" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""

    private fun workbookRelsXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

    private fun templateStylesXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="10"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
  </fonts>
  <fills count="3">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFFFF00"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FF94A3B8"/></left>
      <right style="thin"><color rgb="FF94A3B8"/></right>
      <top style="thin"><color rgb="FF94A3B8"/></top>
      <bottom style="thin"><color rgb="FF94A3B8"/></bottom>
      <diagonal/>
    </border>
  </borders>
  <cellXfs count="4">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="1" applyFont="1" applyFill="1" applyBorder="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" applyBorder="1"><alignment vertical="center"/></xf>
    <xf numFmtId="3" fontId="0" fillId="0" borderId="1" applyNumberFormat="1" applyBorder="1"><alignment horizontal="right" vertical="center"/></xf>
  </cellXfs>
</styleSheet>"""

    private val WAREHOUSE_HEADERS = setOf("warehouse", "gudang", "whse", "wh")
    private val ITEM_HEADERS = setOf("item", "item code", "itemcode", "kode barang", "kode")
    private val DESCRIPTION_HEADERS = setOf("description", "deskripsi", "nama barang", "nama item")
    private val LOCATION_HEADERS = setOf("location", "lokasi", "rak", "loc")
    private val CUSTOMER_HEADERS = setOf("customer", "nama customer", "customer name", "pelanggan", "cust")
    private val LOCATION_QTY_EXACT_HEADERS = setOf(
        "location on hand", "location qty", "qty", "qty sistem", "jumlah", "stok", "stock"
    )
    private val FALLBACK_QTY_HEADERS = setOf("item on hand", "on hand")
    private val UM_HEADERS = setOf("u/m", "um", "item u/m", "uom", "satuan")
}
