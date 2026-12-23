package com.example.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates genuine Microsoft Excel OOXML (.xlsx) workbooks using only standard JVM ZipOutputStream.
 * Zero heavy POI dependency, zero broad storage permissions required.
 */
object ExcelExporter {

    const val XLSX_MIME =
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    fun suggestedSessionFileName(session: OpnameSession): String {
        val safeTitle = session.title
            .replace(Regex("[^a-zA-Z0-9\\-_ ]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(36)
            .ifBlank { "Opname" }
        return "StokOpname_${session.sessionDate}_$safeTitle.xlsx"
    }

    fun suggestedRecapFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "Rekap_StokOpname_$stamp.xlsx"
    }

    fun buildSessionWorkbookBytes(
        session: OpnameSession,
        entries: List<OpnameEntry>
    ): ByteArray {
        val out = ByteArrayOutputStream()
        writeSessionWorkbook(out, session, entries)
        return out.toByteArray()
    }

    fun buildRecapWorkbookBytes(
        sessionsWithEntries: List<Pair<OpnameSession, List<OpnameEntry>>>
    ): ByteArray {
        val out = ByteArrayOutputStream()
        writeRecapWorkbook(out, sessionsWithEntries)
        return out.toByteArray()
    }

    fun saveTempWorkbook(context: Context, fileName: String, bytes: ByteArray): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return file
    }

    fun createShareIntent(context: Context, file: File): Intent {
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, file)
        return Intent(Intent.ACTION_SEND).apply {
            type = XLSX_MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun writeSessionWorkbook(
        outputStream: OutputStream,
        session: OpnameSession,
        entries: List<OpnameEntry>
    ) {
        val exportedAt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("id", "ID")).format(Date())
        val sheet1Xml = buildSummarySheetXml(session, entries, exportedAt)
        val sheet2Xml = buildDetailSheetXml(session, entries)

        ZipOutputStream(outputStream).use { zip ->
            addZipText(zip, "[Content_Types].xml", contentTypesXml(2))
            addZipText(zip, "_rels/.rels", rootRelsXml())
            addZipText(
                zip,
                "xl/workbook.xml",
                workbookXml(listOf("Ringkasan Opname", "Detail Stok Aktual"))
            )
            addZipText(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml(2))
            addZipText(zip, "xl/styles.xml", stylesXml())
            addZipText(zip, "xl/worksheets/sheet1.xml", sheet1Xml)
            addZipText(zip, "xl/worksheets/sheet2.xml", sheet2Xml)
        }
    }

    private fun writeRecapWorkbook(
        outputStream: OutputStream,
        sessionsWithEntries: List<Pair<OpnameSession, List<OpnameEntry>>>
    ) {
        val exportedAt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("id", "ID")).format(Date())
        val sheet1Xml = buildRecapSessionsSheetXml(sessionsWithEntries, exportedAt)
        val sheet2Xml = buildRecapAllEntriesSheetXml(sessionsWithEntries)

