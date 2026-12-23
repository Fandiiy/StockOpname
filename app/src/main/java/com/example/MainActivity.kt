package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.signOut
import com.example.data.ExcelExporter
import com.example.data.NetworkMonitor
import com.example.data.StockRepository
import com.example.data.UiState
import com.example.ui.StokOpnameViewModel
import com.example.ui.components.SessionFormDialog
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.MasterDataScreen
import com.example.ui.screens.ReportsSyncScreen
import com.example.ui.screens.SessionDetailScreen
import com.example.ui.screens.SessionsScreen
import com.example.ui.theme.StokOpnameTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            StokOpnameTheme {
                AppContent()
            }
        }
    }
}

private enum class AppTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    OPNAME(R.string.nav_opname, Icons.Rounded.FactCheck, Icons.Outlined.FactCheck),
    MASTER(R.string.nav_master, Icons.Rounded.Inventory2, Icons.Outlined.Inventory2),
    REPORTS(R.string.nav_reports, Icons.Rounded.Assessment, Icons.Outlined.Assessment)
}

@Composable
private fun AppContent() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            StokOpnameShell(
                currentUserId = user.uid,
                userEmail = user.email.orEmpty(),
                userName = user.displayName.orEmpty()
            )
        }
    }
}

@Composable
private fun StokOpnameShell(
    currentUserId: String,
    userEmail: String,
    userName: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: StokOpnameViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                StokOpnameViewModel(
                    repository = StockRepository(app),
                    networkMonitor = NetworkMonitor(app),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val masterItemsState by viewModel.masterItemsState.collectAsStateWithLifecycle()
    val sessionsState by viewModel.sessionsState.collectAsStateWithLifecycle()
    val entriesState by viewModel.entriesState.collectAsStateWithLifecycle()
    val selectedSessionId by viewModel.selectedSessionId.collectAsStateWithLifecycle()
    val pendingWriteCount by viewModel.pendingWriteCount.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val isExporting by viewModel.isExporting.collectAsStateWithLifecycle()
    val lastSyncedLabel by viewModel.lastSyncedLabel.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    var currentTab by remember { mutableStateOf(AppTab.OPNAME) }
    var showCreateSessionDialog by remember { mutableStateOf(false) }
    var showAddMasterDialog by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }

    val saveDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExcelExporter.XLSX_MIME)
    ) { uri ->
        val export = pendingExport
        pendingExport = null
        if (uri != null && export != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(export.second)
                }
                viewModel.emitMessage("Laporan Excel tersimpan: ${export.first}")
            } catch (e: Exception) {
                viewModel.emitMessage("Gagal menyimpan file: ${e.localizedMessage ?: "error"}")
            }
        }
    }

    val allMasterItems = (masterItemsState as? UiState.Success)?.data?.items.orEmpty()
    val allSessions = (sessionsState as? UiState.Success)?.data?.items.orEmpty()
    val activeSession = remember(allSessions, selectedSessionId) {
        allSessions.firstOrNull { it.id == selectedSessionId }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail && activeSession == null) {
                    NavigationBar {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (activeSession == null) {
                    when (currentTab) {
                        AppTab.OPNAME -> {
                            ExtendedFloatingActionButton(
                                onClick = { showCreateSessionDialog = true },
                                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                                text = { Text(stringResource(R.string.add_session)) },
                                modifier = Modifier.testTag("fab_new_session")
                            )
                        }

                        AppTab.MASTER -> {
                            ExtendedFloatingActionButton(
                                onClick = { showAddMasterDialog = true },
                                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                                text = { Text(stringResource(R.string.add_master_item)) },
                                modifier = Modifier.testTag("fab_new_master")
                            )
                        }

                        AppTab.REPORTS -> Unit
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && activeSession == null) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) }
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val contentMod = Modifier
                        .widthIn(max = 840.dp)
                        .fillMaxSize()

                    if (activeSession != null) {
                        SessionDetailScreen(
                            session = activeSession,
                            entriesState = entriesState,
                            masterItems = allMasterItems,
                            isOnline = isOnline,
                            pendingWriteCount = pendingWriteCount,
                            onSyncClick = { viewModel.syncNow() },
                            onBack = { viewModel.selectSession(null) },
                            onExportExcel = {
                                viewModel.exportSessionWorkbook(activeSession) { fileName, bytes ->
                                    pendingExport = fileName to bytes
                                }
                            },
                            onUpdateSession = { draft -> viewModel.updateSessionMetadata(draft) },
                            onToggleStatus = { viewModel.toggleSessionStatus(activeSession) },
                            onDeleteSession = { viewModel.deleteSession(activeSession) },
                            onRecordMasterItem = { master, qty, note, silent ->
                                viewModel.recordMasterItemCount(
                                    sessionId = activeSession.id,
                                    masterItem = master,
                                    actualStock = qty,
                                    note = note,
                                    silent = silent
                                )
                            },
                            onAdjustEntry = { entry, qty, note ->
                                viewModel.adjustEntryStock(activeSession.id, entry, qty, note)
                            },
                            onDeleteEntry = { entry ->
                                viewModel.deleteEntry(activeSession.id, entry)
                            },
                            onSaveNewMasterItem = { draft, onCreated ->
                                viewModel.saveMasterItem(draft) { newId ->
                                    val created = com.example.data.MasterItem(
                                        id = newId,
                                        sku = draft.sku,
                                        barcode = draft.barcode,
                                        name = draft.name,
                                        category = draft.category,
                                        unit = draft.unit,
                                        location = draft.location,
                                        systemStock = draft.systemStock
                                    )
                                    onCreated(created)
                                }
                            },
                            findMasterByCode = { viewModel.findMasterByCode(it) },
                            modifier = contentMod
                        )
                    } else {
                        when (currentTab) {
                            AppTab.OPNAME -> {
                                SessionsScreen(
                                    sessionsState = sessionsState,
                                    masterItemCount = allMasterItems.size,
                                    isOnline = isOnline,
                                    pendingWriteCount = pendingWriteCount,
                                    isSyncing = isSyncing,
                                    onSyncClick = { viewModel.syncNow() },
                                    onCreateSessionClick = { showCreateSessionDialog = true },
                                    onOpenMasterClick = { currentTab = AppTab.MASTER },
                                    onSessionClick = { session ->
                                        viewModel.selectSession(session.id)
                                    },
                                    onExportSessionClick = { session ->
                                        viewModel.exportSessionWorkbook(session) { fileName, bytes ->
                                            pendingExport = fileName to bytes
                                        }
                                    },
                                    modifier = contentMod
                                )
                            }

                            AppTab.MASTER -> {
                                MasterDataScreen(
                                    masterItemsState = masterItemsState,
                                    isOnline = isOnline,
                                    pendingWriteCount = pendingWriteCount,
                                    isSyncing = isSyncing,
                                    onSyncClick = { viewModel.syncNow() },
                                    onSaveMasterItem = { viewModel.saveMasterItem(it) },
                                    onDeleteMasterItem = { viewModel.deleteMasterItem(it) },
                                    onImportCsv = { viewModel.importMasterCsv(it) },
                                    onMessage = { viewModel.emitMessage(it) },
                                    showAddDialogExternal = showAddMasterDialog,
                                    onDismissAddDialogExternal = { showAddMasterDialog = false },
                                    modifier = contentMod
                                )
                            }

                            AppTab.REPORTS -> {
                                ReportsSyncScreen(
                                    userEmail = userEmail,
                                    userName = userName,
                                    isOnline = isOnline,
                                    pendingWriteCount = pendingWriteCount,
                                    isSyncing = isSyncing,
                                    isExporting = isExporting,
                                    lastSyncedLabel = lastSyncedLabel,
                                    sessions = allSessions,
                                    masterCount = allMasterItems.size,
                                    onSyncNow = { viewModel.syncNow() },
                                    onExportSession = { session ->
                                        viewModel.exportSessionWorkbook(session) { fileName, bytes ->
                                            pendingExport = fileName to bytes
                                        }
                                    },
                                    onExportAllRecap = {
                                        viewModel.exportAllSessionsRecap { fileName, bytes ->
                                            pendingExport = fileName to bytes
                                        }
                                    },
                                    onSignOut = {
                                        viewModel.selectSession(null)
                                        signOut(credentialManager, scope)
                                    },
                                    modifier = contentMod
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateSessionDialog) {
        SessionFormDialog(
            onDismiss = { showCreateSessionDialog = false },
            onSave = { draft ->
                showCreateSessionDialog = false
                viewModel.createSession(draft)
            }
        )
    }

    // Export options dialog (Save to Device via SAF OR Share via FileProvider)
    pendingExport?.let { (fileName, bytes) ->
        AlertDialog(
            onDismissRequest = { pendingExport = null },
            title = { Text("Laporan Excel Siap") },
            text = {
                Text("File \"$fileName\" (${bytes.size / 1024 + 1} KB) siap disimpan ke perangkat atau dibagikan ke WhatsApp / Email / Drive.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        try {
                            val tempFile = ExcelExporter.saveTempWorkbook(context, fileName, bytes)
                            val shareIntent = ExcelExporter.createShareIntent(context, tempFile)
                            context.startActivity(
                                android.content.Intent.createChooser(shareIntent, "Bagikan Laporan Excel")
                            )
                        } catch (e: Exception) {
                            viewModel.emitMessage("Gagal membagikan file: ${e.localizedMessage ?: "error"}")
                        } finally {
                            pendingExport = null
                        }
                    },
                    modifier = Modifier.testTag("export_share_button")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null)
                    Text("  Bagikan")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { saveDocumentLauncher.launch(fileName) },
                    modifier = Modifier.testTag("export_save_button")
                ) {
                    Icon(Icons.Rounded.FileDownload, contentDescription = null)
                    Text("  Simpan")
                }
            }
        )
    }
}
