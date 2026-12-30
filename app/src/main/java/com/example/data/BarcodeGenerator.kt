package com.example.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Pure-Kotlin ISO/IEC 15417 Code 128 (Set B) barcode encoder & label renderer.
 * Supports all printable ASCII characters (32..126) so alphanumeric Item Codes
 * (e.g., "ITM-001", "FG/2026-A", "8991234567890") encode accurately offline
 * and are universally readable by handheld scanners and ML Kit.
 */
object BarcodeGenerator {

    // Official ISO/IEC 15417 Code 128 module width patterns (indices 0..106).
    // Each string is a sequence of alternating bar/space widths summing to 11 (13 for STOP).
    private val PATTERNS = arrayOf(
        "212222", "222122", "222221", "121223", "121322", "131222", "122213", "122312",
        "132212", "221213", "221312", "231212", "112232", "122132", "122231", "113222",
        "123122", "123221", "223211", "221132", "221231", "213212", "223112", "312131",
        "311222", "321122", "321221", "312212", "322112", "322211", "212123", "212321",
        "232121", "111323", "131123", "131321", "112313", "132113", "132311", "211313",
        "231113", "231311", "112133", "112331", "132131", "113123", "113321", "133121",
        "313121", "211331", "231131", "213113", "213311", "213131", "311123", "311321",
        "331121", "312113", "312311", "332111", "314111", "221411", "431111", "111224",
        "111422", "121124", "121421", "141122", "141221", "112214", "112412", "122114",
        "122411", "142112", "142211", "241211", "221114", "413111", "241112", "134111",
        "111242", "121142", "121241", "114212", "124112", "124211", "411212", "421112",
        "421211", "212141", "214121", "412121", "111143", "111341", "131141", "114113",
        "114311", "411113", "411311", "113141", "114131", "311141", "411131", "211412",
        "211214", "211232", "2331112"
    )

    enum class LabelFormat(val label: String) {
        AUTO("Auto"),
        QR("QR Code"),
        CODE128("Code 128")
    }

    private const val START_CODE_B = 104
    private const val STOP_CODE = 106
    const val QUIET_ZONE_MODULES = 12
    const val AUTO_QR_MIN_LENGTH = 15

    /**
     * Filters input to printable ASCII (32..126) valid for Code 128 Set B.
     */
    fun sanitizeItemCode(raw: String): String =
        raw.trim().filter { it.code in 32..126 }.take(64)

    /**
     * Resolves effective symbology:
     * - AUTO picks QR Code for codes >= 15 chars (dense 1D bars hurt phone scans), Code 128 otherwise.
     */
    fun resolveLabelFormat(rawText: String, requested: LabelFormat = LabelFormat.AUTO): LabelFormat {
        return when (requested) {
            LabelFormat.QR -> LabelFormat.QR
            LabelFormat.CODE128 -> LabelFormat.CODE128
            LabelFormat.AUTO -> if (sanitizeItemCode(rawText).length >= AUTO_QR_MIN_LENGTH) {
                LabelFormat.QR
            } else {
                LabelFormat.CODE128
            }
        }
    }

    /**
     * Uses integer pixel module widths whenever space allows so printed bars never blur.
     */
    fun computeCrispModuleWidth(availableWidth: Float, moduleCount: Int): Float {
        if (moduleCount <= 0) return 1f
        val exact = availableWidth / moduleCount.toFloat()
        return if (exact >= 1f) kotlin.math.floor(exact) else exact
    }