        ZipOutputStream(outputStream).use { zip ->
            addZipText(zip, "[Content_Types].xml", contentTypesXml(2))
            addZipText(zip, "_rels/.rels", rootRelsXml())
            addZipText(
                zip,
                "xl/workbook.xml",
                workbookXml(listOf("Rekap Sesi", "Semua Item Aktual"))
            )
            addZipText(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml(2))
            addZipText(zip, "xl/styles.xml", stylesXml())
            addZipText(zip, "xl/worksheets/sheet1.xml", sheet1Xml)
            addZipText(zip, "xl/worksheets/sheet2.xml", sheet2Xml)
        }
    }

    private fun addZipText(zip: ZipOutputStream, path: String, content: String) {
        zip.putNextEntry(ZipEntry(path))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun buildSummarySheetXml(
        session: OpnameSession,
        entries: List<OpnameEntry>,
        exportedAt: String
    ): String {
        val totalSystem = entries.sumOf { it.systemStock }
        val totalActual = entries.sumOf { it.actualStock }
        val totalVariance = totalActual - totalSystem
        val matched = entries.count { it.variance == 0L }
        val surplus = entries.count { it.variance > 0L }
        val shortage = entries.count { it.variance < 0L }

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<cols><col min="1" max="1" width="26" customWidth="1"/><col min="2" max="2" width="38" customWidth="1"/></cols>""")
        sb.append("<sheetData>")

        sb.append(rowXml(1, listOf(strCell("A1", "LAPORAN HASIL STOK OPNAME", STYLE_TITLE))))
        sb.append(rowXml(2, listOf(strCell("A2", "Dicetak pada: $exportedAt", STYLE_SUBTITLE))))
        sb.append(rowXml(4, listOf(strCell("A4", "INFORMASI SESI", STYLE_HEADER), strCell("B4", "NILAI", STYLE_HEADER))))
        sb.append(rowXml(5, listOf(strCell("A5", "Judul Sesi", STYLE_LABEL), strCell("B5", session.title, STYLE_TEXT))))
        sb.append(rowXml(6, listOf(strCell("A6", "Tanggal Opname", STYLE_LABEL), strCell("B6", session.sessionDate, STYLE_TEXT))))
        sb.append(rowXml(7, listOf(strCell("A7", "Gudang / Lokasi", STYLE_LABEL), strCell("B7", session.warehouse.ifBlank { "-" }, STYLE_TEXT))))
        sb.append(rowXml(8, listOf(strCell("A8", "PIC Counter", STYLE_LABEL), strCell("B8", session.picCounter, STYLE_TEXT))))
        sb.append(rowXml(9, listOf(strCell("A9", "PIC Checker", STYLE_LABEL), strCell("B9", session.picChecker, STYLE_TEXT))))
        sb.append(rowXml(10, listOf(strCell("A10", "Status Sesi", STYLE_LABEL), strCell("B10", session.parsedStatus.label, STYLE_TEXT))))
        sb.append(rowXml(11, listOf(strCell("A11", "Catatan", STYLE_LABEL), strCell("B11", session.notes.ifBlank { "-" }, STYLE_TEXT))))

        sb.append(rowXml(13, listOf(strCell("A13", "RINGKASAN HASIL", STYLE_HEADER), strCell("B13", "JUMLAH", STYLE_HEADER))))
        sb.append(rowXml(14, listOf(strCell("A14", "Total SKU Diinput", STYLE_LABEL), numCell("B14", entries.size.toLong(), STYLE_NUMBER))))
        sb.append(rowXml(15, listOf(strCell("A15", "Item Sesuai (Selisih 0)", STYLE_LABEL), numCell("B15", matched.toLong(), STYLE_OK))))
        sb.append(rowXml(16, listOf(strCell("A16", "Item Selisih Lebih (+)", STYLE_LABEL), numCell("B16", surplus.toLong(), STYLE_WARN))))
        sb.append(rowXml(17, listOf(strCell("A17", "Item Selisih Kurang (-)", STYLE_LABEL), numCell("B17", shortage.toLong(), STYLE_ERR))))
        sb.append(rowXml(18, listOf(strCell("A18", "Total Qty Stok Sistem", STYLE_LABEL), numCell("B18", totalSystem, STYLE_NUMBER))))
        sb.append(rowXml(19, listOf(strCell("A19", "Total Qty Stok Aktual", STYLE_LABEL), numCell("B19", totalActual, STYLE_NUMBER))))
        sb.append(
            rowXml(
                20,
                listOf(
                    strCell("A20", "Total Selisih Qty", STYLE_TOTAL_LABEL),
                    numCell("B20", totalVariance, STYLE_TOTAL_NUM)
                )
            )
        )

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:B1"/><mergeCell ref="A2:B2"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun buildDetailSheetXml(
        session: OpnameSession,
        entries: List<OpnameEntry>
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="4" topLeftCell="A5" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sb.append(
            """<cols>""" +
                """<col min="1" max="1" width="6" customWidth="1"/>""" +
                """<col min="2" max="2" width="16" customWidth="1"/>""" +
                """<col min="3" max="3" width="18" customWidth="1"/>""" +
                """<col min="4" max="4" width="32" customWidth="1"/>""" +
                """<col min="5" max="5" width="16" customWidth="1"/>""" +
                """<col min="6" max="6" width="10" customWidth="1"/>""" +
                """<col min="7" max="7" width="14" customWidth="1"/>""" +
                """<col min="8" max="8" width="14" customWidth="1"/>""" +
                """<col min="9" max="9" width="14" customWidth="1"/>""" +
                """<col min="10" max="10" width="14" customWidth="1"/>""" +
                """<col min="11" max="11" width="12" customWidth="1"/>""" +
                """<col min="12" max="12" width="28" customWidth="1"/>""" +
                """</cols>"""
        )
        sb.append("<sheetData>")

        sb.append(rowXml(1, listOf(strCell("A1", "${session.title} (${session.sessionDate})", STYLE_TITLE))))
        sb.append(
            rowXml(
                2,
                listOf(
                    strCell(
                        "A2",
                        "PIC Counter: ${session.picCounter}  |  PIC Checker: ${session.picChecker}  |  Gudang: ${session.warehouse.ifBlank { "-" }}",
                        STYLE_SUBTITLE
                    )
                )
            )
        )

        val headers = listOf(
            "No", "SKU", "Barcode", "Nama Barang", "Kategori",
            "Satuan", "Lokasi", "Stok Sistem", "Stok Aktual",
            "Selisih", "Status", "Catatan"
        )
        sb.append(
            rowXml(
                4,
                headers.mapIndexed { idx, label ->
                    strCell("${colLetter(idx)}4", label, STYLE_HEADER)
                }
            )
        )

        var rowIdx = 5
        entries.forEachIndexed { index, entry ->
            val varianceStyle = when {
                entry.variance == 0L -> STYLE_OK
                entry.variance > 0L -> STYLE_WARN
                else -> STYLE_ERR
            }
            val statusLabel = when {
                entry.variance == 0L -> "SESUAI"
                entry.variance > 0L -> "LEBIH"
                else -> "KURANG"
            }
            sb.append(
                rowXml(
                    rowIdx,
                    listOf(
                        numCell("A$rowIdx", (index + 1).toLong(), STYLE_NUMBER_CENTER),
                        strCell("B$rowIdx", entry.sku, STYLE_TEXT),
                        strCell("C$rowIdx", entry.barcode, STYLE_TEXT),
                        strCell("D$rowIdx", entry.itemName, STYLE_TEXT),
                        strCell("E$rowIdx", entry.category, STYLE_TEXT),
                        strCell("F$rowIdx", entry.unit, STYLE_TEXT_CENTER),
                        strCell("G$rowIdx", entry.location, STYLE_TEXT),
                        numCell("H$rowIdx", entry.systemStock, STYLE_NUMBER),
                        numCell("I$rowIdx", entry.actualStock, STYLE_NUMBER),
                        formulaCell("J$rowIdx", "I$rowIdx-H$rowIdx", entry.variance, varianceStyle),
                        strCell("K$rowIdx", statusLabel, varianceStyle),
                        strCell("L$rowIdx", entry.note, STYLE_TEXT)
                    )
                )
            )
            rowIdx++
        }

        if (entries.isNotEmpty()) {
            val lastDataRow = rowIdx - 1
            val totalSys = entries.sumOf { it.systemStock }
            val totalAct = entries.sumOf { it.actualStock }
            val totalVar = totalAct - totalSys
            sb.append(
                rowXml(
                    rowIdx,
                    listOf(
                        strCell("A$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("B$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("C$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("D$rowIdx", "TOTAL KESELURUHAN", STYLE_TOTAL_LABEL),
                        strCell("E$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("F$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("G$rowIdx", "", STYLE_TOTAL_LABEL),
                        formulaCell("H$rowIdx", "SUM(H5:H$lastDataRow)", totalSys, STYLE_TOTAL_NUM),
                        formulaCell("I$rowIdx", "SUM(I5:I$lastDataRow)", totalAct, STYLE_TOTAL_NUM),
                        formulaCell("J$rowIdx", "SUM(J5:J$lastDataRow)", totalVar, STYLE_TOTAL_NUM),
                        strCell("K$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("L$rowIdx", "", STYLE_TOTAL_LABEL)
                    )
                )
            )
        }

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:L1"/><mergeCell ref="A2:L2"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun buildRecapSessionsSheetXml(
        sessionsWithEntries: List<Pair<OpnameSession, List<OpnameEntry>>>,
        exportedAt: String
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append(
            """<cols>""" +
                """<col min="1" max="1" width="6" customWidth="1"/>""" +
                """<col min="2" max="2" width="14" customWidth="1"/>""" +
                """<col min="3" max="3" width="28" customWidth="1"/>""" +
                """<col min="4" max="4" width="18" customWidth="1"/>""" +
                """<col min="5" max="5" width="20" customWidth="1"/>""" +
                """<col min="6" max="6" width="20" customWidth="1"/>""" +
                """<col min="7" max="7" width="12" customWidth="1"/>""" +
                """<col min="8" max="8" width="12" customWidth="1"/>""" +
                """<col min="9" max="9" width="12" customWidth="1"/>""" +
                """<col min="10" max="10" width="12" customWidth="1"/>""" +
                """</cols>"""
        )
        sb.append("<sheetData>")
        sb.append(rowXml(1, listOf(strCell("A1", "REKAP SEMUA SESI STOK OPNAME", STYLE_TITLE))))
        sb.append(rowXml(2, listOf(strCell("A2", "Diekspor pada: $exportedAt", STYLE_SUBTITLE))))
        val headers = listOf(
            "No", "Tanggal", "Judul Sesi", "Gudang", "PIC Counter",
            "PIC Checker", "Status", "Total SKU", "Sesuai", "Selisih"
        )
        sb.append(
            rowXml(
                4,
                headers.mapIndexed { idx, label -> strCell("${colLetter(idx)}4", label, STYLE_HEADER) }
            )
        )
        var rowIdx = 5
        sessionsWithEntries.forEachIndexed { idx, (session, entries) ->
            val matched = entries.count { it.variance == 0L }.toLong()
            val variance = entries.size.toLong() - matched
            sb.append(
                rowXml(
                    rowIdx,
                    listOf(
                        numCell("A$rowIdx", (idx + 1).toLong(), STYLE_NUMBER_CENTER),
                        strCell("B$rowIdx", session.sessionDate, STYLE_TEXT_CENTER),
                        strCell("C$rowIdx", session.title, STYLE_TEXT),
                        strCell("D$rowIdx", session.warehouse.ifBlank { "-" }, STYLE_TEXT),
                        strCell("E$rowIdx", session.picCounter, STYLE_TEXT),
                        strCell("F$rowIdx", session.picChecker, STYLE_TEXT),
                        strCell("G$rowIdx", session.parsedStatus.label, STYLE_TEXT_CENTER),
                        numCell("H$rowIdx", entries.size.toLong(), STYLE_NUMBER),
                        numCell("I$rowIdx", matched, STYLE_OK),
                        numCell("J$rowIdx", variance, if (variance > 0) STYLE_WARN else STYLE_OK)
                    )
                )
            )
            rowIdx++
        }
        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:J1"/><mergeCell ref="A2:J2"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun buildRecapAllEntriesSheetXml(
        sessionsWithEntries: List<Pair<OpnameSession, List<OpnameEntry>>>
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append(
            """<cols>""" +
                """<col min="1" max="1" width="14" customWidth="1"/>""" +
                """<col min="2" max="2" width="22" customWidth="1"/>""" +
                """<col min="3" max="3" width="18" customWidth="1"/>""" +
                """<col min="4" max="4" width="18" customWidth="1"/>""" +
                """<col min="5" max="5" width="16" customWidth="1"/>""" +
                """<col min="6" max="6" width="18" customWidth="1"/>""" +
                """<col min="7" max="7" width="30" customWidth="1"/>""" +
                """<col min="8" max="8" width="10" customWidth="1"/>""" +
                """<col min="9" max="9" width="13" customWidth="1"/>""" +
                """<col min="10" max="10" width="13" customWidth="1"/>""" +
                """<col min="11" max="11" width="13" customWidth="1"/>""" +
                """<col min="12" max="12" width="26" customWidth="1"/>""" +
                """</cols>"""
        )
        sb.append("<sheetData>")
        val headers = listOf(
            "Tanggal", "Sesi", "PIC Counter", "PIC Checker", "SKU", "Barcode",
            "Nama Barang", "Satuan", "Stok Sistem", "Stok Aktual", "Selisih", "Catatan"
        )
        sb.append(
            rowXml(
                1,
                headers.mapIndexed { idx, label -> strCell("${colLetter(idx)}1", label, STYLE_HEADER) }
            )
        )
        var rowIdx = 2
        sessionsWithEntries.forEach { (session, entries) ->
            entries.forEach { entry ->
                val vStyle = when {
                    entry.variance == 0L -> STYLE_OK
                    entry.variance > 0L -> STYLE_WARN
                    else -> STYLE_ERR
                }
                sb.append(
                    rowXml(
                        rowIdx,
                        listOf(
                            strCell("A$rowIdx", session.sessionDate, STYLE_TEXT_CENTER),
                            strCell("B$rowIdx", session.title, STYLE_TEXT),
                            strCell("C$rowIdx", session.picCounter, STYLE_TEXT),
                            strCell("D$rowIdx", session.picChecker, STYLE_TEXT),
                            strCell("E$rowIdx", entry.sku, STYLE_TEXT),
                            strCell("F$rowIdx", entry.barcode, STYLE_TEXT),
                            strCell("G$rowIdx", entry.itemName, STYLE_TEXT),
                            strCell("H$rowIdx", entry.unit, STYLE_TEXT_CENTER),
                            numCell("I$rowIdx", entry.systemStock, STYLE_NUMBER),
                            numCell("J$rowIdx", entry.actualStock, STYLE_NUMBER),
                            formulaCell("K$rowIdx", "J$rowIdx-I$rowIdx", entry.variance, vStyle),
                            strCell("L$rowIdx", entry.note, STYLE_TEXT)
                        )
                    )
                )
                rowIdx++
            }
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun rowXml(rowNum: Int, cells: List<String>): String =
        """<row r="$rowNum">${cells.joinToString("")}</row>"""

    private fun strCell(ref: String, value: String, style: Int): String =
        """<c r="$ref" t="inlineStr" s="$style"><is><t>${escapeXml(value)}</t></is></c>"""

    private fun numCell(ref: String, value: Long, style: Int): String =
        """<c r="$ref" s="$style"><v>$value</v></c>"""

    private fun formulaCell(ref: String, formula: String, cachedValue: Long, style: Int): String =
        """<c r="$ref" s="$style"><f>$formula</f><v>$cachedValue</v></c>"""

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

    private fun contentTypesXml(sheetCount: Int): String {
        val sheets = (1..sheetCount).joinToString("") {
            """<Override PartName="/xl/worksheets/sheet$it.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
        }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
  $sheets
</Types>"""
    }

    private fun rootRelsXml(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    private fun workbookXml(names: List<String>): String {
        val sheets = names.mapIndexed { i, name ->
            """<sheet name="${escapeXml(name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>"""
        }.joinToString("")
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>$sheets</sheets>
</workbook>"""
    }

    private fun workbookRelsXml(sheetCount: Int): String {
        val sheetRels = (1..sheetCount).joinToString("") {
            """<Relationship Id="rId$it" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$it.xml"/>"""
        }
        val styleId = sheetCount + 1
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $sheetRels
  <Relationship Id="rId$styleId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""
    }

    // Style indexes
    private const val STYLE_TEXT = 0
    private const val STYLE_TITLE = 1
    private const val STYLE_SUBTITLE = 2
    private const val STYLE_HEADER = 3
    private const val STYLE_LABEL = 4
    private const val STYLE_NUMBER = 5
    private const val STYLE_NUMBER_CENTER = 6
    private const val STYLE_TEXT_CENTER = 7
    private const val STYLE_OK = 8
    private const val STYLE_WARN = 9
    private const val STYLE_ERR = 10
    private const val STYLE_TOTAL_LABEL = 11
    private const val STYLE_TOTAL_NUM = 12

    private fun stylesXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="7">
    <font><sz val="10"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
    <font><b/><sz val="15"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
    <font><i/><sz val="9"/><color rgb="FF475569"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF065F46"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF92400E"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF991B1B"/><name val="Calibri"/></font>
  </fonts>
  <fills count="8">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF0D9488"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFF1F5F9"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFD1FAE5"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFEF3C7"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFEE2E2"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFE2E8F0"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FFCBD5E1"/></left>
      <right style="thin"><color rgb="FFCBD5E1"/></right>
      <top style="thin"><color rgb="FFCBD5E1"/></top>
      <bottom style="thin"><color rgb="FFCBD5E1"/></bottom>
      <diagonal/>
    </border>
  </borders>
  <cellXfs count="13">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" applyBorder="1"><alignment vertical="center"/></xf>
    <xf numFmtId="0" fontId="1" fillId="0" borderId="0" applyFont="1"><alignment vertical="center"/></xf>
    <xf numFmtId="0" fontId="2" fillId="0" borderId="0" applyFont="1"><alignment vertical="center"/></xf>
    <xf numFmtId="0" fontId="3" fillId="2" borderId="1" applyFont="1" applyFill="1" applyBorder="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="3" borderId="1" applyFill="1" applyBorder="1"><alignment vertical="center"/></xf>
    <xf numFmtId="3" fontId="0" fillId="0" borderId="1" applyNumberFormat="1" applyBorder="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="1" fontId="0" fillId="0" borderId="1" applyNumberFormat="1" applyBorder="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" applyBorder="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="3" fontId="4" fillId="4" borderId="1" applyFont="1" applyFill="1" applyBorder="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="3" fontId="5" fillId="5" borderId="1" applyFont="1" applyFill="1" applyBorder="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="3" fontId="6" fillId="6" borderId="1" applyFont="1" applyFill="1" applyBorder="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="1" fillId="7" borderId="1" applyFont="1" applyFill="1" applyBorder="1"><alignment vertical="center"/></xf>
    <xf numFmtId="3" fontId="1" fillId="7" borderId="1" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1"><alignment horizontal="right" vertical="center"/></xf>
  </cellXfs>
