package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ArchivedSession
import com.example.data.AuditCategory
import com.example.data.AuditLogEntry
import com.example.data.SyncSnapshot
import com.example.data.UiState
import com.example.data.WorkspaceInfo
import com.example.ui.components.DateFormatUtils
import com.example.ui.components.TypedConfirmDialog
import com.example.ui.theme.LocalSemanticColors
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun AuditArchiveScreen(
    workspace: WorkspaceInfo,
    auditLogsState: UiState<SyncSnapshot<List<AuditLogEntry>>>,
    archivedSessionsState: UiState<SyncSnapshot<List<ArchivedSession>>>,
    onBack: () -> Unit,
    onRestoreArchive: (ArchivedSession) -> Unit,
    onPurgeArchive: (ArchivedSession) -> Unit,
    onCleanupExpired: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    var selectedSubTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<AuditCategory?>(null) }
    var pendingPurgeArchive by remember { mutableStateOf<ArchivedSession?>(null) }

    val archiveCount = (archivedSessionsState as? UiState.Success)?.data?.items?.size ?: 0
    val auditCount = (auditLogsState as? UiState.Success)?.data?.items?.size ?: 0

    Column(modifier = modifier.fillMaxSize()) {
        // Top bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("audit_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Kembali"
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Audit Log & Arsip",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = workspace.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                TabRow(selectedTabIndex = selectedSubTab) {
                    Tab(
                        selected = selectedSubTab == 0,
                        onClick = { selectedSubTab = 0 },
                        text = { Text("Log Aktivitas ($auditCount)") },
                        icon = { Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("audit_tab_logs")
                    )
                    Tab(
                        selected = selectedSubTab == 1,
                        onClick = { selectedSubTab = 1 },
                        text = { Text("Arsip 30 Hari ($archiveCount)") },
                        icon = { Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("audit_tab_archive")
                    )
                }
            }
        }

        if (selectedSubTab == 0) {
            AuditLogsTab(
                auditLogsState = auditLogsState,
                searchQuery = searchQuery,
                onSearchChange = { searchQuery = it },
                selectedCategory = selectedCategory,
                onCategoryChange = { selectedCategory = it }
            )
        } else {
            ArchivedSessionsTab(
                archivedSessionsState = archivedSessionsState,
                onRestore = onRestoreArchive,
                onRequestPurge = { pendingPurgeArchive = it },
                onCleanupExpired = onCleanupExpired
            )
        }
    }

    pendingPurgeArchive?.let { target ->
        TypedConfirmDialog(
            title = "Hapus Permanen Arsip?",
            message = "Arsip sesi \"${target.title}\" (${target.entryCount} baris) akan dihapus permanen dan tidak bisa dipulihkan lagi.",
            confirmKeyword = "HAPUS",
            confirmLabel = "Hapus Permanen",
            tagPrefix = "purge_archive",
            onDismiss = { pendingPurgeArchive = null },
            onConfirm = {
                pendingPurgeArchive = null
                onPurgeArchive(target)
            }
        )
    }
}

