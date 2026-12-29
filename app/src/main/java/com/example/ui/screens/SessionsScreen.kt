package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.example.data.OpnameSession
import com.example.data.SessionSortOption
import com.example.data.SessionStatus
import com.example.data.SyncSnapshot
import com.example.data.UiState
import com.example.data.UserRole
import com.example.data.WorkspaceInfo
import com.example.ui.components.DateFormatUtils
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.MetricPillCard
import com.example.ui.components.OfflineBanner
import com.example.ui.components.SessionArchiveOrDeleteDialog
import com.example.ui.components.SyncStatusBadge
import com.example.ui.components.TypedConfirmDialog
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.theme.MonoNumericMedium

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(
    sessionsState: UiState<SyncSnapshot<List<OpnameSession>>>,
    masterItemCount: Int,
    activeWorkspace: WorkspaceInfo,
    currentUserEmail: String = "",
    isAdmin: Boolean,
    isDefaultAdmin: Boolean = false,
    isOnline: Boolean,
    pendingWriteCount: Int,
    isSyncing: Boolean,
    onOpenRoleManagement: () -> Unit,
    onOpenAuditArchive: () -> Unit = {},
    onSyncClick: () -> Unit,
    onCreateSessionClick: () -> Unit,
    onOpenMasterClick: () -> Unit,
    onSessionClick: (OpnameSession) -> Unit,
    onExportSessionClick: (OpnameSession) -> Unit,
    onArchiveSessionClick: (OpnameSession) -> Unit = {},
    onDeleteSessionClick: (OpnameSession) -> Unit = {},
    onDeleteAllSessionsClick: () -> Unit = {},
    onRetryClick: () -> Unit = {},
    hasMoreSessions: Boolean = false,
    onLoadMoreSessions: () -> Unit = {},
    onShowAllSessions: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf<SessionStatus?>(null) }
    var dateFrom by remember { mutableStateOf<String?>(null) }
    var dateTo by remember { mutableStateOf<String?>(null) }
    var sortOption by remember { mutableStateOf(SessionSortOption.DATE_DESC) }
    var showSortMenu by remember { mutableStateOf(false) }
    var pickingDateFrom by remember { mutableStateOf(false) }
    var pickingDateTo by remember { mutableStateOf(false) }
    var pendingActionSession by remember { mutableStateOf<OpnameSession?>(null) }
    var pendingPermanentDeleteSession by remember { mutableStateOf<OpnameSession?>(null) }
    var showDeleteAllConfirm by remember { mutableStateOf(false) }

    val semantic = LocalSemanticColors.current

    Column(modifier = modifier.fillMaxSize()) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "StokOpname",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    RoleBadge(role = if (isAdmin) UserRole.ADMIN else UserRole.PIC)
                }
                Text(
                    text = if (isAdmin) activeWorkspace.title else "${activeWorkspace.title} • Mode Opname",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isAdmin) {
                    IconButton(
                        onClick = onOpenAuditArchive,
                        modifier = Modifier.testTag("sessions_audit_archive_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = "Audit Log & Arsip Sesi",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onOpenRoleManagement,
                        modifier = Modifier.testTag("sessions_manage_accounts_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ManageAccounts,
                            contentDescription = "Kelola akun Admin & PIC",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                SyncStatusBadge(
                    isOnline = isOnline,
                    pendingCount = pendingWriteCount,
                    isSyncing = isSyncing,
                    onClick = onSyncClick
                )
            }
        }

        when (sessionsState) {
            UiState.Loading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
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
                            text = sessionsState.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        androidx.compose.material3.Button(
                            onClick = onRetryClick,
                            modifier = Modifier.testTag("sessions_retry_button")
                        ) {
                            Text("Coba Lagi")
                        }
                    }
                }
            }

            is UiState.Success -> {
                val allSessions = sessionsState.data.items
                val pendingIds = sessionsState.data.pendingDocIds
                val filteredSessions by remember(allSessions, searchQuery, statusFilter, dateFrom, dateTo, sortOption) {
                    derivedStateOf {
                        val q = searchQuery.trim().lowercase()
                        val matching = allSessions.filter { s ->
                            val matchesStatus = statusFilter == null || s.parsedStatus == statusFilter
                            val matchesFrom = dateFrom == null || s.sessionDate >= dateFrom!!
                            val matchesTo = dateTo == null || s.sessionDate <= dateTo!!
                            val matchesQuery = q.isEmpty() ||
                                s.title.lowercase().contains(q) ||
                                s.picCounter.lowercase().contains(q) ||
                                s.picChecker.lowercase().contains(q) ||
                                s.warehouse.lowercase().contains(q) ||
                                s.sessionDate.contains(q)
                            matchesStatus && matchesFrom && matchesTo && matchesQuery
                        }
                        when (sortOption) {
                            SessionSortOption.DATE_DESC -> matching.sortedWith(
                                compareByDescending<OpnameSession> { it.sessionDate }
                                    .thenByDescending { it.createdAt?.seconds ?: 0L }
                            )
                            SessionSortOption.DATE_ASC -> matching.sortedWith(
                                compareBy<OpnameSession> { it.sessionDate }
                                    .thenBy { it.createdAt?.seconds ?: 0L }
                            )
                            SessionSortOption.CREATED_DESC -> matching.sortedByDescending { it.createdAt?.seconds ?: 0L }
                            SessionSortOption.CREATED_ASC -> matching.sortedBy { it.createdAt?.seconds ?: 0L }
                            SessionSortOption.TITLE_ASC -> matching.sortedBy { it.title.lowercase() }
                            SessionSortOption.VARIANCE_DESC -> matching.sortedWith(
                                compareByDescending<OpnameSession> { it.varianceItems }
                                    .thenByDescending { it.sessionDate }
                            )
                        }
                    }
                }
                val hasActiveFilter = searchQuery.isNotBlank() || statusFilter != null ||
                    dateFrom != null || dateTo != null || sortOption != SessionSortOption.DATE_DESC

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!isOnline) {
                        item {
                            OfflineBanner(
                                pendingCount = pendingWriteCount,
                                onSyncClick = onSyncClick
                            )
                        }
                    }

                    // Summary KPI strip
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MetricPillCard(
                                label = "Total Sesi",
                                value = allSessions.size.toString(),
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            if (isAdmin) {
                                MetricPillCard(
                                    label = "Master Item",
                                    value = masterItemCount.toString(),
                                    accentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                MetricPillCard(
                                    label = "Sesi Aktif",
                                    value = allSessions.count { it.parsedStatus == SessionStatus.DRAFT }.toString(),
                                    accentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            MetricPillCard(
                                label = "Antre Sinkron",
                                value = pendingWriteCount.toString(),
                                accentColor = if (pendingWriteCount > 0) semantic.warning else semantic.success,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (allSessions.isNotEmpty()) {
                        item {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Cari judul, PIC, gudang, atau tanggal…") },
                                singleLine = true,
                                leadingIcon = {
                                    Icon(Icons.Rounded.Search, contentDescription = null)
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Hapus pencarian")
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("sessions_search_input")
                            )
                        }

                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = statusFilter == null,
                                    onClick = { statusFilter = null },
                                    label = { Text("Semua (${allSessions.size})") }
                                )
                                FilterChip(
                                    selected = statusFilter == SessionStatus.DRAFT,
                                    onClick = {
                                        statusFilter = if (statusFilter == SessionStatus.DRAFT) null else SessionStatus.DRAFT
                                    },
                                    label = {
                                        val c = allSessions.count { it.parsedStatus == SessionStatus.DRAFT }
                                        Text("Draft ($c)")
                                    }
                                )
                                FilterChip(
                                    selected = statusFilter == SessionStatus.SELESAI,
                                    onClick = {
                                        statusFilter = if (statusFilter == SessionStatus.SELESAI) null else SessionStatus.SELESAI
                                    },
                                    label = {
                                        val c = allSessions.count { it.parsedStatus == SessionStatus.SELESAI }
                                        Text("Selesai ($c)")
                                    }
                                )
                            }
                        }

                        // Date range & sort bar
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = dateFrom != null,
                                    onClick = { pickingDateFrom = true },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.CalendarToday,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = {
                                        Text(dateFrom?.let { "Dari: ${DateFormatUtils.isoToDisplay(it)}" } ?: "Dari Tgl")
                                    },
                                    modifier = Modifier.testTag("sessions_date_from_chip")
                                )
                                FilterChip(
                                    selected = dateTo != null,
                                    onClick = { pickingDateTo = true },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.CalendarToday,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = {
                                        Text(dateTo?.let { "Sampai: ${DateFormatUtils.isoToDisplay(it)}" } ?: "Sampai Tgl")
                                    },
                                    modifier = Modifier.testTag("sessions_date_to_chip")
                                )
                                Box {
                                    FilterChip(
                                        selected = sortOption != SessionSortOption.DATE_DESC,
                                        onClick = { showSortMenu = true },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Rounded.Sort,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        label = { Text(sortOption.label) },
                                        modifier = Modifier.testTag("sessions_sort_chip")
                                    )
                                    DropdownMenu(
                                        expanded = showSortMenu,
                                        onDismissRequest = { showSortMenu = false }
                                    ) {
                                        SessionSortOption.entries.forEach { opt ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = opt.label,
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
                                if (hasActiveFilter) {
                                    TextButton(
                                        onClick = {
                                            searchQuery = ""
                                            statusFilter = null
                                            dateFrom = null
                                            dateTo = null
                                            sortOption = SessionSortOption.DATE_DESC
                                        },
                                        modifier = Modifier.testTag("sessions_reset_filters_button")
                                    ) {
                                        Text("Reset")
                                    }
                                }
                            }
                        }

                        if (isAdmin) {
                            item {
                                OutlinedButton(
                                    onClick = { showDeleteAllConfirm = true },
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("sessions_delete_all_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteSweep,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Hapus Semua Sesi (${allSessions.size})")
                                }
                            }
                        }
                    }

                    if (allSessions.isEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(6.dp))
                            EmptyStatePanel(
                                title = "Belum Ada Sesi Opname",
                                subtitle = if (isAdmin) {
                                    "Buat sesi baru dengan tanggal, PIC Counter, dan PIC Checker untuk mulai mencatat stok aktual."
                                } else {
                                    "Tambahkan sesi opname baru lalu pilih atau scan item dari Master Barang untuk mengisi Qty Aktual."
                                },
                                primaryLabel = "Buat Sesi Opname Pertama",
                                onPrimaryClick = onCreateSessionClick,
                                secondaryLabel = if (isAdmin && masterItemCount == 0) "Siapkan Master Data Barang" else null,
                                onSecondaryClick = if (isAdmin && masterItemCount == 0) onOpenMasterClick else null
                            )
                        }
                    } else if (filteredSessions.isEmpty()) {
                        item {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Tidak ada sesi yang sesuai dengan pencarian atau filter.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(20.dp)
                                )
                            }
                        }
                    } else {
                        items(filteredSessions, key = { it.id }) { session ->
                            SessionCard(
                                session = session,
                                isCreator = session.isCreatedBy(currentUserEmail),
                                isAdmin = isAdmin,
                                isDefaultAdmin = isDefaultAdmin,
                                isPendingSync = pendingIds.contains(session.id),
                                onClick = { onSessionClick(session) },
                                onExportClick = { onExportSessionClick(session) },
                                onDeleteClick = { pendingActionSession = session }
                            )
                        }
                        if (hasMoreSessions) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp, bottom = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = onLoadMoreSessions,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("sessions_load_more_button")
                                    ) {
                                        Text("Muat +50")
                                    }
                                    TextButton(
                                        onClick = onShowAllSessions,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("sessions_show_all_button")
                                    ) {
                                        Text("Tampilkan Semua")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickingDateFrom) {
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { pickingDateFrom = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { dateFrom = DateFormatUtils.formatMillisToIso(it) }
                    pickingDateFrom = false
                }) { Text("Pilih") }
            },
            dismissButton = {
                Row {
                    if (dateFrom != null) {
                        TextButton(onClick = { dateFrom = null; pickingDateFrom = false }) { Text("Hapus") }
                    }
                    TextButton(onClick = { pickingDateFrom = false }) { Text("Batal") }
                }
            }
        ) { DatePicker(state = state) }
    }

    if (pickingDateTo) {
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { pickingDateTo = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { dateTo = DateFormatUtils.formatMillisToIso(it) }
                    pickingDateTo = false
                }) { Text("Pilih") }
            },
            dismissButton = {
                Row {
                    if (dateTo != null) {
                        TextButton(onClick = { dateTo = null; pickingDateTo = false }) { Text("Hapus") }
                    }
                    TextButton(onClick = { pickingDateTo = false }) { Text("Batal") }
                }
            }
        ) { DatePicker(state = state) }
    }

    if (isAdmin) {
        pendingActionSession?.let { target ->
            SessionArchiveOrDeleteDialog(
                session = target,
                onDismiss = { pendingActionSession = null },
                onArchive = {
                    pendingActionSession = null
                    onArchiveSessionClick(target)
                },
                onDeletePermanently = {
                    pendingActionSession = null
                    pendingPermanentDeleteSession = target
                }
            )
        }

        pendingPermanentDeleteSession?.let { target ->
            TypedConfirmDialog(
                title = "Hapus Permanen Sesi?",
                message = "Sesi \"${target.title}\" beserta seluruh ${target.totalItems} item unik di dalamnya akan dihapus permanen tanpa masuk arsip.\n\nAkun pengguna (Admin/PIC) dan Master Data tetap aman.",
                confirmKeyword = "HAPUS",
                confirmLabel = "Hapus Permanen",
                tagPrefix = "confirm_delete_session",
                onDismiss = { pendingPermanentDeleteSession = null },
                onConfirm = {
                    pendingPermanentDeleteSession = null
                    onDeleteSessionClick(target)
                }
            )
        }

        if (showDeleteAllConfirm) {
            val sessionCount = (sessionsState as? UiState.Success)?.data?.items?.size ?: 0
            TypedConfirmDialog(
                title = "Hapus Semua Sesi Opname?",
                message = "Seluruh $sessionCount sesi stok opname beserta semua data hitungan aktual di dalamnya akan dihapus permanen (Admin Utama & Co-Admin).\n\nAkun pengguna (Admin/PIC) dan Master Data Barang tetap aman.",
                confirmKeyword = "HAPUS",
                confirmLabel = "Hapus Semua",
                tagPrefix = "confirm_delete_all_sessions",
                onDismiss = { showDeleteAllConfirm = false },
                onConfirm = {
                    showDeleteAllConfirm = false
                    onDeleteAllSessionsClick()
                }
            )
        }
    }
}

