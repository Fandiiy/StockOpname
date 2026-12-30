package com.example

import android.content.Context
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
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.signOut
import com.example.data.AppConfig
import com.example.data.BackupAndReportHelper
import com.example.data.ExcelExporter
import com.example.data.ExportCacheCleaner
import com.example.data.NetworkMonitor
import com.example.data.StockRepository
import com.example.data.UiState
import com.example.data.WorkspaceAccessState
import com.example.ui.StokOpnameViewModel
import com.example.ui.components.OperationProgressDialog
import com.example.ui.components.SessionFormDialog
import com.example.ui.screens.AuditArchiveScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CheckingAccessScreen
import com.example.ui.screens.MasterDataScreen
import com.example.ui.screens.ReportsSyncScreen
import com.example.ui.screens.RoleManagementScreen
import com.example.ui.screens.SessionDetailScreen
import com.example.ui.screens.SessionsScreen
import com.example.ui.theme.StokOpnameTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

private data class PendingExport(
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray
)

@Composable
private fun AppContent() {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val appScope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val prefs = remember(appContext) {
        appContext.getSharedPreferences("stokopname_prefs", Context.MODE_PRIVATE)
    }
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var isAuthStateResolved by remember { mutableStateOf(Firebase.auth.currentUser != null) }
    var isVerifyingLoginGate by remember { mutableStateOf(false) }
    var isCredentialFlowActive by remember { mutableStateOf(false) }
    var skipAutoSignIn by remember {
        mutableStateOf(prefs.getBoolean("explicitly_signed_out", false))
    }
    var authBlockedMessage by remember { mutableStateOf<String?>(null) }
    var loginSessionNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            ExportCacheCleaner.pruneOldExports(appContext)
        }
    }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            val nextUser = auth.currentUser
            isAuthStateResolved = true
            if (nextUser == null || (!isVerifyingLoginGate && !isCredentialFlowActive)) {
                currentUser = nextUser
            }
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (!isAuthStateResolved) {
        CheckingAccessScreen()
    } else if (user == null || isVerifyingLoginGate) {
        AuthScreen(
            initialErrorMessage = authBlockedMessage,
            skipAutoSignIn = skipAutoSignIn,
            authScope = appScope,
            onClearExternalError = { authBlockedMessage = null },
            onVerifyingChanged = { verifying ->
                isVerifyingLoginGate = verifying
            },
            onCredentialFlowChanged = { active ->
                isCredentialFlowActive = active
            },
            onAuthSuccess = {
                prefs.edit().putBoolean("explicitly_signed_out", false).apply()
                skipAutoSignIn = false
                authBlockedMessage = null
                isCredentialFlowActive = false
                isVerifyingLoginGate = false
                loginSessionNonce++
                currentUser = Firebase.auth.currentUser
            }
        )
    } else {
        key(user.uid, loginSessionNonce) {
            StokOpnameShell(
                currentUserId = user.uid,
                sessionNonce = loginSessionNonce,
                userEmail = user.email.orEmpty(),
                userName = user.displayName.orEmpty(),
                onRequestSignOut = {
                    prefs.edit().putBoolean("explicitly_signed_out", true).apply()
                    skipAutoSignIn = true
                    authBlockedMessage = null
                    isVerifyingLoginGate = false
                    isCredentialFlowActive = false
                    signOut(credentialManager, appScope) {
                        loginSessionNonce++
                        currentUser = null
                    }
                },
                onForceSignOutWithMessage = { msg ->
                    prefs.edit().putBoolean("explicitly_signed_out", true).apply()
                    skipAutoSignIn = true
                    authBlockedMessage = msg
                    isVerifyingLoginGate = false
                    isCredentialFlowActive = false
                    signOut(credentialManager, appScope) {
                        loginSessionNonce++
                        currentUser = null
                    }
                }
            )
        }
    }
}

