package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.BarcodeGenerator
import com.example.data.MasterItem
import com.example.data.MasterItemDraft
import com.example.ui.theme.MonoStyle

/**
 * Crisp inline Compose Code 128B barcode preview card rendered directly on white background
 * so physical scanners can even read directly off the phone screen.
 */
@Composable
fun InlineBarcodePreview(
    itemCode: String,
    description: String = "",
    um: String = "",
    location: String = "",
    gudang: String = "",
    showDetails: Boolean = true,
    modifier: Modifier = Modifier
) {
    val cleanCode = remember(itemCode) { BarcodeGenerator.sanitizeItemCode(itemCode) }
    val modules = remember(cleanCode) { BarcodeGenerator.encodeCode128B(cleanCode) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (showDetails && description.isNotBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color(0xFF0F172A),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
            if (showDetails) {
                val meta = listOfNotNull(
                    um.takeIf { it.isNotBlank() }?.let { "U/M: $it" },
                    location.takeIf { it.isNotBlank() }?.let { "Loc: $it" },
                    gudang.takeIf { it.isNotBlank() }?.let { "Gdg: $it" }
                ).joinToString(" • ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF475569),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }

            if (modules == null) {
                Text(
                    text = "Masukkan Item Code untuk menampilkan barcode",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF64748B),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 22.dp)
                )
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (showDetails) 82.dp else 64.dp)
                ) {
                    val moduleWidth = size.width / modules.size.toFloat()
                    var i = 0
                    while (i < modules.size) {
                        if (modules[i]) {
                            val start = i
                            while (i < modules.size && modules[i]) i++
                            drawRect(
                                color = Color.Black,
                                topLeft = Offset(x = start * moduleWidth, y = 0f),
                                size = Size(width = (i - start) * moduleWidth, height = size.height)
                            )
                        } else {
                            i++
                        }
                    }
                }
                Text(
                    text = cleanCode,
                    style = MonoStyle.copy(fontWeight = FontWeight.Bold),
                    color = Color(0xFF0F172A),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/**
 * Full Barcode Generator & Label Studio dialog:
 * - Works for an existing MasterItem OR free-form Item Code entry.
 * - Live Code 128B preview + Detail/Compact toggle.
 * - Save PNG (SAF), Share PNG (FileProvider), Print Label (Android PrintManager),
 *   and optional one-tap Save to Master Data when generating a brand-new code.
 */
@Composable
fun BarcodeGeneratorDialog(
    initialItem: MasterItem? = null,
    onMessage: (String) -> Unit,
    onSaveToMaster: ((MasterItemDraft) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    var itemCode by remember { mutableStateOf(initialItem?.itemCode.orEmpty()) }
    var description by remember { mutableStateOf(initialItem?.description.orEmpty()) }
    var um by remember { mutableStateOf(initialItem?.um?.ifBlank { "Pcs" } ?: "Pcs") }
    var location by remember { mutableStateOf(initialItem?.location.orEmpty()) }
    var gudang by remember { mutableStateOf(initialItem?.gudang.orEmpty()) }
    var showDetails by remember { mutableStateOf(true) }
    var pendingPngBytes by remember { mutableStateOf<ByteArray?>(null) }

    val cleanCode = remember(itemCode) { BarcodeGenerator.sanitizeItemCode(itemCode) }

    val savePngLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        val bytes = pendingPngBytes
        pendingPngBytes = null
        if (uri != null && bytes != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                onMessage("Label barcode tersimpan sebagai PNG.")
            } catch (e: Exception) {
                onMessage("Gagal menyimpan PNG: ${e.localizedMessage ?: "error"}")
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialItem != null) "Label Barcode" else "Buat Barcode dari Item Code",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                InlineBarcodePreview(
                    itemCode = itemCode,
                    description = description,
                    um = um,
                    location = location,
                    gudang = gudang,
                    showDetails = showDetails
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = showDetails,
                        onClick = { showDetails = true },
                        label = { Text("Label Lengkap") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = !showDetails,
                        onClick = { showDetails = false },
                        label = { Text("Hanya Barcode") },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (initialItem == null) {
                    OutlinedTextField(
                        value = itemCode,
                        onValueChange = { itemCode = it.take(64) },
                        label = { Text("Item Code *") },
                        placeholder = { Text("Contoh: ITM-2026-001") },
                        singleLine = true,
                        textStyle = MonoStyle,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("barcode_gen_item_code_input")
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it.take(160) },
                        label = { Text("Description (Label)") },
                        placeholder = { Text("Nama / deskripsi barang") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = um,
                            onValueChange = { um = it.take(24) },
                            label = { Text("U/M") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = location,
                            onValueChange = { location = it.take(60) },
                            label = { Text("Location") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = gudang,
                        onValueChange = { gudang = it.take(80) },
                        label = { Text("Gudang") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Export actions row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = cleanCode.isNotEmpty(),
                        onClick = {
                            val bmp = BarcodeGenerator.renderLabelBitmap(
                                itemCode = cleanCode,
                                description = description,
                                um = um,
                                location = location,
                                gudang = gudang,
                                showDetails = showDetails
                            )
                            if (bmp != null) {
                                pendingPngBytes = BarcodeGenerator.bitmapToPngBytes(bmp)
                                savePngLauncher.launch(BarcodeGenerator.suggestedPngFileName(cleanCode))
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("barcode_save_png_button")
                    ) {
                        Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("PNG")
                    }
                    OutlinedButton(
                        enabled = cleanCode.isNotEmpty(),
                        onClick = {
                            val bmp = BarcodeGenerator.renderLabelBitmap(
                                itemCode = cleanCode,
                                description = description,
                                um = um,
                                location = location,
                                gudang = gudang,
                                showDetails = showDetails
                            )
                            if (bmp != null) {
                                try {
                                    val bytes = BarcodeGenerator.bitmapToPngBytes(bmp)
                                    val file = BarcodeGenerator.saveTempPng(
                                        context,
                                        BarcodeGenerator.suggestedPngFileName(cleanCode),
                                        bytes
                                    )
                                    val share = BarcodeGenerator.createSharePngIntent(context, file, cleanCode)
                                    context.startActivity(
                                        android.content.Intent.createChooser(share, "Bagikan Label Barcode")
                                    )
                                } catch (e: Exception) {
                                    onMessage("Gagal membagikan barcode: ${e.localizedMessage ?: "error"}")
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("barcode_share_png_button")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Bagikan")
                    }
                }

                Button(
                    enabled = cleanCode.isNotEmpty(),
                    onClick = {
                        val bmp = BarcodeGenerator.renderLabelBitmap(
                            itemCode = cleanCode,
                            description = description,
                            um = um,
                            location = location,
                            gudang = gudang,
                            showDetails = showDetails
                        )
                        if (bmp != null) {
                            BarcodeGenerator.printLabel(context, bmp, "Label_$cleanCode")
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("barcode_print_button")
                ) {
                    Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Cetak Label Barcode")
                }

                if (initialItem == null && onSaveToMaster != null && cleanCode.isNotEmpty() && description.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            onSaveToMaster(
                                MasterItemDraft(
                                    itemCode = cleanCode,
                                    description = description.trim(),
                                    um = um.trim().ifBlank { "Pcs" },
                                    location = location.trim(),
                                    gudang = gudang.trim(),
                                    qty = 0.0
                                )
                            )
                            onDismiss()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("barcode_save_to_master_button")
                    ) {
                        Text("Simpan Sekalian ke Master Data")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup")
            }
        }
    )
}