@Composable
private fun SessionCard(
    session: OpnameSession,
    isCreator: Boolean,
    isAdmin: Boolean,
    isDefaultAdmin: Boolean,
    isPendingSync: Boolean,
    onClick: () -> Unit,
    onExportClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val semantic = LocalSemanticColors.current
    val isDone = session.parsedStatus == SessionStatus.SELESAI

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("session_card_${session.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isDone) semantic.successContainer else semantic.infoContainer
                        ) {
                            Text(
                                text = session.parsedStatus.label.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (isDone) semantic.success else semantic.info,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        if (!isCreator) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = semantic.warningContainer
                            ) {
                                Text(
                                    text = if (session.isCreatedByPic) "PIC • HANYA LIHAT" else "HANYA LIHAT",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = semantic.warning,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        } else if (session.isCreatedByPic) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = semantic.warningContainer
                            ) {
                                Text(
                                    text = "PIC",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = semantic.warning,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (isPendingSync) {
                            Icon(
                                imageVector = Icons.Rounded.CloudUpload,
                                contentDescription = "Menunggu sinkronisasi",
                                tint = semantic.warning,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.CalendarToday,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = DateFormatUtils.isoToDisplay(session.sessionDate),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        text = session.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isAdmin) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onExportClick,
                            modifier = Modifier.testTag("session_export_button_${session.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileDownload,
                                contentDescription = "Ekspor Excel",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (isAdmin) {
                            IconButton(
                                onClick = onDeleteClick,
                                modifier = Modifier.testTag("session_delete_button_${session.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Arsipkan atau hapus sesi opname",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            // Metadata PIC Counter / PIC Checker / Gudang
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetaChip(
                    icon = Icons.Outlined.Person,
                    label = "Counter: ${session.picCounter}",
                    modifier = Modifier.weight(1f)
                )
                MetaChip(
                    icon = Icons.Outlined.FactCheck,
                    label = "Checker: ${session.picChecker}",
                    modifier = Modifier.weight(1f)
                )
            }
            if (session.warehouse.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = session.warehouse,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Summary counters row
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isAdmin) {
                        CountSummaryItem("Item", session.totalItems.toString(), MaterialTheme.colorScheme.onSurface)
                        CountSummaryItem("Sesuai", session.matchedItems.toString(), semantic.success)
                        CountSummaryItem(
                            "Selisih",
                            session.varianceItems.toString(),
                            if (session.varianceItems > 0) semantic.warning else semantic.success
                        )
                    } else {
                        Text(
                            text = "Item Dihitung",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${session.totalItems} item",
                            style = MonoNumericMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CountSummaryItem(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MonoNumericMedium,
            color = valueColor
        )
    }
}
