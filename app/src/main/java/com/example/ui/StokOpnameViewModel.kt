package com.example.ui

import android.content.SharedPreferences
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppConfig
import com.example.data.ArchivedSession
import com.example.data.AuditCategory
import com.example.data.AuditLogEntry
import com.example.data.BackupAndReportHelper
import com.example.data.ExcelExporter
import com.example.data.MasterItem
import com.example.data.MasterItemDraft
import com.example.data.MemberDraft
import com.example.data.MemberInvite
import com.example.data.NetworkMonitor
import com.example.data.OperationProgress
import com.example.data.OpnameEntry
import com.example.data.OpnameSession
import com.example.data.PrimaryWorkspaceConfig
import com.example.data.QtyUtils
import com.example.data.SessionDraft
import com.example.data.SessionStatus
import com.example.data.StockRepository
import com.example.data.SyncSnapshot
import com.example.data.UiState
import com.example.data.UnlistedItemDraft
import com.example.data.UserRole
import com.example.data.WorkspaceAccessState
import com.example.data.WorkspaceInfo
import com.example.data.WorkspaceMember
import com.google.firebase.firestore.FirebaseFirestoreException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

internal data class MemberInvitesResult(
    val snapshot: SyncSnapshot<List<MemberInvite>> = SyncSnapshot(emptyList()),
    val hasError: Boolean = false
)

