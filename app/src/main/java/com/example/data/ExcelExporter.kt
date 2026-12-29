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
    const val JSON_MIME = "application/json"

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

    fun suggestedMasterFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "Master_Data_StokOpname_$stamp.xlsx"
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

    fun buildMasterDataWorkbookBytes(masterItems: List<MasterItem>): ByteArray {
        val out = ByteArrayOutputStream()
        writeMasterDataWorkbook(out, masterItems)
        return out.toByteArray()
    }

    fun saveTempWorkbook(context: Context, fileName: String, bytes: ByteArray): File {
        val dir = ExportCacheCleaner.exportsDir(context)
        ExportCacheCleaner.pruneOldFiles(dir)
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return file
    }

    fun createShareIntent(
        context: Context,
        file: File,
        mimeType: String = XLSX_MIME
    ): Intent {
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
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
        val itemSummaries = OpnameAggregations.summarizeByItem(entries)
        val customerSummaries = OpnameAggregations.summarizeByCustomer(entries)
        val hasCustomerSheet = customerSummaries.isNotEmpty()
        val sheetNames = buildList {
            add("Ringkasan Opname")
            add("Rekap Per Item")
            add("Detail Stok Aktual")
            if (hasCustomerSheet) add("Rekap Customer DPIL-MFG")
        }
        val sheetCount = sheetNames.size
        val sheet1Xml = buildSummarySheetXml(session, entries, itemSummaries, exportedAt)
        val sheet2Xml = buildItemSummarySheetXml(session, itemSummaries)
        val sheet3Xml = buildDetailSheetXml(session, entries)
        val sheet4Xml = if (hasCustomerSheet) buildCustomerRecapSheetXml(session, customerSummaries) else null

        ZipOutputStream(outputStream).use { zip ->
            addZipText(zip, "[Content_Types].xml", contentTypesXml(sheetCount))
            addZipText(zip, "_rels/.rels", rootRelsXml())
            addZipText(zip, "xl/workbook.xml", workbookXml(sheetNames))
            addZipText(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml(sheetCount))
            addZipText(zip, "xl/styles.xml", stylesXml())
            addZipText(zip, "xl/worksheets/sheet1.xml", sheet1Xml)
            addZipText(zip, "xl/worksheets/sheet2.xml", sheet2Xml)
            addZipText(zip, "xl/worksheets/sheet3.xml", sheet3Xml)
            if (sheet4Xml != null) {
                addZipText(zip, "xl/worksheets/sheet4.xml", sheet4Xml)
            }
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

    private fun writeMasterDataWorkbook(
        outputStream: OutputStream,
        masterItems: List<MasterItem>
    ) {
        val exportedAt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("id", "ID")).format(Date())
        val sheetXml = buildMasterDataSheetXml(masterItems, exportedAt)
        ZipOutputStream(outputStream).use { zip ->
            addZipText(zip, "[Content_Types].xml", contentTypesXml(1))
            addZipText(zip, "_rels/.rels", rootRelsXml())
            addZipText(zip, "xl/workbook.xml", workbookXml(listOf("Master Data")))
            addZipText(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml(1))
            addZipText(zip, "xl/styles.xml", stylesXml())
            addZipText(zip, "xl/worksheets/sheet1.xml", sheetXml)
        }
    }

    private fun buildMasterDataSheetXml(
        masterItems: List<MasterItem>,
        exportedAt: String
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="4" topLeftCell="A5" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sb.append(
            """<cols>""" +
                """<col min="1" max="1" width="6" customWidth="1"/>""" +
                """<col min="2" max="2" width="16" customWidth="1"/>""" +
                """<col min="3" max="3" width="20" customWidth="1"/>""" +
                """<col min="4" max="4" width="38" customWidth="1"/>""" +
                """<col min="5" max="5" width="10" customWidth="1"/>""" +
                """<col min="6" max="6" width="16" customWidth="1"/>""" +
                """<col min="7" max="7" width="24" customWidth="1"/>""" +
                """<col min="8" max="8" width="16" customWidth="1"/>""" +
                """</cols>"""
        )
        sb.append("<sheetData>")
        sb.append(rowXml(1, listOf(strCell("A1", "MASTER DATA BARANG STOKOPNAME", STYLE_TITLE))))
        sb.append(rowXml(2, listOf(strCell("A2", "Diekspor pada: $exportedAt  |  Total: ${masterItems.size} item", STYLE_SUBTITLE))))
        val headers = listOf("No", "Warehouse", "Item", "Description", "U/M", "Location", "Customer", "Location On Hand")
        sb.append(
            rowXml(
                4,
                headers.mapIndexed { idx, label -> strCell("${colLetter(idx)}4", label, STYLE_HEADER) }
            )
        )
        var rowIdx = 5
        masterItems.forEachIndexed { idx, item ->
            val customer = AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer)
            sb.append(
                rowXml(
                    rowIdx,
                    listOf(
                        numCell("A$rowIdx", (idx + 1).toDouble(), STYLE_NUMBER_CENTER),
                        strCell("B$rowIdx", item.gudang, STYLE_TEXT),
                        strCell("C$rowIdx", item.itemCode, STYLE_TEXT),
                        strCell("D$rowIdx", item.description, STYLE_TEXT),
                        strCell("E$rowIdx", item.um, STYLE_TEXT_CENTER),
                        strCell("F$rowIdx", item.location, STYLE_TEXT),
                        strCell("G$rowIdx", customer, STYLE_TEXT),
                        numCell("H$rowIdx", item.qty, STYLE_NUMBER)
                    )
                )
            )
            rowIdx++
        }
        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:H1"/><mergeCell ref="A2:H2"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun addZipText(zip: ZipOutputStream, path: String, content: String) {
        zip.putNextEntry(ZipEntry(path))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun buildSummarySheetXml(
        session: OpnameSession,
        entries: List<OpnameEntry>,
        itemSummaries: List<ItemOpnameSummary>,
        exportedAt: String
    ): String {
        val totalSystem = QtyUtils.roundQty(itemSummaries.sumOf { it.systemQty })
        val totalActual = QtyUtils.roundQty(itemSummaries.sumOf { it.totalActualQty })
        val totalVariance = QtyUtils.computeVariance(totalActual, totalSystem)
        val matched = itemSummaries.count { !it.unlisted && QtyUtils.isZero(it.netVariance) }
        val surplus = itemSummaries.count { !it.unlisted && it.netVariance > QtyUtils.EPSILON }
        val shortage = itemSummaries.count { !it.unlisted && it.netVariance < -QtyUtils.EPSILON }
        val unlistedCount = itemSummaries.count { it.unlisted }

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<cols><col min="1" max="1" width="32" customWidth="1"/><col min="2" max="2" width="38" customWidth="1"/></cols>""")
        sb.append("<sheetData>")

        sb.append(rowXml(1, listOf(strCell("A1", "LAPORAN HASIL STOK OPNAME", STYLE_TITLE))))
        sb.append(rowXml(2, listOf(strCell("A2", "Dicetak pada: $exportedAt", STYLE_SUBTITLE))))
        sb.append(rowXml(4, listOf(strCell("A4", "INFORMASI SESI", STYLE_HEADER), strCell("B4", "NILAI", STYLE_HEADER))))
        sb.append(rowXml(5, listOf(strCell("A5", "Judul Sesi", STYLE_LABEL), strCell("B5", session.title, STYLE_TEXT))))
        sb.append(rowXml(6, listOf(strCell("A6", "Tanggal Opname", STYLE_LABEL), strCell("B6", session.sessionDate, STYLE_TEXT))))
        sb.append(rowXml(7, listOf(strCell("A7", "Gudang / Area", STYLE_LABEL), strCell("B7", session.warehouse.ifBlank { "-" }, STYLE_TEXT))))
        sb.append(rowXml(8, listOf(strCell("A8", "PIC Counter", STYLE_LABEL), strCell("B8", session.picCounter, STYLE_TEXT))))
        sb.append(rowXml(9, listOf(strCell("A9", "PIC Checker", STYLE_LABEL), strCell("B9", session.picChecker, STYLE_TEXT))))
        sb.append(rowXml(10, listOf(strCell("A10", "Status Sesi", STYLE_LABEL), strCell("B10", session.parsedStatus.label, STYLE_TEXT))))
        sb.append(rowXml(11, listOf(strCell("A11", "Catatan", STYLE_LABEL), strCell("B11", session.notes.ifBlank { "-" }, STYLE_TEXT))))

        sb.append(rowXml(13, listOf(strCell("A13", "RINGKASAN HASIL (PER ITEM UNIK)", STYLE_HEADER), strCell("B13", "JUMLAH", STYLE_HEADER))))
        sb.append(rowXml(14, listOf(strCell("A14", "Total Item Unik", STYLE_LABEL), numCell("B14", itemSummaries.size.toDouble(), STYLE_NUMBER))))
        sb.append(rowXml(15, listOf(strCell("A15", "Total Baris Input", STYLE_LABEL), numCell("B15", entries.size.toDouble(), STYLE_NUMBER))))
        sb.append(rowXml(16, listOf(strCell("A16", "Item Sesuai (Selisih 0)", STYLE_LABEL), numCell("B16", matched.toDouble(), STYLE_OK))))
        sb.append(rowXml(17, listOf(strCell("A17", "Item Selisih Lebih (+)", STYLE_LABEL), numCell("B17", surplus.toDouble(), STYLE_WARN))))
        sb.append(rowXml(18, listOf(strCell("A18", "Item Selisih Kurang (-)", STYLE_LABEL), numCell("B18", shortage.toDouble(), STYLE_ERR))))
        sb.append(rowXml(19, listOf(strCell("A19", "Item Temuan (Tidak di Master)", STYLE_LABEL), numCell("B19", unlistedCount.toDouble(), STYLE_WARN))))
        sb.append(rowXml(20, listOf(strCell("A20", "Total Qty Sistem (Unik)", STYLE_LABEL), numCell("B20", totalSystem, STYLE_NUMBER))))
        sb.append(rowXml(21, listOf(strCell("A21", "Total Qty Aktual", STYLE_LABEL), numCell("B21", totalActual, STYLE_NUMBER))))
        sb.append(
            rowXml(
                22,
                listOf(
                    strCell("A22", "Total Selisih Qty", STYLE_TOTAL_LABEL),
                    numCell("B22", totalVariance, STYLE_TOTAL_NUM)
                )
            )
        )

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:B1"/><mergeCell ref="A2:B2"/></mergeCells>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun buildItemSummarySheetXml(
        session: OpnameSession,
        itemSummaries: List<ItemOpnameSummary>
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="4" topLeftCell="A5" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sb.append(
            """<cols>""" +
                """<col min="1" max="1" width="6" customWidth="1"/>""" +
                """<col min="2" max="2" width="18" customWidth="1"/>""" +
                """<col min="3" max="3" width="34" customWidth="1"/>""" +
                """<col min="4" max="4" width="10" customWidth="1"/>""" +
                """<col min="5" max="5" width="16" customWidth="1"/>""" +
                """<col min="6" max="6" width="18" customWidth="1"/>""" +
                """<col min="7" max="7" width="24" customWidth="1"/>""" +
                """<col min="8" max="8" width="11" customWidth="1"/>""" +
                """<col min="9" max="9" width="13" customWidth="1"/>""" +
                """<col min="10" max="10" width="14" customWidth="1"/>""" +
                """<col min="11" max="11" width="14" customWidth="1"/>""" +
                """<col min="12" max="12" width="12" customWidth="1"/>""" +
                """</cols>"""
        )
        sb.append("<sheetData>")

        sb.append(rowXml(1, listOf(strCell("A1", "REKAP PER ITEM — ${session.title} (${session.sessionDate})", STYLE_TITLE))))
        sb.append(
            rowXml(
                2,
                listOf(
                    strCell(
                        "A2",
                        "Qty Sistem dihitung 1x per item unik; Total Aktual merupakan penjumlahan seluruh baris input.",
                        STYLE_SUBTITLE
                    )
                )
            )
        )

        val headers = listOf(
            "No", "Item Code", "Description", "U/M", "Location",
            "Gudang", "Customer", "Jml Baris", "Qty Sistem", "Total Aktual", "Selisih Akhir", "Status"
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
        itemSummaries.forEachIndexed { index, summary ->
            val varianceStyle = when {
                summary.unlisted -> STYLE_WARN
                QtyUtils.isZero(summary.netVariance) -> STYLE_OK
                summary.netVariance > 0.0 -> STYLE_WARN
                else -> STYLE_ERR
            }
            val statusLabel = when {
                summary.unlisted -> "TEMUAN"
                QtyUtils.isZero(summary.netVariance) -> "SESUAI"
                summary.netVariance > 0.0 -> "LEBIH"
                else -> "KURANG"
            }
            val customer = AppConfig.normalizeCustomerForItem(summary.gudang, summary.location, summary.customer)
            sb.append(
                rowXml(
                    rowIdx,
                    listOf(
                        numCell("A$rowIdx", (index + 1).toDouble(), STYLE_NUMBER_CENTER),
                        strCell("B$rowIdx", summary.itemCode, STYLE_TEXT),
                        strCell("C$rowIdx", summary.description, STYLE_TEXT),
                        strCell("D$rowIdx", summary.um, STYLE_TEXT_CENTER),
                        strCell("E$rowIdx", summary.location, STYLE_TEXT),
                        strCell("F$rowIdx", summary.gudang, STYLE_TEXT),
                        strCell("G$rowIdx", customer, STYLE_TEXT),
                        numCell("H$rowIdx", summary.lineCount.toDouble(), STYLE_NUMBER_CENTER),
                        numCell("I$rowIdx", summary.systemQty, STYLE_NUMBER),
                        numCell("J$rowIdx", summary.totalActualQty, STYLE_NUMBER),
                        formulaCell("K$rowIdx", "J$rowIdx-I$rowIdx", summary.netVariance, varianceStyle),
                        strCell("L$rowIdx", statusLabel, varianceStyle)
                    )
                )
            )
            rowIdx++
        }

        if (itemSummaries.isNotEmpty()) {
            val lastDataRow = rowIdx - 1
            val totalLines = itemSummaries.sumOf { it.lineCount }.toDouble()
            val totalSys = QtyUtils.roundQty(itemSummaries.sumOf { it.systemQty })
            val totalAct = QtyUtils.roundQty(itemSummaries.sumOf { it.totalActualQty })
            val totalVar = QtyUtils.computeVariance(totalAct, totalSys)
            sb.append(
                rowXml(
                    rowIdx,
                    listOf(
                        strCell("A$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("B$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("C$rowIdx", "TOTAL PER ITEM UNIK", STYLE_TOTAL_LABEL),
                        strCell("D$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("E$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("F$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("G$rowIdx", "", STYLE_TOTAL_LABEL),
                        formulaCell("H$rowIdx", "SUM(H5:H$lastDataRow)", totalLines, STYLE_TOTAL_NUM),
                        formulaCell("I$rowIdx", "SUM(I5:I$lastDataRow)", totalSys, STYLE_TOTAL_NUM),
                        formulaCell("J$rowIdx", "SUM(J5:J$lastDataRow)", totalAct, STYLE_TOTAL_NUM),
                        formulaCell("K$rowIdx", "SUM(K5:K$lastDataRow)", totalVar, STYLE_TOTAL_NUM),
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
                """<col min="2" max="2" width="18" customWidth="1"/>""" +
                """<col min="3" max="3" width="34" customWidth="1"/>""" +
                """<col min="4" max="4" width="10" customWidth="1"/>""" +
                """<col min="5" max="5" width="16" customWidth="1"/>""" +
                """<col min="6" max="6" width="18" customWidth="1"/>""" +
                """<col min="7" max="7" width="24" customWidth="1"/>""" +
                """<col min="8" max="8" width="13" customWidth="1"/>""" +
                """<col min="9" max="9" width="13" customWidth="1"/>""" +
                """<col min="10" max="10" width="13" customWidth="1"/>""" +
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
            "No", "Item Code", "Description", "U/M", "Location",
            "Gudang", "Customer", "Qty Sistem", "Qty Aktual", "Selisih", "Status", "Catatan"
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
                entry.unlisted -> STYLE_WARN
                QtyUtils.isZero(entry.variance) -> STYLE_OK
                entry.variance > 0.0 -> STYLE_WARN
                else -> STYLE_ERR
            }
            val statusLabel = when {
                entry.unlisted -> "TEMUAN"
                QtyUtils.isZero(entry.variance) -> "SESUAI"
                entry.variance > 0.0 -> "LEBIH"
                else -> "KURANG"
            }
            val customer = AppConfig.normalizeCustomerForItem(entry.gudang, entry.location, entry.customer)
            sb.append(
                rowXml(
                    rowIdx,
                    listOf(
                        numCell("A$rowIdx", (index + 1).toDouble(), STYLE_NUMBER_CENTER),
                        strCell("B$rowIdx", entry.itemCode, STYLE_TEXT),
                        strCell("C$rowIdx", entry.description, STYLE_TEXT),
                        strCell("D$rowIdx", entry.um, STYLE_TEXT_CENTER),
                        strCell("E$rowIdx", entry.location, STYLE_TEXT),
                        strCell("F$rowIdx", entry.gudang, STYLE_TEXT),
                        strCell("G$rowIdx", customer, STYLE_TEXT),
                        numCell("H$rowIdx", entry.systemQty, STYLE_NUMBER),
                        numCell("I$rowIdx", entry.actualQty, STYLE_NUMBER),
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
            val totalAct = QtyUtils.roundQty(entries.sumOf { it.actualQty })
            sb.append(
                rowXml(
                    rowIdx,
                    listOf(
                        strCell("A$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("B$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("C$rowIdx", "TOTAL BARIS INPUT (lihat sheet Rekap Per Item untuk selisih unik)", STYLE_TOTAL_LABEL),
                        strCell("D$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("E$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("F$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("G$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("H$rowIdx", "-", STYLE_TOTAL_LABEL),
                        formulaCell("I$rowIdx", "SUM(I5:I$lastDataRow)", totalAct, STYLE_TOTAL_NUM),
                        strCell("J$rowIdx", "-", STYLE_TOTAL_LABEL),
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

    private fun buildCustomerRecapSheetXml(
        session: OpnameSession,
        customerSummaries: List<CustomerOpnameSummary>
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="4" topLeftCell="A5" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sb.append(
            """<cols>""" +
                """<col min="1" max="1" width="6" customWidth="1"/>""" +
                """<col min="2" max="2" width="28" customWidth="1"/>""" +
                """<col min="3" max="3" width="12" customWidth="1"/>""" +
                """<col min="4" max="4" width="12" customWidth="1"/>""" +
                """<col min="5" max="5" width="14" customWidth="1"/>""" +
                """<col min="6" max="6" width="14" customWidth="1"/>""" +
                """<col min="7" max="7" width="14" customWidth="1"/>""" +
                """<col min="8" max="8" width="11" customWidth="1"/>""" +
                """<col min="9" max="9" width="11" customWidth="1"/>""" +
                """<col min="10" max="10" width="11" customWidth="1"/>""" +
                """<col min="11" max="11" width="11" customWidth="1"/>""" +
                """</cols>"""
        )
        sb.append("<sheetData>")

        sb.append(rowXml(1, listOf(strCell("A1", "REKAP CUSTOMER DPIL-MFG — ${session.title} (${session.sessionDate})", STYLE_TITLE))))
        sb.append(
            rowXml(
                2,
                listOf(
                    strCell(
                        "A2",
                        "Khusus item Gudang DPIL dengan Location MFG. Qty Sistem dihitung 1x per item unik di tiap customer.",
                        STYLE_SUBTITLE
                    )
                )
            )
        )

        val headers = listOf(
            "No", "Customer", "Item Unik", "Jml Baris", "Qty Sistem",
            "Total Aktual", "Selisih Akhir", "Sesuai", "Lebih", "Kurang", "Temuan"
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
        customerSummaries.forEachIndexed { index, summary ->
            val varianceStyle = when {
                QtyUtils.isZero(summary.netVariance) -> STYLE_OK
                summary.netVariance > 0.0 -> STYLE_WARN
                else -> STYLE_ERR
            }
            sb.append(
                rowXml(
                    rowIdx,
                    listOf(
                        numCell("A$rowIdx", (index + 1).toDouble(), STYLE_NUMBER_CENTER),
                        strCell("B$rowIdx", summary.customer, STYLE_TEXT),
                        numCell("C$rowIdx", summary.uniqueItemCount.toDouble(), STYLE_NUMBER_CENTER),
                        numCell("D$rowIdx", summary.lineCount.toDouble(), STYLE_NUMBER_CENTER),
                        numCell("E$rowIdx", summary.systemQty, STYLE_NUMBER),
                        numCell("F$rowIdx", summary.totalActualQty, STYLE_NUMBER),
                        formulaCell("G$rowIdx", "F$rowIdx-E$rowIdx", summary.netVariance, varianceStyle),
                        numCell("H$rowIdx", summary.matchedItems.toDouble(), STYLE_OK),
                        numCell("I$rowIdx", summary.surplusItems.toDouble(), STYLE_WARN),
                        numCell("J$rowIdx", summary.shortageItems.toDouble(), STYLE_ERR),
                        numCell("K$rowIdx", summary.unlistedItems.toDouble(), STYLE_WARN)
                    )
                )
            )
            rowIdx++
        }

        if (customerSummaries.isNotEmpty()) {
            val lastDataRow = rowIdx - 1
            val totalItems = customerSummaries.sumOf { it.uniqueItemCount }.toDouble()
            val totalLines = customerSummaries.sumOf { it.lineCount }.toDouble()
            val totalSys = QtyUtils.roundQty(customerSummaries.sumOf { it.systemQty })
            val totalAct = QtyUtils.roundQty(customerSummaries.sumOf { it.totalActualQty })
            val totalVar = QtyUtils.computeVariance(totalAct, totalSys)
            val totalMatched = customerSummaries.sumOf { it.matchedItems }.toDouble()
            val totalSurplus = customerSummaries.sumOf { it.surplusItems }.toDouble()
            val totalShortage = customerSummaries.sumOf { it.shortageItems }.toDouble()
            val totalUnlisted = customerSummaries.sumOf { it.unlistedItems }.toDouble()
            sb.append(
                rowXml(
                    rowIdx,
                    listOf(
                        strCell("A$rowIdx", "", STYLE_TOTAL_LABEL),
                        strCell("B$rowIdx", "TOTAL DPIL-MFG", STYLE_TOTAL_LABEL),
                        formulaCell("C$rowIdx", "SUM(C5:C$lastDataRow)", totalItems, STYLE_TOTAL_NUM),
                        formulaCell("D$rowIdx", "SUM(D5:D$lastDataRow)", totalLines, STYLE_TOTAL_NUM),
                        formulaCell("E$rowIdx", "SUM(E5:E$lastDataRow)", totalSys, STYLE_TOTAL_NUM),
                        formulaCell("F$rowIdx", "SUM(F5:F$lastDataRow)", totalAct, STYLE_TOTAL_NUM),
                        formulaCell("G$rowIdx", "SUM(G5:G$lastDataRow)", totalVar, STYLE_TOTAL_NUM),
                        formulaCell("H$rowIdx", "SUM(H5:H$lastDataRow)", totalMatched, STYLE_TOTAL_NUM),
                        formulaCell("I$rowIdx", "SUM(I5:I$lastDataRow)", totalSurplus, STYLE_TOTAL_NUM),
                        formulaCell("J$rowIdx", "SUM(J5:J$lastDataRow)", totalShortage, STYLE_TOTAL_NUM),
                        formulaCell("K$rowIdx", "SUM(K5:K$lastDataRow)", totalUnlisted, STYLE_TOTAL_NUM)
                    )
                )
            )
        }

        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:K1"/><mergeCell ref="A2:K2"/></mergeCells>""")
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
                """<col min="11" max="11" width="12" customWidth="1"/>""" +
                """</cols>"""
        )
        sb.append("<sheetData>")
        sb.append(rowXml(1, listOf(strCell("A1", "REKAP SEMUA SESI STOK OPNAME", STYLE_TITLE))))
        sb.append(rowXml(2, listOf(strCell("A2", "Diekspor pada: $exportedAt", STYLE_SUBTITLE))))
        val headers = listOf(
            "No", "Tanggal", "Judul Sesi", "Gudang", "PIC Counter",
            "PIC Checker", "Status", "Item Unik", "Total Baris", "Sesuai", "Selisih"
        )
        sb.append(
            rowXml(
                4,
                headers.mapIndexed { idx, label -> strCell("${colLetter(idx)}4", label, STYLE_HEADER) }
            )
        )
        var rowIdx = 5
        sessionsWithEntries.forEachIndexed { idx, (session, entries) ->
            val counts = SessionSummaryCounts.fromEntries(entries)
            sb.append(
                rowXml(
                    rowIdx,
                    listOf(
                        numCell("A$rowIdx", (idx + 1).toDouble(), STYLE_NUMBER_CENTER),
                        strCell("B$rowIdx", session.sessionDate, STYLE_TEXT_CENTER),
                        strCell("C$rowIdx", session.title, STYLE_TEXT),
                        strCell("D$rowIdx", session.warehouse.ifBlank { "-" }, STYLE_TEXT),
                        strCell("E$rowIdx", session.picCounter, STYLE_TEXT),
                        strCell("F$rowIdx", session.picChecker, STYLE_TEXT),
                        strCell("G$rowIdx", session.parsedStatus.label, STYLE_TEXT_CENTER),
                        numCell("H$rowIdx", counts.totalItems.toDouble(), STYLE_NUMBER),
                        numCell("I$rowIdx", entries.size.toDouble(), STYLE_NUMBER),
                        numCell("J$rowIdx", counts.matchedItems.toDouble(), STYLE_OK),
                        numCell("K$rowIdx", counts.varianceItems.toDouble(), if (counts.varianceItems > 0) STYLE_WARN else STYLE_OK)
                    )
                )
            )
            rowIdx++
        }
        sb.append("</sheetData>")
        sb.append("""<mergeCells count="2"><mergeCell ref="A1:K1"/><mergeCell ref="A2:K2"/></mergeCells>""")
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
                """<col min="3" max="3" width="13" customWidth="1"/>""" +
                """<col min="4" max="4" width="18" customWidth="1"/>""" +
                """<col min="5" max="5" width="18" customWidth="1"/>""" +
                """<col min="6" max="6" width="18" customWidth="1"/>""" +
                """<col min="7" max="7" width="32" customWidth="1"/>""" +
                """<col min="8" max="8" width="10" customWidth="1"/>""" +
                """<col min="9" max="9" width="16" customWidth="1"/>""" +
                """<col min="10" max="10" width="18" customWidth="1"/>""" +
                """<col min="11" max="11" width="24" customWidth="1"/>""" +
                """<col min="12" max="12" width="13" customWidth="1"/>""" +
                """<col min="13" max="13" width="13" customWidth="1"/>""" +
                """<col min="14" max="14" width="13" customWidth="1"/>""" +
                """<col min="15" max="15" width="26" customWidth="1"/>""" +
                """</cols>"""
        )
        sb.append("<sheetData>")
        val headers = listOf(
            "Tanggal", "Sesi", "Status Sesi", "PIC Counter", "PIC Checker", "Item Code",
            "Description", "U/M", "Location", "Gudang", "Customer",
            "Qty Sistem", "Qty Aktual", "Selisih", "Catatan"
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
                    entry.unlisted -> STYLE_WARN
                    QtyUtils.isZero(entry.variance) -> STYLE_OK
                    entry.variance > 0.0 -> STYLE_WARN
                    else -> STYLE_ERR
                }
                val noteWithTag = when {
                    entry.unlisted && entry.note.isNotBlank() -> "[TEMUAN] ${entry.note}"
                    entry.unlisted -> "[TEMUAN]"
                    else -> entry.note
                }
                val customer = AppConfig.normalizeCustomerForItem(entry.gudang, entry.location, entry.customer)
                sb.append(
                    rowXml(
                        rowIdx,
                        listOf(
                            strCell("A$rowIdx", session.sessionDate, STYLE_TEXT_CENTER),
                            strCell("B$rowIdx", session.title, STYLE_TEXT),
                            strCell("C$rowIdx", session.parsedStatus.label, STYLE_TEXT_CENTER),
                            strCell("D$rowIdx", session.picCounter, STYLE_TEXT),
                            strCell("E$rowIdx", session.picChecker, STYLE_TEXT),
                            strCell("F$rowIdx", entry.itemCode, STYLE_TEXT),
                            strCell("G$rowIdx", entry.description, STYLE_TEXT),
                            strCell("H$rowIdx", entry.um, STYLE_TEXT_CENTER),
                            strCell("I$rowIdx", entry.location, STYLE_TEXT),
                            strCell("J$rowIdx", entry.gudang, STYLE_TEXT),
                            strCell("K$rowIdx", customer, STYLE_TEXT),
                            numCell("L$rowIdx", entry.systemQty, STYLE_NUMBER),
                            numCell("M$rowIdx", entry.actualQty, STYLE_NUMBER),
                            formulaCell("N$rowIdx", "M$rowIdx-L$rowIdx", entry.variance, vStyle),
                            strCell("O$rowIdx", noteWithTag, STYLE_TEXT)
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

    /**
     * Neutralizes spreadsheet formula injection (CWE-1236): prefixes strings
     * starting with =, +, -, @, tab, or CR with a single quote so Excel/Sheets
     * treat them as literal text. Never applied to numeric/formula cells.
     */
    private fun sanitizeFormulaInjection(value: String): String {
        if (value.isEmpty()) return value
        val first = value[0]
        return if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            "'$value"
        } else {
            value
        }
    }

    private fun strCell(ref: String, value: String, style: Int): String =
        """<c r="$ref" t="inlineStr" s="$style"><is><t>${escapeXml(sanitizeFormulaInjection(value))}</t></is></c>"""

    private fun numCell(ref: String, value: Double, style: Int): String =
        """<c r="$ref" s="$style"><v>${QtyUtils.formatExcelNum(value)}</v></c>"""

    private fun formulaCell(ref: String, formula: String, cachedValue: Double, style: Int): String =
        """<c r="$ref" s="$style"><f>$formula</f><v>${QtyUtils.formatExcelNum(cachedValue)}</v></c>"""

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
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" applyBorder="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" applyBorder="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" applyBorder="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="4" fillId="4" borderId="1" applyFont="1" applyFill="1" applyBorder="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="5" fillId="5" borderId="1" applyFont="1" applyFill="1" applyBorder="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="6" fillId="6" borderId="1" applyFont="1" applyFill="1" applyBorder="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="1" fillId="7" borderId="1" applyFont="1" applyFill="1" applyBorder="1"><alignment vertical="center"/></xf>
    <xf numFmtId="0" fontId="1" fillId="7" borderId="1" applyFont="1" applyFill="1" applyBorder="1"><alignment horizontal="right" vertical="center"/></xf>
  </cellXfs>
</styleSheet>"""

    /**
     * Parses CSV master data lines via [MasterImportParser].
     */
    fun parseMasterCsv(rawText: String): List<MasterItemDraft> =
        MasterImportParser.parseMasterCsv(rawText).items
}
