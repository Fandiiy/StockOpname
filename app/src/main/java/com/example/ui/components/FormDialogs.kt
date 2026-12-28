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
import com.example.data.AppConfig
import com.example.data.MasterItem
import com.example.data.MasterItemDraft
import com.example.data.OpnameSession
import com.example.data.QtyUtils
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
    prefilledItemCode: String = "",
    onScanItemCodeRequested: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (MasterItemDraft) -> Unit
) {
    var itemCode by remember(prefilledItemCode) {
        mutableStateOf(
            if (prefilledItemCode.isNotBlank()) prefilledItemCode else existing?.itemCode.orEmpty()
        )
    }
    var description by remember { mutableStateOf(existing?.description ?: "") }
    var um by remember { mutableStateOf(existing?.um?.ifBlank { "Pcs" } ?: "Pcs") }
    var location by remember { mutableStateOf(existing?.location ?: "") }
    var gudang by remember { mutableStateOf(existing?.gudang ?: "") }
    var customer by remember { mutableStateOf(existing?.customer ?: "") }
    var qtyText by remember { mutableStateOf(existing?.let { QtyUtils.formatQty(it.qty) } ?: "0") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val isDpilMfg = AppConfig.isDpilMfg(gudang, location)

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
                    value = gudang,
                    onValueChange = { gudang = it.take(80) },
                    label = { Text("Warehouse") },
                    placeholder = { Text("Contoh: DPIL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_gudang_input")
                )

                OutlinedTextField(
                    value = itemCode,
                    onValueChange = { itemCode = it.take(64); errorMsg = null },
                    label = { Text("Item *") },
                    placeholder = { Text("Contoh: DP-330S-T") },
                    supportingText = { Text("Otomatis menjadi barcode Code 128") },
                    singleLine = true,
                    textStyle = MonoStyle,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    trailingIcon = {
                        IconButton(
                            onClick = onScanItemCodeRequested,
                            modifier = Modifier.testTag("master_scan_barcode_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCodeScanner,
                                contentDescription = "Scan barcode Item",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_item_code_input")
                )

                InlineBarcodePreview(
                    itemCode = itemCode,
                    description = description,
                    um = um,
                    location = location,
                    gudang = gudang,
                    showDetails = false
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(160); errorMsg = null },
                    label = { Text("Description *") },
                    placeholder = { Text("Contoh: 330S 50M") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_description_input")
                )

                OutlinedTextField(
                    value = um,
                    onValueChange = { um = it.take(24) },
                    label = { Text("U/M") },
                    placeholder = { Text("Contoh: RL, Pcs, Dus, Box") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_um_input")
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

                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it.take(60) },
                    label = { Text("Location") },
                    placeholder = { Text("Contoh: PFG atau MFG") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_location_input")
                )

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
                            .testTag("master_customer_input")
                    )
                }

                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { raw ->
                        qtyText = QtyUtils.sanitizeDecimalInput(raw)
                    },
                    label = { Text("Location On Hand") },
                    placeholder = { Text("0 (boleh desimal)") },
                    singleLine = true,
                    textStyle = MonoStyle,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_qty_input")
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
                    val cleanCode = itemCode.trim()
                    val cleanDesc = description.trim()
                    when {
                        cleanCode.isEmpty() -> errorMsg = "Item wajib diisi."
                        cleanDesc.isEmpty() -> errorMsg = "Description wajib diisi."
                        else -> onSave(
                            MasterItemDraft(
                                id = existing?.id,
                                itemCode = cleanCode,
                                description = cleanDesc,
                                um = um.trim().ifBlank { "Pcs" },
                                location = location.trim(),
                                gudang = gudang.trim(),
                                qty = QtyUtils.parseInputQty(qtyText) ?: 0.0,
                                customer = AppConfig.normalizeCustomerForItem(gudang, location, customer)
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
    itemCode: String,
    description: String,
    um: String,
    location: String,
    gudang: String,
    systemQty: Double,
    initialActual: Double,
    initialNote: String,
    initialCustomer: String = "",
    showSystemQty: Boolean = true,
    isUnlisted: Boolean = false,
    currentStockQty: Double? = null,
    previousLineCount: Int = 0,
    totalInputtedQty: Double = 0.0,
    isNewLine: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (actualQty: Double, note: String, customer: String) -> Unit
) {
    var qtyText by remember {
        mutableStateOf(
            when {
                !isNewLine -> QtyUtils.formatQty(initialActual)
                initialActual > 0.0 -> QtyUtils.formatQty(initialActual)
                else -> ""
            }
        )
    }
    var note by remember { mutableStateOf(initialNote) }
    var customer by remember(initialCustomer) { mutableStateOf(initialCustomer) }
    val isDpilMfg = AppConfig.isDpilMfg(gudang, location)
    val currentQty = QtyUtils.parseInputQty(qtyText) ?: 0.0
    val variance = QtyUtils.computeVariance(currentQty, systemQty)
    val metaLine = listOfNotNull(
        gudang.takeIf { it.isNotBlank() }?.let { "Gudang: $it" },
        location.takeIf { it.isNotBlank() }?.let { "Loc: $it" },
        um.takeIf { it.isNotBlank() }?.let { "U/M: $it" }
    ).joinToString("  •  ")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = itemCode,
                        style = MonoStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (isNewLine && previousLineCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "Baris Baru #${previousLineCount + 1}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2
                )
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isUnlisted) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Barang Temuan (belum terdaftar di Master Data)",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                } else if (showSystemQty) {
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
                                    text = "Qty Sistem",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${QtyUtils.formatQty(systemQty)} $um",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            VarianceBadge(variance = variance)
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pic_blind_count_banner")
                    ) {
                        Text(
                            text = "Mode PIC: masukkan hasil hitung fisik aktual saja.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                // Current Stock card (last inputted stock in this session) placed directly above qty input
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("count_dialog_current_stock_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Current Stock (Terakhir Diinput)",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = when {
                                    isNewLine && previousLineCount > 0 ->
                                        "$previousLineCount baris sebelumnya • Total: ${QtyUtils.formatQty(totalInputtedQty)} $um"
                                    isNewLine ->
                                        "Belum ada input sebelumnya di sesi ini"
                                    previousLineCount > 1 ->
                                        "Edit baris ini • Total $previousLineCount baris: ${QtyUtils.formatQty(totalInputtedQty)} $um"
                                    else ->
                                        "Nilai stok saat ini pada baris ini"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${QtyUtils.formatQty(currentStockQty ?: 0.0)} $um",
                            style = MonoNumericLarge.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.testTag("count_dialog_current_stock_value")
                        )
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
                                val next = QtyUtils.clampQty(currentQty - 1.0)
                                qtyText = QtyUtils.formatQty(next)
                            },
                            modifier = Modifier.testTag("count_dialog_minus")
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Kurangi 1")
                        }
                    }

                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { raw ->
                            qtyText = QtyUtils.sanitizeDecimalInput(raw)
                        },
                        label = {
                            Text(
                                if (isNewLine && previousLineCount > 0) "Qty Baris Baru ($um)"
                                else "Qty Aktual ($um)"
                            )
                        },
                        placeholder = { Text("0 (boleh desimal)") },
                        singleLine = true,
                        textStyle = MonoNumericLarge,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                                val next = QtyUtils.clampQty(currentQty + 1.0)
                                qtyText = QtyUtils.formatQty(next)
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
                        onClick = { qtyText = QtyUtils.formatQty(QtyUtils.clampQty(currentQty + 0.5)) }
                    ) { Text("+0.5") }
                    OutlinedButton(
                        onClick = { qtyText = QtyUtils.formatQty(QtyUtils.clampQty(currentQty + 5.0)) }
                    ) { Text("+5") }
                    OutlinedButton(
                        onClick = { qtyText = QtyUtils.formatQty(QtyUtils.clampQty(currentQty + 10.0)) }
                    ) { Text("+10") }
                    if (showSystemQty && !isUnlisted) {
                        OutlinedButton(
                            onClick = { qtyText = QtyUtils.formatQty(systemQty) }
                        ) { Text("= Sistem") }
                    }
                    OutlinedButton(
                        onClick = { qtyText = "0" }
                    ) { Text("0") }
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
                            .testTag("count_dialog_customer_input")
                    )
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
                onClick = {
                    onConfirm(
                        currentQty,
                        note.trim(),
                        AppConfig.normalizeCustomerForItem(gudang, location, customer)
                    )
                },
                modifier = Modifier.testTag("count_dialog_save_button")
            ) {
                Text(if (isNewLine && previousLineCount > 0) "Tambah Baris" else "Simpan Stok")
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
fun TypedConfirmDialog(
    title: String,
    message: String,
    confirmKeyword: String = "HAPUS",
    confirmLabel: String = "Hapus Permanen",
    tagPrefix: String = "typed_confirm",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    var typed by remember { mutableStateOf("") }
    val isMatch = typed.trim().uppercase() == confirmKeyword.uppercase()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.error
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it.take(32) },
                    label = { Text("Ketik \"$confirmKeyword\" untuk konfirmasi") },
                    placeholder = { Text(confirmKeyword) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${tagPrefix}_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = isMatch,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.testTag("${tagPrefix}_confirm_button")
            ) {
                Text(confirmLabel)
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
fun SessionArchiveOrDeleteDialog(
    session: OpnameSession,
    entryCount: Int? = null,
    onDismiss: () -> Unit,
    onArchive: () -> Unit,
    onDeletePermanently: () -> Unit
) {
    val countText = entryCount?.let { "$it baris data" } ?: "${session.totalItems} item unik"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Arsipkan atau Hapus Sesi?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Pilih tindakan untuk sesi \"${session.title}\" ($countText):",
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Arsipkan 30 Hari (Disarankan)",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Sesi disembunyikan dari daftar aktif dan tetap bisa dipulihkan kapan saja dari menu Audit & Arsip.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = "Atau hapus permanen (membutuhkan konfirmasi ketik HAPUS).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onArchive,
                modifier = Modifier.testTag("dialog_archive_session_button")
            ) {
                Text("Arsipkan")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = onDeletePermanently,
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.testTag("dialog_permanent_delete_session_button")
                ) {
                    Text("Hapus Permanen")
                }
                TextButton(onClick = onDismiss) {
                    Text("Batal")
                }
            }
        }
    )
}

@Composable
fun WorkspaceTitleDialog(
    currentTitle: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var title by remember { mutableStateOf(currentTitle) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ubah Nama Workspace") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Perubahan ini akan terlihat oleh semua akun (Admin Utama, Co-Admin, dan PIC).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(100); errorMsg = null },
                    label = { Text("Nama Workspace *") },
                    placeholder = { Text("Contoh: Gudang Utama Jakarta") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("workspace_title_input")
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
                    val clean = title.trim()
                    if (clean.isEmpty()) {
                        errorMsg = "Nama workspace tidak boleh kosong."
                    } else {
                        onSave(clean)
                    }
                },
                modifier = Modifier.testTag("workspace_title_save_button")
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