internal fun resolveMemberWorkspaceAccess(
    primaryCfg: PrimaryWorkspaceConfig?,
    invitesResult: MemberInvitesResult,
    isOnline: Boolean,
    cachedWorkspace: WorkspaceInfo?,
    email: String,
    displayName: String
): WorkspaceAccessState {
    val invites = invitesResult.snapshot.items
    val primaryWsId = primaryCfg?.workspaceId
    val chosen = if (!primaryWsId.isNullOrBlank()) {
        invites.firstOrNull { it.workspaceId == primaryWsId }
    } else {
        invites.firstOrNull()
    }
    if (chosen != null) {
        val liveTitle = primaryCfg?.workspaceTitle?.takeIf { it.isNotBlank() }
            ?: chosen.workspaceTitle.ifBlank { AppConfig.DEFAULT_WORKSPACE_TITLE }
        return WorkspaceAccessState.Authorized(
            WorkspaceInfo(
                workspaceId = chosen.workspaceId,
                title = liveTitle,
                ownerEmail = chosen.ownerEmail.ifBlank { AppConfig.DEFAULT_ADMIN_EMAIL },
                role = chosen.parsedRole,
                isOwner = false
            )
        )
    }
    if (invitesResult.hasError) {
        return cachedWorkspace
            ?.let { WorkspaceAccessState.Authorized(it) }
            ?: WorkspaceAccessState.Checking
    }
    if (invitesResult.snapshot.isFromCache && isOnline) {
        return cachedWorkspace
            ?.let { WorkspaceAccessState.Authorized(it) }
            ?: WorkspaceAccessState.Checking
    }
    if (!isOnline && cachedWorkspace != null) {
        return WorkspaceAccessState.Authorized(cachedWorkspace)
    }
    return WorkspaceAccessState.Unauthorized(
        email = email,
        displayName = displayName
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class StokOpnameViewModel(
    private val repository: StockRepository,
    private val networkMonitor: NetworkMonitor,
    private val prefs: SharedPreferences,
    val currentUserId: String,
    val currentUserEmail: String,
    val currentUserName: String
) : ViewModel() {

    private val normalizedEmail = currentUserEmail.trim().lowercase()
    val isDefaultAdmin: Boolean = AppConfig.isDefaultAdminEmail(normalizedEmail)

    private val defaultAdminWorkspace = WorkspaceInfo(
        workspaceId = currentUserId,
        title = AppConfig.DEFAULT_WORKSPACE_TITLE,
        ownerEmail = AppConfig.DEFAULT_ADMIN_EMAIL,
        role = UserRole.ADMIN,
        isOwner = true
    )

    private val accessRefreshTrigger = MutableStateFlow(0)
    private val dataRefreshTrigger = MutableStateFlow(0)

    val isOnline: StateFlow<Boolean> = networkMonitor.observeIsOnline()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = networkMonitor.isCurrentlyOnline()
        )

    private val _selectedSessionId = MutableStateFlow<String?>(null)
    private val _sessionLimit = MutableStateFlow(50L)
    val sessionLimit: StateFlow<Long> = _sessionLimit.asStateFlow()
    private var autoArchiveCleanupDone = false

    fun loadMoreSessions() {
        if (_sessionLimit.value > 0L) {
            _sessionLimit.value += 50L
        }
    }

    fun showAllSessions() {
        _sessionLimit.value = 0L
    }
    val selectedSessionId: StateFlow<String?> = _selectedSessionId.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _operationProgress = MutableStateFlow<OperationProgress?>(null)
    val operationProgress: StateFlow<OperationProgress?> = _operationProgress.asStateFlow()

    private var reconcileJob: Job? = null

    private val _lastSyncedLabel = MutableStateFlow<String?>(null)
    val lastSyncedLabel: StateFlow<String?> = _lastSyncedLabel.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    // Single shared workspace resolution:
    // - Default Admin (muhamadirfandi09@gmail.com) is ALWAYS Authorized as ADMIN of their single workspace.
    // - Any other Google account is Authorized ONLY if registered as ADMIN or PIC in that single workspace.
    // - No account ever gets a second personal workspace or switcher.
    val accessState: StateFlow<WorkspaceAccessState> = if (isDefaultAdmin) {
        repository.observePrimaryWorkspaceConfig()
            .map<com.example.data.PrimaryWorkspaceConfig?, WorkspaceAccessState> { cfg ->
                val title = cfg?.workspaceTitle?.takeIf { it.isNotBlank() }
                    ?: AppConfig.DEFAULT_WORKSPACE_TITLE
                WorkspaceAccessState.Authorized(
                    defaultAdminWorkspace.copy(title = title)
                )
            }
            .onStart { emit(WorkspaceAccessState.Authorized(defaultAdminWorkspace)) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = WorkspaceAccessState.Authorized(defaultAdminWorkspace)
            )
    } else {
        accessRefreshTrigger
            .flatMapLatest {
                combine(
                    repository.observePrimaryWorkspaceConfig().onStart { emit(null) },
                    repository.observeMemberInvitesSnapshot(normalizedEmail)
                        .map { MemberInvitesResult(snapshot = it, hasError = false) }
                        .retryWhen { error, attempt ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            Log.w(
                                TAG,
                                "Gagal memuat status akses akun (percobaan ${attempt + 1})",
                                firestoreError ?: error
                            )
                            if (attempt < 3L) {
                                delay(350L * (attempt + 1))
                                true
                            } else {
                                false
                            }
                        }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            Log.w(TAG, "Status akses akun gagal setelah retry", firestoreError ?: error)
                            emit(MemberInvitesResult(hasError = true))
                        }
                ) { primaryCfg, invitesResult ->
                    val resolved = resolveMemberWorkspaceAccess(
                        primaryCfg = primaryCfg,
                        invitesResult = invitesResult,
                        isOnline = isOnline.value,
                        cachedWorkspace = loadCachedWorkspace(),
                        email = normalizedEmail.ifBlank { currentUserEmail },
                        displayName = currentUserName
                    )
                    when (resolved) {
                        is WorkspaceAccessState.Authorized -> {
                            if (!invitesResult.hasError && invitesResult.snapshot.items.isNotEmpty()) {
                                saveCachedWorkspace(resolved.workspace)
                            }
                        }
                        is WorkspaceAccessState.Unauthorized -> clearCachedWorkspace()
                        WorkspaceAccessState.Checking -> Unit
                    }
                    resolved
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = loadCachedWorkspace()
                    ?.let { WorkspaceAccessState.Authorized(it) }
                    ?: WorkspaceAccessState.Checking
            )
    }

    val activeWorkspace: StateFlow<WorkspaceInfo?> = accessState
        .map { state -> (state as? WorkspaceAccessState.Authorized)?.workspace }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = (accessState.value as? WorkspaceAccessState.Authorized)?.workspace
        )

    val activeRole: StateFlow<UserRole> = activeWorkspace
        .map { it?.role ?: UserRole.PIC }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = if (isDefaultAdmin) UserRole.ADMIN else UserRole.PIC
        )

    val isAdmin: StateFlow<Boolean> = activeRole
        .map { it == UserRole.ADMIN }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = isDefaultAdmin
        )

    private val activeWorkspaceIdFlow = activeWorkspace
        .map { it?.workspaceId }
        .distinctUntilChanged()

    val membersState: StateFlow<UiState<SyncSnapshot<List<WorkspaceMember>>>> =
        combine(activeWorkspaceIdFlow, isAdmin, dataRefreshTrigger) { wsId, admin, _ -> wsId to admin }
            .flatMapLatest { (wsId, admin) ->
                if (wsId.isNullOrBlank() || !admin) {
                    flowOf<UiState<SyncSnapshot<List<WorkspaceMember>>>>(
                        UiState.Success(SyncSnapshot(emptyList()))
                    )
                } else {
                    repository.observeWorkspaceMembers(wsId)
                        .map<SyncSnapshot<List<WorkspaceMember>>, UiState<SyncSnapshot<List<WorkspaceMember>>>> {
                            UiState.Success(it)
                        }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val root = firestoreError ?: error
                            Log.w(TAG, "Gagal memuat daftar otoritas akun", root)
                            emit(UiState.Error(formatStreamError(firestoreError, root, "Gagal memuat daftar akun.")))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Success(SyncSnapshot(emptyList()))
            )

    val masterItemsState: StateFlow<UiState<SyncSnapshot<List<MasterItem>>>> =
        combine(activeWorkspaceIdFlow, dataRefreshTrigger) { wsId, _ -> wsId }
            .flatMapLatest { wsId ->
                if (wsId.isNullOrBlank()) {
                    flowOf<UiState<SyncSnapshot<List<MasterItem>>>>(
                        UiState.Success(SyncSnapshot(emptyList()))
                    )
                } else {
                    repository.observeMasterItems(wsId)
                        .map<SyncSnapshot<List<MasterItem>>, UiState<SyncSnapshot<List<MasterItem>>>> {
                            UiState.Success(it)
                        }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            if (firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED && !isDefaultAdmin) {
                                handleAccessRevoked()
                            }
                            val root = firestoreError ?: error
                            Log.w(TAG, "Gagal memuat master data", root)
                            emit(UiState.Error(formatStreamError(firestoreError, root, "Gagal memuat master data.")))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val sessionsState: StateFlow<UiState<SyncSnapshot<List<OpnameSession>>>> =
        combine(activeWorkspaceIdFlow, _sessionLimit, dataRefreshTrigger) { wsId, limit, _ ->
            wsId to limit
        }
            .flatMapLatest { (wsId, limit) ->
                if (wsId.isNullOrBlank()) {
                    flowOf<UiState<SyncSnapshot<List<OpnameSession>>>>(
                        UiState.Success(SyncSnapshot(emptyList()))
                    )
                } else {
                    repository.observeSessions(wsId, limit)
                        .map<SyncSnapshot<List<OpnameSession>>, UiState<SyncSnapshot<List<OpnameSession>>>> {
                            UiState.Success(it)
                        }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            if (firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED && !isDefaultAdmin) {
                                handleAccessRevoked()
                            }
                            val root = firestoreError ?: error
                            Log.w(TAG, "Gagal memuat daftar sesi opname", root)
                            emit(UiState.Error(formatStreamError(firestoreError, root, "Gagal memuat daftar sesi opname.")))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val entriesState: StateFlow<UiState<SyncSnapshot<List<OpnameEntry>>>> =
        combine(activeWorkspaceIdFlow, _selectedSessionId, dataRefreshTrigger) { wsId, sessionId, _ ->
            wsId to sessionId
        }
            .flatMapLatest { (wsId, sessionId) ->
                if (wsId.isNullOrBlank() || sessionId.isNullOrBlank()) {
                    flowOf<UiState<SyncSnapshot<List<OpnameEntry>>>>(
                        UiState.Success(SyncSnapshot(emptyList()))
                    )
                } else {
                    repository.observeEntries(wsId, sessionId)
                        .map<SyncSnapshot<List<OpnameEntry>>, UiState<SyncSnapshot<List<OpnameEntry>>>> {
                            UiState.Success(it)
                        }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val root = firestoreError ?: error
                            Log.w(TAG, "Gagal memuat item opname", root)
                            emit(UiState.Error(formatStreamError(firestoreError, root, "Gagal memuat detail stok aktual.")))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val auditLogsState: StateFlow<UiState<SyncSnapshot<List<AuditLogEntry>>>> =
        combine(activeWorkspaceIdFlow, isAdmin, dataRefreshTrigger) { wsId, admin, _ -> wsId to admin }
            .flatMapLatest { (wsId, admin) ->
                if (wsId.isNullOrBlank() || !admin) {
                    flowOf<UiState<SyncSnapshot<List<AuditLogEntry>>>>(
                        UiState.Success(SyncSnapshot(emptyList()))
                    )
                } else {
                    repository.observeAuditLogs(wsId)
                        .map<SyncSnapshot<List<AuditLogEntry>>, UiState<SyncSnapshot<List<AuditLogEntry>>>> {
                            UiState.Success(it)
                        }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val root = firestoreError ?: error
                            Log.w(TAG, "Gagal memuat audit log", root)
                            emit(UiState.Error(formatStreamError(firestoreError, root, "Gagal memuat log aktivitas.")))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Success(SyncSnapshot(emptyList()))
            )

    val archivedSessionsState: StateFlow<UiState<SyncSnapshot<List<ArchivedSession>>>> =
        combine(activeWorkspaceIdFlow, isAdmin, dataRefreshTrigger) { wsId, admin, _ -> wsId to admin }
            .flatMapLatest { (wsId, admin) ->
                if (wsId.isNullOrBlank() || !admin) {
                    flowOf<UiState<SyncSnapshot<List<ArchivedSession>>>>(
                        UiState.Success(SyncSnapshot(emptyList()))
                    )
                } else {
                    repository.observeArchivedSessions(wsId)
                        .map<SyncSnapshot<List<ArchivedSession>>, UiState<SyncSnapshot<List<ArchivedSession>>>> {
                            UiState.Success(it)
                        }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val root = firestoreError ?: error
                            Log.w(TAG, "Gagal memuat arsip sesi", root)
                            emit(UiState.Error(formatStreamError(firestoreError, root, "Gagal memuat arsip sesi.")))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Success(SyncSnapshot(emptyList()))
            )

    val pendingWriteCount: StateFlow<Int> = combine(
        masterItemsState,
        sessionsState,
        entriesState
    ) { master, sessions, entries ->
        val mCount = (master as? UiState.Success)?.data?.pendingDocIds?.size ?: 0
        val sCount = (sessions as? UiState.Success)?.data?.pendingDocIds?.size ?: 0
        val eCount = (entries as? UiState.Success)?.data?.pendingDocIds?.size ?: 0
        mCount + sCount + eCount
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = 0
    )

    init {
        if (isDefaultAdmin) {
            viewModelScope.launch {
                repository.ensurePrimaryWorkspace(
                    workspaceId = currentUserId,
                    workspaceTitle = AppConfig.DEFAULT_WORKSPACE_TITLE,
                    isOnline = networkMonitor.isCurrentlyOnline()
                )
            }
        }
        viewModelScope.launch {
            archivedSessionsState.collect { state ->
                if (autoArchiveCleanupDone || !isAdmin.value || !isOnline.value) return@collect
                if (state is UiState.Success && state.data.items.isNotEmpty()) {
                    val nowMs = System.currentTimeMillis()
                    val hasExpired = state.data.items.any { archive ->
                        val expMs = archive.expiresAt?.toDate()?.time ?: 0L
                        expMs in 1..nowMs
                    }
                    if (hasExpired) {
                        autoArchiveCleanupDone = true
                        cleanupExpiredArchives(isAuto = true)
                    }
                }
            }
        }
    }

    private fun handleAccessRevoked() {
        _selectedSessionId.value = null
        clearCachedWorkspace()
        _events.tryEmit("Akses akun Anda telah dicabut atau berubah.")
        refreshAccess()
    }

    private fun saveCachedWorkspace(ws: WorkspaceInfo) {
        prefs.edit()
            .putString(prefKey(currentUserId, "ws_id"), ws.workspaceId)
            .putString(prefKey(currentUserId, "ws_title"), ws.title)
            .putString(prefKey(currentUserId, "ws_owner"), ws.ownerEmail)
            .putString(prefKey(currentUserId, "ws_role"), ws.role.wireValue)
            .apply()
    }

    private fun loadCachedWorkspace(): WorkspaceInfo? {
        val wsId = prefs.getString(prefKey(currentUserId, "ws_id"), null)?.takeIf { it.isNotBlank() }
            ?: return null
        val title = prefs.getString(prefKey(currentUserId, "ws_title"), AppConfig.DEFAULT_WORKSPACE_TITLE)
            .orEmpty().ifBlank { AppConfig.DEFAULT_WORKSPACE_TITLE }
        val owner = prefs.getString(prefKey(currentUserId, "ws_owner"), AppConfig.DEFAULT_ADMIN_EMAIL)
            .orEmpty().ifBlank { AppConfig.DEFAULT_ADMIN_EMAIL }
        val role = UserRole.fromWire(prefs.getString(prefKey(currentUserId, "ws_role"), UserRole.PIC.wireValue))
        return WorkspaceInfo(
            workspaceId = wsId,
            title = title,
            ownerEmail = owner,
            role = role,
            isOwner = false
        )
    }

    private fun clearCachedWorkspace() {
        prefs.edit()
            .remove(prefKey(currentUserId, "ws_id"))
            .remove(prefKey(currentUserId, "ws_title"))
            .remove(prefKey(currentUserId, "ws_owner"))
            .remove(prefKey(currentUserId, "ws_role"))
            .apply()
    }

    private fun formatStreamError(
        firestoreError: FirebaseFirestoreException?,
        root: Throwable,
        fallback: String
    ): String {
        return if (firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            "Akses ditolak untuk akun ${normalizedEmail.ifBlank { currentUserEmail }}. " +
                "Pastikan koneksi aktif, aturan database sudah diperbarui, lalu ketuk Coba Lagi."
        } else {
            root.localizedMessage ?: fallback
        }
    }

    fun retryLoadingData() {
        dataRefreshTrigger.value += 1
        refreshAccess()
    }

    fun refreshAccess() {
        if (!isDefaultAdmin) {
            accessRefreshTrigger.value += 1
        }
    }

    private fun requireWorkspaceId(): String? = activeWorkspace.value?.workspaceId

    val currentMasterItems: List<MasterItem>
        get() = (masterItemsState.value as? UiState.Success)?.data?.items.orEmpty()

    val currentEntries: List<OpnameEntry>
        get() = (entriesState.value as? UiState.Success)?.data?.items.orEmpty()

    val currentSessions: List<OpnameSession>
        get() = (sessionsState.value as? UiState.Success)?.data?.items.orEmpty()

    fun selectSession(sessionId: String?) {
        _selectedSessionId.value = sessionId
    }

    fun emitMessage(message: String) {
        _events.tryEmit(message)
    }

    private fun logAudit(
        workspaceId: String,
        action: String,
        category: AuditCategory,
        target: String,
        detail: String
    ) {
        if (!isAdmin.value) return
        viewModelScope.launch {
            repository.recordAuditLog(
                workspaceId = workspaceId,
                action = action,
                category = category,
                target = target,
                detail = detail,
                isDefaultAdmin = isDefaultAdmin,
                isOnline = isOnline.value
            )
        }
    }

    fun updateWorkspaceTitle(newTitle: String, onUpdated: () -> Unit = {}) {
        if (!isAdmin.value) {
            _events.tryEmit("Hanya Admin atau Co-Admin yang dapat mengubah nama workspace.")
            return
        }
        val ws = activeWorkspace.value ?: return
        val clean = newTitle.trim().take(100)
        if (clean.isEmpty()) {
            _events.tryEmit("Nama workspace wajib diisi.")
            return
        }
        viewModelScope.launch {
            val online = isOnline.value
            repository.updateWorkspaceTitle(ws.workspaceId, clean, online)
                .onSuccess { savedTitle ->
                    logAudit(
                        ws.workspaceId,
                        "RENAME_WORKSPACE",
                        AuditCategory.WORKSPACE,
                        savedTitle,
                        "Mengubah nama workspace dari \"${ws.title}\" menjadi \"$savedTitle\""
                    )
                    _events.tryEmit(
                        if (online) "Nama workspace diperbarui menjadi \"$savedTitle\"."
                        else "Nama workspace disimpan offline (menunggu sinkron)."
                    )
                    onUpdated()
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal mengubah nama workspace.")
                }
        }
    }

    fun saveMember(draft: MemberDraft, existing: WorkspaceMember? = null) {
        if (!isAdmin.value) {
            _events.tryEmit("Hanya Admin yang dapat mengatur otoritas akun.")
            return
        }
        val ws = activeWorkspace.value ?: return
        val targetEmail = draft.email.trim().lowercase()
        if (AppConfig.isDefaultAdminEmail(targetEmail)) {
            _events.tryEmit("${AppConfig.DEFAULT_ADMIN_EMAIL} sudah menjadi Admin Utama secara default.")
            return
        }
        viewModelScope.launch {
            val online = isOnline.value
            repository.upsertWorkspaceMember(
                workspaceId = ws.workspaceId,
                ownerEmail = AppConfig.DEFAULT_ADMIN_EMAIL,
                workspaceTitle = ws.title,
                draft = draft,
                existingMember = existing,
                isOnline = online
            ).onSuccess {
                val action = if (existing == null) "ditambahkan" else "diperbarui"
                logAudit(
                    ws.workspaceId,
                    if (existing == null) "ADD_MEMBER" else "UPDATE_MEMBER",
                    AuditCategory.MEMBER,
                    targetEmail,
                    "${draft.displayName} diset sebagai ${draft.role.label}"
                )
                _events.tryEmit(
                    "${draft.displayName} (${draft.role.label}) berhasil $action." +
                        if (online) "" else " (menunggu sinkron)"
                )
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Gagal menyimpan otoritas akun.")
            }
        }
    }

    fun removeMember(member: WorkspaceMember) {
        if (!isAdmin.value) return
        val wsId = requireWorkspaceId() ?: return
        if (AppConfig.isDefaultAdminEmail(member.email)) {
            _events.tryEmit("Akun Admin Utama tidak dapat dihapus.")
            return
        }
        viewModelScope.launch {
            val online = isOnline.value
            repository.removeWorkspaceMember(wsId, member.email, online)
                .onSuccess {
                    logAudit(
                        wsId,
                        "REMOVE_MEMBER",
                        AuditCategory.MEMBER,
                        member.email,
                        "Menghapus akses ${member.displayName} (${member.parsedRole.label})"
                    )
                    _events.tryEmit("Akses ${member.displayName} telah dihapus.")
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menghapus akses akun.")
                }
        }
    }

    fun saveMasterItem(draft: MasterItemDraft, onSaved: (String) -> Unit = {}) {
        if (!isAdmin.value) {
            _events.tryEmit("Hanya Admin yang dapat mengubah Master Data.")
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.saveMasterItem(wsId, draft, online)
                .onSuccess { id ->
                    val isCreate = draft.id.isNullOrBlank()
                    logAudit(
                        wsId,
                        if (isCreate) "CREATE_MASTER" else "UPDATE_MASTER",
                        AuditCategory.MASTER,
                        draft.itemCode,
                        "${draft.description} (${draft.gudang.ifBlank { "-" }}/${draft.location.ifBlank { "-" }}) Qty: ${QtyUtils.formatQty(draft.qty)} ${draft.um}"
                    )
                    _events.tryEmit(
                        if (online) "Master barang berhasil disimpan."
                        else "Disimpan offline. Akan tersinkron otomatis saat online."
                    )
                    onSaved(id)
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menyimpan master barang.")
                }
        }
    }

    fun deleteMasterItem(item: MasterItem) {
        if (!isAdmin.value) {
            _events.tryEmit(ADMIN_ONLY_DELETE_MSG)
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.deleteMasterItem(wsId, item.id, online)
                .onSuccess {
                    logAudit(
                        wsId,
                        "DELETE_MASTER",
                        AuditCategory.MASTER,
                        item.itemCode,
                        "Menghapus \"${item.description}\" dari Master Data"
                    )
                    _events.tryEmit(
                        if (online) "${item.description} dihapus dari master data."
                        else "${item.description} ditandai hapus (menunggu sinkron)."
                    )
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menghapus barang.")
                }
        }
    }

    fun deleteSelectedMasterItems(itemIds: List<String>, onComplete: () -> Unit = {}) {
        if (!isAdmin.value) {
            _events.tryEmit(ADMIN_ONLY_DELETE_MSG)
            return
        }
        if (_operationProgress.value != null) return
        val wsId = requireWorkspaceId() ?: return
        val targets = itemIds.distinct()
        if (targets.isEmpty()) return
        viewModelScope.launch {
            val online = isOnline.value
            _operationProgress.value = OperationProgress(
                title = "Menghapus Item Terpilih",
                detail = "Menyiapkan penghapusan…",
                current = 0,
                total = targets.size
            )
            try {
                repository.deleteAllMasterItems(wsId, targets, online) { done, total ->
                    _operationProgress.value = OperationProgress(
                        title = "Menghapus Item Terpilih",
                        detail = "Menghapus item terpilih dari Master Data…",
                        current = done,
                        total = total
                    )
                }.onSuccess { count ->
                    logAudit(
                        wsId,
                        "DELETE_SELECTED_MASTER",
                        AuditCategory.MASTER,
                        "$count item terpilih",
                        "Menghapus $count item terpilih dari Master Data"
                    )
                    _events.tryEmit(
                        if (online) "$count item terpilih dihapus dari Master Data."
                        else "$count item ditandai hapus (menunggu sinkron)."
                    )
                    onComplete()
                }.onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menghapus item terpilih.")
                }
            } finally {
                _operationProgress.value = null
            }
        }
    }

    fun deleteAllMasterItems(onComplete: () -> Unit = {}) {
        if (!isAdmin.value) {
            _events.tryEmit(ADMIN_ONLY_DELETE_MSG)
            return
        }
        if (_operationProgress.value != null) return
        val wsId = requireWorkspaceId() ?: return
        val targets = currentMasterItems.map { it.id }
        if (targets.isEmpty()) {
            _events.tryEmit("Master Data sudah kosong.")
            return
        }
        viewModelScope.launch {
            val online = isOnline.value
            _operationProgress.value = OperationProgress(
                title = "Menghapus Master Data",
                detail = "Menyiapkan penghapusan…",
                current = 0,
                total = targets.size
            )
            try {
                repository.deleteAllMasterItems(wsId, targets, online) { done, total ->
                    _operationProgress.value = OperationProgress(
                        title = "Menghapus Master Data",
                        detail = "Menghapus barang dari database…",
                        current = done,
                        total = total
                    )
                }.onSuccess { count ->
                    logAudit(
                        wsId,
                        "DELETE_ALL_MASTER",
                        AuditCategory.MASTER,
                        "$count item",
                        "Menghapus seluruh Master Data ($count item)"
                    )
                    _events.tryEmit(
                        if (online) "$count barang di Master Data berhasil dihapus. Akun & sesi opname tetap aman."
                        else "$count barang ditandai hapus (menunggu sinkron)."
                    )
                    onComplete()
                }.onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menghapus semua master barang.")
                }
            } finally {
                _operationProgress.value = null
            }
        }
    }

    fun importMasterFile(fileName: String, bytes: ByteArray) {
        if (!isAdmin.value) {
            _events.tryEmit("Hanya Admin yang dapat mengimpor Master Data.")
            return
        }
        if (_operationProgress.value != null) return
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            _operationProgress.value = OperationProgress(
                title = "Mengimpor Master Data",
                detail = "Membaca file $fileName…"
            )
            try {
                val result = withContext(Dispatchers.Default) {
                    com.example.data.MasterImportParser.parseMasterFile(fileName, bytes)
                }
                if (result.items.isEmpty()) {
                    _events.tryEmit(
                        result.errorHint
                            ?: "Tidak ada baris valid. Gunakan kolom: Warehouse, Item, Description, U/M, Location, Location On Hand."
                    )
                    return@launch
                }
                val online = isOnline.value
                val ignoredNote = if (result.ignoredColumnCount > 0) {
                    " (${result.ignoredColumnCount} kolom lain diabaikan)"
                } else ""
                _operationProgress.value = OperationProgress(
                    title = "Mengimpor Master Data",
                    detail = "Menyimpan data barang…",
                    current = 0,
                    total = result.items.size
                )
                repository.importMasterItems(
                    workspaceId = wsId,
                    items = result.items,
                    existingItems = currentMasterItems,
                    isOnline = online,
                    onProgress = { done, total ->
                        _operationProgress.value = OperationProgress(
                            title = "Mengimpor Master Data",
                            detail = "Menyimpan data barang (duplikat digabung)…",
                            current = done,
                            total = total
                        )
                    }
                ).onSuccess { count ->
                    logAudit(
                        wsId,
                        "IMPORT_MASTER",
                        AuditCategory.MASTER,
                        fileName,
                        "Mengimpor $count item unik dari file $fileName"
                    )
                    val dedupedDiff = result.items.size - count
                    val dedupNote = if (dedupedDiff > 0) " ($dedupedDiff baris duplikat digabung)" else ""
                    _events.tryEmit(
                        if (online) "$count barang berhasil diimpor$dedupNote$ignoredNote."
                        else "$count barang disimpan offline (menunggu sinkron)$dedupNote$ignoredNote."
                    )
                }.onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal mengimpor file master data.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.tryEmit("Gagal membaca file: ${e.localizedMessage ?: "format tidak didukung"}")
            } finally {
                _operationProgress.value = null
            }
        }
    }

    fun importMasterCsv(rawCsv: String) {
        importMasterFile("master.csv", rawCsv.toByteArray(Charsets.UTF_8))
    }

    private fun isReadOnlyNonCreator(sessionId: String): Boolean =
        currentSessions.firstOrNull { it.id == sessionId }?.isCreatedBy(normalizedEmail) != true

    fun createSession(draft: SessionDraft, onCreated: (String) -> Unit = {}) {
        val wsId = requireWorkspaceId() ?: return
        val creatorRole = activeRole.value
        viewModelScope.launch {
            val online = isOnline.value
            repository.createSession(wsId, draft, creatorRole, online)
                .onSuccess { sessionId ->
                    logAudit(
                        wsId,
                        "CREATE_SESSION",
                        AuditCategory.SESSION,
                        draft.title,
                        "Membuat sesi opname tanggal ${draft.sessionDate} (Counter: ${draft.picCounter}, Checker: ${draft.picChecker})"
                    )
                    _events.tryEmit(
                        if (online) "Sesi opname berhasil dibuat."
                        else "Sesi dibuat offline. Siap input stok sekarang."
                    )
                    _selectedSessionId.value = sessionId
                    onCreated(sessionId)
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal membuat sesi opname.")
                }
        }
    }

    fun updateSessionMetadata(draft: SessionDraft, onUpdated: () -> Unit = {}) {
        val sessionId = draft.id
        if (sessionId == null || isReadOnlyNonCreator(sessionId)) {
            _events.tryEmit(CREATOR_ONLY_EDIT_MSG)
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.updateSessionMetadata(wsId, draft, online)
                .onSuccess {
                    logAudit(
                        wsId,
                        "UPDATE_SESSION",
                        AuditCategory.SESSION,
                        draft.title,
                        "Memperbarui info sesi (Counter: ${draft.picCounter}, Checker: ${draft.picChecker})"
                    )
                    _events.tryEmit(
                        if (online) "Informasi sesi diperbarui."
                        else "Perubahan sesi disimpan offline."
                    )
                    onUpdated()
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal memperbarui sesi.")
                }
        }
    }

    fun finishSession(session: OpnameSession) {
        if (!session.isCreatedBy(normalizedEmail) && !isAdmin.value) {
            _events.tryEmit("Hanya pembuat sesi atau Admin yang dapat menyelesaikan sesi ini.")
            return
        }
        if (session.parsedStatus == SessionStatus.SELESAI) {
            _events.tryEmit("Sesi sudah berstatus Selesai.")
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.updateSessionStatus(wsId, session.id, SessionStatus.SELESAI, online)
                .onSuccess {
                    logAudit(
                        wsId,
                        "FINISH_SESSION",
                        AuditCategory.SESSION,
                        session.title,
                        "Menyelesaikan & mengunci sesi milik ${session.creatorLabel}"
                    )
                    _events.tryEmit(
                        if (online) "Sesi \"${session.title}\" berhasil diselesaikan & dikunci."
                        else "Sesi ditandai selesai (offline)."
                    )
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menyelesaikan sesi opname.")
                }
        }
    }

    fun toggleSessionStatus(session: OpnameSession) {
        if (session.parsedStatus == SessionStatus.DRAFT) {
            finishSession(session)
            return
        }
        if (!isAdmin.value) {
            _events.tryEmit("Hanya Admin Utama atau Co-Admin yang dapat membuka kembali sesi yang sudah selesai.")
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.updateSessionStatus(wsId, session.id, SessionStatus.DRAFT, online)
                .onSuccess {
                    logAudit(
                        wsId,
                        "REOPEN_SESSION",
                        AuditCategory.SESSION,
                        session.title,
                        "Membuka kembali sesi (SELESAI → DRAFT) milik ${session.creatorLabel}"
                    )
                    val label = "Sesi \"${session.title}\" dibuka kembali ke status Draft."
                    _events.tryEmit(if (online) label else "$label (offline)")
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal membuka kembali sesi.")
                }
        }
    }

    fun archiveSession(session: OpnameSession, onArchived: () -> Unit = {}) {
        if (!isAdmin.value) {
            _events.tryEmit(ADMIN_ONLY_DELETE_MSG)
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            val entries = if (_selectedSessionId.value == session.id && currentEntries.isNotEmpty()) {
                currentEntries
            } else {
                repository.getEntriesForExport(wsId, session.id).getOrDefault(emptyList())
            }
            repository.archiveSessionWithEntries(wsId, session, entries, online)
                .onSuccess {
                    if (_selectedSessionId.value == session.id) {
                        _selectedSessionId.value = null
                    }
                    logAudit(
                        wsId,
                        "ARCHIVE_SESSION",
                        AuditCategory.ARCHIVE,
                        session.title,
                        "Memindahkan sesi (${entries.size} baris) ke Arsip 30 Hari"
                    )
                    _events.tryEmit(
                        if (online) "Sesi \"${session.title}\" dipindahkan ke Arsip (30 hari)."
                        else "Sesi diarsipkan offline (menunggu sinkron)."
                    )
                    onArchived()
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal mengarsipkan sesi.")
                }
        }
    }

    fun restoreArchivedSession(archive: ArchivedSession, onRestored: (String) -> Unit = {}) {
        if (!isAdmin.value) return
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.restoreArchivedSession(wsId, archive, online)
                .onSuccess { newId ->
                    logAudit(
                        wsId,
                        "RESTORE_SESSION",
                        AuditCategory.ARCHIVE,
                        archive.title,
                        "Memulihkan sesi dari arsip sebagai Draft (${archive.entryCount} baris)"
                    )
                    _events.tryEmit(
                        if (online) "Sesi \"${archive.title}\" berhasil dipulihkan sebagai Draft."
                        else "Sesi dipulihkan offline (menunggu sinkron)."
                    )
                    onRestored(newId)
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal memulihkan sesi dari arsip.")
                }
        }
    }

    fun permanentlyDeleteArchivedSession(archive: ArchivedSession, onDeleted: () -> Unit = {}) {
        if (!isAdmin.value) return
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.permanentlyDeleteArchivedSession(wsId, archive.id, online)
                .onSuccess {
                    logAudit(
                        wsId,
                        "PURGE_ARCHIVE",
                        AuditCategory.ARCHIVE,
                        archive.title,
                        "Menghapus permanen arsip sesi (${archive.entryCount} baris)"
                    )
                    _events.tryEmit("Arsip \"${archive.title}\" dihapus permanen.")
                    onDeleted()
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menghapus arsip sesi.")
                }
        }
    }

    fun cleanupExpiredArchives(isAuto: Boolean = false) {
        if (!isAdmin.value) return
        val wsId = requireWorkspaceId() ?: return
        val items = (archivedSessionsState.value as? UiState.Success)?.data?.items.orEmpty()
        if (items.isEmpty()) return
        viewModelScope.launch {
            val online = isOnline.value
            repository.cleanupExpiredArchives(wsId, items, online)
                .onSuccess { count ->
                    if (count > 0) {
                        logAudit(
                            wsId,
                            if (isAuto) "AUTO_CLEANUP_ARCHIVE" else "PURGE_ARCHIVE",
                            AuditCategory.ARCHIVE,
                            "Arsip Kedaluwarsa",
                            "Membersihkan $count arsip sesi yang telah melewati masa simpan ${AppConfig.ARCHIVE_RETENTION_DAYS} hari"
                        )
                        _events.tryEmit("$count arsip kedaluwarsa telah dibersihkan.")
                    } else if (!isAuto) {
                        _events.tryEmit("Tidak ada arsip yang kedaluwarsa.")
                    }
                }
                .onFailure { err ->
                    if (!isAuto) {
                        _events.tryEmit(err.localizedMessage ?: "Gagal membersihkan arsip kedaluwarsa.")
                    }
                }
        }
    }

    fun deleteSession(session: OpnameSession, onDeleted: () -> Unit = {}) {
        if (!isAdmin.value) {
            _events.tryEmit(ADMIN_ONLY_DELETE_MSG)
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            val entryIds = if (_selectedSessionId.value == session.id) {
                currentEntries.map { it.id }
            } else {
                repository.getEntriesForExport(wsId, session.id)
                    .getOrDefault(emptyList())
                    .map { it.id }
            }
            repository.deleteSession(wsId, session.id, entryIds, online)
                .onSuccess {
                    if (_selectedSessionId.value == session.id) {
                        _selectedSessionId.value = null
                    }
                    logAudit(
                        wsId,
                        "DELETE_SESSION",
                        AuditCategory.SESSION,
                        session.title,
                        "Menghapus permanen sesi (${entryIds.size} baris)"
                    )
                    _events.tryEmit(
                        if (online) "Sesi \"${session.title}\" dihapus permanen."
                        else "Sesi ditandai hapus (menunggu sinkron)."
                    )
                    onDeleted()
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menghapus sesi.")
                }
        }
    }

    fun deleteAllSessions(onComplete: () -> Unit = {}) {
        if (!isAdmin.value) {
            _events.tryEmit(ADMIN_ONLY_DELETE_MSG)
            return
        }
        if (_operationProgress.value != null) return
        val wsId = requireWorkspaceId() ?: return
        val targets = currentSessions
        if (targets.isEmpty()) {
            _events.tryEmit("Tidak ada sesi opname yang perlu dihapus.")
            return
        }
        viewModelScope.launch {
            val online = isOnline.value
            val deletedCount = AtomicInteger(0)
            val failedCount = AtomicInteger(0)
            val doneCount = AtomicInteger(0)
            _operationProgress.value = OperationProgress(
                title = "Menghapus Semua Sesi",
                detail = "Menyiapkan penghapusan…",
                current = 0,
                total = targets.size
            )
            try {
                for (chunk in targets.chunked(BULK_CONCURRENCY)) {
                    coroutineScope {
                        chunk.map { session ->
                            async {
                                val entryIds = if (_selectedSessionId.value == session.id) {
                                    currentEntries.map { it.id }
                                } else {
                                    repository.getEntriesForExport(wsId, session.id)
                                        .getOrDefault(emptyList())
                                        .map { it.id }
                                }
                                repository.deleteSession(wsId, session.id, entryIds, online)
                                    .onSuccess {
                                        deletedCount.incrementAndGet()
                                        if (_selectedSessionId.value == session.id) {
                                            _selectedSessionId.value = null
                                        }
                                    }
                                    .onFailure {
                                        failedCount.incrementAndGet()
                                    }
                                val done = doneCount.incrementAndGet()
                                _operationProgress.value = OperationProgress(
                                    title = "Menghapus Semua Sesi",
                                    detail = "Menghapus ${session.title}…",
                                    current = done,
                                    total = targets.size
                                )
                            }
                        }.awaitAll()
                    }
                }
                val deleted = deletedCount.get()
                val failed = failedCount.get()
                if (deleted > 0) {
                    logAudit(
                        wsId,
                        "DELETE_ALL_SESSIONS",
                        AuditCategory.SESSION,
                        "$deleted sesi",
                        "Menghapus permanen $deleted sesi opname" + if (failed > 0) " ($failed gagal)" else ""
                    )
                }
                when {
                    failed == 0 -> _events.tryEmit(
                        if (online) "$deleted sesi opname berhasil dihapus. Akun & Master Data tetap aman."
                        else "$deleted sesi ditandai hapus (menunggu sinkron)."
                    )
                    deleted == 0 -> _events.tryEmit("Gagal menghapus sesi opname.")
                    else -> _events.tryEmit("$deleted sesi dihapus, $failed gagal.")
                }
                onComplete()
            } finally {
                _operationProgress.value = null
            }
        }
    }

    fun recordMasterItemCount(
        sessionId: String,
        masterItem: MasterItem,
        actualQty: Double,
        note: String,
        silent: Boolean = false,
        customer: String = masterItem.customer
    ) {
        if (isReadOnlyNonCreator(sessionId)) {
            _events.tryEmit(CREATOR_ONLY_EDIT_MSG)
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.upsertEntry(
                workspaceId = wsId,
                sessionId = sessionId,
                masterItem = masterItem,
                actualQty = actualQty,
                note = note,
                currentEntries = currentEntries,
                isOnline = online,
                customer = customer
            ).onSuccess {
                scheduleSummaryReconciliation(wsId, sessionId)
                if (!silent) {
                    _events.tryEmit(
                        "${masterItem.itemCode}: baris baru ${QtyUtils.formatQty(actualQty)} ${masterItem.um}" +
                            if (online) "" else " (offline)"
                    )
                }
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Gagal menyimpan stok aktual.")
            }
        }
    }

    fun addUnlistedItem(
        sessionId: String,
        draft: UnlistedItemDraft
    ) {
        if (isReadOnlyNonCreator(sessionId)) {
            _events.tryEmit(CREATOR_ONLY_EDIT_MSG)
            return
        }
        val session = currentSessions.firstOrNull { it.id == sessionId }
        if (session?.parsedStatus != SessionStatus.DRAFT) {
            _events.tryEmit("Tidak dapat menambah barang temuan karena sesi sudah selesai.")
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.addUnlistedEntry(
                workspaceId = wsId,
                sessionId = sessionId,
                draft = draft,
                currentEntries = currentEntries,
                isOnline = online
            ).onSuccess { savedCode ->
                scheduleSummaryReconciliation(wsId, sessionId)
                val unit = draft.um.trim().ifBlank { "Pcs" }
                _events.tryEmit(
                    "Barang temuan $savedCode dicatat (${QtyUtils.formatQty(draft.actualQty)} $unit)" +
                        if (online) "" else " (offline)"
                )
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Gagal menyimpan barang temuan.")
            }
        }
    }

    fun adjustEntryStock(
        sessionId: String,
        entry: OpnameEntry,
        newActualQty: Double,
        newNote: String = entry.note,
        newCustomer: String = entry.customer
    ) {
        if (isReadOnlyNonCreator(sessionId)) {
            _events.tryEmit(CREATOR_ONLY_EDIT_MSG)
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.updateExistingEntry(
                workspaceId = wsId,
                sessionId = sessionId,
                entry = entry,
                newActualQty = newActualQty,
                newNote = newNote,
                currentEntries = currentEntries,
                isOnline = online,
                newCustomer = newCustomer
            ).onSuccess {
                scheduleSummaryReconciliation(wsId, sessionId)
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Gagal memperbarui jumlah stok.")
            }
        }
    }

    fun deleteEntry(sessionId: String, entry: OpnameEntry) {
        if (isReadOnlyNonCreator(sessionId)) {
            _events.tryEmit(CREATOR_ONLY_EDIT_MSG)
            return
        }
        val session = currentSessions.firstOrNull { it.id == sessionId }
        if (session?.parsedStatus != SessionStatus.DRAFT) {
            _events.tryEmit("Tidak dapat menghapus baris karena sesi sudah selesai.")
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.deleteEntry(wsId, sessionId, entry.id, currentEntries, online)
                .onSuccess {
                    scheduleSummaryReconciliation(wsId, sessionId)
                    _events.tryEmit("${entry.itemCode} dihapus dari sesi.")
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menghapus item dari sesi.")
                }
        }
    }

    private fun scheduleSummaryReconciliation(workspaceId: String, sessionId: String) {
        reconcileJob?.cancel()
        reconcileJob = viewModelScope.launch {
            delay(SUMMARY_RECONCILE_DELAY_MS)
            repository.reconcileSessionSummary(workspaceId, sessionId, isOnline.value)
        }
    }

    // Barcode matches Item Code; returns all matches when the same code exists in different Gudang/Location.
    fun findMastersByCode(rawCode: String): List<MasterItem> {
        val code = rawCode.trim()
        if (code.isEmpty()) return emptyList()
        return currentMasterItems.filter {
            it.itemCode.equals(code, ignoreCase = true)
        }
    }

    fun findMasterByCode(rawCode: String): MasterItem? =
        findMastersByCode(rawCode).firstOrNull()

    fun syncNow() {
        if (_isSyncing.value) return
        if (!isOnline.value) {
            _events.tryEmit("Perangkat sedang offline. Perubahan tersimpan lokal & otomatis tersinkron saat online.")
            return
        }
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val res = repository.syncPendingWrites()
                res.onSuccess { completed ->
                    if (completed) {
                        val stamp = SimpleDateFormat("HH:mm", Locale("id", "ID")).format(Date())
                        _lastSyncedLabel.value = stamp
                        _events.tryEmit("Semua data berhasil disinkronkan ke cloud.")
                    } else {
                        _events.tryEmit("Koneksi lambat. Sinkronisasi tetap berjalan di latar belakang.")
                    }
                }.onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menyinkronkan data.")
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun exportSessionWorkbook(
        session: OpnameSession,
        onReady: (fileName: String, bytes: ByteArray) -> Unit
    ) {
        if (!isAdmin.value) {
            _events.tryEmit("Hanya Admin yang dapat mengekspor laporan Excel.")
            return
        }
        if (_isExporting.value) return
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            _isExporting.value = true
            try {
                val entriesResult = if (_selectedSessionId.value == session.id && currentEntries.isNotEmpty()) {
                    Result.success(
                        currentEntries.sortedWith(
                            compareBy<OpnameEntry>({ it.itemCode.lowercase() }, { it.description.lowercase() })
                                .thenBy { it.countedAt ?: it.updatedAt ?: com.google.firebase.Timestamp(0, 0) }
                        )
                    )
                } else {
                    repository.getEntriesForExport(wsId, session.id)
                }
                entriesResult.onSuccess { entries ->
                    val (fileName, bytes) = withContext(Dispatchers.Default) {
                        val name = ExcelExporter.suggestedSessionFileName(session)
                        val data = ExcelExporter.buildSessionWorkbookBytes(session, entries)
                        name to data
                    }
                    logAudit(
                        wsId,
                        "EXPORT_EXCEL",
                        AuditCategory.SESSION,
                        fileName,
                        "Mengekspor sesi \"${session.title}\" (${entries.size} baris) ke Excel"
                    )
                    onReady(fileName, bytes)
                }.onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menyiapkan data ekspor.")
                }
            } finally {
                _isExporting.value = false
            }
        }
    }

    fun exportAllSessionsRecap(
        onReady: (fileName: String, bytes: ByteArray) -> Unit
    ) {
        if (!isAdmin.value) {
            _events.tryEmit("Hanya Admin yang dapat mengekspor rekap Excel.")
            return
        }
        if (_isExporting.value || _operationProgress.value != null) return
        val sessions = currentSessions
        if (sessions.isEmpty()) {
            _events.tryEmit("Belum ada sesi opname untuk diekspor.")
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            _isExporting.value = true
            _operationProgress.value = OperationProgress(
                title = "Membuat Rekap Excel",
                detail = "Mengambil data sesi…",
                current = 0,
                total = sessions.size
            )
            try {
                val doneCount = AtomicInteger(0)
                val pairs = mutableListOf<Pair<OpnameSession, List<OpnameEntry>>>()
                for (chunk in sessions.chunked(BULK_CONCURRENCY)) {
                    val chunkResults = coroutineScope {
                        chunk.map { session ->
                            async {
                                val entries = repository.getEntriesForExport(wsId, session.id)
                                    .getOrDefault(emptyList())
                                val done = doneCount.incrementAndGet()
                                _operationProgress.value = OperationProgress(
                                    title = "Membuat Rekap Excel",
                                    detail = "Membaca ${session.title}…",
                                    current = done,
                                    total = sessions.size
                                )
                                session to entries
                            }
                        }.awaitAll()
                    }
                    pairs.addAll(chunkResults)
                }
                _operationProgress.value = OperationProgress(
                    title = "Membuat Rekap Excel",
                    detail = "Menyusun workbook Excel (.xlsx)…"
                )
                val (fileName, bytes) = withContext(Dispatchers.Default) {
                    val name = ExcelExporter.suggestedRecapFileName()
                    val data = ExcelExporter.buildRecapWorkbookBytes(pairs)
                    name to data
                }
                logAudit(
                    wsId,
                    "EXPORT_EXCEL_ALL",
                    AuditCategory.SESSION,
                    fileName,
                    "Mengekspor rekap ${pairs.size} sesi opname ke Excel"
                )
                onReady(fileName, bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.tryEmit(e.localizedMessage ?: "Gagal membuat rekap Excel.")
            } finally {
                _isExporting.value = false
                _operationProgress.value = null
            }
        }
    }

    fun loadEntriesForPrint(
        session: OpnameSession,
        onReady: (List<OpnameEntry>) -> Unit
    ) {
        if (!isAdmin.value) {
            _events.tryEmit("Hanya Admin yang dapat mencetak Berita Acara.")
            return
        }
        val wsId = requireWorkspaceId() ?: return
        if (_selectedSessionId.value == session.id && entriesState.value is UiState.Success) {
            onReady(
                currentEntries.sortedWith(
                    compareBy<OpnameEntry>({ it.itemCode.lowercase() }, { it.description.lowercase() })
                        .thenBy { it.countedAt ?: it.updatedAt ?: com.google.firebase.Timestamp(0, 0) }
                )
            )
            return
        }
        viewModelScope.launch {
            repository.getEntriesForExport(wsId, session.id)
                .onSuccess { entries -> onReady(entries) }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal memuat data sesi untuk dicetak.")
                }
        }
    }

    fun exportMasterWorkbook(
        items: List<MasterItem> = currentMasterItems,
        onReady: (fileName: String, bytes: ByteArray) -> Unit
    ) {
        if (!isAdmin.value) {
            _events.tryEmit("Hanya Admin yang dapat mengekspor Master Data.")
            return
        }
        if (items.isEmpty()) {
            _events.tryEmit("Master Data masih kosong.")
            return
        }
        if (_isExporting.value) return
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            _isExporting.value = true
            try {
                val (fileName, bytes) = withContext(Dispatchers.Default) {
                    val name = ExcelExporter.suggestedMasterFileName()
                    val data = ExcelExporter.buildMasterDataWorkbookBytes(items)
                    name to data
                }
                logAudit(
                    wsId,
                    "EXPORT_MASTER",
                    AuditCategory.MASTER,
                    fileName,
                    "Mengekspor ${items.size} item Master Data ke Excel"
                )
                onReady(fileName, bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.tryEmit(e.localizedMessage ?: "Gagal mengekspor Master Data.")
            } finally {
                _isExporting.value = false
            }
        }
    }

    fun exportWorkspaceBackupJson(
        onReady: (fileName: String, bytes: ByteArray) -> Unit
    ) {
        if (!isAdmin.value) {
            _events.tryEmit("Hanya Admin atau Co-Admin yang dapat membuat backup.")
            return
        }
        if (_isExporting.value || _operationProgress.value != null) return
        val ws = activeWorkspace.value ?: return
        val sessions = currentSessions
        val masters = currentMasterItems
        val members = (membersState.value as? UiState.Success)?.data?.items.orEmpty()
        viewModelScope.launch {
            _isExporting.value = true
            _operationProgress.value = OperationProgress(
                title = "Membuat Backup JSON",
                detail = "Mengambil seluruh data sesi…",
                current = 0,
                total = sessions.size.coerceAtLeast(1)
            )
            try {
                val doneCount = AtomicInteger(0)
                val pairs = mutableListOf<Pair<OpnameSession, List<OpnameEntry>>>()
                for (chunk in sessions.chunked(BULK_CONCURRENCY)) {
                    val chunkResults = coroutineScope {
                        chunk.map { session ->
                            async {
                                val entries = repository.getEntriesForExport(ws.workspaceId, session.id)
                                    .getOrDefault(emptyList())
                                val done = doneCount.incrementAndGet()
                                _operationProgress.value = OperationProgress(
                                    title = "Membuat Backup JSON",
                                    detail = "Membaca ${session.title}…",
                                    current = done,
                                    total = sessions.size.coerceAtLeast(1)
                                )
                                session to entries
                            }
                        }.awaitAll()
                    }
                    pairs.addAll(chunkResults)
                }
                val (fileName, bytes) = withContext(Dispatchers.Default) {
                    val name = BackupAndReportHelper.suggestedBackupFileName()
                    val data = BackupAndReportHelper.buildWorkspaceBackupJsonBytes(
                        workspaceTitle = ws.title,
                        exportedByEmail = normalizedEmail.ifBlank { currentUserEmail },
                        masterItems = masters,
                        members = members,
                        sessionsWithEntries = pairs
                    )
                    name to data
                }
                logAudit(
                    ws.workspaceId,
                    "BACKUP_EXPORT",
                    AuditCategory.BACKUP,
                    fileName,
                    "Backup JSON: ${masters.size} master, ${sessions.size} sesi, ${members.size} anggota"
                )
                onReady(fileName, bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.tryEmit(e.localizedMessage ?: "Gagal membuat backup JSON.")
            } finally {
                _isExporting.value = false
                _operationProgress.value = null
            }
        }
    }

    fun restoreWorkspaceBackup(
        payload: BackupAndReportHelper.BackupRestorePayload,
        fileName: String
    ) {
        if (!isAdmin.value) {
            _events.tryEmit("Hanya Admin atau Co-Admin yang dapat memulihkan backup.")
            return
        }
        if (_isExporting.value || _operationProgress.value != null) return
        val ws = activeWorkspace.value ?: return
        val existingMasters = currentMasterItems
        val online = isOnline.value
        val totalWork = (payload.masterItems.size + payload.totalEntryCount + payload.sessions.size).coerceAtLeast(1)
        viewModelScope.launch {
            _isExporting.value = true
            _operationProgress.value = OperationProgress(
                title = "Memulihkan Backup JSON",
                detail = "Menyiapkan ${payload.masterItems.size} master & ${payload.sessions.size} sesi…",
                current = 0,
                total = totalWork
            )
            try {
                repository.restoreWorkspaceBackup(
                    workspaceId = ws.workspaceId,
                    payload = payload,
                    existingMasterItems = existingMasters,
                    isOnline = online,
                    onProgress = { done, total, detail ->
                        _operationProgress.value = OperationProgress(
                            title = "Memulihkan Backup JSON",
                            detail = detail,
                            current = done.coerceAtMost(total),
                            total = total.coerceAtLeast(1)
                        )
                    }
                ).onSuccess { result ->
                    logAudit(
                        ws.workspaceId,
                        "RESTORE_BACKUP",
                        AuditCategory.BACKUP,
                        fileName.ifBlank { "backup.json" },
                        "Merge restore: +${result.masterCreated} master baru, ${result.masterUpdated} diperbarui, ${result.sessionsRestored} sesi (${result.entriesRestored} baris)"
                    )
                    _events.tryEmit(
                        "Restore selesai: ${result.masterCreated} master baru, ${result.masterUpdated} diperbarui, ${result.sessionsRestored} sesi (${result.entriesRestored} baris)."
                    )
                }.onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal memulihkan backup JSON.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.tryEmit(e.localizedMessage ?: "Gagal memulihkan backup JSON.")
            } finally {
                _isExporting.value = false
                _operationProgress.value = null
            }
        }
    }

    private companion object {
        const val TAG = "StokOpnameVM"
        const val STOP_TIMEOUT_MS = 5000L
        const val BULK_CONCURRENCY = 5
        const val SUMMARY_RECONCILE_DELAY_MS = 900L
        const val CREATOR_ONLY_EDIT_MSG =
            "Hanya user yang membuat sesi stok opname ini yang dapat menginput atau mengedit."
        const val ADMIN_ONLY_DELETE_MSG =
            "Hanya Admin Utama atau Co-Admin yang dapat menghapus sesi atau master barang."
        fun prefKey(uid: String, suffix: String) = "single_ws_${uid}_$suffix"
    }
}