@Composable
private fun StokOpnameShell(
    currentUserId: String,
    sessionNonce: Int,
    userEmail: String,
    userName: String,
    onRequestSignOut: () -> Unit,
    onForceSignOutWithMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val sessionViewModelStore = remember(currentUserId, sessionNonce) { ViewModelStore() }
    DisposableEffect(sessionViewModelStore) {
        onDispose { sessionViewModelStore.clear() }
    }
    val sessionOwner = remember(sessionViewModelStore) {
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = sessionViewModelStore
        }
    }

    val appContext = context.applicationContext
    val viewModel: StokOpnameViewModel = viewModel(
        viewModelStoreOwner = sessionOwner,
        key = "${currentUserId}_$sessionNonce",
        factory = viewModelFactory {
            initializer {
                val prefs = appContext.getSharedPreferences("stokopname_prefs", Context.MODE_PRIVATE)
                StokOpnameViewModel(
                    repository = StockRepository(appContext),
                    networkMonitor = NetworkMonitor(appContext),
                    prefs = prefs,
                    currentUserId = currentUserId,
                    currentUserEmail = userEmail,
                    currentUserName = userName
                )
            }
        }
    )

    val accessState by viewModel.accessState.collectAsStateWithLifecycle()

    when (val access = accessState) {
        WorkspaceAccessState.Checking -> {
            CheckingAccessScreen()
            return
        }

        is WorkspaceAccessState.Unauthorized -> {
            CheckingAccessScreen()
            LaunchedEffect(currentUserId, sessionNonce, access.email) {
                val msg = "Akun ${access.email.ifBlank { userEmail }} belum didaftarkan atau aksesnya telah dicabut oleh Admin. Hubungi Admin Utama (${AppConfig.DEFAULT_ADMIN_EMAIL}) untuk mendaftarkan email Anda."
                onForceSignOutWithMessage(msg)
            }
            return
        }

        is WorkspaceAccessState.Authorized -> {
            val activeWorkspace = access.workspace
            val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
            val isAdmin by viewModel.isAdmin.collectAsStateWithLifecycle()
            val membersState by viewModel.membersState.collectAsStateWithLifecycle()
            val auditLogsState by viewModel.auditLogsState.collectAsStateWithLifecycle()
            val archivedSessionsState by viewModel.archivedSessionsState.collectAsStateWithLifecycle()
            val masterItemsState by viewModel.masterItemsState.collectAsStateWithLifecycle()
            val sessionsState by viewModel.sessionsState.collectAsStateWithLifecycle()
            val sessionLimit by viewModel.sessionLimit.collectAsStateWithLifecycle()
            val entriesState by viewModel.entriesState.collectAsStateWithLifecycle()
            val selectedSessionId by viewModel.selectedSessionId.collectAsStateWithLifecycle()
            val pendingWriteCount by viewModel.pendingWriteCount.collectAsStateWithLifecycle()
            val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
            val isExporting by viewModel.isExporting.collectAsStateWithLifecycle()
            val operationProgress by viewModel.operationProgress.collectAsStateWithLifecycle()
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
            var showRoleManagement by remember { mutableStateOf(false) }
            var showAuditArchive by remember { mutableStateOf(false) }
            var isMasterScannerOpen by remember { mutableStateOf(false) }
            var pendingExport by remember { mutableStateOf<PendingExport?>(null) }

            // Immediately eject PIC from Admin-only tabs/screens if role changes live.
            LaunchedEffect(isAdmin) {
                if (!isAdmin) {
                    if (currentTab == AppTab.MASTER) currentTab = AppTab.OPNAME
                    showRoleManagement = false
                    showAuditArchive = false
                    showAddMasterDialog = false
                    isMasterScannerOpen = false
                }
            }

            val visibleTabs = remember(isAdmin) {
                if (isAdmin) AppTab.entries else listOf(AppTab.OPNAME, AppTab.REPORTS)
            }

            fun writeExportToUri(uri: android.net.Uri?, export: PendingExport?) {
                if (uri != null && export != null) {
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                context.contentResolver.openOutputStream(uri)?.use { stream ->
                                    stream.write(export.bytes)
                                }
                            }
                            val label = if (export.mimeType == ExcelExporter.JSON_MIME) {
                                "Backup JSON tersimpan"
                            } else {
                                "Laporan Excel tersimpan"
                            }
                            viewModel.emitMessage("$label: ${export.fileName}")
                        } catch (e: Exception) {
                            viewModel.emitMessage("Gagal menyimpan file: ${e.localizedMessage ?: "error"}")
                        }
                    }
                }
            }

            val saveDocumentLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument(ExcelExporter.XLSX_MIME)
            ) { uri ->
                val export = pendingExport
                pendingExport = null
                writeExportToUri(uri, export)
            }

            val saveJsonLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument(ExcelExporter.JSON_MIME)
            ) { uri ->
                val export = pendingExport
                pendingExport = null
                writeExportToUri(uri, export)
            }

            val allMasterItems = (masterItemsState as? UiState.Success)?.data?.items.orEmpty()
            val allSessions = (sessionsState as? UiState.Success)?.data?.items.orEmpty()
            val memberCount = (membersState as? UiState.Success)?.data?.items
                ?.count { !AppConfig.isDefaultAdminEmail(it.email) } ?: 0
            val auditCount = (auditLogsState as? UiState.Success)?.data?.items?.size ?: 0
            val archiveCount = (archivedSessionsState as? UiState.Success)?.data?.items?.size ?: 0
            val activeSession = remember(allSessions, selectedSessionId) {
                allSessions.firstOrNull { it.id == selectedSessionId }
            }
            val inSubScreen = activeSession != null ||
                (showRoleManagement && isAdmin) ||
                (showAuditArchive && isAdmin) ||
                (currentTab == AppTab.MASTER && isMasterScannerOpen)

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                        if (!useRail && !inSubScreen) {
                            NavigationBar {
                                visibleTabs.forEach { tab ->
                                    val selected = currentTab == tab
                                    val label = if (tab == AppTab.REPORTS && !isAdmin) {
                                        stringResource(R.string.nav_account_pic)
                                    } else {
                                        stringResource(tab.labelRes)
                                    }
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { currentTab = tab },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = label
                                            )
                                        },
                                        label = { Text(label) },
                                        modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    },
                    floatingActionButton = {
                        if (!inSubScreen) {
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
                                    if (isAdmin) {
                                        ExtendedFloatingActionButton(
                                            onClick = { showAddMasterDialog = true },
                                            icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                                            text = { Text(stringResource(R.string.add_master_item)) },
                                            modifier = Modifier.testTag("fab_new_master")
                                        )
                                    }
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
                        if (useRail && !inSubScreen) {
                            NavigationRail(modifier = Modifier.fillMaxHeight()) {
                                visibleTabs.forEach { tab ->
                                    val selected = currentTab == tab
                                    val label = if (tab == AppTab.REPORTS && !isAdmin) {
                                        stringResource(R.string.nav_account_pic)
                                    } else {
                                        stringResource(tab.labelRes)
                                    }
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { currentTab = tab },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = label
                                            )
                                        },
                                        label = { Text(label) }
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

                            when {
                                showRoleManagement && isAdmin -> {
                                    RoleManagementScreen(
                                        workspace = activeWorkspace,
                                        membersState = membersState,
                                        currentUserEmail = userEmail,
                                        onBack = { showRoleManagement = false },
                                        onSaveMember = { draft, existing ->
                                            viewModel.saveMember(draft, existing)
                                        },
                                        onRemoveMember = { member ->
                                            viewModel.removeMember(member)
                                        },
                                        modifier = contentMod
                                    )
                                }

                                showAuditArchive && isAdmin -> {
                                    AuditArchiveScreen(
                                        workspace = activeWorkspace,
                                        auditLogsState = auditLogsState,
                                        archivedSessionsState = archivedSessionsState,
                                        onBack = { showAuditArchive = false },
                                        onRestoreArchive = { archive ->
                                            viewModel.restoreArchivedSession(archive) {
                                                showAuditArchive = false
                                                currentTab = AppTab.OPNAME
                                            }
                                        },
                                        onPurgeArchive = { archive ->
                                            viewModel.permanentlyDeleteArchivedSession(archive)
                                        },
                                        onCleanupExpired = {
                                            viewModel.cleanupExpiredArchives()
                                        },
                                        modifier = contentMod
                                    )
                                }

                                activeSession != null -> {
                                    SessionDetailScreen(
                                        session = activeSession,
                                        entriesState = entriesState,
                                        masterItems = allMasterItems,
                                        currentUserEmail = userEmail,
                                        isAdmin = isAdmin,
                                        isDefaultAdmin = viewModel.isDefaultAdmin,
                                        isOnline = isOnline,
                                        pendingWriteCount = pendingWriteCount,
                                        onSyncClick = { viewModel.syncNow() },
                                        onBack = { viewModel.selectSession(null) },
                                        onExportExcel = {
                                            viewModel.exportSessionWorkbook(activeSession) { fileName, bytes ->
                                                pendingExport = PendingExport(fileName, ExcelExporter.XLSX_MIME, bytes)
                                            }
                                        },
                                        onPrintBeritaAcara = {
                                            viewModel.loadEntriesForPrint(activeSession) { entries ->
                                                BackupAndReportHelper.printBeritaAcara(
                                                    context = context,
                                                    workspaceTitle = activeWorkspace.title,
                                                    session = activeSession,
                                                    entries = entries,
                                                    printedByEmail = userEmail,
                                                    onError = { err -> viewModel.emitMessage(err) }
                                                )
                                            }
                                        },
                                        onUpdateSession = { draft -> viewModel.updateSessionMetadata(draft) },
                                        onToggleStatus = { viewModel.toggleSessionStatus(activeSession) },
                                        onFinishSession = { viewModel.finishSession(activeSession) },
                                        onArchiveSession = { viewModel.archiveSession(activeSession) },
                                        onDeleteSession = { viewModel.deleteSession(activeSession) },
                                        onRecordMasterItem = { master, qty, note, silent, customer ->
                                            viewModel.recordMasterItemCount(
                                                sessionId = activeSession.id,
                                                masterItem = master,
                                                actualQty = qty,
                                                note = note,
                                                silent = silent,
                                                customer = customer
                                            )
                                        },
                                        onAdjustEntry = { entry, qty, note, customer ->
                                            viewModel.adjustEntryStock(
                                                sessionId = activeSession.id,
                                                entry = entry,
                                                newActualQty = qty,
                                                newNote = note,
                                                newCustomer = customer
                                            )
                                        },
                                        onDeleteEntry = { entry ->
                                            viewModel.deleteEntry(activeSession.id, entry)
                                        },
                                        onAddUnlistedItem = { draft ->
                                            viewModel.addUnlistedItem(activeSession.id, draft)
                                        },
                                        onSaveNewMasterItem = { draft, onCreated ->
                                            viewModel.saveMasterItem(draft) { newId ->
                                                val created = com.example.data.MasterItem(
                                                    id = newId,
                                                    itemCode = draft.itemCode,
                                                    description = draft.description,
                                                    um = draft.um,
                                                    location = draft.location,
                                                    gudang = draft.gudang,
                                                    customer = draft.customer,
                                                    qty = draft.qty
                                                )
                                                onCreated(created)
                                            }
                                        },
                                        findMasterByCode = { viewModel.findMasterByCode(it) },
                                        findMastersByCode = { viewModel.findMastersByCode(it) },
                                        modifier = contentMod
                                    )
                                }

                                else -> {
                                    when (currentTab) {
                                        AppTab.OPNAME -> {
                                            SessionsScreen(
                                                sessionsState = sessionsState,
                                                masterItemCount = allMasterItems.size,
                                                activeWorkspace = activeWorkspace,
                                                currentUserEmail = userEmail,
                                                isAdmin = isAdmin,
                                                isDefaultAdmin = viewModel.isDefaultAdmin,
                                                isOnline = isOnline,
                                                pendingWriteCount = pendingWriteCount,
                                                isSyncing = isSyncing,
                                                onOpenRoleManagement = {
                                                    if (isAdmin) showRoleManagement = true
                                                },
                                                onOpenAuditArchive = {
                                                    if (isAdmin) showAuditArchive = true
                                                },
                                                onSyncClick = { viewModel.syncNow() },
                                                onCreateSessionClick = { showCreateSessionDialog = true },
                                                onOpenMasterClick = {
                                                    if (isAdmin) currentTab = AppTab.MASTER
                                                },
                                                onSessionClick = { session ->
                                                    viewModel.selectSession(session.id)
                                                },
                                                onExportSessionClick = { session ->
                                                    viewModel.exportSessionWorkbook(session) { fileName, bytes ->
                                                        pendingExport = PendingExport(fileName, ExcelExporter.XLSX_MIME, bytes)
                                                    }
                                                },
                                                onArchiveSessionClick = { session ->
                                                    viewModel.archiveSession(session)
                                                },
                                                onDeleteSessionClick = { session ->
                                                    viewModel.deleteSession(session)
                                                },
                                                onDeleteAllSessionsClick = {
                                                    viewModel.deleteAllSessions()
                                                },
                                                onRetryClick = { viewModel.retryLoadingData() },
                                                hasMoreSessions = sessionLimit > 0L && allSessions.size >= sessionLimit.toInt(),
                                                onLoadMoreSessions = { viewModel.loadMoreSessions() },
                                                onShowAllSessions = { viewModel.showAllSessions() },
                                                modifier = contentMod
                                            )
                                        }

                                        AppTab.MASTER -> {
                                            if (isAdmin) {
                                                MasterDataScreen(
                                                    masterItemsState = masterItemsState,
                                                    isDefaultAdmin = viewModel.isDefaultAdmin,
                                                    isOnline = isOnline,
                                                    pendingWriteCount = pendingWriteCount,
                                                    isSyncing = isSyncing,
                                                    onSyncClick = { viewModel.syncNow() },
                                                    onSaveMasterItem = { viewModel.saveMasterItem(it) },
                                                    onDeleteMasterItem = { viewModel.deleteMasterItem(it) },
                                                    onDeleteSelectedMasterItems = { ids, onDone ->
                                                        viewModel.deleteSelectedMasterItems(ids, onDone)
                                                    },
                                                    onDeleteAllMasterItems = { viewModel.deleteAllMasterItems() },
                                                    onExportMasterExcel = { items ->
                                                        viewModel.exportMasterWorkbook(items) { fileName, bytes ->
                                                            pendingExport = PendingExport(fileName, ExcelExporter.XLSX_MIME, bytes)
                                                        }
                                                    },
                                                    onImportFile = { name, bytes ->
                                                        viewModel.importMasterFile(name, bytes)
                                                    },
                                                    onMessage = { viewModel.emitMessage(it) },
                                                    showAddDialogExternal = showAddMasterDialog,
                                                    onDismissAddDialogExternal = { showAddMasterDialog = false },
                                                    onRetryClick = { viewModel.retryLoadingData() },
                                                    onScannerActiveChanged = { active ->
                                                        isMasterScannerOpen = active
                                                    },
                                                    modifier = contentMod
                                                )
                                            }
                                        }

                                        AppTab.REPORTS -> {
                                            ReportsSyncScreen(
                                                userEmail = userEmail,
                                                userName = userName,
                                                activeWorkspace = activeWorkspace,
                                                isAdmin = isAdmin,
                                                isDefaultAdmin = viewModel.isDefaultAdmin,
                                                memberCount = memberCount,
                                                isOnline = isOnline,
                                                pendingWriteCount = pendingWriteCount,
                                                isSyncing = isSyncing,
                                                isExporting = isExporting,
                                                lastSyncedLabel = lastSyncedLabel,
                                                sessions = allSessions,
                                                masterCount = allMasterItems.size,
                                                auditCount = auditCount,
                                                archiveCount = archiveCount,
                                                onOpenRoleManagement = {
                                                    if (isAdmin) showRoleManagement = true
                                                },
                                                onOpenAuditArchive = {
                                                    if (isAdmin) showAuditArchive = true
                                                },
                                                onRenameWorkspace = { newTitle ->
                                                    viewModel.updateWorkspaceTitle(newTitle)
                                                },
                                                onSyncNow = { viewModel.syncNow() },
                                                onExportSession = { session ->
                                                    viewModel.exportSessionWorkbook(session) { fileName, bytes ->
                                                        pendingExport = PendingExport(fileName, ExcelExporter.XLSX_MIME, bytes)
                                                    }
                                                },
                                                onPrintSessionBeritaAcara = { session ->
                                                    viewModel.loadEntriesForPrint(session) { entries ->
                                                        BackupAndReportHelper.printBeritaAcara(
                                                            context = context,
                                                            workspaceTitle = activeWorkspace.title,
                                                            session = session,
                                                            entries = entries,
                                                            printedByEmail = userEmail,
                                                            onError = { err -> viewModel.emitMessage(err) }
                                                        )
                                                    }
                                                },
                                                onExportAllRecap = {
                                                    viewModel.exportAllSessionsRecap { fileName, bytes ->
                                                        pendingExport = PendingExport(fileName, ExcelExporter.XLSX_MIME, bytes)
                                                    }
                                                },
                                                onExportMasterExcel = {
                                                    viewModel.exportMasterWorkbook { fileName, bytes ->
                                                        pendingExport = PendingExport(fileName, ExcelExporter.XLSX_MIME, bytes)
                                                    }
                                                },
                                                onExportBackupJson = {
                                                    viewModel.exportWorkspaceBackupJson { fileName, bytes ->
                                                        pendingExport = PendingExport(fileName, ExcelExporter.JSON_MIME, bytes)
                                                    }
                                                },
                                                onConfirmRestoreBackupJson = { fileName, payload ->
                                                    viewModel.restoreWorkspaceBackup(payload, fileName)
                                                },
                                                onDeleteAllSessions = { viewModel.deleteAllSessions() },
                                                onDeleteAllMasterItems = { viewModel.deleteAllMasterItems() },
                                                onSignOut = {
                                                    showRoleManagement = false
                                                    showAuditArchive = false
                                                    viewModel.selectSession(null)
                                                    onRequestSignOut()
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

            // Export options dialog (Admin only — Save to Device via SAF OR Share via FileProvider)
            if (isAdmin) {
                pendingExport?.let { export ->
                    val isJson = export.mimeType == ExcelExporter.JSON_MIME
                    AlertDialog(
                        onDismissRequest = { pendingExport = null },
                        title = { Text(if (isJson) "Backup JSON Siap" else "Laporan Excel Siap") },
                        text = {
                            Text("File \"${export.fileName}\" (${export.bytes.size / 1024 + 1} KB) siap disimpan ke perangkat atau dibagikan ke WhatsApp / Email / Drive.")
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val tempFile = withContext(Dispatchers.IO) {
                                                ExcelExporter.saveTempWorkbook(context, export.fileName, export.bytes)
                                            }
                                            val shareIntent = ExcelExporter.createShareIntent(
                                                context,
                                                tempFile,
                                                export.mimeType
                                            )
                                            context.startActivity(
                                                android.content.Intent.createChooser(
                                                    shareIntent,
                                                    if (isJson) "Bagikan Backup JSON" else "Bagikan Laporan Excel"
                                                )
                                            )
                                        } catch (e: Exception) {
                                            viewModel.emitMessage("Gagal membagikan file: ${e.localizedMessage ?: "error"}")
                                        } finally {
                                            pendingExport = null
                                        }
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
                                onClick = {
                                    try {
                                        if (isJson) {
                                            saveJsonLauncher.launch(export.fileName)
                                        } else {
                                            saveDocumentLauncher.launch(export.fileName)
                                        }
                                    } catch (_: Exception) {
                                        pendingExport = null
                                        viewModel.emitMessage("Pemilih penyimpanan file tidak tersedia di perangkat ini.")
                                    }
                                },
                                modifier = Modifier.testTag("export_save_button")
                            ) {
                                Icon(Icons.Rounded.FileDownload, contentDescription = null)
                                Text("  Simpan")
                            }
                        }
                    )
                }

                operationProgress?.let { progress ->
                    OperationProgressDialog(progress = progress)
                }
            }
        }
    }
}
