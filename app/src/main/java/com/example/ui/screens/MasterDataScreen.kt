package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.MasterItem
import com.example.data.MasterItemDraft
import com.example.data.SyncSnapshot
import com.example.data.UiState
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.MasterItemFormDialog
import com.example.ui.components.OfflineBanner
import com.example.ui.components.SyncStatusBadge
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.theme.MonoNumericMedium
import com.example.ui.theme.MonoStyle

@Composable
fun MasterDataScreen(
    masterItemsState: UiState<SyncSnapshot<List<MasterItem>>>,
    isOnline: Boolean,
    pendingWriteCount: Int,
    isSyncing: Boolean,
    onSyncClick: () -> Unit,
    onSaveMasterItem: (MasterItemDraft) -> Unit,
    onDeleteMasterItem: (MasterItem) -> Unit,
    onImportCsv: (String) -> Unit,
    onMessage: (String) -> Unit,
    showAddDialogExternal: Boolean,
    onDismissAddDialogExternal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var editingItem by remember { mutableStateOf<MasterItem?>(null) }
    var deletingItem by remember { mutableStateOf<MasterItem?>(null) }
    var showLocalAddDialog by remember { mutableStateOf(false) }
    var scannedBarcode by remember { mutableStateOf("") }
    var showScannerForForm by remember { mutableStateOf(false) }
    var showScannerForSearch by remember { mutableStateOf(false) }

    val csvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                if (text.isNotBlank()) {
                    onImportCsv(text)
                } else {
                    onMessage("File CSV kosong atau tidak dapat dibaca.")
                }
            } catch (e: Exception) {
                onMessage("Gagal membaca file CSV: ${e.localizedMessage ?: "error"}")
            }
        }
    }

    if (showScannerForForm || showScannerForSearch) {
        BarcodeScannerOverlay(
            title = if (showScannerForForm) "Scan Barcode Barang" else "Cari dengan Barcode",
            subtitle = "Arahkan kamera ke label barcode",
            showQuickModeToggle = false,
            quickIncrementEnabled = false,
            onCodeDetected = { code ->
                if (showScannerForForm) {
                    scannedBarcode = code
                    showScannerForForm = false
                } else {
                    searchQuery = code
                    showScannerForSearch = false
                }
            },
            onClose = {
                showScannerForForm = false
                showScannerForSearch = false
            }
        )
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Master Data",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Referensi SKU, barcode & stok sistem",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            SyncStatusBadge(
                isOnline = isOnline,
                pendingCount = pendingWriteCount,
                isSyncing = isSyncing,
                onClick = onSyncClick
            )
        }

        when (masterItemsState) {
            UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            is UiState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = masterItemsState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            is UiState.Success -> {
                val allItems = masterItemsState.data.items
                val pendingIds = masterItemsState.data.pendingDocIds
                val categories by remember(allItems) {
                    derivedStateOf {
                        allItems.map { it.category.trim() }
                            .filter { it.isNotEmpty() }
                            .distinct()
                            .sorted()
                    }
                }
                val filtered by remember(allItems, searchQuery, selectedCategory) {
                    derivedStateOf {
                        val q = searchQuery.trim().lowercase()
                        allItems.filter { item ->
                            val matchesCat = selectedCategory == null || item.category.equals(selectedCategory, ignoreCase = true)
                            val matchesQ = q.isEmpty() ||
                                item.sku.lowercase().contains(q) ||
                                item.name.lowercase().contains(q) ||
                                item.barcode.lowercase().contains(q) ||
                                item.location.lowercase().contains(q)
                            matchesCat && matchesQ
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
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

                    // CSV Import bar + count
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${allItems.size} Barang Terdaftar",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = {
                                    csvLauncher.launch(arrayOf("text/*", "text/csv", "application/vnd.ms-excel"))
                                },
                                modifier = Modifier.testTag("master_import_csv_button")
                            ) {
                                Icon(
                                    Icons.Rounded.UploadFile,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Impor CSV")
                            }
                        }
                    }

                    if (allItems.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = { Text("Cari SKU, barcode, nama…") },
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
                                        .weight(1f)
                                        .testTag("master_search_input")
                                )
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    IconButton(
                                        onClick = { showScannerForSearch = true },
                                        modifier = Modifier
                                            .size(52.dp)
                                            .testTag("master_scan_search_button")
                                    ) {
                                        Icon(
                                            Icons.Rounded.QrCodeScanner,
                                            contentDescription = "Scan cari barang",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                        }

                        if (categories.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = selectedCategory == null,
                                        onClick = { selectedCategory = null },
                                        label = { Text("Semua") }
                                    )
                                    categories.forEach { cat ->
                                        FilterChip(
                                            selected = selectedCategory == cat,
                                            onClick = {
                                                selectedCategory = if (selectedCategory == cat) null else cat
                                            },
                                            label = { Text(cat) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (allItems.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                title = "Master Data Masih Kosong",
                                subtitle = "Tambahkan daftar SKU barang secara manual atau impor file CSV dari Excel (kolom: SKU, Nama, Barcode, Kategori, Satuan, Lokasi, Stok).",
                                primaryLabel = "Tambah Barang Pertama",
                                onPrimaryClick = {
                                    scannedBarcode = ""
                                    showLocalAddDialog = true
                                },
                                secondaryLabel = "Impor dari File CSV",
                                onSecondaryClick = {
                                    csvLauncher.launch(arrayOf("text/*", "text/csv", "application/vnd.ms-excel"))
                                }
                            )
                        }
                    } else if (filtered.isEmpty()) {
                        item {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Tidak ada barang yang cocok dengan pencarian.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(20.dp)
                                )
                            }
                        }
                    } else {
                        items(filtered, key = { it.id }) { item ->
                            MasterItemCard(
                                item = item,
                                isPendingSync = pendingIds.contains(item.id),
                                onEdit = {
                                    scannedBarcode = item.barcode
                                    editingItem = item
                                },
                                onDelete = { deletingItem = item }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showLocalAddDialog || showAddDialogExternal || editingItem != null) {
        MasterItemFormDialog(
            existing = editingItem,
            prefilledBarcode = scannedBarcode,
            onScanBarcodeRequested = { showScannerForForm = true },
            onDismiss = {
                showLocalAddDialog = false
                onDismissAddDialogExternal()
                editingItem = null
                scannedBarcode = ""
            },
            onSave = { draft ->
                onSaveMasterItem(draft)
                showLocalAddDialog = false
                onDismissAddDialogExternal()
                editingItem = null
                scannedBarcode = ""
            }
        )
    }

    deletingItem?.let { item ->
        AlertDialog(
            onDismissRequest = { deletingItem = null },
            title = { Text("Hapus Master Barang?") },
            text = {
                Text("\"${item.name}\" (${item.sku}) akan dihapus dari Master Data. Riwayat sesi opname yang sudah diinput tetap aman.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteMasterItem(item)
                        deletingItem = null
                    }
                ) { Text("Hapus") }
            },
            dismissButton = {
                TextButton(onClick = { deletingItem = null }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun MasterItemCard(
    item: MasterItem,
    isPendingSync: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val semantic = LocalSemanticColors.current

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("master_card_${item.sku}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.sku,
                        style = MonoStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (item.category.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = item.category,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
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
                    text = item.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (item.barcode.isNotBlank()) {
                        Text(
                            text = item.barcode,
                            style = MonoStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (item.location.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = item.location,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "${item.systemStock} ${item.unit}",
                        style = MonoNumericMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Row {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.testTag("master_edit_${item.sku}")
                    ) {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = "Edit barang",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("master_delete_${item.sku}")
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "Hapus barang",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}