    /**
     * Encodes the given text into a Boolean array of modules (true = black bar, false = white space),
     * including leading and trailing quiet zones.
     * Returns null if input is blank or contains no encodable characters.
     */
    fun encodeCode128B(rawText: String): BooleanArray? {
        val text = sanitizeItemCode(rawText)
        if (text.isEmpty()) return null

        val codeValues = ArrayList<Int>(text.length + 3)
        codeValues.add(START_CODE_B)
        var checksum = START_CODE_B
        text.forEachIndexed { index, ch ->
            val value = ch.code - 32
            codeValues.add(value)
            checksum += value * (index + 1)
        }
        codeValues.add(checksum % 103)
        codeValues.add(STOP_CODE)

        val totalBarModules = codeValues.sumOf { code ->
            PATTERNS[code].sumOf { it - '0' }
        }
        val totalModules = totalBarModules + QUIET_ZONE_MODULES * 2
        val result = BooleanArray(totalModules)
        var cursor = QUIET_ZONE_MODULES

        for (code in codeValues) {
            val pattern = PATTERNS[code]
            var isBar = true
            for (ch in pattern) {
                val width = ch - '0'
                if (isBar) {
                    for (i in 0 until width) {
                        result[cursor + i] = true
                    }
                }
                cursor += width
                isBar = !isBar
            }
        }
        return result
    }

    /**
     * Generates a crisp, high-resolution printable label Bitmap (white background, sharp bars or QR,
     * Item Code, optional Description / U/M / Location / Gudang / Customer DPIL+MFG).
     */
    fun renderLabelBitmap(
        itemCode: String,
        description: String = "",
        um: String = "",
        location: String = "",
        gudang: String = "",
        customer: String = "",
        showDetails: Boolean = true,
        format: LabelFormat = LabelFormat.AUTO,
        includeLocationInQr: Boolean = false,
        widthPx: Int = 1200,
        heightPx: Int = if (showDetails) 680 else 480
    ): Bitmap? {
        val cleanCode = sanitizeItemCode(itemCode)
        if (cleanCode.isEmpty()) return null
        val resolved = resolveLabelFormat(cleanCode, format)
        val normCustomer = AppConfig.normalizeCustomerForItem(gudang, location, customer)
        val qrPayload = if (resolved == LabelFormat.QR && includeLocationInQr) {
            QrPayloadHelper.encodeItemPayload(cleanCode, gudang, location, includeLocation = true)
        } else {
            QrPayloadHelper.EncodedQrPayload(cleanCode, isStructured = false, fellBackToPlain = false)
        }

        val effectiveHeight = if (resolved == LabelFormat.QR) maxOf(heightPx, if (showDetails) 900 else 760) else heightPx
        val bitmap = Bitmap.createBitmap(widthPx, effectiveHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        // Subtle outer border for clean cutting/printing
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(
            RectF(14f, 14f, widthPx - 14f, effectiveHeight - 14f),
            24f,
            24f,
            borderPaint
        )

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 25f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 40f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.06f
        }
        val barPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
            isAntiAlias = false
        }

        val centerX = widthPx / 2f
        val barTop: Float
        val barBottom = effectiveHeight - 116f

        if (showDetails) {
            val descText = fitTextToWidth(
                description.trim().ifBlank { "LABEL BARANG" },
                titlePaint,
                widthPx - 96f
            )
            canvas.drawText(descText, centerX, 82f, titlePaint)

            val metaParts = buildList {
                if (um.isNotBlank()) add("U/M: $um")
                if (location.isNotBlank()) add("Loc: $location")
                if (gudang.isNotBlank()) add("Gdg: $gudang")
                if (normCustomer.isNotBlank()) add("Cust: $normCustomer")
            }
            if (metaParts.isNotEmpty()) {
                val metaText = fitTextToWidth(metaParts.joinToString("  •  "), metaPaint, widthPx - 96f)
                canvas.drawText(metaText, centerX, 126f, metaPaint)
                barTop = 160f
            } else {
                barTop = 128f
            }
        } else {
            barTop = 58f
        }