</styleSheet>"""

    /**
     * Parses CSV master data lines (supports comma or semicolon separator, optional header row).
     * Expected column order: SKU, Nama Barang, Barcode, Kategori, Satuan, Lokasi, Stok Sistem
     */
    fun parseMasterCsv(rawText: String): List<MasterItemDraft> {
        val lines = rawText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.isEmpty()) return emptyList()

        val delimiter = if (lines.first().count { it == ';' } > lines.first().count { it == ',' }) ';' else ','
        val startIndex = if (lines.first().lowercase().contains("sku") || lines.first().lowercase().contains("nama")) 1 else 0

        return lines.drop(startIndex).mapNotNull { line ->
            val cols = splitCsvLine(line, delimiter).map { it.trim().trim('"') }
            val sku = cols.getOrNull(0).orEmpty()
            val name = cols.getOrNull(1).orEmpty()
            if (sku.isBlank() || name.isBlank()) return@mapNotNull null
            val barcode = cols.getOrNull(2).orEmpty()
            val category = cols.getOrNull(3).orEmpty()
            val unit = cols.getOrNull(4).orEmpty().ifBlank { "Pcs" }
            val location = cols.getOrNull(5).orEmpty()
            val stock = cols.getOrNull(6)?.replace(Regex("[^0-9]"), "")?.toLongOrNull() ?: 0L
            MasterItemDraft(
                sku = sku,
                name = name,
                barcode = barcode,
                category = category,
                unit = unit,
                location = location,
                systemStock = stock
            )
        }
    }

    private fun splitCsvLine(line: String, delimiter: Char): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == delimiter && !inQuotes -> {
                    result.add(current.toString())
                    current.clear()
                }
                else -> current.append(ch)
            }
        }
        result.add(current.toString())
        return result
    }
}
