package com.example.ui.screens

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AppConfig
import com.example.data.BackupAndReportHelper
import com.example.data.OpnameAggregations
import com.example.data.OpnameSession
import com.example.data.UserRole
import com.example.data.WorkspaceInfo
import com.example.ui.components.DateFormatUtils
import com.example.ui.components.TypedConfirmDialog
import com.example.ui.components.WorkspaceTitleDialog
import com.example.ui.theme.LocalSemanticColors
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ReportsSyncScreen(
    userEmail: String,
    userName: String,
    activeWorkspace: WorkspaceInfo,
    isAdmin: Boolean,
    isDefaultAdmin: Boolean = false,
    memberCount: Int,
    isOnline: Boolean,
    pendingWriteCount: Int,
    isSyncing: Boolean,
    isExporting: Boolean,
    lastSyncedLabel: String?,
    sessions: List<OpnameSession>,
    masterCount: Int,
    auditCount: Int = 0,
    archiveCount: Int = 0,
    onOpenRoleManagement: () -> Unit,
    onOpenAuditArchive: () -> Unit = {},
    onRenameWorkspace: (String) -> Unit = {},
    onSyncNow: () -> Unit,
    onExportSession: (OpnameSession) -> Unit,
    onPrintSessionBeritaAcara: (OpnameSession) -> Unit = {},
    onExportAllRecap: () -> Unit,
    onExportMasterExcel: () -> Unit = {},
    onExportBackupJson: () -> Unit = {},
    onConfirmRestoreBackupJson: (fileName: String, payload: BackupAndReportHelper.BackupRestorePayload) -> Unit = { _, _ -> },
    onDeleteAllSessions: () -> Unit = {},
    onDeleteAllMasterItems: () -> Unit = {},
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val semantic = LocalSemanticColors.current
    var showDeleteAllSessionsConfirm by remember { mutableStateOf(false) }
    var showDeleteAllMasterConfirm by remember { mutableStateOf(false) }
    var showRenameWorkspaceDialog by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<Pair<String, BackupAndReportHelper.BackupRestorePayload>?>(null) }
    var restoreErrorMsg by remember { mutableStateOf<String?>(null) }
    var isReadingBackup by remember { mutableStateOf(false) }

    val periodRows = remember(sessions) {
        OpnameAggregations.computePeriodComparison(sessions).take(10)
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isReadingBackup = true
            try {
                val (fileName, parseResult) = withContext(Dispatchers.IO) {
                    var resolvedName = "backup.json"
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) {
                                resolvedName = cursor.getString(idx)?.trim().orEmpty().ifBlank { "backup.json" }
                            }
                        }
                    }
                    val maxAllowed = BackupAndReportHelper.MAX_BACKUP_FILE_BYTES
                    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > maxAllowed) {
                                return@withContext resolvedName to Result.failure<BackupAndReportHelper.BackupRestorePayload>(
                                    IllegalArgumentException("Ukuran file backup melebihi batas maksimal ${maxAllowed / (1024 * 1024)} MB.")
                                )
                            }
                            out.write(buf, 0, read)
                        }
                        out.toByteArray()
                    } ?: return@withContext resolvedName to Result.failure<BackupAndReportHelper.BackupRestorePayload>(
                        IllegalArgumentException("File backup tidak dapat dibaca.")
                    )
                    resolvedName to BackupAndReportHelper.parseAndValidateBackupJson(bytes)
                }
                parseResult
                    .onSuccess { payload -> pendingRestore = fileName to payload }
                    .onFailure { err -> restoreErrorMsg = err.localizedMessage ?: "File backup tidak valid." }
            } catch (e: Exception) {
                restoreErrorMsg = e.localizedMessage ?: "Gagal membaca file backup."
            } finally {
                isReadingBackup = false
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = if (isAdmin) "Ekspor & Sinkron" else "Akun & Sinkron",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = if (isAdmin) {
                    "Kelola sinkronisasi offline, laporan Excel & otoritas akun"
                } else {
                    "Status sinkronisasi offline & profil akun PIC Anda"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Sync status hero card
            item {
                val (statusBg, statusFg, statusTitle, statusIcon) = when {
                    !isOnline -> Quad(
                        semantic.warningContainer,
                        semantic.warning,
                        "Sedang Mode Offline",
                        Icons.Rounded.CloudOff
                    )
                    pendingWriteCount > 0 -> Quad(
                        semantic.warningContainer,
                        semantic.warning,
                        "$pendingWriteCount Data Menunggu Sinkron",
                        Icons.Rounded.CloudUpload
                    )
                    else -> Quad(
                        semantic.successContainer,
                        semantic.success,
                        "Semua Data Tersinkronisasi",
                        Icons.Rounded.CloudDone
                    )
                }

                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = statusBg
                            ) {
                                Icon(
                                    imageVector = statusIcon,
                                    contentDescription = null,
                                    tint = statusFg,
                                    modifier = Modifier
                                        .padding(12.dp)
                                        .size(26.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = statusTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = buildString {
                                        append(if (isOnline) "Koneksi aktif" else "Tidak ada koneksi internet")
                                        if (lastSyncedLabel != null) append("  •  Terakhir sinkron $lastSyncedLabel")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Cache Offline Lokal",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (isAdmin) {
                                        "${sessions.size} Sesi  •  $masterCount Item"
                                    } else {
                                        "${sessions.size} Sesi Opname"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Button(
                            onClick = onSyncNow,
                            enabled = !isSyncing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("sync_now_button")
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Menyinkronkan…")
                            } else {
                                Icon(
                                    Icons.Rounded.Sync,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Sinkronkan Sekarang")
                            }
                        }
                    }
                }
            }

            if (isAdmin) {
                // Admin-only: Account Authority Management card
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AdminPanelSettings,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Otoritas Akun (Admin & PIC)",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Atur email staf sebagai Admin (akses penuh) atau PIC (hanya opname tanpa Qty Sistem). Terdaftar: $memberCount akun tambahan.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = onOpenRoleManagement,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("open_role_management_button")
                            ) {
                                Icon(
                                    Icons.Rounded.AdminPanelSettings,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Kelola Akun Admin & PIC")
                            }
                        }
                    }
                }

                // Admin & Co-Admin: Workspace rename & Audit/Archive cards
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Nama Workspace",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = activeWorkspace.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = { showRenameWorkspaceDialog = true },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("rename_workspace_button")
                                ) {
                                    Text("Ubah")
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Audit Log & Arsip Sesi",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "$auditCount log aktivitas  •  $archiveCount arsip (30 hari)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = onOpenAuditArchive,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("open_audit_archive_button")
                            ) {
                                Icon(
                                    Icons.Outlined.History,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Buka Log Aktivitas & Arsip")
                            }
                        }
                    }
                }

                // Admin & Co-Admin: Bulk Delete card (with typed HAPUS confirmation)
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(26.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Zona Bahaya (Admin & Co-Admin)",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = "Hapus seluruh sesi opname atau seluruh master barang sekaligus. Memerlukan konfirmasi ketik HAPUS.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { showDeleteAllSessionsConfirm = true },
                                enabled = sessions.isNotEmpty(),
                                border = BorderStroke(
                                    1.dp,
                                    if (sessions.isNotEmpty()) MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
                                    else MaterialTheme.colorScheme.outlineVariant
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("reports_delete_all_sessions_button")
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteSweep,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Hapus Semua Sesi Opname (${sessions.size})")
                            }
                            OutlinedButton(
                                onClick = { showDeleteAllMasterConfirm = true },
                                enabled = masterCount > 0,
                                border = BorderStroke(
                                    1.dp,
                                    if (masterCount > 0) MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
                                    else MaterialTheme.colorScheme.outlineVariant
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("reports_delete_all_master_button")
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteSweep,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Hapus Semua Master Barang ($masterCount)")
                            }
                        }
                    }
                }

                // Export all sessions recap card
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.TableChart,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Ekspor Rekap Semua Sesi",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Format Excel asli (.xlsx) berisi sheet rekap sesi & semua item stok aktual dengan rumus selisih.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Button(
                                onClick = onExportAllRecap,
                                enabled = !isExporting && sessions.isNotEmpty(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("export_all_recap_button")
                            ) {
                                if (isExporting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Menyiapkan File…")
                                } else {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Ekspor Rekap Excel (.xlsx)")
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onExportMasterExcel,
                                    enabled = !isExporting && masterCount > 0,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("reports_export_master_button")
                                ) {
                                    Icon(Icons.Rounded.Inventory2, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Master .xlsx", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = onExportBackupJson,
                                    enabled = !isExporting,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("reports_export_backup_json_button")
                                ) {
                                    Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Backup .json", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    try {
                                        restoreBackupLauncher.launch(
                                            arrayOf("application/json", "text/plain", "application/octet-stream")
                                        )
                                    } catch (_: Exception) {
                                        restoreErrorMsg = "Pemilih file tidak tersedia di perangkat ini."
                                    }
                                },
                                enabled = !isExporting && !isReadingBackup,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("reports_restore_backup_json_button")
                            ) {
                                if (isReadingBackup) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Memvalidasi Backup…")
                                } else {
                                    Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Restore dari Backup (.json)")
                                }
                            }
                        }
                    }
                }

                // Period-over-period accuracy comparison card
                if (periodRows.isNotEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reports_period_comparison_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.TrendingUp,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Perbandingan Akurasi Antar Periode",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Persentase item sesuai dibanding sesi sebelumnya (${periodRows.size} sesi terbaru).",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                periodRows.forEachIndexed { idx, row ->
                                    if (idx > 0) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                    }
                                    val barColor = when {
                                        row.accuracyPercent >= 95.0 -> semantic.success
                                        row.accuracyPercent >= 80.0 -> semantic.warning
                                        else -> MaterialTheme.colorScheme.error
                                    }
                                    val accFraction = (row.accuracyPercent.toFloat() / 100f).coerceIn(0f, 1f)
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = row.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${DateFormatUtils.isoToDisplay(row.sessionDate)}  •  ${row.matchedItems}/${row.totalItems} sesuai",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                text = if (row.totalItems > 0) String.format(Locale.US, "%.1f%%", row.accuracyPercent) else "-",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                color = barColor
                                            )
                                            val delta = row.accuracyDeltaPercent
                                            if (delta != null) {
                                                val isPos = delta >= 0.0
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = if (isPos) semantic.successContainer else MaterialTheme.colorScheme.errorContainer
                                                ) {
                                                    Text(
                                                        text = String.format(Locale.US, "%+.1f%%", delta),
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                        color = if (isPos) semantic.success else MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        LinearProgressIndicator(
                                            progress = { accFraction },
                                            color = barColor,
                                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Per-session exports
                item {
                    Text(
                        text = "Ekspor per Sesi Opname",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                if (sessions.isEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Belum ada sesi opname yang dapat diekspor.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(sessions, key = { it.id }) { session ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = session.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${DateFormatUtils.isoToDisplay(session.sessionDate)}  •  ${session.totalItems} item  •  ${session.picCounter}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { onPrintSessionBeritaAcara(session) },
                                        enabled = !isExporting,
                                        modifier = Modifier.testTag("reports_print_session_${session.id}")
                                    ) {
                                        Icon(
                                            Icons.Outlined.Print,
                                            contentDescription = "Cetak Berita Acara PDF",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { onExportSession(session) },
                                        enabled = !isExporting,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("reports_export_session_${session.id}")
                                    ) {
                                        Icon(
                                            Icons.Rounded.FileDownload,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Excel")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Account section (+ workspace switcher when user belongs to multiple workspaces)
            item {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(38.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = userName.ifBlank { "Pengguna Google" },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = userEmail.ifBlank { "-" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            RoleBadge(role = if (isAdmin) UserRole.ADMIN else UserRole.PIC)
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (isAdmin) {
                                    "Peran: Admin — akses penuh di ${activeWorkspace.title}."
                                } else {
                                    "Peran: PIC — stok opname di ${activeWorkspace.title} (Qty Sistem disembunyikan)."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        OutlinedButton(
                            onClick = onSignOut,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("sign_out_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Keluar dari Akun")
                        }
                    }
                }
            }
            item {
                Text(
                    text = "StokOpname v${AppConfig.APP_VERSION}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                )
            }
        }
    }

    if (isAdmin && showRenameWorkspaceDialog) {
        WorkspaceTitleDialog(
            currentTitle = activeWorkspace.title,
            onDismiss = { showRenameWorkspaceDialog = false },
            onSave = { newTitle ->
                showRenameWorkspaceDialog = false
                onRenameWorkspace(newTitle)
            }
        )
    }

    if (isAdmin && showDeleteAllSessionsConfirm) {
        TypedConfirmDialog(
            title = "Hapus Semua Sesi Opname?",
            message = "Seluruh ${sessions.size} sesi stok opname beserta semua hitungan aktual di dalamnya akan dihapus permanen.\n\nAkun pengguna (Admin/PIC) dan Master Data Barang tetap aman.",
            confirmKeyword = "HAPUS",
            confirmLabel = "Hapus Semua",
            tagPrefix = "reports_confirm_delete_all_sessions",
            onDismiss = { showDeleteAllSessionsConfirm = false },
            onConfirm = {
                showDeleteAllSessionsConfirm = false
                onDeleteAllSessions()
            }
        )
    }

    if (isAdmin && showDeleteAllMasterConfirm) {
        TypedConfirmDialog(
            title = "Hapus Semua Master Barang?",
            message = "Seluruh $masterCount item di Master Data akan dihapus permanen.\n\nAkun pengguna (Admin/PIC) dan riwayat sesi opname yang sudah diinput tetap aman.",
            confirmKeyword = "HAPUS",
            confirmLabel = "Hapus Semua",
            tagPrefix = "reports_confirm_delete_all_master",
            onDismiss = { showDeleteAllMasterConfirm = false },
            onConfirm = {
                showDeleteAllMasterConfirm = false
                onDeleteAllMasterItems()
            }
        )
    }

    pendingRestore?.let { (fileName, payload) ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Restore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("Konfirmasi Restore Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = fileName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    if (payload.workspaceTitle.isNotBlank() || payload.exportedAt.isNotBlank()) {
                        Text(
                            text = listOfNotNull(
                                payload.workspaceTitle.takeIf { it.isNotBlank() }?.let { "Workspace: $it" },
                                payload.exportedAt.takeIf { it.isNotBlank() }?.let { "Tanggal: ${it.take(19).replace('T', ' ')}" }
                            ).joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("Master Data: ${payload.masterItems.size} item", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
                            Text("Sesi Opname: ${payload.sessions.size} sesi", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
                            Text("Total Baris Hitungan: ${payload.totalEntryCount} baris", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
                        }
                    }
                    Text(
                        text = "Mode Gabung Aman: Master Data akan diperbarui/ditambahkan berdasarkan kunci Item + Gudang + Lokasi. Sesi dari backup dipulihkan sebagai sesi baru tanpa menghapus data yang sudah ada.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRestore = null
                        onConfirmRestoreBackupJson(fileName, payload)
                    },
                    modifier = Modifier.testTag("reports_confirm_restore_backup_button")
                ) {
                    Text("Mulai Restore")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRestore = null },
                    modifier = Modifier.testTag("reports_cancel_restore_backup_button")
                ) {
                    Text("Batal")
                }
            }
        )
    }

    restoreErrorMsg?.let { err ->
        AlertDialog(
            onDismissRequest = { restoreErrorMsg = null },
            title = { Text("File Backup Tidak Valid") },
            text = { Text(err) },
            confirmButton = {
                Button(onClick = { restoreErrorMsg = null }) {
                    Text("Tutup")
                }
            }
        )
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