        if (resolved == LabelFormat.QR) {
            val qr = QrCodeGenerator.encode(qrPayload.text) ?: return null
            val availH = (barBottom - barTop).coerceAtLeast(120f)
            val availW = (widthPx - 140f).coerceAtLeast(120f)
            val totalModules = qr.size + QrCodeGenerator.DEFAULT_QUIET_ZONE * 2
            val rawSize = minOf(availH, availW)
            val intModule = kotlin.math.floor(rawSize / totalModules.toFloat()).coerceAtLeast(1f)
            val qrSize = intModule * totalModules
            val qrLeft = (widthPx - qrSize) / 2f
            val qrTop = barTop + (availH - qrSize) / 2f
            QrCodeGenerator.drawOnCanvas(canvas, qr, qrLeft, qrTop, qrSize)
        } else {
            val modules = encodeCode128B(cleanCode) ?: return null
            val availableWidth = (widthPx - 96).toFloat()
            val moduleWidth = computeCrispModuleWidth(availableWidth, modules.size)
            val startX = (widthPx - moduleWidth * modules.size) / 2f

            var i = 0
            while (i < modules.size) {
                if (modules[i]) {
                    val start = i
                    while (i < modules.size && modules[i]) i++
                    val left = startX + start * moduleWidth
                    val right = startX + i * moduleWidth
                    canvas.drawRect(left, barTop, right, barBottom, barPaint)
                } else {
                    i++
                }
            }
        }

