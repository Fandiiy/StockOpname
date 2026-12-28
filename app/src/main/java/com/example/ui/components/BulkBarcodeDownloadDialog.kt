package com.example.ui.components

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.BarcodeGenerator
import com.example.data.MasterItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dialog for bulk downloading, sharing, or printing Code 128B barcodes
 * for all (or currently filtered) items registered in Master Data.
 *
 * Zero storage permissions required: uses SAF CreateDocument + FileProvider + PrintManager.
 */
@Composable
fun BulkBarcodeDownloadDialog(
    allItems: List<MasterItem>,
    filteredItems: List<MasterItem>,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val hasActiveFilter = filteredItems.size < allItems.size && filteredItems.isNotEmpty()
    var useFilteredOnly by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(true) }
    var isWorking by remember { mutableStateOf(false) }
    var progressDone by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var progressLabel by remember { mutableStateOf("") }

    val targetItems = if (useFilteredOnly && hasActiveFilter) filteredItems else allItems
    val pageCount = remember(targetItems.size) { BarcodeGenerator.estimatedA4PageCount(targetItems.size) }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(BarcodeGenerator.PDF_MIME)
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isWorking = true
                progressLabel = "Membuat PDF label barcode…"
                progressDone = 0
                progressTotal = targetItems.size
                try {
                    val bytes = withContext(Dispatchers.Default) {
                        BarcodeGenerator.buildAllBarcodesPdfBytes(
                            items = targetItems,
                            showDetails = showDetails
                        ) { done, total ->
                            progressDone = done
                            progressTotal = total
                        }
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(bytes)
                        } ?: throw IllegalStateException("Tidak dapat membuka lokasi simpan.")
                    }
                    onMessage("PDF ${targetItems.size} barcode ($pageCount halaman A4) berhasil disimpan.")
                    onDismiss()
                } catch (e: Exception) {
                    onMessage("Gagal membuat PDF barcode: ${e.localizedMessage ?: "error"}")
                } finally {
                    isWorking = false
                }
            }
        }
    }

    val saveZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(BarcodeGenerator.ZIP_MIME)
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isWorking = true
                progressLabel = "Membuat arsip ZIP gambar PNG…"
                progressDone = 0
                progressTotal = targetItems.size
                try {
                    val bytes = withContext(Dispatchers.Default) {
                        BarcodeGenerator.buildAllBarcodesZipBytes(
                            items = targetItems,
                            showDetails = showDetails
                        ) { done, total ->
                            progressDone = done
                            progressTotal = total
                        }
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(bytes)
                        } ?: throw IllegalStateException("Tidak dapat membuka lokasi simpan.")
                    }
                    onMessage("ZIP ${targetItems.size} gambar barcode PNG berhasil disimpan.")
                    onDismiss()
                } catch (e: Exception) {
                    onMessage("Gagal membuat ZIP barcode: ${e.localizedMessage ?: "error"}")
                } finally {
                    isWorking = false
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isWorking) onDismiss() },
        title = { Text("Download Semua Barcode") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "${targetItems.size} Item Siap Diekspor",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Format PDF A4 (10 label/halaman, ~$pageCount halaman) atau arsip ZIP berisi file PNG satuan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (hasActiveFilter) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Cakupan Data",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !useFilteredOnly,
                                onClick = { if (!isWorking) useFilteredOnly = false },
                                enabled = !isWorking,
                                label = { Text("Semua (${allItems.size})") },
                                modifier = Modifier.testTag("bulk_barcode_scope_all")
                            )
                            FilterChip(
                                selected = useFilteredOnly,
                                onClick = { if (!isWorking) useFilteredOnly = true },
                                enabled = !isWorking,
                                label = { Text("Filter (${filteredItems.size})") },
                                modifier = Modifier.testTag("bulk_barcode_scope_filtered")
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Tampilan Label",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = showDetails,
                            onClick = { if (!isWorking) showDetails = true },
                            enabled = !isWorking,
                            label = { Text("Barcode + Detail") },
                            modifier = Modifier.testTag("bulk_barcode_mode_detail")
                        )
                        FilterChip(
                            selected = !showDetails,
                            onClick = { if (!isWorking) showDetails = false },
                            enabled = !isWorking,
                            label = { Text("Hanya Barcode") },
                            modifier = Modifier.testTag("bulk_barcode_mode_simple")
                        )
                    }
                }

                if (isWorking) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val fraction = if (progressTotal > 0) {
                            (progressDone.toFloat() / progressTotal.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "$progressLabel ($progressDone/$progressTotal)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                savePdfLauncher.launch(BarcodeGenerator.suggestedBulkPdfFileName())
                            },
                            enabled = targetItems.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("bulk_barcode_save_pdf_button")
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Simpan PDF A4 (.pdf)")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        isWorking = true
                                        progressLabel = "Menyiapkan PDF untuk dibagikan…"
                                        progressDone = 0
                                        progressTotal = targetItems.size
                                        try {
                                            val fileName = BarcodeGenerator.suggestedBulkPdfFileName()
                                            val bytes = withContext(Dispatchers.Default) {
                                                BarcodeGenerator.buildAllBarcodesPdfBytes(
                                                    items = targetItems,
                                                    showDetails = showDetails
                                                ) { done, total ->
                                                    progressDone = done
                                                    progressTotal = total
                                                }
                                            }
                                            val tempFile = withContext(Dispatchers.IO) {
                                                BarcodeGenerator.saveTempExportFile(context, fileName, bytes)
                                            }
                                            val shareIntent = BarcodeGenerator.createShareFileIntent(
                                                context = context,
                                                file = tempFile,
                                                mimeType = BarcodeGenerator.PDF_MIME,
                                                subject = "Barcode Master Data (${targetItems.size} item)"
                                            )
                                            context.startActivity(
                                                Intent.createChooser(shareIntent, "Bagikan PDF Barcode")
                                            )
                                        } catch (e: Exception) {
                                            onMessage("Gagal membagikan PDF: ${e.localizedMessage ?: "error"}")
                                        } finally {
                                            isWorking = false
                                        }
                                    }
                                },
                                enabled = targetItems.isNotEmpty(),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("bulk_barcode_share_pdf_button")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Bagikan")
                            }

                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        isWorking = true
                                        progressLabel = "Menyiapkan halaman cetak…"
                                        progressDone = 0
                                        progressTotal = targetItems.size
                                        try {
                                            val bytes = withContext(Dispatchers.Default) {
                                                BarcodeGenerator.buildAllBarcodesPdfBytes(
                                                    items = targetItems,
                                                    showDetails = showDetails
                                                ) { done, total ->
                                                    progressDone = done
                                                    progressTotal = total
                                                }
                                            }
                                            BarcodeGenerator.printAllBarcodesPdf(
                                                context = context,
                                                pdfBytes = bytes,
                                                pageCount = pageCount,
                                                jobName = "Barcode_MasterData"
                                            )
                                        } catch (e: Exception) {
                                            onMessage("Gagal menyiapkan cetak: ${e.localizedMessage ?: "error"}")
                                        } finally {
                                            isWorking = false
                                        }
                                    }
                                },
                                enabled = targetItems.isNotEmpty(),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("bulk_barcode_print_button")
                            ) {
                                Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cetak")
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                saveZipLauncher.launch(BarcodeGenerator.suggestedBulkZipFileName())
                            },
                            enabled = targetItems.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("bulk_barcode_save_zip_button")
                        ) {
                            Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Simpan Semua PNG (.zip)")
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isWorking
            ) {
                Text("Tutup")
            }
        }
    )
}
