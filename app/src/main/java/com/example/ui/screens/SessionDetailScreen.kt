package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.data.AppConfig
import com.example.data.MasterItem
import com.example.data.MasterItemDraft
import com.example.data.OpnameAggregations
import com.example.data.OpnameEntry
import com.example.data.OpnameSession
import com.example.data.QrPayloadHelper
import com.example.data.QtyUtils
import com.example.data.SearchMatcher
import com.example.data.SessionDraft
import com.example.data.SessionStatus
import com.example.data.SyncSnapshot
import com.example.data.UiState
import com.example.data.UnlistedItemDraft
import com.example.ui.components.CountInputDialog
import com.example.ui.components.DateFormatUtils
import com.example.ui.components.EMPTY_CUSTOMER_FILTER
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.GudangLocationFilterPanel
import com.example.ui.components.MasterItemFormDialog
import com.example.ui.components.OfflineBanner
import com.example.ui.components.SessionArchiveOrDeleteDialog
import com.example.ui.components.SessionFormDialog
import com.example.ui.components.TypedConfirmDialog
import com.example.ui.components.UnlistedItemDialog
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.theme.MonoStyle
import kotlinx.coroutines.delay

private enum class EntryFilterMode(val label: String) {
    SEMUA("Semua"),
    SESUAI("Sesuai"),
    SELISIH("Selisih"),
    TEMUAN("Temuan"),
    BELUM_DIHITUNG("Belum Dihitung")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailScreen(
    session: OpnameSession,
    entriesState: UiState<SyncSnapshot<List<OpnameEntry>>>,
    masterItems: List<MasterItem>,
    currentUserEmail: String,
    isAdmin: Boolean,
    isDefaultAdmin: Boolean = false,
    isOnline: Boolean,
    pendingWriteCount: Int,
    onSyncClick: () -> Unit,
    onBack: () -> Unit,
    onExportExcel: () -> Unit,
    onPrintBeritaAcara: () -> Unit = {},
    onUpdateSession: (SessionDraft) -> Unit,
    onToggleStatus: () -> Unit,
    onFinishSession: () -> Unit = {},
    onArchiveSession: () -> Unit = {},
    onDeleteSession: () -> Unit,
    onRecordMasterItem: (MasterItem, Double, String, Boolean, String) -> Unit,
    onAddUnlistedItem: (UnlistedItemDraft) -> Unit = {},
    onAdjustEntry: (OpnameEntry, Double, String, String) -> Unit,
    onDeleteEntry: (OpnameEntry) -> Unit,
    onSaveNewMasterItem: (MasterItemDraft, onSaved: (MasterItem) -> Unit) -> Unit,
    findMasterByCode: (String) -> MasterItem?,
    findMastersByCode: (String) -> List<MasterItem> = { code -> listOfNotNull(findMasterByCode(code)) },
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val semantic = LocalSemanticColors.current
    val isDraft = session.parsedStatus == SessionStatus.DRAFT
    val isCreator = session.isCreatedBy(currentUserEmail)
    val isPicSession = session.isCreatedByPic
    val readOnlyNotCreator = !isCreator
    val canEdit = isDraft && isCreator
    val canFinishSession = isDraft && (isCreator || isAdmin)
    val canReopen = !isDraft && isAdmin
    val canManageSession = isAdmin && isCreator

    var rawSearchQuery by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedGudang by remember { mutableStateOf<String?>(null) }
    var selectedLocation by remember { mutableStateOf<String?>(null) }
    var selectedCustomer by remember { mutableStateOf<String?>(null) }
    var entryFilterMode by remember { mutableStateOf(EntryFilterMode.SEMUA) }
    var showAllLocationProgress by remember { mutableStateOf(false) }

    LaunchedEffect(rawSearchQuery) {
        if (rawSearchQuery.isBlank()) {
            searchQuery = ""
        } else {
            delay(180L)
            searchQuery = rawSearchQuery
        }
    }
    var showMenu by remember { mutableStateOf(false) }
    var showEditSessionDialog by remember { mutableStateOf(false) }
    var showFinishConfirm by remember { mutableStateOf(false) }
    var showReopenConfirm by remember { mutableStateOf(false) }
    var showArchiveOrDeleteDialog by remember { mutableStateOf(false) }
    var showPermanentDeleteConfirm by remember { mutableStateOf(false) }
    var showMasterPicker by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var showScannerForUnlisted by remember { mutableStateOf(false) }
    var quickIncrementMode by remember { mutableStateOf(false) }
    var lastScanFeedback by remember { mutableStateOf<String?>(null) }

    var editingEntry by remember { mutableStateOf<OpnameEntry?>(null) }
    var deletingEntry by remember { mutableStateOf<OpnameEntry?>(null) }
    var pendingMasterCount by remember { mutableStateOf<MasterItem?>(null) }
    var duplicateScanMatches by remember { mutableStateOf<Pair<String, List<MasterItem>>?>(null) }
    var unknownScannedCode by remember { mutableStateOf<String?>(null) }
    var showAddMasterForCode by remember { mutableStateOf<String?>(null) }
    var showUnlistedDialog by remember { mutableStateOf(false) }
    var unlistedPrefillCode by remember { mutableStateOf("") }

    val currentEntries = (entriesState as? UiState.Success)?.data?.items.orEmpty()
    val pendingEntryIds = (entriesState as? UiState.Success)?.data?.pendingDocIds.orEmpty()
    val entriesByMaster by remember(currentEntries) {
        derivedStateOf {
            currentEntries.groupBy { it.masterItemId.ifBlank { it.id } }
        }
    }
    val itemSummariesByMaster by remember(currentEntries) {
        derivedStateOf {
            OpnameAggregations.summarizeMapByItem(currentEntries)
        }
    }
    val lineIndexByEntryId by remember(currentEntries) {
        derivedStateOf {
            buildMap {
                currentEntries
                    .groupBy { it.masterItemId.ifBlank { it.id } }
                    .values
                    .filter { it.size > 1 }
                    .forEach { group ->
                        val chronological = group.sortedBy {
                            it.countedAt?.toDate()?.time ?: it.updatedAt?.toDate()?.time ?: 0L
                        }
                        chronological.forEachIndexed { idx, entry ->
                            put(entry.id, idx + 1)
                        }
                    }
            }
        }
    }
    val filterSourceGudang by remember(currentEntries, masterItems, entryFilterMode) {
        derivedStateOf {
            val base = if (entryFilterMode == EntryFilterMode.BELUM_DIHITUNG) {
                masterItems.map { it.gudang.trim() }
            } else {
                currentEntries.map { it.gudang.trim() } + masterItems.map { it.gudang.trim() }
            }
            base.filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
                .sortedBy { it.lowercase() }
        }
    }
    val availableLocations by remember(currentEntries, masterItems, selectedGudang, entryFilterMode) {
        derivedStateOf {
            val raw = if (entryFilterMode == EntryFilterMode.BELUM_DIHITUNG) {
                masterItems
                    .filter { selectedGudang == null || it.gudang.trim().equals(selectedGudang, ignoreCase = true) }
                    .map { it.location.trim() }
            } else {
                currentEntries
                    .filter { selectedGudang == null || it.gudang.trim().equals(selectedGudang, ignoreCase = true) }
                    .map { it.location.trim() } +
                    masterItems
                        .filter { selectedGudang == null || it.gudang.trim().equals(selectedGudang, ignoreCase = true) }
                        .map { it.location.trim() }
            }
            raw.filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
                .sortedBy { it.lowercase() }
        }
    }
    val dpilMfgCustomerPool by remember(currentEntries, masterItems, selectedGudang, selectedLocation, entryFilterMode) {
        derivedStateOf {
            val fromEntries = if (entryFilterMode == EntryFilterMode.BELUM_DIHITUNG) {
                emptyList()
            } else {
                currentEntries
                    .filter {
                        AppConfig.isDpilMfg(it.gudang, it.location) &&
                            (selectedGudang == null || it.gudang.trim().equals(selectedGudang, ignoreCase = true)) &&
                            (selectedLocation == null || it.location.trim().equals(selectedLocation, ignoreCase = true))
                    }
                    .map { AppConfig.normalizeCustomerForItem(it.gudang, it.location, it.customer).trim() }
            }
            val fromMasters = masterItems
                .filter {
                    AppConfig.isDpilMfg(it.gudang, it.location) &&
                        (selectedGudang == null || it.gudang.trim().equals(selectedGudang, ignoreCase = true)) &&
                        (selectedLocation == null || it.location.trim().equals(selectedLocation, ignoreCase = true))
                }
                .map { AppConfig.normalizeCustomerForItem(it.gudang, it.location, it.customer).trim() }
            fromEntries + fromMasters
        }
    }
    val availableCustomers by remember(dpilMfgCustomerPool) {
        derivedStateOf {
            dpilMfgCustomerPool
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
                .sortedBy { it.lowercase() }
        }
    }
    val hasEmptyCustomer by remember(dpilMfgCustomerPool) {
        derivedStateOf { dpilMfgCustomerPool.any { it.isBlank() } }
    }
    val countedMasterIds by remember(currentEntries) {
        derivedStateOf {
            currentEntries.mapNotNull { it.masterItemId.takeIf(String::isNotBlank) }.toSet()
        }
    }
    val uncountedMasterItems by remember(masterItems, countedMasterIds, searchQuery, selectedGudang, selectedLocation, selectedCustomer) {
        derivedStateOf {
            masterItems.filter { item ->
                val matchesCustomer = when (selectedCustomer) {
                    null -> true
                    EMPTY_CUSTOMER_FILTER -> AppConfig.isDpilMfg(item.gudang, item.location) &&
                        AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer).isBlank()
                    else -> AppConfig.isDpilMfg(item.gudang, item.location) &&
                        AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer)
                            .equals(selectedCustomer, ignoreCase = true)
                }
                item.id !in countedMasterIds &&
                    (selectedGudang == null || item.gudang.trim().equals(selectedGudang, ignoreCase = true)) &&
                    (selectedLocation == null || item.location.trim().equals(selectedLocation, ignoreCase = true)) &&
                    matchesCustomer &&
                    SearchMatcher.matchesAny(
                        searchQuery,
                        item.itemCode,
                        item.description,
                        item.location,
                        item.gudang,
                        item.customer
                    )
            }
        }
    }
    val totalUncountedCount by remember(masterItems, countedMasterIds) {
        derivedStateOf {
            masterItems.count { it.id !in countedMasterIds }
        }
    }
    val hasActiveFilter = searchQuery.isNotBlank() ||
        selectedGudang != null ||
        selectedLocation != null ||
        selectedCustomer != null ||
        entryFilterMode != EntryFilterMode.SEMUA
    val filteredEntries by remember(
        currentEntries,
        itemSummariesByMaster,
        searchQuery,
        selectedGudang,
        selectedLocation,
        selectedCustomer,
        entryFilterMode,
        isAdmin
    ) {
        derivedStateOf {
            currentEntries.filter { entry ->
                val matchesGudang = selectedGudang == null ||
                    entry.gudang.trim().equals(selectedGudang, ignoreCase = true)
                val matchesLocation = selectedLocation == null ||
                    entry.location.trim().equals(selectedLocation, ignoreCase = true)
                val matchesCustomer = when (selectedCustomer) {
                    null -> true
                    EMPTY_CUSTOMER_FILTER -> AppConfig.isDpilMfg(entry.gudang, entry.location) &&
                        AppConfig.normalizeCustomerForItem(entry.gudang, entry.location, entry.customer).isBlank()
                    else -> AppConfig.isDpilMfg(entry.gudang, entry.location) &&
                        AppConfig.normalizeCustomerForItem(entry.gudang, entry.location, entry.customer)
                            .equals(selectedCustomer, ignoreCase = true)
                }
                val matchesQuery = SearchMatcher.matchesAny(
                    searchQuery,
                    entry.itemCode,
                    entry.description,
                    entry.location,
                    entry.gudang,
                    entry.customer
                )
                val netVariance = itemSummariesByMaster[entry.masterItemId.ifBlank { entry.id }]?.netVariance
                    ?: entry.variance
                val matchesStatus = when {
                    entryFilterMode == EntryFilterMode.TEMUAN -> entry.unlisted
                    !isAdmin -> true
                    entryFilterMode == EntryFilterMode.SESUAI -> !entry.unlisted && QtyUtils.isZero(netVariance)
                    entryFilterMode == EntryFilterMode.SELISIH -> !entry.unlisted && !QtyUtils.isZero(netVariance)
                    else -> true
                }
                matchesGudang && matchesLocation && matchesCustomer && matchesQuery && matchesStatus
            }
        }
    }

    val uniqueItemCount = itemSummariesByMaster.size
    val totalLineCount = currentEntries.size
    val unlistedCount = itemSummariesByMaster.values.count { it.unlisted }
    val matchedCount = itemSummariesByMaster.values.count { !it.unlisted && QtyUtils.isZero(it.netVariance) }
    val varianceCount = itemSummariesByMaster.values.count { !it.unlisted && !QtyUtils.isZero(it.netVariance) }

    if (showScannerForUnlisted && canEdit) {
        BarcodeScannerOverlay(
            title = "Scan QR / Barcode Temuan",
            subtitle = session.title,
            showQuickModeToggle = false,
            quickIncrementEnabled = false,
            onToggleQuickMode = {},
            lastScanFeedback = null,
            isCodeKnown = { true },
            onCodeDetected = { raw ->
                val parsed = QrPayloadHelper.parse(raw)
                unlistedPrefillCode = parsed.itemCode
                showScannerForUnlisted = false
                showUnlistedDialog = true
            },
            onClose = {
                showScannerForUnlisted = false
                showUnlistedDialog = true
            }
        )
        return
    }

    if (showScanner && canEdit) {
        BarcodeScannerOverlay(
            title = "Scan QR / Barcode",
            subtitle = session.title,
            showQuickModeToggle = true,
            quickIncrementEnabled = quickIncrementMode,
            onToggleQuickMode = { quickIncrementMode = it },
            lastScanFeedback = lastScanFeedback,
            isCodeKnown = { raw ->
                val parsed = QrPayloadHelper.parse(raw)
                QrPayloadHelper.findMatchingMasters(raw, masterItems).isNotEmpty() ||
                    findMastersByCode(parsed.itemCode).isNotEmpty()
            },
            onCodeDetected = { raw ->
                val parsed = QrPayloadHelper.parse(raw)
                val smartMatches = QrPayloadHelper.findMatchingMasters(raw, masterItems)
                val matches = if (smartMatches.isNotEmpty()) {
                    smartMatches
                } else {
                    findMastersByCode(parsed.itemCode)
                }
                when {
                    matches.isEmpty() -> {
                        unknownScannedCode = parsed.itemCode
                        showScanner = false
                    }
                    matches.size > 1 -> {
                        duplicateScanMatches = parsed.itemCode to matches
                        showScanner = false
                    }
                    quickIncrementMode -> {
                        val matched = matches.first()
                        val prevCount = entriesByMaster[matched.id]?.size ?: 0
                        onRecordMasterItem(matched, 1.0, "", true, matched.customer)
                        val locHint = listOfNotNull(
                            matched.gudang.takeIf { it.isNotBlank() },
                            matched.location.takeIf { it.isNotBlank() }
                        ).joinToString("/")
                        val suffix = if (locHint.isNotBlank()) " [$locHint]" else ""
                        lastScanFeedback = "Baris baru #${prevCount + 1}: ${matched.description}$suffix (1 ${matched.um})"
                    }
                    else -> {
                        pendingMasterCount = matches.first()
                        showScanner = false
                    }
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
                                color = if (isDraft) semantic.infoContainer else semantic.successContainer
                            ) {
                                Text(
                                    text = session.parsedStatus.label.uppercase(),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (isDraft) semantic.info else semantic.success,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                            if (readOnlyNotCreator) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = semantic.warningContainer
                                ) {
                                    Text(
                                        text = if (isPicSession) "PIC • HANYA LIHAT" else "HANYA LIHAT",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = semantic.warning,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            } else if (isPicSession) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = semantic.warningContainer
                                ) {
                                    Text(
                                        text = "PIC",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = semantic.warning,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = DateFormatUtils.isoToDisplay(session.sessionDate),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (isAdmin) {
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
                    }
                    if (canEdit || canFinishSession || canReopen || isAdmin) {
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
                                if (isAdmin) {
                                    DropdownMenuItem(
                                        text = { Text("Berita Acara / PDF") },
                                        leadingIcon = { Icon(Icons.Rounded.Print, contentDescription = null) },
                                        onClick = {
                                            showMenu = false
                                            onPrintBeritaAcara()
                                        }
                                    )
                                }
                                if (canEdit) {
                                    DropdownMenuItem(
                                        text = { Text("Edit Info & PIC") },
                                        leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                        onClick = {
                                            showMenu = false
                                            showEditSessionDialog = true
                                        }
                                    )
                                }
                                if (canFinishSession) {
                                    DropdownMenuItem(
                                        text = { Text("Selesaikan Sesi") },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = semantic.success
                                            )
                                        },
                                        onClick = {
                                            showMenu = false
                                            showFinishConfirm = true
                                        }
                                    )
                                }
                                if (canReopen) {
                                    DropdownMenuItem(
                                        text = { Text("Buka Kembali (Draft)") },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Rounded.LockOpen,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showMenu = false
                                            showReopenConfirm = true
                                        }
                                    )
                                }
                                if (isAdmin) {
                                    DropdownMenuItem(
                                        text = {
                                            Text("Arsip / Hapus Sesi", color = MaterialTheme.colorScheme.error)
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
                                            showArchiveOrDeleteDialog = true
                                        }
                                    )
                                }
                            }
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
                            if (isAdmin) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly
                                    ) {
                                        MiniStat("Item Unik", uniqueItemCount.toString(), MaterialTheme.colorScheme.onSurface)
                                        MiniStat("Sesuai", matchedCount.toString(), semantic.success)
                                        MiniStat(
                                            "Selisih",
                                            varianceCount.toString(),
                                            if (varianceCount > 0) semantic.warning else semantic.success
                                        )
                                    }
                                    if (totalLineCount > uniqueItemCount || unlistedCount > 0) {
                                        val noteParts = buildList {
                                            if (totalLineCount > uniqueItemCount) add("Total $totalLineCount baris input")
                                            if (unlistedCount > 0) add("$unlistedCount item temuan")
                                        }
                                        Text(
                                            text = noteParts.joinToString(" • "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (unlistedCount > 0) semantic.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.align(Alignment.CenterHorizontally)
                                        )
                                    }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val label = if (totalLineCount > uniqueItemCount) {
                                            "$uniqueItemCount Item ($totalLineCount baris)"
                                        } else {
                                            "$uniqueItemCount Item"
                                        }
                                        MiniStat("Total Dihitung", label, MaterialTheme.colorScheme.primary)
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = semantic.warningContainer
                                        ) {
                                            Text(
                                                text = "Mode PIC • Qty Sistem Disembunyikan",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = semantic.warning,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    if (unlistedCount > 0) {
                                        Text(
                                            text = "Termasuk $unlistedCount barang temuan (belum di Master Data)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = semantic.warning
                                        )
                                    }
                                }
                            }
                            if (canFinishSession) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                FilledTonalButton(
                                    onClick = { showFinishConfirm = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("detail_finish_session_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = semantic.success,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Selesaikan Sesi Opname")
                                }
                            }
                        }
                    }
                }

                // Quick actions row (Pick from Master / Scan / Unlisted) or Read-Only Banner
                if (canEdit) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                    Text("Scan QR / Barcode", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                            OutlinedButton(
                                onClick = {
                                    unlistedPrefillCode = ""
                                    showUnlistedDialog = true
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("detail_add_unlisted_button")
                            ) {
                                Icon(
                                    Icons.Rounded.PlaylistAdd,
                                    contentDescription = null,
                                    tint = semantic.warning,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Catat Barang Temuan (Tidak di Master)")
                            }
                        }
                    }
                } else if (readOnlyNotCreator) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = semantic.warningContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("detail_readonly_banner")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (isAdmin) {
                                        when {
                                            canFinishSession ->
                                                "Dibuat oleh ${session.creatorLabel} — input/edit hanya oleh pembuat. Admin dapat menyelesaikan sesi, cetak PDF & unduh Excel."
                                            canReopen ->
                                                "Sesi selesai milik ${session.creatorLabel}. Admin Utama / Co-Admin dapat membuka kembali ke Draft, cetak PDF & unduh Excel."
                                            else ->
                                                "Dibuat oleh ${session.creatorLabel} — hanya pembuat yang dapat input/edit. Admin dapat melihat & download Excel."
                                        }
                                    } else {
                                        "Dibuat oleh ${session.creatorLabel} — hanya pembuat sesi yang dapat input atau edit."
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = semantic.warning
                                )
                                if (isAdmin) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (canFinishSession) {
                                            TextButton(
                                                onClick = { showFinishConfirm = true },
                                                modifier = Modifier.testTag("detail_readonly_finish_button")
                                            ) {
                                                Icon(
                                                    Icons.Rounded.CheckCircle,
                                                    contentDescription = null,
                                                    tint = semantic.success,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Selesaikan")
                                            }
                                        }
                                        if (canReopen) {
                                            TextButton(
                                                onClick = { showReopenConfirm = true },
                                                modifier = Modifier.testTag("detail_readonly_reopen_button")
                                            ) {
                                                Icon(
                                                    Icons.Rounded.LockOpen,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Buka Kembali")
                                            }
                                        }
                                        TextButton(
                                            onClick = onPrintBeritaAcara,
                                            modifier = Modifier.testTag("detail_readonly_print_button")
                                        ) {
                                            Icon(
                                                Icons.Rounded.Print,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("PDF")
                                        }
                                        TextButton(
                                            onClick = onExportExcel,
                                            modifier = Modifier.testTag("detail_readonly_export_button")
                                        ) {
                                            Icon(
                                                Icons.Rounded.FileDownload,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Excel")
                                        }
                                    }
                                }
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
                                    text = when {
                                        canReopen -> "Sesi selesai & terkunci. Ekspor Excel & PDF siap."
                                        isCreator -> "Sesi selesai & terkunci. Tidak dapat diubah lagi."
                                        else -> "Sesi selesai & terkunci oleh pembuat sesi."
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = semantic.success,
                                    modifier = Modifier.weight(1f)
                                )
                                if (canReopen) {
                                    TextButton(onClick = { showReopenConfirm = true }) {
                                        Text("Buka Kembali")
                                    }
                                }
                            }
                        }
                    }
                }

                if (currentEntries.isNotEmpty() || masterItems.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = rawSearchQuery,
                                onValueChange = { rawSearchQuery = it },
                                placeholder = { Text("Cari kode (pakai *), nama, lokasi…") },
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
                                    .fillMaxWidth()
                                    .testTag("detail_search_input")
                            )

                            val availableStatusModes = remember(isAdmin, masterItems.isNotEmpty(), unlistedCount) {
                                buildList {
                                    add(EntryFilterMode.SEMUA)
                                    if (isAdmin) {
                                        add(EntryFilterMode.SESUAI)
                                        add(EntryFilterMode.SELISIH)
                                    }
                                    if (unlistedCount > 0) {
                                        add(EntryFilterMode.TEMUAN)
                                    }
                                    if (masterItems.isNotEmpty()) {
                                        add(EntryFilterMode.BELUM_DIHITUNG)
                                    }
                                }
                            }
                            if (availableStatusModes.size > 1) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    availableStatusModes.forEach { mode ->
                                        val label = when (mode) {
                                            EntryFilterMode.BELUM_DIHITUNG -> "Belum Dihitung ($totalUncountedCount)"
                                            EntryFilterMode.SESUAI -> "Sesuai ($matchedCount)"
                                            EntryFilterMode.SELISIH -> "Selisih ($varianceCount)"
                                            EntryFilterMode.TEMUAN -> "Temuan ($unlistedCount)"
                                            EntryFilterMode.SEMUA -> "Semua"
                                        }
                                        FilterChip(
                                            selected = entryFilterMode == mode,
                                            onClick = { entryFilterMode = mode },
                                            label = { Text(label) },
                                            modifier = Modifier.testTag("detail_status_filter_${mode.name.lowercase()}")
                                        )
                                    }
                                }
                            }

                            val locationProgress = remember(masterItems, currentEntries) {
                                OpnameAggregations.summarizeProgressByLocation(masterItems, currentEntries)
                            }
                            if (locationProgress.isNotEmpty()) {
                                val displayedRows = if (showAllLocationProgress) locationProgress else locationProgress.take(4)
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("detail_location_progress_card")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "Progres per Gudang / Lokasi",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "${locationProgress.count { it.countedMaster >= it.totalMaster }}/${locationProgress.size} selesai",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        displayedRows.forEachIndexed { idx, row ->
                                            val rowGudang = row.gudang.ifBlank { null }
                                            val rowLocation = row.location.ifBlank { null }
                                            val isSelected = (rowGudang != null || rowLocation != null) &&
                                                selectedGudang.equals(rowGudang, ignoreCase = true) &&
                                                selectedLocation.equals(rowLocation, ignoreCase = true)
                                            val barColor = when {
                                                row.percent >= 100 -> semantic.success
                                                row.percent >= 50 -> semantic.warning
                                                else -> MaterialTheme.colorScheme.primary
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                                },
                                                border = if (isSelected) {
                                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                                } else null,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable {
                                                        if (isSelected) {
                                                            selectedGudang = null
                                                            selectedLocation = null
                                                        } else {
                                                            selectedGudang = rowGudang
                                                            selectedLocation = rowLocation
                                                        }
                                                    }
                                                    .testTag("detail_loc_progress_${idx}")
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween
                                                    ) {
                                                        Text(
                                                            text = "${row.displayGudang} • ${row.displayLocation}",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        Text(
                                                            text = "${row.countedMaster}/${row.totalMaster} (${row.percent}%)",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                            color = barColor
                                                        )
                                                    }
                                                    LinearProgressIndicator(
                                                        progress = { row.fraction },
                                                        color = barColor,
                                                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(5.dp)
                                                            .clip(RoundedCornerShape(999.dp))
                                                    )
                                                    if (isAdmin && row.countedMaster > 0) {
                                                        Text(
                                                            text = "Sesuai: ${row.matchedItems}  •  Selisih: ${row.varianceItems}  •  Sisa: ${row.remainingMaster}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    } else {
                                                        Text(
                                                            text = "Ketuk untuk filter  •  Sisa: ${row.remainingMaster}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (locationProgress.size > 4) {
                                            TextButton(
                                                onClick = { showAllLocationProgress = !showAllLocationProgress },
                                                modifier = Modifier
                                                    .align(Alignment.End)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("detail_loc_progress_toggle")
                                            ) {
                                                Text(
                                                    if (showAllLocationProgress) "Tampilkan Ringkas"
                                                    else "Lihat Semua (${locationProgress.size})"
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Icon(
                                                    imageVector = if (showAllLocationProgress) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            GudangLocationFilterPanel(
                                availableGudang = filterSourceGudang,
                                availableLocations = availableLocations,
                                availableCustomers = availableCustomers,
                                hasEmptyCustomer = hasEmptyCustomer,
                                selectedGudang = selectedGudang,
                                selectedLocation = selectedLocation,
                                selectedCustomer = selectedCustomer,
                                hasActiveFilter = hasActiveFilter,
                                filteredCount = if (entryFilterMode == EntryFilterMode.BELUM_DIHITUNG) {
                                    uncountedMasterItems.size
                                } else {
                                    filteredEntries.size
                                },
                                totalCount = if (entryFilterMode == EntryFilterMode.BELUM_DIHITUNG) {
                                    totalUncountedCount
                                } else {
                                    currentEntries.size
                                },
                                tagPrefix = "detail",
                                unitLabel = if (entryFilterMode == EntryFilterMode.BELUM_DIHITUNG) "item" else "baris",
                                onSelectGudang = { newGudang ->
                                    selectedGudang = newGudang
                                    if (selectedLocation != null) {
                                        val pool = if (entryFilterMode == EntryFilterMode.BELUM_DIHITUNG) {
                                            masterItems.any {
                                                (newGudang == null || it.gudang.trim().equals(newGudang, ignoreCase = true)) &&
                                                    it.location.trim().equals(selectedLocation, ignoreCase = true)
                                            }
                                        } else {
                                            (currentEntries.any {
                                                (newGudang == null || it.gudang.trim().equals(newGudang, ignoreCase = true)) &&
                                                    it.location.trim().equals(selectedLocation, ignoreCase = true)
                                            }) || (masterItems.any {
                                                (newGudang == null || it.gudang.trim().equals(newGudang, ignoreCase = true)) &&
                                                    it.location.trim().equals(selectedLocation, ignoreCase = true)
                                            })
                                        }
                                        if (!pool) selectedLocation = null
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
                                    entryFilterMode = EntryFilterMode.SEMUA
                                }
                            )
                        }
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
                        if (entryFilterMode == EntryFilterMode.BELUM_DIHITUNG) {
                            if (uncountedMasterItems.isEmpty()) {
                                item {
                                    Surface(
                                        shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(20.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Text(
                                                text = if (totalUncountedCount == 0) {
                                                    "Semua item di Master Data sudah dihitung di sesi ini."
                                                } else {
                                                    "Tidak ada item belum dihitung yang cocok dengan filter."
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            OutlinedButton(
                                                onClick = {
                                                    rawSearchQuery = ""
                                                    searchQuery = ""
                                                    selectedGudang = null
                                                    selectedLocation = null
                                                    selectedCustomer = null
                                                    entryFilterMode = EntryFilterMode.SEMUA
                                                },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("detail_uncounted_reset_button")
                                            ) {
                                                Text("Kembali ke Semua")
                                            }
                                        }
                                    }
                                }
                            } else {
                                items(uncountedMasterItems, key = { "uncounted_${it.id}" }) { master ->
                                    UncountedMasterCard(
                                        item = master,
                                        showSystemQty = isAdmin,
                                        onStartCount = {
                                            if (canEdit) pendingMasterCount = master
                                        }
                                    )
                                }
                            }
                        } else if (currentEntries.isEmpty()) {
                            item {
                                if (canEdit) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        EmptyStatePanel(
                                            title = "Belum Ada Barang Dihitung",
                                            subtitle = "Pindai barcode barang, pilih dari master data, atau catat barang temuan yang belum ada di master.",
                                            primaryLabel = "Scan QR / Barcode",
                                            onPrimaryClick = {
                                                lastScanFeedback = null
                                                showScanner = true
                                            },
                                            secondaryLabel = "Pilih dari Master Data (${masterItems.size})",
                                            onSecondaryClick = { showMasterPicker = true }
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                unlistedPrefillCode = ""
                                                showUnlistedDialog = true
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("empty_state_add_unlisted_button")
                                        ) {
                                            Icon(
                                                Icons.Rounded.PlaylistAdd,
                                                contentDescription = null,
                                                tint = semantic.warning,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Catat Barang Temuan")
                                        }
                                    }
                                } else {
                                    EmptyStatePanel(
                                        title = "Belum Ada Barang Dihitung",
                                        subtitle = if (readOnlyNotCreator) {
                                            if (isAdmin) {
                                                "Sesi ini dibuat oleh ${session.creatorLabel}. Data hanya dapat dilihat & diunduh Excel setelah pembuat sesi mengisi stok aktual."
                                            } else {
                                                "Sesi ini dibuat oleh ${session.creatorLabel}. Hanya pembuat sesi yang dapat mengisi stok aktual."
                                            }
                                        } else {
                                            "Sesi ini sudah selesai tanpa ada item yang dihitung."
                                        },
                                        primaryLabel = if (isAdmin) "Download Excel (.xlsx)" else "Kembali",
                                        onPrimaryClick = if (isAdmin) onExportExcel else onBack
                                    )
                                }
                            }
                        } else if (filteredEntries.isEmpty()) {
                            item {
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = "Tidak ada item yang cocok dengan filter status, gudang, location, atau pencarian.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                rawSearchQuery = ""
                                                searchQuery = ""
                                                selectedGudang = null
                                                selectedLocation = null
                                                selectedCustomer = null
                                                entryFilterMode = EntryFilterMode.SEMUA
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("detail_empty_reset_filter_button")
                                        ) {
                                            Text("Reset Filter")
                                        }
                                    }
                                }
                            }
                        } else {
                            items(filteredEntries, key = { it.id }) { entry ->
                                val masterKey = entry.masterItemId.ifBlank { entry.id }
                                EntryCountCard(
                                    entry = entry,
                                    itemSummary = itemSummariesByMaster[masterKey],
                                    lineNumber = lineIndexByEntryId[entry.id],
                                    isAdmin = isAdmin,
                                    isEditable = canEdit,
                                    canDelete = canEdit,
                                    isPendingSync = pendingEntryIds.contains(entry.id),
                                    onEditDetail = { editingEntry = entry },
                                    onDelete = { deletingEntry = entry }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom persistent floating quick bar with transparent surrounding area
        if (currentEntries.isNotEmpty() && (canEdit || (readOnlyNotCreator && isAdmin))) {
            Surface(
                color = Color.Transparent,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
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
                    if (canEdit) {
                        if (isAdmin) {
                            FilledTonalButton(
                                onClick = onExportExcel,
                                elevation = ButtonDefaults.filledTonalButtonElevation(
                                    defaultElevation = 4.dp,
                                    pressedElevation = 6.dp
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("detail_bottom_export_button")
                            ) {
                                Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Excel")
                            }
                        }
                        Button(
                            onClick = {
                                lastScanFeedback = null
                                showScanner = true
                            },
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = 6.dp,
                                pressedElevation = 8.dp
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("detail_bottom_scan_button")
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scan Cepat Berikutnya")
                        }
                    } else {
                        Button(
                            onClick = onExportExcel,
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = 6.dp,
                                pressedElevation = 8.dp
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("detail_bottom_download_only_button")
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Download Excel (.xlsx)")
                        }
                    }
                }
            }
        }
    }

    // Master Picker Bottom Sheet
    if (showMasterPicker && canEdit) {
        MasterPickerSheet(
            masterItems = masterItems,
            countedEntriesByMaster = entriesByMaster,
            showSystemQty = isAdmin,
            onSelectItem = { item ->
                showMasterPicker = false
                pendingMasterCount = item
            },
            onAddUnlistedClick = {
                showMasterPicker = false
                unlistedPrefillCode = ""
                showUnlistedDialog = true
            },
            onDismiss = { showMasterPicker = false }
        )
    }

    // Edit session metadata dialog
    if (showEditSessionDialog && canEdit) {
        SessionFormDialog(
            existing = session,
            onDismiss = { showEditSessionDialog = false },
            onSave = { draft ->
                showEditSessionDialog = false
                onUpdateSession(draft)
            }
        )
    }

    // Confirm finish session (Creator or any Admin while DRAFT)
    if (showFinishConfirm && canFinishSession) {
        AlertDialog(
            onDismissRequest = { showFinishConfirm = false },
            title = { Text("Selesaikan Sesi Opname?") },
            text = {
                val countSummary = if (totalLineCount > uniqueItemCount) {
                    "$uniqueItemCount item unik ($totalLineCount baris)"
                } else {
                    "$uniqueItemCount item"
                }
                Text(
                    when {
                        isAdmin && isCreator ->
                            "Sesi \"${session.title}\" dengan $countSummary akan ditandai SELESAI dan dikunci. Sebagai Admin pembuat, Anda masih dapat membukanya kembali jika diperlukan."
                        isAdmin ->
                            "Sesi \"${session.title}\" milik ${session.creatorLabel} dengan $countSummary akan ditandai SELESAI dan dikunci atas wewenang Admin. Setelah selesai, sesi ini tidak dapat diubah lagi oleh pembuatnya."
                        else ->
                            "Sesi \"${session.title}\" dengan $countSummary akan ditandai SELESAI dan dikunci. Setelah diselesaikan, perhitungan tidak dapat diubah atau dibuka kembali oleh akun PIC."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFinishConfirm = false
                        onFinishSession()
                    },
                    modifier = Modifier.testTag("confirm_finish_session_button")
                ) { Text("Selesaikan Sesi") }
            },
            dismissButton = {
                TextButton(onClick = { showFinishConfirm = false }) { Text("Batal") }
            }
        )
    }

    // Confirm delete a single entry row (Creator Admin or PIC while DRAFT)
    if (canEdit) {
        deletingEntry?.let { entry ->
            AlertDialog(
                onDismissRequest = { deletingEntry = null },
                title = { Text("Hapus Baris Input?") },
                text = {
                    val label = if (entry.unlisted) " [TEMUAN]" else ""
                    Text(
                        "Baris \"${entry.description}\" (${entry.itemCode}$label) dengan Qty ${QtyUtils.formatQty(entry.actualQty)} ${entry.um} akan dihapus dari sesi ini."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            deletingEntry = null
                            onDeleteEntry(entry)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.testTag("confirm_delete_entry_button")
                    ) { Text("Hapus") }
                },
                dismissButton = {
                    TextButton(onClick = { deletingEntry = null }) { Text("Batal") }
                }
            )
        }
    }

    // Confirm reopen completed session (Admin Utama / Co-Admin for ANY session)
    if (showReopenConfirm && canReopen) {
        AlertDialog(
            onDismissRequest = { showReopenConfirm = false },
            title = { Text("Buka Kembali Sesi?") },
            text = {
                Text(
                    "Sesi \"${session.title}\" (dibuat oleh ${session.creatorLabel}) akan diubah statusnya dari SELESAI menjadi DRAFT agar dapat diedit kembali.\n\nAktivitas ini akan dicatat di Audit Log."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showReopenConfirm = false
                        onToggleStatus()
                    },
                    modifier = Modifier.testTag("confirm_reopen_session_button")
                ) { Text("Buka Kembali") }
            },
            dismissButton = {
                TextButton(onClick = { showReopenConfirm = false }) { Text("Batal") }
            }
        )
    }

    // Archive or permanent delete session (Admin Utama & Co-Admin)
    if (showArchiveOrDeleteDialog && isAdmin) {
        SessionArchiveOrDeleteDialog(
            session = session,
            entryCount = currentEntries.size,
            onDismiss = { showArchiveOrDeleteDialog = false },
            onArchive = {
                showArchiveOrDeleteDialog = false
                onArchiveSession()
            },
            onDeletePermanently = {
                showArchiveOrDeleteDialog = false
                showPermanentDeleteConfirm = true
            }
        )
    }

    if (showPermanentDeleteConfirm && isAdmin) {
        TypedConfirmDialog(
            title = "Hapus Permanen Sesi?",
            message = "Sesi \"${session.title}\" beserta ${currentEntries.size} baris data stok aktual akan dihapus permanen tanpa masuk arsip.\n\nAkun pengguna (Admin/PIC) dan Master Data tetap aman.",
            confirmKeyword = "HAPUS",
            confirmLabel = "Hapus Permanen",
            tagPrefix = "confirm_delete_session_detail",
            onDismiss = { showPermanentDeleteConfirm = false },
            onConfirm = {
                showPermanentDeleteConfirm = false
                onDeleteSession()
            }
        )
    }

    // Count input dialog from Master item (always appends a new line)
    if (canEdit) {
        pendingMasterCount?.let { master ->
            val previousLines = entriesByMaster[master.id].orEmpty()
            val latestEntry = previousLines.maxByOrNull {
                it.updatedAt?.toDate()?.time ?: it.countedAt?.toDate()?.time ?: 0L
            }
            CountInputDialog(
                itemCode = master.itemCode,
                description = master.description,
                um = master.um,
                location = master.location,
                gudang = master.gudang,
                systemQty = master.qty,
                initialActual = 0.0,
                initialNote = "",
                initialCustomer = master.customer,
                showSystemQty = isAdmin,
                currentStockQty = latestEntry?.actualQty,
                previousLineCount = previousLines.size,
                totalInputtedQty = QtyUtils.roundQty(previousLines.sumOf { it.actualQty }),
                isNewLine = true,
                onDismiss = { pendingMasterCount = null },
                onConfirm = { qty, note, customer ->
                    pendingMasterCount = null
                    onRecordMasterItem(master, qty, note, false, customer)
                }
            )
        }

        // Count input dialog for editing a specific existing line
        editingEntry?.let { entry ->
            val masterKey = entry.masterItemId.ifBlank { entry.id }
            val sameItemLines = entriesByMaster[masterKey].orEmpty()
            CountInputDialog(
                itemCode = entry.itemCode,
                description = entry.description,
                um = entry.um,
                location = entry.location,
                gudang = entry.gudang,
                systemQty = entry.systemQty,
                initialActual = entry.actualQty,
                initialNote = entry.note,
                initialCustomer = entry.customer,
                showSystemQty = isAdmin,
                currentStockQty = entry.actualQty,
                previousLineCount = sameItemLines.size,
                totalInputtedQty = QtyUtils.roundQty(sameItemLines.sumOf { it.actualQty }),
                isNewLine = false,
                isUnlisted = entry.unlisted,
                onDismiss = { editingEntry = null },
                onConfirm = { qty, note, customer ->
                    editingEntry = null
                    onAdjustEntry(entry, qty, note, customer)
                }
            )
        }

        // Unlisted item (Barang Temuan) input dialog
        if (showUnlistedDialog) {
            UnlistedItemDialog(
                prefilledItemCode = unlistedPrefillCode,
                prefilledGudang = selectedGudang ?: session.warehouse,
                prefilledLocation = selectedLocation.orEmpty(),
                onScanCodeRequested = {
                    showUnlistedDialog = false
                    showScannerForUnlisted = true
                },
                onDismiss = { showUnlistedDialog = false },
                onConfirm = { draft ->
                    showUnlistedDialog = false
                    unlistedPrefillCode = ""
                    onAddUnlistedItem(draft)
                }
            )
        }
    }

    // Unknown barcode prompt
    unknownScannedCode?.let { code ->
        AlertDialog(
            onDismissRequest = { unknownScannedCode = null },
            title = { Text("Item Code Belum Terdaftar") },
            text = {
                Text(
                    if (canManageSession) {
                        "Kode \"$code\" belum ada di Master Data. Anda dapat mencatatnya sebagai Barang Temuan atau langsung menambahkannya ke Master Data."
                    } else {
                        "Kode \"$code\" belum ada di Master Data. Anda dapat mencatatnya sebagai Barang Temuan di sesi ini."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        unknownScannedCode = null
                        unlistedPrefillCode = code
                        showUnlistedDialog = true
                    },
                    modifier = Modifier.testTag("unknown_code_add_unlisted_button")
                ) { Text("Catat Temuan") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (canManageSession) {
                        TextButton(
                            onClick = {
                                unknownScannedCode = null
                                showAddMasterForCode = code
                            },
                            modifier = Modifier.testTag("unknown_code_add_master_button")
                        ) { Text("Tambah Master") }
                    }
                    TextButton(onClick = { unknownScannedCode = null }) { Text("Tutup") }
                }
            }
        )
    }

    // Disambiguation dialog when a scanned Item Code exists in multiple Gudang/Locations
    if (canEdit) {
        duplicateScanMatches?.let { (code, matches) ->
            DuplicateCodePickerDialog(
                scannedCode = code,
                matches = matches,
                showSystemQty = isAdmin,
                onSelect = { chosen ->
                    duplicateScanMatches = null
                    pendingMasterCount = chosen
                },
                onDismiss = { duplicateScanMatches = null }
            )
        }
    }

    // Quick add master item when scanned barcode isn't found (Admin on non-PIC session only)
    if (canManageSession) {
        showAddMasterForCode?.let { prefillCode ->
            MasterItemFormDialog(
                prefilledItemCode = prefillCode,
                onScanItemCodeRequested = {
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
}
