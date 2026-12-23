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
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.data.SessionStatus
import com.example.data.SyncSnapshot
import com.example.data.UiState
import com.example.ui.components.DateFormatUtils
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.MetricPillCard
import com.example.ui.components.OfflineBanner
import com.example.ui.components.SyncStatusBadge
import com.example.ui.theme.LocalSemanticColors
import com.example.ui.theme.MonoNumericMedium

@Composable
fun SessionsScreen(
    sessionsState: UiState<SyncSnapshot<List<OpnameSession>>>,
    masterItemCount: Int,
    isOnline: Boolean,
    pendingWriteCount: Int,
    isSyncing: Boolean,
    onSyncClick: () -> Unit,
    onCreateSessionClick: () -> Unit,
    onOpenMasterClick: () -> Unit,
    onSessionClick: (OpnameSession) -> Unit,
    onExportSessionClick: (OpnameSession) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf<SessionStatus?>(null) }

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
                Text(
                    text = "StokOpname",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Sesi input stok aktual gudang",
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
                    Text(
                        text = sessionsState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            is UiState.Success -> {
                val allSessions = sessionsState.data.items
                val pendingIds = sessionsState.data.pendingDocIds
                val filteredSessions by remember(allSessions, searchQuery, statusFilter) {
                    derivedStateOf {
                        val q = searchQuery.trim().lowercase()
                        allSessions.filter { s ->
                            val matchesStatus = statusFilter == null || s.parsedStatus == statusFilter
                            val matchesQuery = q.isEmpty() ||
                                s.title.lowercase().contains(q) ||
                                s.picCounter.lowercase().contains(q) ||
                                s.picChecker.lowercase().contains(q) ||
                                s.warehouse.lowercase().contains(q) ||
                                s.sessionDate.contains(q)
                            matchesStatus && matchesQuery
                        }
                    }
                }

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
                            MetricPillCard(
                                label = "Master SKU",
                                value = masterItemCount.toString(),
                                accentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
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
                    }

                    if (allSessions.isEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(6.dp))
                            EmptyStatePanel(
                                title = "Belum Ada Sesi Opname",
                                subtitle = "Buat sesi baru dengan tanggal, PIC Counter, dan PIC Checker untuk mulai mencatat stok aktual.",
                                primaryLabel = "Buat Sesi Opname Pertama",
                                onPrimaryClick = onCreateSessionClick,
                                secondaryLabel = if (masterItemCount == 0) "Siapkan Master Data Barang" else null,
                                onSecondaryClick = if (masterItemCount == 0) onOpenMasterClick else null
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
                                isPendingSync = pendingIds.contains(session.id),
                                onClick = { onSessionClick(session) },
                                onExportClick = { onExportSessionClick(session) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionCard(
    session: OpnameSession,
    isPendingSync: Boolean,
    onClick: () -> Unit,
    onExportClick: () -> Unit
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
                    CountSummaryItem("Item", session.totalItems.toString(), MaterialTheme.colorScheme.onSurface)
                    CountSummaryItem("Sesuai", session.matchedItems.toString(), semantic.success)
                    CountSummaryItem(
                        "Selisih",
                        session.varianceItems.toString(),
                        if (session.varianceItems > 0) semantic.warning else semantic.success
                    )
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
