package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import com.example.data.MasterItem
import com.example.data.MasterItemDraft
import com.example.data.OpnameSession
import com.example.data.SessionDraft
import com.example.ui.theme.MonoNumericLarge
import com.example.ui.theme.MonoStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionFormDialog(
    existing: OpnameSession? = null,
    onDismiss: () -> Unit,
    onSave: (SessionDraft) -> Unit
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var sessionDate by remember { mutableStateOf(existing?.sessionDate ?: DateFormatUtils.todayIso()) }
    var warehouse by remember { mutableStateOf(existing?.warehouse ?: "") }
    var picCounter by remember { mutableStateOf(existing?.picCounter ?: "") }
    var picChecker by remember { mutableStateOf(existing?.picChecker ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var showDatePicker by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (existing == null) "Sesi Opname Baru" else "Edit Informasi Sesi",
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
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(100); errorMsg = null },
                    label = { Text("Judul Sesi *") },
                    placeholder = { Text("Contoh: Opname Gudang Utama") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("session_title_input")
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.surface,
                    onClick = { showDatePicker = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("session_date_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CalendarToday,
                            contentDescription = "Pilih tanggal",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Tanggal Opname *",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${DateFormatUtils.isoToDisplay(sessionDate)} ($sessionDate)",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = picCounter,
                    onValueChange = { picCounter = it.take(80); errorMsg = null },
                    label = { Text("PIC Counter *") },
                    placeholder = { Text("Nama penghitung fisik") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("session_pic_counter_input")
                )

                OutlinedTextField(
                    value = picChecker,
                    onValueChange = { picChecker = it.take(80); errorMsg = null },
                    label = { Text("PIC Checker *") },
                    placeholder = { Text("Nama pemeriksa / supervisor") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("session_pic_checker_input")
                )

                OutlinedTextField(
                    value = warehouse,
                    onValueChange = { warehouse = it.take(80) },
                    label = { Text("Gudang / Area") },
                    placeholder = { Text("Opsional: Gudang A / Rak Utama") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(400) },
                    label = { Text("Catatan") },
                    placeholder = { Text("Opsional: shift, area khusus, dll.") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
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
                    when {
                        title.trim().isEmpty() -> errorMsg = "Judul sesi wajib diisi."
                        picCounter.trim().isEmpty() -> errorMsg = "Nama PIC Counter wajib diisi."
                        picChecker.trim().isEmpty() -> errorMsg = "Nama PIC Checker wajib diisi."
                        else -> onSave(
                            SessionDraft(
                                id = existing?.id,
                                sessionDate = sessionDate,
                                title = title.trim(),
                                warehouse = warehouse.trim(),
                                picCounter = picCounter.trim(),
                                picChecker = picChecker.trim(),
                                notes = notes.trim()
                            )
                        )
                    }
                },
                modifier = Modifier.testTag("session_save_button")
            ) {
                Text(if (existing == null) "Mulai Opname" else "Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )

    if (showDatePicker) {
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { millis ->
                            sessionDate = DateFormatUtils.formatMillisToIso(millis)
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Pilih")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Batal")
                }
            }
        ) {
            DatePicker(state = state)
        }
    }
}

@Composable
fun MasterItemFormDialog(
    existing: MasterItem? = null,
    prefilledBarcode: String = "",
    onScanBarcodeRequested: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (MasterItemDraft) -> Unit
) {
    var sku by remember { mutableStateOf(existing?.sku ?: "") }
    var barcode by remember(prefilledBarcode) {
        mutableStateOf(
            if (prefilledBarcode.isNotBlank()) prefilledBarcode else existing?.barcode.orEmpty()
        )
    }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var category by remember { mutableStateOf(existing?.category ?: "") }
    var unit by remember { mutableStateOf(existing?.unit?.ifBlank { "Pcs" } ?: "Pcs") }
    var location by remember { mutableStateOf(existing?.location ?: "") }
    var systemStockText by remember { mutableStateOf((existing?.systemStock ?: 0L).toString()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val quickUnits = remember { listOf("Pcs", "Dus", "Box", "Pack", "Kg", "Liter", "Unit") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (existing == null) "Tambah Master Barang" else "Edit Master Barang",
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
                OutlinedTextField(
                    value = sku,
                    onValueChange = { sku = it.take(64); errorMsg = null },
                    label = { Text("Kode SKU *") },
                    placeholder = { Text("Contoh: BRG-001") },
                    singleLine = true,
                    textStyle = MonoStyle,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_sku_input")
                )

                OutlinedTextField(
                    value = barcode,
                    onValueChange = { barcode = it.take(64) },
                    label = { Text("Barcode / QR Code") },
                    placeholder = { Text("EAN-13 / Code128 (opsional)") },
                    singleLine = true,
                    textStyle = MonoStyle,
                    trailingIcon = {
                        IconButton(
                            onClick = onScanBarcodeRequested,
                            modifier = Modifier.testTag("master_scan_barcode_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCodeScanner,
                                contentDescription = "Scan barcode",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_barcode_input")
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(120); errorMsg = null },
                    label = { Text("Nama Barang *") },
                    placeholder = { Text("Contoh: Air Mineral 600ml") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_name_input")
                )

                OutlinedTextField(
                    value = systemStockText,
                    onValueChange = { raw ->
                        systemStockText = raw.filter { it.isDigit() }.take(9)
                    },
                    label = { Text("Stok Sistem (Referensi)") },
                    singleLine = true,
                    textStyle = MonoStyle,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_stock_input")
                )

                Text(
                    text = "Satuan",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickUnits.forEach { u ->
                        FilterChip(
                            selected = unit.equals(u, ignoreCase = true),
                            onClick = { unit = u },
                            label = { Text(u) }
                        )
                    }
                }

                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it.take(60) },
                    label = { Text("Kategori") },
                    placeholder = { Text("Contoh: Minuman, Sparepart") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it.take(60) },
                    label = { Text("Lokasi Rak / Bin") },
                    placeholder = { Text("Contoh: Rak A-02") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth()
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
                    val cleanSku = sku.trim()
                    val cleanName = name.trim()
                    when {
                        cleanSku.isEmpty() -> errorMsg = "Kode SKU wajib diisi."
                        cleanName.isEmpty() -> errorMsg = "Nama barang wajib diisi."
                        else -> onSave(
                            MasterItemDraft(
                                id = existing?.id,
                                sku = cleanSku,
                                barcode = barcode.trim(),
                                name = cleanName,
                                category = category.trim(),
                                unit = unit.trim().ifBlank { "Pcs" },
                                location = location.trim(),
                                systemStock = systemStockText.toLongOrNull() ?: 0L
                            )
                        )
                    }
                },
                modifier = Modifier.testTag("master_save_button")
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

@Composable
fun CountInputDialog(
    sku: String,
    itemName: String,
    unit: String,
    location: String,
    systemStock: Long,
    initialActual: Long,
    initialNote: String,
    onDismiss: () -> Unit,
    onConfirm: (actualStock: Long, note: String) -> Unit
) {
    var qtyText by remember { mutableStateOf(initialActual.toString()) }
    var note by remember { mutableStateOf(initialNote) }
    val currentQty = qtyText.toLongOrNull() ?: 0L
    val variance = currentQty - systemStock

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = sku,
                    style = MonoStyle,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = itemName,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2
                )
                if (location.isNotBlank()) {
                    Text(
                        text = "Lokasi: $location  •  Satuan: $unit",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Stok Sistem",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "$systemStock $unit",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        VarianceBadge(variance = variance)
                    }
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
                                val next = (currentQty - 1L).coerceAtLeast(0L)
                                qtyText = next.toString()
                            },
                            modifier = Modifier.testTag("count_dialog_minus")
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Kurangi 1")
                        }
                    }

                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { raw ->
                            qtyText = raw.filter { it.isDigit() }.take(9)
                        },
                        label = { Text("Stok Aktual ($unit)") },
                        singleLine = true,
                        textStyle = MonoNumericLarge,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("count_dialog_qty_input")
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        IconButton(
                            onClick = {
                                val next = (currentQty + 1L).coerceAtMost(1_000_000_000L)
                                qtyText = next.toString()
                            },
                            modifier = Modifier.testTag("count_dialog_plus")
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = "Tambah 1",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { qtyText = (currentQty + 5L).coerceAtMost(1_000_000_000L).toString() }
                    ) { Text("+5") }
                    OutlinedButton(
                        onClick = { qtyText = (currentQty + 10L).coerceAtMost(1_000_000_000L).toString() }
                    ) { Text("+10") }
                    OutlinedButton(
                        onClick = { qtyText = systemStock.toString() }
                    ) { Text("= Sistem") }
                    OutlinedButton(
                        onClick = { qtyText = "0" }
                    ) { Text("0") }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(240) },
                    label = { Text("Catatan Kondisi (Opsional)") },
                    placeholder = { Text("Misal: kemasan penyok, expired, dll.") },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("count_dialog_note_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(currentQty, note.trim()) },
                modifier = Modifier.testTag("count_dialog_save_button")
            ) {
                Text("Simpan Stok")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
