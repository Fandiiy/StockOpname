package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ExcelExporter
import com.example.data.MasterItem
import com.example.data.MasterItemDraft
import com.example.data.NetworkMonitor
import com.example.data.OpnameEntry
import com.example.data.OpnameSession
import com.example.data.SessionDraft
import com.example.data.SessionStatus
import com.example.data.StockRepository
import com.example.data.SyncSnapshot
import com.example.data.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class StokOpnameViewModel(
    private val repository: StockRepository,
    private val networkMonitor: NetworkMonitor,
    val currentUserId: String
) : ViewModel() {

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

    private val _lastSyncedLabel = MutableStateFlow<String?>(null)
    val lastSyncedLabel: StateFlow<String?> = _lastSyncedLabel.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val masterItemsState: StateFlow<UiState<SyncSnapshot<List<MasterItem>>>> =
        repository.observeMasterItems(currentUserId)
            .map<SyncSnapshot<List<MasterItem>>, UiState<SyncSnapshot<List<MasterItem>>>> {
                UiState.Success(it)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Gagal memuat master data", root)
                emit(UiState.Error(root.localizedMessage ?: "Gagal memuat master data."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val sessionsState: StateFlow<UiState<SyncSnapshot<List<OpnameSession>>>> =
        repository.observeSessions(currentUserId)
            .map<SyncSnapshot<List<OpnameSession>>, UiState<SyncSnapshot<List<OpnameSession>>>> {
                UiState.Success(it)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Gagal memuat daftar sesi opname", root)
                emit(UiState.Error(root.localizedMessage ?: "Gagal memuat daftar sesi opname."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val entriesState: StateFlow<UiState<SyncSnapshot<List<OpnameEntry>>>> =
        _selectedSessionId
            .flatMapLatest { sessionId ->
                if (sessionId.isNullOrBlank()) {
                    flowOf<UiState<SyncSnapshot<List<OpnameEntry>>>>(
                        UiState.Success(SyncSnapshot(emptyList()))
                    )
                } else {
                    repository.observeEntries(currentUserId, sessionId)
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
                            emit(UiState.Error(root.localizedMessage ?: "Gagal memuat detail stok aktual."))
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

    // --- Master Data Actions ---

    fun saveMasterItem(draft: MasterItemDraft, onSaved: (String) -> Unit = {}) {
        viewModelScope.launch {
            val online = isOnline.value
            val result = repository.saveMasterItem(draft, online)
            result.onSuccess { id ->
                _events.tryEmit(
                    if (online) "Master barang berhasil disimpan."
                    else "Disimpan offline. Akan tersinkron otomatis saat online."
                )
                onSaved(id)
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Gagal menyimpan master barang.")
            }
        }
    }

    fun deleteMasterItem(item: MasterItem) {
        viewModelScope.launch {
            val online = isOnline.value
            repository.deleteMasterItem(item.id, online)
                .onSuccess {
                    _events.tryEmit(
                        if (online) "${item.name} dihapus dari master data."
                        else "${item.name} ditandai hapus (menunggu sinkron)."
                    )
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menghapus barang.")
                }
        }
    }

    fun importMasterCsv(rawCsv: String) {
        viewModelScope.launch {
            val parsed = ExcelExporter.parseMasterCsv(rawCsv)
            if (parsed.isEmpty()) {
                _events.tryEmit("Tidak ada baris valid. Format kolom: SKU, Nama, Barcode, Kategori, Satuan, Lokasi, Stok.")
                return@launch
            }
            val online = isOnline.value
            repository.importMasterItems(parsed, currentMasterItems, online)
                .onSuccess { count ->
                    _events.tryEmit(
                        if (online) "$count barang berhasil diimpor ke master data."
                        else "$count barang disimpan offline (menunggu sinkron)."
                    )
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal mengimpor file CSV.")
                }
        }
    }

    // --- Session Actions ---

    fun createSession(draft: SessionDraft, onCreated: (String) -> Unit = {}) {
        viewModelScope.launch {
            val online = isOnline.value
            repository.createSession(draft, online)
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
        viewModelScope.launch {
            val online = isOnline.value
            repository.updateSessionMetadata(draft, online)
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

    fun toggleSessionStatus(session: OpnameSession) {
        val next = if (session.parsedStatus == SessionStatus.DRAFT) {
            SessionStatus.SELESAI
        } else {
            SessionStatus.DRAFT
        }
        viewModelScope.launch {
            val online = isOnline.value
            repository.updateSessionStatus(session.id, next, online)
                .onSuccess {
                    val label = if (next == SessionStatus.SELESAI) {
                        "Sesi ditandai selesai."
                    } else {
                        "Sesi dibuka kembali untuk diedit."
                    }
                    _events.tryEmit(if (online) label else "$label (offline)")
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal mengubah status sesi.")
                }
        }
    }

    fun deleteSession(session: OpnameSession, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            val online = isOnline.value
            val entryIds = if (_selectedSessionId.value == session.id) {
                currentEntries.map { it.id }
            } else {
                repository.getEntriesForExport(session.id)
                    .getOrDefault(emptyList())
                    .map { it.id }
            }
            repository.deleteSession(session.id, entryIds, online)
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

    // --- Entry / Actual Stock Actions ---

    fun recordMasterItemCount(
        sessionId: String,
        masterItem: MasterItem,
        actualStock: Long,
        note: String,
        silent: Boolean = false
    ) {
        viewModelScope.launch {
            val online = isOnline.value
            repository.upsertEntry(
                sessionId = sessionId,
                masterItem = masterItem,
                actualStock = actualStock,
                note = note,
                currentEntries = currentEntries,
                isOnline = online
            ).onSuccess {
                if (!silent) {
                    _events.tryEmit(
                        "${masterItem.name}: $actualStock ${masterItem.unit}" +
                            if (online) "" else " (offline)"
                    )
                }
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Gagal menyimpan stok aktual.")
            }
        }
    }

    fun adjustEntryStock(
        sessionId: String,
        entry: OpnameEntry,
        newActualStock: Long,
        newNote: String = entry.note
    ) {
        viewModelScope.launch {
            val online = isOnline.value
            repository.updateExistingEntry(
                sessionId = sessionId,
                entry = entry,
                newActualStock = newActualStock,
                newNote = newNote,
                currentEntries = currentEntries,
                isOnline = online
            ).onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Gagal memperbarui jumlah stok.")
            }
        }
    }

    fun deleteEntry(sessionId: String, entry: OpnameEntry) {
        viewModelScope.launch {
            val online = isOnline.value
            repository.deleteEntry(sessionId, entry.id, currentEntries, online)
                .onSuccess {
                    _events.tryEmit("${entry.itemName} dihapus dari sesi.")
                }
                .onFailure { err ->
                    _events.tryEmit(err.localizedMessage ?: "Gagal menghapus item dari sesi.")
                }
        }
    }

    fun findMasterByCode(rawCode: String): MasterItem? {
        val code = rawCode.trim()
        if (code.isEmpty()) return null
        val list = currentMasterItems
        return list.firstOrNull { it.barcode.equals(code, ignoreCase = true) && it.barcode.isNotBlank() }
            ?: list.firstOrNull { it.sku.equals(code, ignoreCase = true) }
    }

    // --- Offline Sync ---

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

    // --- Excel Export ---

    fun exportSessionWorkbook(
        session: OpnameSession,
        onReady: (fileName: String, bytes: ByteArray) -> Unit
    ) {
        if (_isExporting.value) return
        viewModelScope.launch {
            _isExporting.value = true
            try {
                val entriesResult = if (_selectedSessionId.value == session.id && currentEntries.isNotEmpty()) {
                    Result.success(currentEntries.sortedBy { it.sku.lowercase() })
                } else {
                    repository.getEntriesForExport(session.id)
                }
                entriesResult.onSuccess { entries ->
                    val fileName = ExcelExporter.suggestedSessionFileName(session)
                    val bytes = ExcelExporter.buildSessionWorkbookBytes(session, entries)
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
        if (_isExporting.value) return
        val sessions = currentSessions
        if (sessions.isEmpty()) {
            _events.tryEmit("Belum ada sesi opname untuk diekspor.")
            return
        }
        viewModelScope.launch {
            _isExporting.value = true
            try {
                val pairs = mutableListOf<Pair<OpnameSession, List<OpnameEntry>>>()
                for (session in sessions) {
                    val entries = repository.getEntriesForExport(session.id).getOrDefault(emptyList())
                    pairs.add(session to entries)
                }
                val fileName = ExcelExporter.suggestedRecapFileName()
                val bytes = ExcelExporter.buildRecapWorkbookBytes(pairs)
                onReady(fileName, bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.tryEmit(e.localizedMessage ?: "Gagal membuat rekap Excel.")
            } finally {
                _isExporting.value = false
            }
        }
    }

    private companion object {
        const val TAG = "StokOpnameVM"
        const val STOP_TIMEOUT_MS = 5000L
    }
}
