package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Warehouse
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AppConfig
import com.example.data.ItemOpnameSummary
import com.example.data.MasterItem
import com.example.data.OpnameEntry
import com.example.data.QtyUtils
import com.example.data.SearchMatcher
import com.example.ui.components.EMPTY_CUSTOMER_FILTER
import com.example.ui.components.GudangLocationFilterPanel
import com.example.ui.components.VarianceBadge
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.theme.MonoNumericLarge
import com.example.ui.theme.MonoStyle
import java.text.SimpleDateFormat
import java.util.Locale

private const val PICKER_PAGE_SIZE = 100

@Composable
internal fun EntryCountCard(
    entry: OpnameEntry,
    itemSummary: ItemOpnameSummary?,
    lineNumber: Int?,
    isAdmin: Boolean,
    isEditable: Boolean,
    canDelete: Boolean,
    isPendingSync: Boolean,
    onEditDetail: () -> Unit,
    onDelete: () -> Unit
) {
    val semantic = LocalSemanticColors.current
    val timeLabel = remember(entry.countedAt, entry.updatedAt) {
        val ts = entry.countedAt ?: entry.updatedAt
        ts?.toDate()?.let { date ->
            SimpleDateFormat("HH:mm", Locale("id", "ID")).format(date)
        }
    }
    val isMultiLine = itemSummary != null && itemSummary.lineCount > 1
    val badgeVariance = if (isMultiLine && itemSummary != null) itemSummary.netVariance else entry.variance

    Surface(
        onClick = onEditDetail,
        enabled = isEditable,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("entry_card_${entry.id}")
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
                            text = entry.itemCode,
                            style = MonoStyle,
                            color = if (entry.unlisted) semantic.warning else MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (entry.unlisted) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = semantic.warningContainer
                            ) {
                                Text(
                                    text = "TEMUAN",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = semantic.warning,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                        if (lineNumber != null) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    text = "#$lineNumber",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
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
                        text = entry.description,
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
                    if (isMultiLine && itemSummary != null) {
                        val totalText = if (isAdmin && !entry.unlisted) {
                            "Total ${itemSummary.lineCount} baris: ${QtyUtils.formatQty(itemSummary.totalActualQty)} / ${QtyUtils.formatQty(itemSummary.systemQty)} ${itemSummary.um}"
                        } else {
                            "Total ${itemSummary.lineCount} baris: ${QtyUtils.formatQty(itemSummary.totalActualQty)} ${itemSummary.um}"
                        }
                        Text(
                            text = totalText,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (entry.unlisted) semantic.warning else MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (isAdmin && !entry.unlisted) {
                    VarianceBadge(variance = badgeVariance)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (entry.unlisted) {
                        Text(
                            text = "Tidak ada di Master Data",
                            style = MaterialTheme.typography.bodySmall,
                            color = semantic.warning,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (isAdmin) {
                        Text(
                            text = "Sistem: ${QtyUtils.formatQty(entry.systemQty)} ${entry.um}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = "Qty Aktual",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isEditable) {
                        Text(
                            text = "Ketuk item untuk edit qty",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isEditable && canDelete) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("entry_delete_${entry.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Hapus item",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.testTag("entry_qty_box_${entry.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = QtyUtils.formatQty(entry.actualQty),
                                style = MonoNumericLarge.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = entry.um,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            val entryCustomer = AppConfig.normalizeCustomerForItem(entry.gudang, entry.location, entry.customer)
            if (entry.gudang.isNotBlank() || entry.location.isNotBlank() || entryCustomer.isNotBlank() || timeLabel != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (entryCustomer.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = "Customer",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Customer: $entryCustomer",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (entry.gudang.isNotBlank() || entry.location.isNotBlank() || timeLabel != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (entry.gudang.isNotBlank()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.weight(1f, fill = false)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Warehouse,
                                            contentDescription = "Gudang",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = entry.gudang,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (entry.location.isNotBlank()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.weight(1f, fill = false)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.LocationOn,
                                            contentDescription = "Location",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = entry.location,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (timeLabel != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(start = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Schedule,
                                        contentDescription = "Jam input",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = timeLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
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

@Composable
internal fun UncountedMasterCard(
    item: MasterItem,
    showSystemQty: Boolean,
    onStartCount: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onStartCount)
            .testTag("uncounted_card_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val meta = listOfNotNull(
                    item.gudang.takeIf { it.isNotBlank() },
                    item.location.takeIf { it.isNotBlank() }
                ).joinToString(" • ")
                Text(
                    text = if (meta.isNotBlank()) "${item.itemCode}  •  $meta" else item.itemCode,
                    style = MonoStyle,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = item.description,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val customerText = AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer)
                if (customerText.isNotBlank()) {
                    Text(
                        text = "Customer: $customerText",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (showSystemQty) "Sistem: ${QtyUtils.formatQty(item.qty)} ${item.um}" else "U/M: ${item.um}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Text(
                    text = "Belum dihitung",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
internal fun DuplicateCodePickerDialog(
    scannedCode: String,
    matches: List<MasterItem>,
    showSystemQty: Boolean,
    onSelect: (MasterItem) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih Gudang / Location") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Kode \"$scannedCode\" ditemukan di ${matches.size} lokasi Master Data. Pilih yang sedang dihitung:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                matches.forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(item) }
                            .testTag("duplicate_pick_${item.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            val loc = listOfNotNull(
                                item.gudang.takeIf { it.isNotBlank() }?.let { "Gudang: $it" },
                                item.location.takeIf { it.isNotBlank() }?.let { "Loc: $it" }
                            ).joinToString("  •  ").ifBlank { "Tanpa Gudang / Location" }
                            Text(
                                text = loc,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = item.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            val dupCustomer = AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer)
                            if (dupCustomer.isNotBlank()) {
                                Text(
                                    text = "Customer: $dupCustomer",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (showSystemQty) {
                                Text(
                                    text = "Qty Sistem: ${QtyUtils.formatQty(item.qty)} ${item.um}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MasterPickerSheet(
    masterItems: List<MasterItem>,
    countedEntriesByMaster: Map<String, List<OpnameEntry>>,
    showSystemQty: Boolean,
    onSelectItem: (MasterItem) -> Unit,
    onAddUnlistedClick: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var selectedGudang by remember { mutableStateOf<String?>(null) }
    var selectedLocation by remember { mutableStateOf<String?>(null) }
    var selectedCustomer by remember { mutableStateOf<String?>(null) }
    var displayLimit by remember { mutableIntStateOf(PICKER_PAGE_SIZE) }
    val semantic = LocalSemanticColors.current

    LaunchedEffect(query, selectedGudang, selectedLocation, selectedCustomer) {
        displayLimit = PICKER_PAGE_SIZE
    }

    val availableGudang by remember(masterItems) {
        derivedStateOf {
            masterItems.map { it.gudang.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
                .sortedBy { it.lowercase() }
        }
    }
    val availableLocations by remember(masterItems, selectedGudang) {
        derivedStateOf {
            masterItems
                .filter { selectedGudang == null || it.gudang.trim().equals(selectedGudang, ignoreCase = true) }
                .map { it.location.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
                .sortedBy { it.lowercase() }
        }
    }
    val dpilMfgPool by remember(masterItems, selectedGudang, selectedLocation) {
        derivedStateOf {
            masterItems.filter {
                AppConfig.isDpilMfg(it.gudang, it.location) &&
                    (selectedGudang == null || it.gudang.trim().equals(selectedGudang, ignoreCase = true)) &&
                    (selectedLocation == null || it.location.trim().equals(selectedLocation, ignoreCase = true))
            }
        }
    }
    val availableCustomers by remember(dpilMfgPool) {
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
    val hasActiveFilter = query.isNotBlank() ||
        selectedGudang != null ||
        selectedLocation != null ||
        selectedCustomer != null

    val filtered by remember(masterItems, query, selectedGudang, selectedLocation, selectedCustomer) {
        derivedStateOf {
            masterItems.filter { item ->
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
                val matchesQuery = SearchMatcher.matchesAny(
                    query,
                    item.itemCode,
                    item.description,
                    item.location,
                    item.gudang,
                    item.customer
                )
                matchesGudang && matchesLocation && matchesCustomer && matchesQuery
            }
        }
    }
    val visibleItems = remember(filtered, displayLimit) {
        if (filtered.size > displayLimit) filtered.take(displayLimit) else filtered
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = "Pilih dari Master Data",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Pilih barang atau filter berdasarkan gudang, location, dan customer.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Cari Item (pakai *), deskripsi, gudang…") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Hapus pencarian")
                        }
                    }
                },
                supportingText = if (query.contains('*')) {
                    { Text("Pencarian wildcard (*) aktif — mencocokkan karakter berurutan") }
                } else {
                    null
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("master_picker_search")
            )
            if (masterItems.isNotEmpty() &&
                (availableGudang.isNotEmpty() || availableLocations.isNotEmpty() || availableCustomers.isNotEmpty() || hasEmptyCustomer || hasActiveFilter)
            ) {
                Spacer(modifier = Modifier.height(8.dp))
                GudangLocationFilterPanel(
                    availableGudang = availableGudang,
                    availableLocations = availableLocations,
                    availableCustomers = availableCustomers,
                    hasEmptyCustomer = hasEmptyCustomer,
                    selectedGudang = selectedGudang,
                    selectedLocation = selectedLocation,
                    selectedCustomer = selectedCustomer,
                    hasActiveFilter = hasActiveFilter,
                    filteredCount = filtered.size,
                    totalCount = masterItems.size,
                    tagPrefix = "picker",
                    onSelectGudang = { newGudang ->
                        selectedGudang = newGudang
                        if (selectedLocation != null) {
                            val stillValid = masterItems.any {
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
                        query = ""
                        selectedGudang = null
                        selectedLocation = null
                        selectedCustomer = null
                    }
                )
            }
            Spacer(modifier = Modifier.height(10.dp))

            if (onAddUnlistedClick != null) {
                OutlinedButton(
                    onClick = onAddUnlistedClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("picker_add_unlisted_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlaylistAdd,
                        contentDescription = null,
                        tint = semantic.warning,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Catat Barang Temuan (Tidak di Master)")
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            if (masterItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (showSystemQty) {
                            "Master Data masih kosong. Tambahkan barang dulu di tab Master Data, atau catat sebagai barang temuan."
                        } else {
                            "Master Data masih kosong. Anda tetap bisa mencatat barang fisik sebagai Barang Temuan."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Tidak ada barang di Master Data yang cocok dengan filter tersebut.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            query = ""
                            selectedGudang = null
                            selectedLocation = null
                            selectedCustomer = null
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("picker_empty_reset_filter_button")
                    ) {
                        Text("Reset Filter")
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(visibleItems, key = { it.id }) { item ->
                        val lines = countedEntriesByMaster[item.id].orEmpty()
                        val latest = lines.maxByOrNull {
                            it.updatedAt?.toDate()?.time ?: it.countedAt?.toDate()?.time ?: 0L
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (latest != null) semantic.success.copy(alpha = 0.45f)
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
                                    val meta = listOfNotNull(
                                        item.gudang.takeIf { it.isNotBlank() },
                                        item.location.takeIf { it.isNotBlank() }
                                    ).joinToString(" • ")
                                    Text(
                                        text = if (meta.isNotBlank()) "${item.itemCode}  •  $meta" else item.itemCode,
                                        style = MonoStyle,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = item.description,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val pickerCustomer = AppConfig.normalizeCustomerForItem(item.gudang, item.location, item.customer)
                                    if (pickerCustomer.isNotBlank()) {
                                        Text(
                                            text = "Customer: $pickerCustomer",
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (showSystemQty) {
                                        Text(
                                            text = "Qty: ${QtyUtils.formatQty(item.qty)} ${item.um}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        Text(
                                            text = "U/M: ${item.um}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (latest != null) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = semantic.successContainer
                                    ) {
                                        Text(
                                            text = if (lines.size > 1) {
                                                "${lines.size} baris • Total: ${QtyUtils.formatQty(QtyUtils.roundQty(lines.sumOf { it.actualQty }))}"
                                            } else {
                                                "Akhir: ${QtyUtils.formatQty(latest.actualQty)}"
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = semantic.success,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (filtered.size > visibleItems.size) {
                        item {
                            val remaining = filtered.size - visibleItems.size
                            OutlinedButton(
                                onClick = { displayLimit += PICKER_PAGE_SIZE },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("picker_load_more_button")
                            ) {
                                Text("Tampilkan ${minOf(remaining, PICKER_PAGE_SIZE)} lagi ($remaining tersisa)")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun InfoLine(
    icon: ImageVector,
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
internal fun MiniStat(
    label: String,
    value: String,
    color: Color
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