@Composable
private fun AuditLogsTab(
    auditLogsState: UiState<SyncSnapshot<List<AuditLogEntry>>>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    selectedCategory: AuditCategory?,
    onCategoryChange: (AuditCategory?) -> Unit
) {
    when (auditLogsState) {
        UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        is UiState.Error -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = auditLogsState.message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        is UiState.Success -> {
            val allLogs = auditLogsState.data.items
            val filtered by remember(allLogs, searchQuery, selectedCategory) {
                derivedStateOf {
                    val q = searchQuery.trim().lowercase()
                    allLogs.filter { log ->
                        val catOk = selectedCategory == null || log.parsedCategory == selectedCategory
                        val qOk = q.isEmpty() ||
                            log.action.lowercase().contains(q) ||
                            log.target.lowercase().contains(q) ||
                            log.detail.lowercase().contains(q) ||
                            log.actorEmail.lowercase().contains(q)
                        catOk && qOk
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchChange,
                        placeholder = { Text("Cari aksi, email, target, atau detail…") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchChange("") }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Hapus pencarian")
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("audit_search_input")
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
                            selected = selectedCategory == null,
                            onClick = { onCategoryChange(null) },
                            label = { Text("Semua (${allLogs.size})") }
                        )
                        AuditCategory.entries.forEach { cat ->
                            val count = allLogs.count { it.parsedCategory == cat }
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = {
                                    onCategoryChange(if (selectedCategory == cat) null else cat)
                                },
                                label = { Text("${cat.label} ($count)") }
                            )
                        }
                    }
                }

                if (filtered.isEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (allLogs.isEmpty()) {
                                    "Belum ada aktivitas Admin/Co-Admin yang tercatat."
                                } else {
                                    "Tidak ada log aktivitas yang sesuai filter."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    }
                } else {
                    items(filtered, key = { it.id }) { log ->
                        AuditLogCard(log = log)
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditLogCard(log: AuditLogEntry) {
    val semantic = LocalSemanticColors.current
    val catColor = when (log.parsedCategory) {
        AuditCategory.SESSION -> semantic.infoContainer to semantic.info
        AuditCategory.MASTER -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        AuditCategory.MEMBER -> semantic.warningContainer to semantic.warning
        AuditCategory.WORKSPACE -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        AuditCategory.BACKUP -> semantic.successContainer to semantic.success
        AuditCategory.ARCHIVE -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(shape = RoundedCornerShape(6.dp), color = catColor.first) {
                        Text(
                            text = log.parsedCategory.label.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = catColor.second,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = log.actorRoleLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = formatTimestamp(log.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = log.action.replace('_', ' '),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (log.target.isNotBlank()) {
                Text(
                    text = "Target: ${log.target}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (log.detail.isNotBlank()) {
                Text(
                    text = log.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "Oleh: ${log.actorEmail.ifBlank { "-" }}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ArchivedSessionsTab(
    archivedSessionsState: UiState<SyncSnapshot<List<ArchivedSession>>>,
    onRestore: (ArchivedSession) -> Unit,
    onRequestPurge: (ArchivedSession) -> Unit,
    onCleanupExpired: () -> Unit
) {
    val semantic = LocalSemanticColors.current
    when (archivedSessionsState) {
        UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        is UiState.Error -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = archivedSessionsState.message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        is UiState.Success -> {
            val items = archivedSessionsState.data.items
            val nowMs = System.currentTimeMillis()
            val expiredCount = items.count { archive ->
                val expMs = archive.expiresAt?.toDate()?.time ?: 0L
                expMs in 1..nowMs
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = semantic.infoContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Sesi yang diarsipkan disimpan aman selama 30 hari. Anda dapat memulihkannya kembali sebagai Draft atau menghapusnya secara permanen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = semantic.info,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (expiredCount > 0) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "$expiredCount arsip telah melewati batas simpan 30 hari.",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = onCleanupExpired,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("archive_cleanup_expired_button")
                                ) {
                                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Bersihkan")
                                }
                            }
                        }
                    }
                }

                if (items.isEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Arsip sesi kosong.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    }
                } else {
                    items(items, key = { it.id }) { archive ->
                        ArchivedSessionCard(
                            archive = archive,
                            onRestore = { onRestore(archive) },
                            onPurge = { onRequestPurge(archive) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchivedSessionCard(
    archive: ArchivedSession,
    onRestore: () -> Unit,
    onPurge: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("archive_card_${archive.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = archive.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${DateFormatUtils.isoToDisplay(archive.sessionDate)}  •  ${archive.warehouse.ifBlank { "-" }}  •  ${archive.entryCount} baris",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val expiryBadge = remember(archive.expiresAt) { computeExpiryBadge(archive.expiresAt) }
                if (expiryBadge != null) {
                    val semantic = LocalSemanticColors.current
                    val bgColor = when {
                        expiryBadge.isExpired -> MaterialTheme.colorScheme.errorContainer
                        expiryBadge.isSoon -> semantic.warningContainer
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    }
                    val fgColor = when {
                        expiryBadge.isExpired -> MaterialTheme.colorScheme.error
                        expiryBadge.isSoon -> semantic.warning
                        else -> MaterialTheme.colorScheme.onSecondaryContainer
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = bgColor,
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text(
                            text = expiryBadge.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = fgColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            Text(
                text = "Counter: ${archive.picCounter}  •  Checker: ${archive.picChecker}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Diarsipkan oleh ${archive.archivedByEmail.ifBlank { "-" }} pada ${formatTimestamp(archive.archivedAt)}  •  Batas simpan: ${formatTimestamp(archive.expiresAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onRestore,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("archive_restore_${archive.id}")
                ) {
                    Icon(Icons.Rounded.RestoreFromTrash, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pulihkan")
                }
                OutlinedButton(
                    onClick = onPurge,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("archive_purge_${archive.id}")
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Hapus Permanen")
                }
            }
        }
    }
}

private data class ExpiryBadgeInfo(
    val label: String,
    val isExpired: Boolean,
    val isSoon: Boolean
)

private fun computeExpiryBadge(expiresAt: Timestamp?): ExpiryBadgeInfo? {
    val expMs = expiresAt?.toDate()?.time ?: return null
    val diffMs = expMs - System.currentTimeMillis()
    if (diffMs <= 0L) {
        return ExpiryBadgeInfo("Kedaluwarsa", isExpired = true, isSoon = false)
    }
    val daysLeft = ((diffMs + 86_399_999L) / 86_400_000L).toInt().coerceAtLeast(1)
    return ExpiryBadgeInfo(
        label = "Sisa $daysLeft hari",
        isExpired = false,
        isSoon = daysLeft <= 7
    )
}

private fun formatTimestamp(ts: Timestamp?): String {
    if (ts == null) return "-"
    return try {
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("id", "ID")).format(ts.toDate())
    } catch (_: Exception) {
        "-"
    }
}
