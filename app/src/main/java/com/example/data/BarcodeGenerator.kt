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

    private const val START_CODE_B = 104
    private const val STOP_CODE = 106
    private const val QUIET_ZONE_MODULES = 10

    /**
     * Filters input to printable ASCII (32..126) valid for Code 128 Set B.
     */
    fun sanitizeItemCode(raw: String): String =
        raw.trim().filter { it.code in 32..126 }.take(64)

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
     * Generates a crisp, high-resolution printable label Bitmap (white background, sharp bars,
     * Item Code, optional Description / U/M / Location / Gudang).
     */
    fun renderLabelBitmap(
        itemCode: String,
        description: String = "",
        um: String = "",
        location: String = "",
        gudang: String = "",
        showDetails: Boolean = true,
        widthPx: Int = 1200,
        heightPx: Int = if (showDetails) 640 else 440
    ): Bitmap? {
        val cleanCode = sanitizeItemCode(itemCode)
        val modules = encodeCode128B(cleanCode) ?: return null

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        // Subtle outer border for clean cutting/printing
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(
            RectF(14f, 14f, widthPx - 14f, heightPx - 14f),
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
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 42f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.08f
        }
        val barPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
            isAntiAlias = false
        }

        val centerX = widthPx / 2f
        val barTop: Float
        val barBottom: Float

        if (showDetails) {
            val descText = description.trim().ifBlank { "LABEL BARANG" }.take(56)
            canvas.drawText(descText, centerX, 82f, titlePaint)

            val metaParts = buildList {
                if (um.isNotBlank()) add("U/M: $um")
                if (location.isNotBlank()) add("Lokasi: $location")
                if (gudang.isNotBlank()) add("Gudang: $gudang")
            }
            if (metaParts.isNotEmpty()) {
                canvas.drawText(metaParts.joinToString("   •   "), centerX, 126f, metaPaint)
                barTop = 160f
            } else {
                barTop = 128f
            }
            barBottom = heightPx - 120f
        } else {
            barTop = 58f
            barBottom = heightPx - 120f
        }

        // Fit barcode crisply using integer module width so scanners read zero-blur edges
        val availableWidth = widthPx - 96
        val exactModuleWidth = availableWidth.toFloat() / modules.size.toFloat()
        val moduleWidth = if (exactModuleWidth >= 2f) exactModuleWidth else exactModuleWidth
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

        canvas.drawText(cleanCode, centerX, heightPx - 52f, codePaint)
        return bitmap
    }

    fun bitmapToPngBytes(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    fun suggestedPngFileName(itemCode: String): String {
        val safe = itemCode
            .replace(Regex("[^a-zA-Z0-9\\-_]"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "barcode" }
        return "Barcode_$safe.png"
    }

    fun saveTempPng(context: Context, fileName: String, bytes: ByteArray): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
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

    fun estimatedA4PageCount(itemCount: Int): Int {
        if (itemCount <= 0) return 0
        return (itemCount + LABELS_PER_PAGE - 1) / LABELS_PER_PAGE
    }

    /**
     * Builds a crisp, vector-rendered A4 PDF sheet (2 columns x 5 rows = 10 labels per page)
     * containing Code 128B barcodes for every encodable item in [items].
     */
    fun buildAllBarcodesPdfBytes(
        items: List<MasterItem>,
        showDetails: Boolean = true,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): ByteArray {
        val encodable = items.mapNotNull { item ->
            val cleanCode = sanitizeItemCode(item.itemCode)
            val modules = encodeCode128B(cleanCode) ?: return@mapNotNull null
            Triple(item, cleanCode, modules)
        }
        if (encodable.isEmpty()) {
            throw IllegalArgumentException("Tidak ada Item Code valid untuk diubah menjadi barcode.")
        }

        val pageWidth = A4_WIDTH_PT
        val pageHeight = A4_HEIGHT_PT
        val marginX = 24f
        val headerHeight = 32f
        val marginTop = 18f + headerHeight
        val marginBottom = 20f
        val colGap = 12f
        val rowGap = 10f
        val cellWidth = (pageWidth - marginX * 2f - colGap) / LABELS_PER_ROW.toFloat()
        val cellHeight = (pageHeight - marginTop - marginBottom - rowGap * (ROWS_PER_PAGE - 1)) / ROWS_PER_PAGE.toFloat()
        val totalPages = estimatedA4PageCount(encodable.size)
        val totalItems = encodable.size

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
            textSize = 9.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 7.4f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 9.5f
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

                // Page header
                canvas.drawText(
                    "StokOpname • Label Barcode Master Data ($totalItems item)",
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

                val startIdx = pageIndex * LABELS_PER_PAGE
                val endIdx = minOf(startIdx + LABELS_PER_PAGE, totalItems)
                for (i in startIdx until endIdx) {
                    val slot = i - startIdx
                    val col = slot % LABELS_PER_ROW
                    val row = slot / LABELS_PER_ROW
                    val left = marginX + col * (cellWidth + colGap)
                    val top = marginTop + row * (cellHeight + rowGap)
                    val right = left + cellWidth
                    val bottom = top + cellHeight
                    val centerX = (left + right) / 2f

                    val (item, cleanCode, modules) = encodable[i]
                    canvas.drawRoundRect(RectF(left, top, right, bottom), 6f, 6f, borderPaint)

                    val maxTextWidth = cellWidth - 16f
                    val barTop: Float
                    val barBottom = bottom - 21f

                    if (showDetails) {
                        val desc = fitTextToWidth(
                            item.description.trim().ifBlank { "LABEL BARANG" },
                            titlePaint,
                            maxTextWidth
                        )
                        canvas.drawText(desc, centerX, top + 16f, titlePaint)

                        val metaParts = buildList {
                            if (item.um.isNotBlank()) add("U/M: ${item.um}")
                            if (item.location.isNotBlank()) add("Loc: ${item.location}")
                            if (item.gudang.isNotBlank()) add("Gdg: ${item.gudang}")
                        }
                        if (metaParts.isNotEmpty()) {
                            val meta = fitTextToWidth(metaParts.joinToString(" • "), metaPaint, maxTextWidth)
                            canvas.drawText(meta, centerX, top + 27f, metaPaint)
                            barTop = top + 34f
                        } else {
                            barTop = top + 25f
                        }
                    } else {
                        barTop = top + 14f
                    }

                    // Crisp vector Code 128B bars
                    val barAreaWidth = cellWidth - 20f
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

                    val codeLabel = fitTextToWidth(cleanCode, codePaint, maxTextWidth)
                    canvas.drawText(codeLabel, centerX, bottom - 8f, codePaint)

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
     * Packages individual high-res PNG barcode labels into a single ZIP archive.
     * Recycles each temporary bitmap immediately to keep memory usage flat.
     */
    fun buildAllBarcodesZipBytes(
        items: List<MasterItem>,
        showDetails: Boolean = true,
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
                    val bmp = renderLabelBitmap(
                        itemCode = cleanCode,
                        description = item.description,
                        um = item.um,
                        location = item.location,
                        gudang = item.gudang,
                        showDetails = showDetails,
                        widthPx = 960,
                        heightPx = if (showDetails) 512 else 360
                    )
                    if (bmp != null) {
                        try {
                            val pngBytes = bitmapToPngBytes(bmp)
                            val entryName = uniqueZipFileName(cleanCode, usedNames)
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
            throw IllegalArgumentException("Tidak ada Item Code valid untuk diubah menjadi barcode.")
        }
        return out.toByteArray()
    }

    private fun uniqueZipFileName(itemCode: String, usedNames: MutableSet<String>): String {
        val base = itemCode
            .replace(Regex("[^a-zA-Z0-9\\-_]"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "barcode" }
        var candidate = "Barcode_$base.png"
        var suffix = 2
        while (!usedNames.add(candidate.lowercase())) {
            candidate = "Barcode_${base}_$suffix.png"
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
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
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
