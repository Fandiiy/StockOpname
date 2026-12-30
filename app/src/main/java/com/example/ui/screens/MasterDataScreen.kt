package com.example.ui.screens

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AppConfig
import com.example.data.BarcodeGenerator
import com.example.data.ExcelExporter
import com.example.data.MasterImportParser
import com.example.data.MasterItem
import com.example.data.MasterItemDraft
import com.example.data.MasterSortOption
import com.example.data.QrPayloadHelper
import com.example.data.QtyUtils
import com.example.data.SearchMatcher
import com.example.data.SyncSnapshot
import com.example.data.UiState
import com.example.ui.components.BarcodeGeneratorDialog
import com.example.ui.components.BulkBarcodeDownloadDialog
import com.example.ui.components.EMPTY_CUSTOMER_FILTER
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.GudangLocationFilterPanel
import com.example.ui.components.MasterItemFormDialog
import com.example.ui.components.OfflineBanner
import com.example.ui.components.SyncStatusBadge
import com.example.ui.components.TypedConfirmDialog
import com.example.ui.theme.LocalSemanticColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.ui.theme.MonoNumericMedium
import com.example.ui.theme.MonoStyle

private const val MASTER_PAGE_SIZE = 100

@Composable
fun MasterDataScreen(
    masterItemsState: UiState<SyncSnapshot<List<MasterItem>>>,
    isDefaultAdmin: Boolean = false,
    isOnline: Boolean,
    pendingWriteCount: Int,
    isSyncing: Boolean,
    onSyncClick: () -> Unit,
    onSaveMasterItem: (MasterItemDraft) -> Unit,
    onDeleteMasterItem: (MasterItem) -> Unit,
    onDeleteSelectedMasterItems: (List<String>, () -> Unit) -> Unit = { _, done -> done() },
    onDeleteAllMasterItems: () -> Unit = {},
    onExportMasterExcel: (List<MasterItem>) -> Unit = {},
    onImportFile: (fileName: String, bytes: ByteArray) -> Unit,
    onMessage: (String) -> Unit,
    showAddDialogExternal: Boolean,
    onDismissAddDialogExternal: () -> Unit,
    onRetryClick: () -> Unit = {},
    onScannerActiveChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rawSearchQuery by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedGudang by remember { mutableStateOf<String?>(null) }
    var selectedLocation by remember { mutableStateOf<String?>(null) }
    var selectedCustomer by remember { mutableStateOf<String?>(null) }
    var sortOption by remember { mutableStateOf(MasterSortOption.CODE_ASC) }

    LaunchedEffect(rawSearchQuery) {
        if (rawSearchQuery.isBlank()) {
            searchQuery = ""
        } else {
            delay(180L)
            searchQuery = rawSearchQuery
        }
    }
    var showSortMenu by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteSelectedConfirm by remember { mutableStateOf(false) }
    var displayLimit by remember { mutableIntStateOf(MASTER_PAGE_SIZE) }
    var editingItem by remember { mutableStateOf<MasterItem?>(null) }
    var deletingItem by remember { mutableStateOf<MasterItem?>(null) }
    var showDeleteAllConfirm by remember { mutableStateOf(false) }
    var barcodeItem by remember { mutableStateOf<MasterItem?>(null) }
    var showFreeformBarcodeDialog by remember { mutableStateOf(false) }
    var showBulkBarcodeDialog by remember { mutableStateOf(false) }
    var showLocalAddDialog by remember { mutableStateOf(false) }
    var scannedItemCode by remember { mutableStateOf("") }
    var showScannerForForm by remember { mutableStateOf(false) }
    var showScannerForSearch by remember { mutableStateOf(false) }
    val isScannerOpen = showScannerForForm || showScannerForSearch

    LaunchedEffect(isScannerOpen) {
        onScannerActiveChanged(isScannerOpen)
    }
    DisposableEffect(Unit) {
        onDispose {
            onScannerActiveChanged(false)
        }
    }

    val importMimeTypes = remember {
        arrayOf(
            ExcelExporter.XLSX_MIME,
            "application/vnd.ms-excel",
            "text/csv",
            "text/comma-separated-values",
            "text/tab-separated-values",
            "text/*",
            "application/octet-stream"
        )
    }

    val fileUploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        val fileName = resolveDisplayName(context, uri) ?: "master_data.xlsx"
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        fileName to bytes
                    }
                    val bytes = result.second
                    if (bytes != null && bytes.isNotEmpty()) {
                        onImportFile(result.first, bytes)
                    } else {
                        onMessage("File kosong atau tidak dapat dibaca.")
                    }
                } catch (e: Exception) {
                    onMessage("Gagal membaca file: ${e.localizedMessage ?: "error"}")
                }
            }
        }
    }

    val templateSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExcelExporter.XLSX_MIME)
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val bytes = withContext(Dispatchers.Default) {
                        MasterImportParser.buildMasterTemplateBytes()
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    }
                    onMessage("Template tersimpan: ${MasterImportParser.TEMPLATE_FILE_NAME}")
                } catch (e: Exception) {
                    onMessage("Gagal menyimpan template: ${e.localizedMessage ?: "error"}")
                }
            }
        }
    }

    LaunchedEffect(searchQuery, selectedGudang, selectedLocation, selectedCustomer) {
        displayLimit = MASTER_PAGE_SIZE
    }

    if (showScannerForForm || showScannerForSearch) {
        BarcodeScannerOverlay(
            title = if (showScannerForForm) "Scan Item Code" else "Cari QR / Barcode",
            subtitle = "Arahkan kamera ke label QR Code atau barcode Item Code",
            showQuickModeToggle = false,
            quickIncrementEnabled = false,
            onCodeDetected = { raw ->
                val parsedCode = QrPayloadHelper.parse(raw).itemCode
                if (showScannerForForm) {
                    scannedItemCode = parsedCode
                    showScannerForForm = false
                } else {
                    rawSearchQuery = parsedCode
                    searchQuery = parsedCode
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
                    text = "Warehouse, Item, Description, U/M, Location, Customer (DPIL+MFG), On Hand",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = masterItemsState.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Button(
                            onClick = onRetryClick,
                            modifier = Modifier.testTag("master_retry_button")
                        ) {
                            Text("Coba Lagi")
                        }
                    }
                }
            }

            is UiState.Success -> {
                val allItems = masterItemsState.data.items
                val pendingIds = masterItemsState.data.pendingDocIds
                val gudangList by remember(allItems) {
                    derivedStateOf {
                        allItems.map { it.gudang.trim() }
                            .filter { it.isNotEmpty() }
                            .distinctBy { it.lowercase() }
                            .sortedBy { it.lowercase() }
                    }
                }
                val locationList by remember(allItems, selectedGudang) {
                    derivedStateOf {
                        allItems
                            .filter { selectedGudang == null || it.gudang.trim().equals(selectedGudang, ignoreCase = true) }
                            .map { it.location.trim() }
                            .filter { it.isNotEmpty() }
                            .distinctBy { it.lowercase() }
                            .sortedBy { it.lowercase() }
                    }
                }
                val dpilMfgPool by remember(allItems, selectedGudang, selectedLocation) {
                    derivedStateOf {
                        allItems.filter {
                            AppConfig.isDpilMfg(it.gudang, it.location) &&
                                (selectedGudang == null || it.gudang.trim().equals(selectedGudang, ignoreCase = true)) &&
                                (selectedLocation == null || it.location.trim().equals(selectedLocation, ignoreCase = true))
                        }
                    }
                }
                val customerList by remember(dpilMfgPool) {
                    derivedStateOf {
                        dpilMfgPool
                            .map { AppConfig.normalizeCustomerForItem(it.gudang, it.location, it.customer).trim() }
                            .filter { it.isNotEmpty() }
                            .distinctBy { it.lowercase() }
                            .sortedBy { it.lowercase() }
                    }
                }
                val hasEmptyCustomer by remember(dpilMfgPool) {
                    derivedStateOf {
                        dpilMfgPool.any {
                            AppConfig.normalizeCustomerForItem(it.gudang, it.location, it.customer).isBlank()
                        }
                    }
                }
                val hasActiveFilter = searchQuery.isNotBlank() ||
                    selectedGudang != null ||
                    selectedLocation != null ||
                    selectedCustomer != null
                val filtered by remember(allItems, searchQuery, selectedGudang, selectedLocation, selectedCustomer, sortOption) {
                    derivedStateOf {
                        val matched = allItems.filter { item ->
                            val matchesGudang = selectedGudang == null ||
                                item.gudang.trim().equals(selectedGudang, ignoreCase = true)
                            val matchesLocation = selectedLocation == null ||
                                item.location.trim().equals(selectedLocation, ignoreCase = true)
                            val matchesCustomer = when (selectedCustomer) {
                                null -> true
                                EMPTY_CUSTOMER_FILTER -> AppConfig.isDpilMfg(item.gudang, item.location) &&
                                    AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer).isBlank()
                                else -> AppConfig.isDpilMfg(item.gudang, item.location) &&
                                    AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer)
                                        .equals(selectedCustomer, ignoreCase = true)
                            }
                            val matchesQ = SearchMatcher.matchesAny(
                                searchQuery,
                                item.itemCode,
                                item.description,
                                item.location,
                                item.gudang,
                                item.customer,
                                item.um
                            )
                            matchesGudang && matchesLocation && matchesCustomer && matchesQ
                        }
                        when (sortOption) {
                            MasterSortOption.CODE_ASC -> matched.sortedWith(
                                compareBy({ it.itemCode.lowercase() }, { it.description.lowercase() })
                            )
                            MasterSortOption.CODE_DESC -> matched.sortedWith(
                                compareByDescending<MasterItem> { it.itemCode.lowercase() }
                                    .thenBy { it.description.lowercase() }
                            )
                            MasterSortOption.DESC_ASC -> matched.sortedBy { it.description.lowercase() }
                            MasterSortOption.GUDANG_ASC -> matched.sortedWith(
                                compareBy({ it.gudang.lowercase() }, { it.location.lowercase() }, { it.itemCode.lowercase() })
                            )
                            MasterSortOption.LOCATION_ASC -> matched.sortedWith(
                                compareBy({ it.location.lowercase() }, { it.itemCode.lowercase() })
                            )
                            MasterSortOption.QTY_DESC -> matched.sortedByDescending { it.qty }
                            MasterSortOption.QTY_ASC -> matched.sortedBy { it.qty }
                        }
                    }
                }
                val validSelectedIds = remember(selectedIds, allItems) {
                    val existing = allItems.map { it.id }.toSet()
                    selectedIds.intersect(existing)
                }
                val visibleItems = remember(filtered, displayLimit) {
                    if (filtered.size > displayLimit) filtered.take(displayLimit) else filtered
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

                    // Action bar: count + Upload Excel/CSV + Template Excel + Buat Barcode
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "${allItems.size} Barang Terdaftar",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        try {
                                            fileUploadLauncher.launch(importMimeTypes)
                                        } catch (_: Exception) {
                                            onMessage("Pemilih file tidak tersedia di perangkat ini.")
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("master_import_csv_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.UploadFile,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Upload File", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        try {
                                            templateSaveLauncher.launch(MasterImportParser.TEMPLATE_FILE_NAME)
                                        } catch (_: Exception) {
                                            onMessage("Pemilih penyimpanan file tidak tersedia di perangkat ini.")
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("master_download_template_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Template .xlsx", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { showFreeformBarcodeDialog = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("master_generate_barcode_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.QrCode2,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Buat QR / Barcode", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (allItems.isNotEmpty()) {
                                    FilledTonalButton(
                                        onClick = { showBulkBarcodeDialog = true },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("master_download_all_barcodes_button")
                                    ) {
                                        Icon(
                                            Icons.Rounded.Download,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Semua Label QR", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            if (allItems.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { onExportMasterExcel(filtered) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("master_export_excel_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.FileDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        if (hasActiveFilter) "Ekspor Master Terfilter (${filtered.size}) .xlsx"
                                        else "Ekspor Semua Master Data (${allItems.size}) .xlsx"
                                    )
                                }
                                OutlinedButton(
                                    onClick = { showDeleteAllConfirm = true },
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("master_delete_all_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteSweep,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Hapus Semua Master Barang (${allItems.size})")
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Format upload: Warehouse, Item, Description, U/M, Location, Customer (khusus DPIL+MFG), Location On Hand. Kolom lain otomatis diabaikan.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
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
                                    value = rawSearchQuery,
                                    onValueChange = { rawSearchQuery = it },
                                    placeholder = { Text("Cari Item (pakai *), deskripsi, lokasi…") },
                                    singleLine = true,
                                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                    trailingIcon = {
                                        if (rawSearchQuery.isNotEmpty()) {
                                            IconButton(onClick = {
                                                rawSearchQuery = ""
                                                searchQuery = ""
                                            }) {
                                                Icon(Icons.Rounded.Close, contentDescription = "Hapus filter")
                                            }
                                        }
                                    },
                                    supportingText = if (rawSearchQuery.contains('*')) {
                                        { Text("Pencarian wildcard (*) aktif — mencocokkan karakter berurutan") }
                                    } else {
                                        null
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

                        if (gudangList.isNotEmpty() || locationList.isNotEmpty() || customerList.isNotEmpty() || hasEmptyCustomer || hasActiveFilter) {
                            item {
                                GudangLocationFilterPanel(
                                    availableGudang = gudangList,
                                    availableLocations = locationList,
                                    availableCustomers = customerList,
                                    hasEmptyCustomer = hasEmptyCustomer,
                                    selectedGudang = selectedGudang,
                                    selectedLocation = selectedLocation,
                                    selectedCustomer = selectedCustomer,
                                    hasActiveFilter = hasActiveFilter,
                                    filteredCount = filtered.size,
                                    totalCount = allItems.size,
                                    tagPrefix = "master",
                                    onSelectGudang = { newGudang ->
                                        selectedGudang = newGudang
                                        if (selectedLocation != null) {
                                            val stillValid = allItems.any {
                                                (newGudang == null || it.gudang.trim().equals(newGudang, ignoreCase = true)) &&
                                                    it.location.trim().equals(selectedLocation, ignoreCase = true)
                                            }
                                            if (!stillValid) selectedLocation = null
                                        }
                                        if (newGudang != null && !newGudang.equals("DPIL", ignoreCase = true)) {
                                            selectedCustomer = null
                                        }
                                    },
                                    onSelectLocation = { newLocation ->
                                        selectedLocation = newLocation
                                        if (newLocation != null && !newLocation.equals("MFG", ignoreCase = true)) {
                                            selectedCustomer = null
                                        }
                                    },
                                    onSelectCustomer = { selectedCustomer = it },
                                    onResetFilters = {
                                        rawSearchQuery = ""
                                        searchQuery = ""
                                        selectedGudang = null
                                        selectedLocation = null
                                        selectedCustomer = null
                                    }
                                )
                            }
                        }

                        // Sort & multi-select controls bar
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box {
                                    FilterChip(
                                        selected = sortOption != MasterSortOption.CODE_ASC,
                                        onClick = { showSortMenu = true },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Sort, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        label = { Text(sortOption.label) },
                                        modifier = Modifier.testTag("master_sort_chip")
                                    )
                                    DropdownMenu(
                                        expanded = showSortMenu,
                                        onDismissRequest = { showSortMenu = false }
                                    ) {
                                        MasterSortOption.entries.forEach { opt ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        opt.label,
                                                        fontWeight = if (opt == sortOption) FontWeight.Bold else FontWeight.Normal
                                                    )
                                                },
                                                onClick = {
                                                    sortOption = opt
                                                    showSortMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                if (filtered.isNotEmpty()) {
                                    val allFilteredSelected = filtered.all { it.id in validSelectedIds }
                                    TextButton(
                                        onClick = {
                                            selectedIds = if (allFilteredSelected) {
                                                validSelectedIds - filtered.map { it.id }.toSet()
                                            } else {
                                                validSelectedIds + filtered.map { it.id }.toSet()
                                            }
                                        },
                                        modifier = Modifier.testTag("master_select_all_button")
                                    ) {
                                        Icon(Icons.Rounded.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(if (allFilteredSelected) "Batal Pilih" else "Pilih Filter")
                                    }
                                }
                            }
                        }

                        if (validSelectedIds.isNotEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${validSelectedIds.size} item dipilih",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            TextButton(onClick = { selectedIds = emptySet() }) {
                                                Text("Batal")
                                            }
                                            Button(
                                                onClick = { showDeleteSelectedConfirm = true },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = MaterialTheme.colorScheme.error,
                                                    contentColor = MaterialTheme.colorScheme.onError
                                                ),
                                                modifier = Modifier.testTag("master_delete_selected_button")
                                            ) {
                                                Text("Hapus (${validSelectedIds.size})")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (allItems.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                title = "Master Data Masih Kosong",
                                subtitle = "Unduh Template Excel (.xlsx) atau langsung upload file dengan kolom: Warehouse, Item, Description, U/M, Location, Customer (khusus DPIL+MFG), Location On Hand.",
                                primaryLabel = "Upload Excel / CSV",
                                onPrimaryClick = {
                                    try {
                                        fileUploadLauncher.launch(importMimeTypes)
                                    } catch (_: Exception) {
                                        onMessage("Pemilih file tidak tersedia di perangkat ini.")
                                    }
                                },
                                secondaryLabel = "Unduh Template Excel",
                                onSecondaryClick = {
                                    try {
                                        templateSaveLauncher.launch(MasterImportParser.TEMPLATE_FILE_NAME)
                                    } catch (_: Exception) {
                                        onMessage("Pemilih penyimpanan file tidak tersedia di perangkat ini.")
                                    }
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
                        itemsIndexed(visibleItems, key = { _, it -> it.id }) { idx, item ->
                            MasterItemCard(
                                rowNumber = idx + 1,
                                item = item,
                                isSelected = item.id in validSelectedIds,
                                onToggleSelect = {
                                    selectedIds = if (item.id in selectedIds) {
                                        selectedIds - item.id
                                    } else {
                                        selectedIds + item.id
                                    }
                                },
                                isPendingSync = pendingIds.contains(item.id),
                                onShowBarcode = { barcodeItem = item },
                                onEdit = {
                                    scannedItemCode = item.itemCode
                                    editingItem = item
                                },
                                onDelete = { deletingItem = item }
                            )
                        }
                        if (filtered.size > visibleItems.size) {
                            item {
                                val remaining = filtered.size - visibleItems.size
                                OutlinedButton(
                                    onClick = { displayLimit += MASTER_PAGE_SIZE },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("master_load_more_button")
                                ) {
                                    Text("Tampilkan ${minOf(remaining, MASTER_PAGE_SIZE)} lagi ($remaining tersisa)")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLocalAddDialog || showAddDialogExternal || editingItem != null) {
        MasterItemFormDialog(
            existing = editingItem,
            prefilledItemCode = scannedItemCode,
            onScanItemCodeRequested = { showScannerForForm = true },
            onDismiss = {
                showLocalAddDialog = false
                onDismissAddDialogExternal()
                editingItem = null
                scannedItemCode = ""
            },
            onSave = { draft ->
                onSaveMasterItem(draft)
                showLocalAddDialog = false
                onDismissAddDialogExternal()
                editingItem = null
                scannedItemCode = ""
            }
        )
    }

    barcodeItem?.let { item ->
        BarcodeGeneratorDialog(
            initialItem = item,
            onMessage = onMessage,
            onDismiss = { barcodeItem = null }
        )
    }

    if (showFreeformBarcodeDialog) {
        BarcodeGeneratorDialog(
            initialItem = null,
            onMessage = onMessage,
            onSaveToMaster = onSaveMasterItem,
            onDismiss = { showFreeformBarcodeDialog = false }
        )
    }

    if (showBulkBarcodeDialog) {
        val currentItems = (masterItemsState as? UiState.Success)?.data?.items.orEmpty()
        val currentFiltered = remember(currentItems, searchQuery, selectedGudang, selectedLocation, selectedCustomer) {
            currentItems.filter { item ->
                val matchesGudang = selectedGudang == null ||
                    item.gudang.trim().equals(selectedGudang, ignoreCase = true)
                val matchesLocation = selectedLocation == null ||
                    item.location.trim().equals(selectedLocation, ignoreCase = true)
                val matchesCustomer = when (selectedCustomer) {
                    null -> true
                    EMPTY_CUSTOMER_FILTER -> AppConfig.isDpilMfg(item.gudang, item.location) &&
                        AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer).isBlank()
                    else -> AppConfig.isDpilMfg(item.gudang, item.location) &&
                        AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer)
                            .equals(selectedCustomer, ignoreCase = true)
                }
                val matchesQ = SearchMatcher.matchesAny(
                    searchQuery,
                    item.itemCode,
                    item.description,
                    item.location,
                    item.gudang,
                    item.customer,
                    item.um
                )
                matchesGudang && matchesLocation && matchesCustomer && matchesQ
            }
        }
        BulkBarcodeDownloadDialog(
            allItems = currentItems,
            filteredItems = currentFiltered,
            onMessage = onMessage,
            onDismiss = { showBulkBarcodeDialog = false }
        )
    }

    deletingItem?.let { item ->
        AlertDialog(
            onDismissRequest = { deletingItem = null },
            title = { Text("Hapus Master Barang?") },
            text = {
                Text("\"${item.description}\" (${item.itemCode}) akan dihapus dari Master Data. Riwayat sesi opname yang sudah diinput tetap aman.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteMasterItem(item)
                        selectedIds = selectedIds - item.id
                        deletingItem = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_delete_master_item_button")
                ) { Text("Hapus") }
            },
            dismissButton = {
                TextButton(onClick = { deletingItem = null }) { Text("Batal") }
            }
        )
    }

    if (showDeleteSelectedConfirm && selectedIds.isNotEmpty()) {
        val currentIds = selectedIds.toList()
        AlertDialog(
            onDismissRequest = { showDeleteSelectedConfirm = false },
            title = { Text("Hapus ${currentIds.size} Item Terpilih?") },
            text = {
                Text("Sebanyak ${currentIds.size} item yang dipilih akan dihapus permanen dari Master Data. Riwayat sesi opname tetap aman.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteSelectedConfirm = false
                        onDeleteSelectedMasterItems(currentIds) {
                            selectedIds = emptySet()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_delete_selected_master_button")
                ) { Text("Hapus Terpilih") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSelectedConfirm = false }) { Text("Batal") }
            }
        )
    }

    if (showDeleteAllConfirm) {
        val itemCount = (masterItemsState as? UiState.Success)?.data?.items?.size ?: 0
        TypedConfirmDialog(
            title = "Hapus Semua Master Barang?",
            message = "Seluruh $itemCount item yang terdaftar di Master Data akan dihapus permanen (Admin Utama & Co-Admin).\n\nAkun pengguna (Admin/PIC) dan riwayat sesi opname tetap aman.",
            confirmKeyword = "HAPUS",
            confirmLabel = "Hapus Semua",
            tagPrefix = "confirm_delete_all_master",
            onDismiss = { showDeleteAllConfirm = false },
            onConfirm = {
                showDeleteAllConfirm = false
                selectedIds = emptySet()
                onDeleteAllMasterItems()
            }
        )
    }
}

@Composable
private fun MasterItemCard(
    rowNumber: Int,
    item: MasterItem,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    isPendingSync: Boolean,
    onShowBarcode: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val semantic = LocalSemanticColors.current

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("master_card_${item.itemCode}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 2.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect() },
                    modifier = Modifier.testTag("master_select_${item.itemCode}")
                )
                Column(modifier = Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = "#$rowNumber",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            text = item.itemCode,
                            style = MonoStyle,
                            color = MaterialTheme.colorScheme.primary
                        )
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
                        text = item.description,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (item.gudang.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = item.gudang,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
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
                    val displayCustomer = AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer)
                    if (displayCustomer.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = "Customer",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Customer: $displayCustomer",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "${QtyUtils.formatQty(item.qty)} ${item.um}",
                        style = MonoNumericMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val autoLabelTag = if (item.itemCode.trim().length >= BarcodeGenerator.AUTO_QR_MIN_LENGTH) {
                    "QR Disarankan"
                } else {
                    "QR / Code 128"
                }
                Text(
                    text = "U/M: ${item.um}  •  $autoLabelTag",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onShowBarcode,
                        modifier = Modifier.testTag("master_barcode_${item.itemCode}")
                    ) {
                        Icon(
                            Icons.Rounded.QrCode2,
                            contentDescription = "Lihat & cetak QR Code / Barcode",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.testTag("master_edit_${item.itemCode}")
                    ) {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = "Edit barang",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("master_delete_${item.itemCode}")
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "Hapus barang",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun resolveDisplayName(context: android.content.Context, uri: android.net.Uri): String? {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    } catch (_: Exception) {
        null
    }
}

