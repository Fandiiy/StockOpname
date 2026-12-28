package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.AppConfig
import com.example.data.QtyUtils
import com.example.data.UnlistedItemDraft
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.theme.MonoNumericLarge
import com.example.ui.theme.MonoStyle

/**
 * Dialog for logging physical stock discovered on the warehouse floor that is not yet
 * registered in Master Data (Barang Temuan / Unlisted Item).
 */
@Composable
fun UnlistedItemDialog(
    prefilledItemCode: String = "",
    prefilledGudang: String = "",
    prefilledLocation: String = "",
    onScanCodeRequested: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: (UnlistedItemDraft) -> Unit
) {
    val semantic = LocalSemanticColors.current
    var itemCode by remember(prefilledItemCode) { mutableStateOf(prefilledItemCode) }
    var description by remember { mutableStateOf("") }
    var um by remember { mutableStateOf("Pcs") }
    var gudang by remember(prefilledGudang) { mutableStateOf(prefilledGudang) }
    var location by remember(prefilledLocation) { mutableStateOf(prefilledLocation) }
    var customer by remember { mutableStateOf("") }
    var qtyText by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val isDpilMfg = AppConfig.isDpilMfg(gudang, location)

    val quickUnits = remember { listOf("Pcs", "Dus", "Box", "Pack", "RL", "Kg", "Liter", "Meter") }
    val currentQty = QtyUtils.parseInputQty(qtyText) ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = semantic.warningContainer
                ) {
                    Text(
                        text = "BARANG TEMUAN",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = semantic.warning,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = "Catat Item Belum Terdaftar",
                    style = MaterialTheme.typography.titleLarge
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Gunakan form ini untuk barang fisik yang belum ada di Master Data. Akan ditandai sebagai TEMUAN pada sesi & laporan Excel.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = itemCode,
                    onValueChange = { itemCode = it.take(64) },
                    label = { Text("Kode / Barcode (Opsional)") },
                    placeholder = { Text("Kosongkan jika tidak ada kode") },
                    singleLine = true,
                    textStyle = MonoStyle,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    trailingIcon = if (onScanCodeRequested != null) {
                        {
                            IconButton(
                                onClick = onScanCodeRequested,
                                modifier = Modifier.testTag("unlisted_scan_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QrCodeScanner,
                                    contentDescription = "Scan barcode temuan",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unlisted_item_code_input")
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(160); errorMsg = null },
                    label = { Text("Nama / Deskripsi Barang *") },
                    placeholder = { Text("Contoh: Lakban Bening 48mm tanpa label") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unlisted_description_input")
                )

                OutlinedTextField(
                    value = um,
                    onValueChange = { um = it.take(24) },
                    label = { Text("Satuan (U/M)") },
                    placeholder = { Text("Pcs, Dus, Kg, Liter, dll.") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unlisted_um_input")
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickUnits.forEach { u ->
                        FilterChip(
                            selected = um.equals(u, ignoreCase = true),
                            onClick = { um = u },
                            label = { Text(u) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = gudang,
                        onValueChange = { gudang = it.take(80) },
                        label = { Text("Gudang") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("unlisted_gudang_input")
                    )
                    OutlinedTextField(
                        value = location,
                        onValueChange = { location = it.take(60) },
                        label = { Text("Location") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("unlisted_location_input")
                    )
                }

                if (isDpilMfg) {
                    OutlinedTextField(
                        value = customer,
                        onValueChange = { customer = it.take(120) },
                        label = { Text("Nama Customer (Khusus DPIL + MFG)") },
                        placeholder = { Text("Contoh: PT Contoh Customer") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("unlisted_customer_input")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        IconButton(
                            onClick = {
                                val next = QtyUtils.clampQty(currentQty - 1.0)
                                qtyText = QtyUtils.formatQty(next)
                            },
                            modifier = Modifier.testTag("unlisted_minus_button")
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Kurangi 1")
                        }
                    }

                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { raw ->
                            qtyText = QtyUtils.sanitizeDecimalInput(raw)
                            errorMsg = null
                        },
                        label = { Text("Qty Aktual (${um.ifBlank { "Pcs" }})") },
                        placeholder = { Text("0 (boleh desimal)") },
                        singleLine = true,
                        textStyle = MonoNumericLarge,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("unlisted_qty_input")
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        IconButton(
                            onClick = {
                                val next = QtyUtils.clampQty(currentQty + 1.0)
                                qtyText = QtyUtils.formatQty(next)
                            },
                            modifier = Modifier.testTag("unlisted_plus_button")
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = "Tambah 1",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(240) },
                    label = { Text("Catatan Temuan (Opsional)") },
                    placeholder = { Text("Misal: ditemukan di sudut rak B, tanpa SKU") },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unlisted_note_input")
                )

                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanDesc = description.trim()
                    val parsedQty = QtyUtils.parseInputQty(qtyText)
                    when {
                        cleanDesc.isEmpty() -> errorMsg = "Nama / deskripsi barang temuan wajib diisi."
                        parsedQty == null || parsedQty <= 0.0 -> errorMsg = "Masukkan Qty Aktual lebih dari 0."
                        else -> onConfirm(
                            UnlistedItemDraft(
                                itemCode = itemCode.trim(),
                                description = cleanDesc,
                                um = um.trim().ifBlank { "Pcs" },
                                location = location.trim(),
                                gudang = gudang.trim(),
                                actualQty = parsedQty,
                                note = note.trim(),
                                customer = AppConfig.normalizeCustomerForItem(gudang, location, customer)
                            )
                        )
                    }
                },
                modifier = Modifier.testTag("unlisted_save_button")
            ) {
                Text("Simpan Temuan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
