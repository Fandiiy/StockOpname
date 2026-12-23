package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.MasterItem
import com.example.data.MasterItemDraft
import com.example.data.OpnameEntry
import com.example.data.OpnameSession
import com.example.data.SessionDraft
import com.example.data.SessionStatus
import com.example.data.SyncSnapshot
import com.example.data.UiState
import com.example.ui.components.CountInputDialog
import com.example.ui.components.DateFormatUtils
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.MasterItemFormDialog
import com.example.ui.components.OfflineBanner
import com.example.ui.components.SessionFormDialog
import com.example.ui.components.VarianceBadge
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.theme.MonoNumericLarge
import com.example.ui.theme.MonoStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailScreen(
    session: OpnameSession,
    entriesState: UiState<SyncSnapshot<List<OpnameEntry>>>,
    masterItems: List<MasterItem>,
    isOnline: Boolean,
    pendingWriteCount: Int,
    onSyncClick: () -> Unit,
    onBack: () -> Unit,
    onExportExcel: () -> Unit,
    onUpdateSession: (SessionDraft) -> Unit,
    onToggleStatus: () -> Unit,
    onDeleteSession: () -> Unit,
    onRecordMasterItem: (MasterItem, Long, String, Boolean) -> Unit,
    onAdjustEntry: (OpnameEntry, Long, String) -> Unit,
    onDeleteEntry: (OpnameEntry) -> Unit,
    onSaveNewMasterItem: (MasterItemDraft, onSaved: (MasterItem) -> Unit) -> Unit,
    findMasterByCode: (String) -> MasterItem?,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val semantic = LocalSemanticColors.current
    val isEditable = session.parsedStatus == SessionStatus.DRAFT

    var searchQuery by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    var showEditSessionDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showMasterPicker by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var quickIncrementMode by remember { mutableStateOf(true) }
    var lastScanFeedback by remember { mutableStateOf<String?>(null) }

    var editingEntry by remember { mutableStateOf<OpnameEntry?>(null) }
    var pendingMasterCount by remember { mutableStateOf<MasterItem?>(null) }
    var unknownScannedCode by remember { mutableStateOf<String?>(null) }
    var showAddMasterForCode by remember { mutableStateOf<String?>(null) }

    val currentEntries = (entriesState as? UiState.Success)?.data?.items.orEmpty()
    val pendingEntryIds = (entriesState as? UiState.Success)?.data?.pendingDocIds.orEmpty()
    val filteredEntries by remember(currentEntries, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) currentEntries
            else currentEntries.filter {
                it.sku.lowercase().contains(q) ||
                    it.itemName.lowercase().contains(q) ||
                    it.barcode.lowercase().contains(q) ||
                    it.location.lowercase().contains(q)
            }
        }
    }

    val totalCount = currentEntries.size
    val matchedCount = currentEntries.count { it.variance == 0L }
    val varianceCount = totalCount - matchedCount

    if (showScanner) {
        BarcodeScannerOverlay(
            title = "Scan Stok Aktual",
            subtitle = session.title,
            showQuickModeToggle = true,
            quickIncrementEnabled = quickIncrementMode,
            onToggleQuickMode = { quickIncrementMode = it },
            lastScanFeedback = lastScanFeedback,
            onCodeDetected = { code ->
                val matched = findMasterByCode(code)
                if (matched == null) {
                    unknownScannedCode = code
                    showScanner = false
                } else if (quickIncrementMode) {
                    val existing = currentEntries.firstOrNull { it.id == matched.id }
                    val nextQty = (existing?.actualStock ?: 0L) + 1L
                    onRecordMasterItem(matched, nextQty, existing?.note.orEmpty(), true)
                    lastScanFeedback = "${matched.name} → $nextQty ${matched.unit} (+1)"
                } else {
                    pendingMasterCount = matched
                    showScanner = false
                }
            },
            onClose = {
                showScanner = false
                lastScanFeedback = null
            }
        )
        return
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Kembali"
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (isEditable) semantic.infoContainer else semantic.successContainer
                            ) {
                                Text(
                                    text = session.parsedStatus.label.uppercase(),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (isEditable) semantic.info else semantic.success,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                            Text(
                                text = DateFormatUtils.isoToDisplay(session.sessionDate),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = onExportExcel,
                        modifier = Modifier.testTag("detail_export_excel_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = "Ekspor Excel",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { showMenu = true },
                            modifier = Modifier.testTag("detail_more_menu")
                        ) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Menu lainnya")
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            if (isEditable) {
                                DropdownMenuItem(
                                    text = { Text("Edit Info & PIC") },
                                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        showEditSessionDialog = true
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(if (isEditable) "Tandai Selesai" else "Buka Kembali (Draft)")
                                },
                                leadingIcon = {
                                    Icon(
                                        if (isEditable) Icons.Rounded.CheckCircle else Icons.Rounded.LockOpen,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onToggleStatus()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text("Hapus Sesi", color = MaterialTheme.colorScheme.error)
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    showDeleteConfirm = true
                                }
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!isOnline) {
                    item {
                        OfflineBanner(
                            pendingCount = pendingWriteCount,
                            onSyncClick = onSyncClick
                        )
                    }
                }

                // Header Metadata & Summary Card
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                InfoLine(
                                    icon = Icons.Outlined.CalendarToday,
                                    label = "Tanggal",
                                    value = DateFormatUtils.isoToDisplay(session.sessionDate),
                                    modifier = Modifier.weight(1f)
                                )
                                InfoLine(
                                    icon = Icons.Outlined.Person,
                                    label = "PIC Counter",
                                    value = session.picCounter,
                                    modifier = Modifier.weight(1f)
                                )
                                InfoLine(
                                    icon = Icons.Outlined.FactCheck,
                                    label = "PIC Checker",
                                    value = session.picChecker,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (session.warehouse.isNotBlank() || session.notes.isNotBlank()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text(
                                    text = listOfNotNull(
                                        session.warehouse.takeIf { it.isNotBlank() }?.let { "Gudang: $it" },
                                        session.notes.takeIf { it.isNotBlank() }?.let { "Catatan: $it" }
                                    ).joinToString("  •  "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                MiniStat("Total SKU", totalCount.toString(), MaterialTheme.colorScheme.onSurface)
                                MiniStat("Sesuai", matchedCount.toString(), semantic.success)
                                MiniStat(
                                    "Selisih",
                                    varianceCount.toString(),
                                    if (varianceCount > 0) semantic.warning else semantic.success
                                )
                            }
                        }
                    }
                }

                // Quick actions row (Pick from Master / Scan)
                if (isEditable) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    lastScanFeedback = null
                                    showScanner = true
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("detail_scan_barcode_button")
                            ) {
                                Icon(
                                    Icons.Rounded.QrCodeScanner,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Scan Barcode")
                            }
                            FilledTonalButton(
                                onClick = { showMasterPicker = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("detail_pick_master_button")
                            ) {
                                Icon(
                                    Icons.Rounded.Inventory2,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pilih Master")
                            }
                        }
                    }
                } else {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = semantic.successContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Sesi selesai & terkunci. Ekspor Excel siap.",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = semantic.success,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onToggleStatus) {
                                    Text("Buka Kembali")
                                }
                            }
                        }
                    }
                }

                if (currentEntries.isNotEmpty()) {
                    item {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Cari item di sesi ini (SKU / nama / rak)…") },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Hapus filter")
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("detail_search_input")
                        )
                    }
                }

                when (entriesState) {
                    UiState.Loading -> {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    }

                    is UiState.Error -> {
                        item {
                            Text(
                                text = entriesState.message,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }

                    is UiState.Success -> {
                        if (currentEntries.isEmpty()) {
                            item {
                                EmptyStatePanel(
                                    title = "Belum Ada Barang Dihitung",
                                    subtitle = "Pindai barcode barang atau pilih langsung dari master data untuk mulai mengisi stok aktual.",
                                    primaryLabel = "Scan Barcode Sekarang",
                                    onPrimaryClick = {
                                        lastScanFeedback = null
                                        showScanner = true
                                    },
                                    secondaryLabel = "Pilih dari Master Data (${masterItems.size})",
                                    onSecondaryClick = { showMasterPicker = true }
                                )
                            }
                        } else {
                            items(filteredEntries, key = { it.id }) { entry ->
                                EntryCountCard(
                                    entry = entry,
                                    isEditable = isEditable,
                                    isPendingSync = pendingEntryIds.contains(entry.id),
                                    onDecrement = {
                                        val next = (entry.actualStock - 1L).coerceAtLeast(0L)
                                        onAdjustEntry(entry, next, entry.note)
                                    },
                                    onIncrement = {
                                        val next = (entry.actualStock + 1L).coerceAtMost(1_000_000_000L)
                                        onAdjustEntry(entry, next, entry.note)
                                    },
                                    onEditDetail = { editingEntry = entry },
                                    onDelete = { onDeleteEntry(entry) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom persistent quick bar on draft session
        if (isEditable && currentEntries.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = onExportExcel,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("detail_bottom_export_button")
                    ) {
                        Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Excel")
                    }
                    Button(
                        onClick = {
                            lastScanFeedback = null
                            showScanner = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("detail_bottom_scan_button")
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Scan Cepat Berikutnya")
                    }
                }
            }
        }
    }

    // Master Picker Bottom Sheet
    if (showMasterPicker) {
        MasterPickerSheet(
            masterItems = masterItems,
            countedMap = currentEntries.associateBy { it.id },
            onSelectItem = { item ->
                showMasterPicker = false
                pendingMasterCount = item
            },
            onDismiss = { showMasterPicker = false }
        )
    }

    // Edit session metadata dialog
    if (showEditSessionDialog) {
        SessionFormDialog(
            existing = session,
            onDismiss = { showEditSessionDialog = false },
            onSave = { draft ->
                showEditSessionDialog = false
                onUpdateSession(draft)
            }
        )
    }

    // Confirm delete session
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Hapus Sesi Opname?") },
            text = {
                Text("Sesi \"${session.title}\" beserta ${currentEntries.size} data stok aktual di dalamnya akan dihapus permanen.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteSession()
                    }
                ) { Text("Hapus") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Batal") }
            }
        )
    }

    // Count input dialog from Master item
    pendingMasterCount?.let { master ->
        val existing = currentEntries.firstOrNull { it.id == master.id }
        CountInputDialog(
            sku = master.sku,
            itemName = master.name,
            unit = master.unit,
            location = master.location,
            systemStock = master.systemStock,
            initialActual = existing?.actualStock ?: master.systemStock,
            initialNote = existing?.note.orEmpty(),
            onDismiss = { pendingMasterCount = null },
            onConfirm = { qty, note ->
                pendingMasterCount = null
                onRecordMasterItem(master, qty, note, false)
            }
        )
    }

    // Count input dialog for existing entry
    editingEntry?.let { entry ->
        CountInputDialog(
            sku = entry.sku,
            itemName = entry.itemName,
            unit = entry.unit,
            location = entry.location,
            systemStock = entry.systemStock,
            initialActual = entry.actualStock,
            initialNote = entry.note,
            onDismiss = { editingEntry = null },
            onConfirm = { qty, note ->
                editingEntry = null
                onAdjustEntry(entry, qty, note)
            }
        )
    }

    // Unknown barcode prompt
    unknownScannedCode?.let { code ->
        AlertDialog(
            onDismissRequest = { unknownScannedCode = null },
            title = { Text("Barcode Belum Terdaftar") },
            text = {
                Text("Kode \"$code\" belum ada di Master Data. Ingin menambahkan barang ini ke Master Data sekarang?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        unknownScannedCode = null
                        showAddMasterForCode = code
                    }
                ) { Text("Tambah ke Master") }
            },
            dismissButton = {
                TextButton(onClick = { unknownScannedCode = null }) { Text("Tutup") }
            }
        )
    }

    // Quick add master item when scanned barcode isn't found
    showAddMasterForCode?.let { prefillCode ->
        MasterItemFormDialog(
            prefilledBarcode = prefillCode,
            onScanBarcodeRequested = {
                showAddMasterForCode = null
                showScanner = true
            },
            onDismiss = { showAddMasterForCode = null },
            onSave = { draft ->
                showAddMasterForCode = null
                onSaveNewMasterItem(draft) { createdMaster ->
                    pendingMasterCount = createdMaster
                }
            }
        )
    }
}

@Composable
private fun EntryCountCard(
    entry: OpnameEntry,
    isEditable: Boolean,
    isPendingSync: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onEditDetail: () -> Unit,
    onDelete: () -> Unit
) {
    val semantic = LocalSemanticColors.current

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("entry_card_${entry.sku}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = entry.sku,
                            style = MonoStyle,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (entry.location.isNotBlank()) {
                            Text(
                                text = "• ${entry.location}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isPendingSync) {
                            Icon(
                                imageVector = Icons.Rounded.CloudUpload,
                                contentDescription = "Menunggu sinkronisasi",
                                tint = semantic.warning,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Text(
                        text = entry.itemName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (entry.note.isNotBlank()) {
                        Text(
                            text = "Catatan: ${entry.note}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2
                        )
                    }
                }
                VarianceBadge(variance = entry.variance)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Sistem: ${entry.systemStock} ${entry.unit}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isEditable) {
                        Text(
                            text = "Ketuk angka untuk edit detail",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isEditable) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("entry_delete_${entry.sku}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Hapus item",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            IconButton(
                                onClick = onDecrement,
                                modifier = Modifier.testTag("entry_minus_${entry.sku}")
                            ) {
                                Icon(
                                    Icons.Rounded.Remove,
                                    contentDescription = "Kurangi stok",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = isEditable, onClick = onEditDetail)
                            .testTag("entry_qty_box_${entry.sku}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = entry.actualStock.toString(),
                                style = MonoNumericLarge.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize),
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = entry.unit,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                    }

                    if (isEditable) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            IconButton(
                                onClick = onIncrement,
                                modifier = Modifier.testTag("entry_plus_${entry.sku}")
                            ) {
                                Icon(
                                    Icons.Rounded.Add,
                                    contentDescription = "Tambah stok",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MasterPickerSheet(
    masterItems: List<MasterItem>,
    countedMap: Map<String, OpnameEntry>,
    onSelectItem: (MasterItem) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val semantic = LocalSemanticColors.current

    val filtered by remember(masterItems, query) {
        derivedStateOf {
            val q = query.trim().lowercase()
            if (q.isEmpty()) masterItems
            else masterItems.filter {
                it.sku.lowercase().contains(q) ||
                    it.name.lowercase().contains(q) ||
                    it.barcode.lowercase().contains(q) ||
                    it.location.lowercase().contains(q)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = "Pilih dari Master Data",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Pilih barang untuk menginput stok aktual ke sesi ini.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Cari SKU, barcode, atau nama barang…") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("master_picker_search")
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (masterItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Master Data masih kosong. Tambahkan barang dulu di tab Master Data.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        val counted = countedMap[item.id]
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (counted != null) semantic.success.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectItem(item) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${item.sku}  ${if (item.location.isNotBlank()) "• ${item.location}" else ""}",
                                        style = MonoStyle,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Stok sistem: ${item.systemStock} ${item.unit}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (counted != null) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = semantic.successContainer
                                    ) {
                                        Text(
                                            text = "Aktual: ${counted.actualStock}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = semantic.success,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MiniStat(
    label: String,
    value: String,
    color: androidx.compose.ui.graphics.Color
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MonoNumericLarge.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize),
            color = color
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
