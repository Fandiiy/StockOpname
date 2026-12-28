package com.example.ui

import android.content.SharedPreferences
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppConfig
import com.example.data.ExcelExporter
import com.example.data.MasterItem
import com.example.data.MasterItemDraft
import com.example.data.MemberDraft
import com.example.data.NetworkMonitor
import com.example.data.OperationProgress
import com.example.data.OpnameEntry
import com.example.data.OpnameSession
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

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
        MutableStateFlow<WorkspaceAccessState>(
            WorkspaceAccessState.Authorized(defaultAdminWorkspace)
        ).asStateFlow()
    } else {
        accessRefreshTrigger
            .flatMapLatest {
                combine(
                    repository.observePrimaryWorkspaceId().onStart { emit(null) },
                    repository.observeMemberInvites(normalizedEmail)
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            Log.w(TAG, "Gagal memuat status akses akun", firestoreError ?: error)
                            emit(emptyList())
                        }
                ) { primaryWsId, invites ->
                    val chosen = if (!primaryWsId.isNullOrBlank()) {
                        invites.firstOrNull { it.workspaceId == primaryWsId }
                    } else {
                        invites.firstOrNull()
                    }
                    if (chosen != null) {
                        val ws = WorkspaceInfo(
                            workspaceId = chosen.workspaceId,
                            title = chosen.workspaceTitle.ifBlank { AppConfig.DEFAULT_WORKSPACE_TITLE },
                            ownerEmail = chosen.ownerEmail.ifBlank { AppConfig.DEFAULT_ADMIN_EMAIL },
                            role = chosen.parsedRole,
                            isOwner = false
                        )
                        saveCachedWorkspace(ws)
                        WorkspaceAccessState.Authorized(ws)
                    } else {
                        val cached = loadCachedWorkspace()
                        if (!isOnline.value && cached != null) {
                            WorkspaceAccessState.Authorized(cached)
                        } else {
                            clearCachedWorkspace()
                            WorkspaceAccessState.Unauthorized(
                                email = normalizedEmail.ifBlank { currentUserEmail },
                                displayName = currentUserName
                            )
                        }
                    }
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
        combine(activeWorkspaceIdFlow, dataRefreshTrigger) { wsId, _ -> wsId }
            .flatMapLatest { wsId ->
                if (wsId.isNullOrBlank()) {
                    flowOf<UiState<SyncSnapshot<List<OpnameSession>>>>(
                        UiState.Success(SyncSnapshot(emptyList()))
                    )
                } else {
                    repository.observeSessions(wsId)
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
        if (!isDefaultAdmin) {
            _events.tryEmit(DEFAULT_ADMIN_DELETE_ONLY_MSG)
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.deleteMasterItem(wsId, item.id, online)
                .onSuccess {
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

    fun deleteAllMasterItems(onComplete: () -> Unit = {}) {
        if (!isDefaultAdmin) {
            _events.tryEmit(DEFAULT_ADMIN_DELETE_ONLY_MSG)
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
        if (!session.isCreatedBy(normalizedEmail)) {
            _events.tryEmit(CREATOR_ONLY_EDIT_MSG)
            return
        }
        if (!isAdmin.value) {
            _events.tryEmit("Hanya Admin pembuat sesi yang dapat membuka kembali sesi yang sudah selesai.")
            return
        }
        val wsId = requireWorkspaceId() ?: return
        viewModelScope.launch {
            val online = isOnline.value
            repository.updateSessionStatus(wsId, session.id, SessionStatus.DRAFT, online)
                .onSuccess {
                    val label = "Sesi dibuka kembali untuk diedit."
                    _events.tryEmit(if (online) label else "$label (offline)")
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal membuka kembali sesi.")
                }
        }
    }

    fun deleteSession(session: OpnameSession, onDeleted: () -> Unit = {}) {
        if (!isDefaultAdmin) {
            _events.tryEmit(DEFAULT_ADMIN_DELETE_ONLY_MSG)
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
                    _events.tryEmit(
                        if (online) "Sesi \"${session.title}\" dihapus."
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
        if (!isDefaultAdmin) {
            _events.tryEmit(DEFAULT_ADMIN_DELETE_ONLY_MSG)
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
        silent: Boolean = false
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
                isOnline = online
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
        newNote: String = entry.note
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
                isOnline = online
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

    private companion object {
        const val TAG = "StokOpnameVM"
        const val STOP_TIMEOUT_MS = 5000L
        const val BULK_CONCURRENCY = 5
        const val SUMMARY_RECONCILE_DELAY_MS = 900L
        const val CREATOR_ONLY_EDIT_MSG =
            "Hanya user yang membuat sesi stok opname ini yang dapat menginput atau mengedit."
        const val DEFAULT_ADMIN_DELETE_ONLY_MSG =
            "Hanya akun Admin Default (${AppConfig.DEFAULT_ADMIN_EMAIL}) yang dapat menghapus sesi atau master barang."
        fun prefKey(uid: String, suffix: String) = "single_ws_${uid}_$suffix"
    }
}