        val tag = when {
            resolved == LabelFormat.QR && qrPayload.isStructured -> "QR+"
            resolved == LabelFormat.QR -> "QR"
            else -> "C128"
        }
        val codeLabel = fitTextToWidth("$cleanCode  [$tag]", codePaint, widthPx - 96f)
        canvas.drawText(codeLabel, centerX, effectiveHeight - 48f, codePaint)
        return bitmap
    }

    fun bitmapToPngBytes(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    fun suggestedPngFileName(itemCode: String, format: LabelFormat = LabelFormat.AUTO): String {
        val resolved = resolveLabelFormat(itemCode, format)
        val prefix = if (resolved == LabelFormat.QR) "QR" else "Barcode"
        val safe = itemCode
            .replace(Regex("[^a-zA-Z0-9\\-_]"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "label" }
        return "${prefix}_$safe.png"
    }

    fun saveTempPng(context: Context, fileName: String, bytes: ByteArray): File {
        val dir = ExportCacheCleaner.exportsDir(context)
        ExportCacheCleaner.pruneOldFiles(dir)
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return file
    }

    fun createSharePngIntent(context: Context, file: File, itemCode: String): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Barcode $itemCode")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun printLabel(context: Context, bitmap: Bitmap, jobName: String) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = object : PrintDocumentAdapter() {
            private var pdfDocument: PdfDocument? = null

            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder("$jobName.pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(1)
                    .build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?
            ) {
                if (destination == null) {
                    callback?.onWriteFailed("Tujuan cetak tidak tersedia")
                    return
                }
                try {
                    val doc = PdfDocument()
                    pdfDocument = doc
                    val pageWidth = 595 // A4 width in pt
                    val pageHeight = 842
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
                    val page = doc.startPage(pageInfo)
                    val targetWidth = pageWidth - 96f
                    val scale = targetWidth / bitmap.width.toFloat()
                    val targetHeight = bitmap.height * scale
                    val destRect = RectF(48f, 64f, 48f + targetWidth, 64f + targetHeight)
                    page.canvas.drawColor(Color.WHITE)
                    page.canvas.drawBitmap(bitmap, null, destRect, Paint(Paint.FILTER_BITMAP_FLAG))
                    doc.finishPage(page)

                    FileOutputStream(destination.fileDescriptor).use { out ->
                        doc.writeTo(out)
                    }
                    callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback?.onWriteFailed(e.localizedMessage ?: "Gagal mencetak barcode")
                } finally {
                    pdfDocument?.close()
                    pdfDocument = null
                }
            }
        }
        printManager.print(jobName, adapter, null)
    }

    const val PDF_MIME = "application/pdf"
    const val ZIP_MIME = "application/zip"

    fun suggestedBulkPdfFileName(): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US)
            .format(java.util.Date())
        return "Barcode_MasterData_$stamp.pdf"
    }

    fun suggestedBulkZipFileName(): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US)
            .format(java.util.Date())
        return "Barcode_MasterData_$stamp.zip"
    }

    fun resolvePdfColumns(
        items: List<MasterItem>,
        format: LabelFormat = LabelFormat.AUTO,
        requestedColumns: Int = 0
    ): Int {
        if (requestedColumns == 2 || requestedColumns == 3) return requestedColumns
        val hasLongC128 = items.any { item ->
            val code = sanitizeItemCode(item.itemCode)
            resolveLabelFormat(code, format) == LabelFormat.CODE128 && code.length >= AUTO_QR_MIN_LENGTH
        }
        return if (hasLongC128) 2 else 3
    }

    fun estimatedA4PageCount(itemCount: Int, columns: Int = 2): Int {
        if (itemCount <= 0) return 0
        val rows = if (columns == 3) 6 else ROWS_PER_PAGE
        val perPage = (if (columns == 3) 3 else LABELS_PER_ROW) * rows
        return (itemCount + perPage - 1) / perPage
    }

    /**
     * Builds a crisp, vector-rendered A4 PDF sheet supporting QR Code, Code 128B, or Auto mode,
     * with smart 2-column (wide for long Code 128) or 3-column layout and Customer (DPIL+MFG) metadata.
     */
    fun buildAllBarcodesPdfBytes(
        items: List<MasterItem>,
        showDetails: Boolean = true,
        format: LabelFormat = LabelFormat.AUTO,
        columns: Int = 0,
        includeLocationInQr: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): ByteArray {
        val encodable = items.mapNotNull { item ->
            val cleanCode = sanitizeItemCode(item.itemCode)
            if (cleanCode.isEmpty()) return@mapNotNull null
            val resolved = resolveLabelFormat(cleanCode, format)
            if (resolved == LabelFormat.QR) {
                val payload = QrPayloadHelper.encodeItemPayload(
                    cleanCode,
                    item.gudang,
                    item.location,
                    includeLocation = includeLocationInQr
                )
                if (QrCodeGenerator.encode(payload.text) == null) return@mapNotNull null
            } else {
                if (encodeCode128B(cleanCode) == null) return@mapNotNull null
            }
            Triple(item, cleanCode, resolved)
        }
        if (encodable.isEmpty()) {
            throw IllegalArgumentException("Tidak ada Item Code valid untuk dibuat label.")
        }

        val effectiveCols = resolvePdfColumns(encodable.map { it.first }, format, columns)
        val effectiveRows = if (effectiveCols == 3) 6 else ROWS_PER_PAGE
        val labelsPerPage = effectiveCols * effectiveRows

        val pageWidth = A4_WIDTH_PT
        val pageHeight = A4_HEIGHT_PT
        val marginX = 24f
        val headerHeight = 32f
        val marginTop = 18f + headerHeight
        val marginBottom = 20f
        val colGap = 10f
        val rowGap = 9f
        val cellWidth = (pageWidth - marginX * 2f - colGap * (effectiveCols - 1)) / effectiveCols.toFloat()
        val cellHeight = (pageHeight - marginTop - marginBottom - rowGap * (effectiveRows - 1)) / effectiveRows.toFloat()
        val totalItems = encodable.size
        val totalPages = (totalItems + labelsPerPage - 1) / labelsPerPage

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        val pageNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.RIGHT
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = if (effectiveCols == 3) 7.6f else 9.0f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = if (effectiveCols == 3) 6.3f else 7.3f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = if (effectiveCols == 3) 7.2f else 9.0f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val barPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
            isAntiAlias = false
        }

        val doc = PdfDocument()
        try {
            var done = 0
            for (pageIndex in 0 until totalPages) {
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex + 1).create()
                val page = doc.startPage(pageInfo)
                val canvas = page.canvas
                canvas.drawColor(Color.WHITE)

                val modeTag = when (format) {
                    LabelFormat.AUTO -> "Auto QR/C128"
                    LabelFormat.QR -> "QR Code"
                    LabelFormat.CODE128 -> "Code 128"
                }
                canvas.drawText(
                    "StokOpname • Label $modeTag ($totalItems item • $effectiveCols kolom)",
                    marginX,
                    28f,
                    headerPaint
                )
                canvas.drawText(
                    "Halaman ${pageIndex + 1} / $totalPages",
                    pageWidth - marginX,
                    28f,
                    pageNumPaint
                )
                canvas.drawLine(marginX, 36f, pageWidth - marginX, 36f, borderPaint)

                val startIdx = pageIndex * labelsPerPage
                val endIdx = minOf(startIdx + labelsPerPage, totalItems)
                for (i in startIdx until endIdx) {
                    val slot = i - startIdx
                    val col = slot % effectiveCols
                    val row = slot / effectiveCols
                    val left = marginX + col * (cellWidth + colGap)
                    val top = marginTop + row * (cellHeight + rowGap)
                    val right = left + cellWidth
                    val bottom = top + cellHeight
                    val centerX = (left + right) / 2f

                    val (item, cleanCode, resolved) = encodable[i]
                    canvas.drawRoundRect(RectF(left, top, right, bottom), 6f, 6f, borderPaint)

                    val maxTextWidth = cellWidth - 12f
                    val barTop: Float
                    val barBottom = bottom - 18f

                    if (showDetails) {
                        val desc = fitTextToWidth(
                            item.description.trim().ifBlank { "LABEL BARANG" },
                            titlePaint,
                            maxTextWidth
                        )
                        canvas.drawText(desc, centerX, top + 14f, titlePaint)

                        val cust = AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer)
                        val metaParts = buildList {
                            if (item.um.isNotBlank()) add("U/M: ${item.um}")
                            if (item.location.isNotBlank()) add("Loc: ${item.location}")
                            if (item.gudang.isNotBlank()) add("Gdg: ${item.gudang}")
                            if (cust.isNotBlank()) add("Cust: $cust")
                        }
                        if (metaParts.isNotEmpty()) {
                            val meta = fitTextToWidth(metaParts.joinToString(" • "), metaPaint, maxTextWidth)
                            canvas.drawText(meta, centerX, top + 24f, metaPaint)
                            barTop = top + 30f
                        } else {
                            barTop = top + 21f
                        }
                    } else {
                        barTop = top + 10f
                    }

                    var isStructuredQr = false
                    if (resolved == LabelFormat.QR) {
                        val payload = QrPayloadHelper.encodeItemPayload(
                            cleanCode,
                            item.gudang,
                            item.location,
                            includeLocation = includeLocationInQr
                        )
                        isStructuredQr = payload.isStructured
                        val qr = QrCodeGenerator.encode(payload.text)
                        if (qr != null) {
                            val availH = (barBottom - barTop).coerceAtLeast(36f)
                            val availW = (cellWidth - 16f).coerceAtLeast(36f)
                            val qrSize = minOf(availH, availW)
                            val qrLeft = left + (cellWidth - qrSize) / 2f
                            val qrTop = barTop + (availH - qrSize) / 2f
                            QrCodeGenerator.drawOnCanvas(canvas, qr, qrLeft, qrTop, qrSize)
                        }
                    } else {
                        val modules = encodeCode128B(cleanCode)
                        if (modules != null) {
                            val barAreaWidth = cellWidth - 16f
                            val moduleWidth = barAreaWidth / modules.size.toFloat()
                            val barsStartX = left + (cellWidth - moduleWidth * modules.size) / 2f
                            var cursor = 0
                            while (cursor < modules.size) {
                                if (modules[cursor]) {
                                    val runStart = cursor
                                    while (cursor < modules.size && modules[cursor]) cursor++
                                    canvas.drawRect(
                                        barsStartX + runStart * moduleWidth,
                                        barTop,
                                        barsStartX + cursor * moduleWidth,
                                        barBottom,
                                        barPaint
                                    )
                                } else {
                                    cursor++
                                }
                            }
                        }
                    }

                    val tag = when {
                        resolved == LabelFormat.QR && isStructuredQr -> "QR+"
                        resolved == LabelFormat.QR -> "QR"
                        else -> "C128"
                    }
                    val codeLabel = fitTextToWidth("$cleanCode [$tag]", codePaint, maxTextWidth)
                    canvas.drawText(codeLabel, centerX, bottom - 6f, codePaint)

                    done += 1
                    onProgress(done, totalItems)
                }

                doc.finishPage(page)
            }

            val out = ByteArrayOutputStream()
            doc.writeTo(out)
            return out.toByteArray()
        } finally {
            doc.close()
        }
    }

    /**
     * Packages individual high-res PNG barcode/QR labels into a single ZIP archive.
     * Recycles each temporary bitmap immediately to keep memory usage flat.
     */
    fun buildAllBarcodesZipBytes(
        items: List<MasterItem>,
        showDetails: Boolean = true,
        format: LabelFormat = LabelFormat.AUTO,
        includeLocationInQr: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val usedNames = HashSet<String>()
        var exportedCount = 0
        val total = items.size

        java.util.zip.ZipOutputStream(out).use { zip ->
            items.forEachIndexed { index, item ->
                val cleanCode = sanitizeItemCode(item.itemCode)
                if (cleanCode.isNotEmpty()) {
                    val resolved = resolveLabelFormat(cleanCode, format)
                    val bmp = renderLabelBitmap(
                        itemCode = cleanCode,
                        description = item.description,
                        um = item.um,
                        location = item.location,
                        gudang = item.gudang,
                        customer = item.customer,
                        showDetails = showDetails,
                        format = resolved,
                        includeLocationInQr = includeLocationInQr,
                        widthPx = 960,
                        heightPx = if (resolved == LabelFormat.QR) {
                            if (showDetails) 900 else 760
                        } else {
                            if (showDetails) 540 else 380
                        }
                    )
                    if (bmp != null) {
                        try {
                            val pngBytes = bitmapToPngBytes(bmp)
                            val entryName = uniqueZipFileName(cleanCode, resolved, usedNames)
                            zip.putNextEntry(java.util.zip.ZipEntry(entryName))
                            zip.write(pngBytes)
                            zip.closeEntry()
                            exportedCount += 1
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
                onProgress(index + 1, total)
            }
        }

        if (exportedCount == 0) {
            throw IllegalArgumentException("Tidak ada Item Code valid untuk dibuat label.")
        }
        return out.toByteArray()
    }

    private fun uniqueZipFileName(
        itemCode: String,
        format: LabelFormat,
        usedNames: MutableSet<String>
    ): String {
        val prefix = if (format == LabelFormat.QR) "QR" else "Barcode"
        val base = itemCode
            .replace(Regex("[^a-zA-Z0-9\\-_]"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "label" }
        var candidate = "${prefix}_$base.png"
        var suffix = 2
        while (!usedNames.add(candidate.lowercase())) {
            candidate = "${prefix}_${base}_$suffix.png"
            suffix += 1
        }
        return candidate
    }

    private fun fitTextToWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        val allowed = (maxWidth - paint.measureText(ellipsis)).coerceAtLeast(0f)
        val count = paint.breakText(text, true, allowed, null)
        return if (count <= 0) ellipsis else text.take(count).trimEnd() + ellipsis
    }

    fun saveTempExportFile(context: Context, fileName: String, bytes: ByteArray): File {
        val dir = ExportCacheCleaner.exportsDir(context)
        ExportCacheCleaner.pruneOldFiles(dir)
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return file
    }

    fun createShareFileIntent(
        context: Context,
        file: File,
        mimeType: String,
        subject: String
    ): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun printAllBarcodesPdf(
        context: Context,
        pdfBytes: ByteArray,
        pageCount: Int,
        jobName: String
    ) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder("$jobName.pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(pageCount.coerceAtLeast(1))
                    .build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?
            ) {
                if (destination == null) {
                    callback?.onWriteFailed("Tujuan cetak tidak tersedia")
                    return
                }
                try {
                    FileOutputStream(destination.fileDescriptor).use { out ->
                        out.write(pdfBytes)
                    }
                    callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback?.onWriteFailed(e.localizedMessage ?: "Gagal mencetak semua barcode")
                }
            }
        }
        printManager.print(jobName, adapter, null)
    }

    private const val A4_WIDTH_PT = 595
    private const val A4_HEIGHT_PT = 842
    private const val LABELS_PER_ROW = 2
    private const val ROWS_PER_PAGE = 5
    private const val LABELS_PER_PAGE = LABELS_PER_ROW * ROWS_PER_PAGE
}
