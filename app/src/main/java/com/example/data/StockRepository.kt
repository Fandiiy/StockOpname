package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

object FirestoreProvider {
    @Volatile
    private var configuredDatabaseId: String? = null

    fun getDatabase(context: Context): FirebaseFirestore {
        val databaseId = context.applicationContext.getString(R.string.firestore_database_id)
        val db = FirebaseFirestore.getInstance(databaseId)
        if (configuredDatabaseId != databaseId) {
            synchronized(this) {
                if (configuredDatabaseId != databaseId) {
                    try {
                        val settings = FirebaseFirestoreSettings.Builder()
                            .setLocalCacheSettings(
                                PersistentCacheSettings.newBuilder()
                                    .setSizeBytes(100L * 1024L * 1024L)
                                    .build()
                            )
                            .build()
                        db.firestoreSettings = settings
                    } catch (_: IllegalStateException) {
                        // Firestore instance already started; keep existing persistent settings.
                    }
                    configuredDatabaseId = databaseId
                }
            }
        }
        return db
    }
}

class StockRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(FirestoreProvider.getDatabase(context))

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("Pengguna harus masuk dengan Google terlebih dahulu.")

    private fun userRoot(uid: String) = db.collection("users").document(uid)

    private fun masterCollection(uid: String) = userRoot(uid).collection("master_items")

    private fun sessionsCollection(uid: String) = userRoot(uid).collection("opname_sessions")

    private fun entriesCollection(uid: String, sessionId: String) =
        sessionsCollection(uid).document(sessionId).collection("entries")

    // --- Real-time Observers with MetadataChanges.INCLUDE for offline/pending tracking ---

    fun observeMasterItems(userId: String): Flow<SyncSnapshot<List<MasterItem>>> = flow {
        require(userId.isNotBlank()) { "UID tidak valid" }
        val path = "users/$userId/master_items"
        emitAll(
            masterCollection(userId)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val items = snapshot.documents
                        .mapNotNull { doc ->
                            doc.toObject(
                                MasterItem::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                        }
                        .sortedWith(compareBy({ it.sku.lowercase() }, { it.name.lowercase() }))
                    val pendingIds = snapshot.documents
                        .filter { it.metadata.hasPendingWrites() }
                        .map { it.id }
                        .toSet()
                    SyncSnapshot(
                        items = items,
                        hasPendingWrites = snapshot.metadata.hasPendingWrites(),
                        isFromCache = snapshot.metadata.isFromCache,
                        pendingDocIds = pendingIds
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeSessions(userId: String): Flow<SyncSnapshot<List<OpnameSession>>> = flow {
        require(userId.isNotBlank()) { "UID tidak valid" }
        val path = "users/$userId/opname_sessions"
        emitAll(
            sessionsCollection(userId)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val sessions = snapshot.documents
                        .mapNotNull { doc ->
                            doc.toObject(
                                OpnameSession::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                        }
                        .sortedWith(
                            compareByDescending<OpnameSession> { it.sessionDate }
                                .thenByDescending { it.createdAt ?: Timestamp(0, 0) }
                        )
                    val pendingIds = snapshot.documents
                        .filter { it.metadata.hasPendingWrites() }
                        .map { it.id }
                        .toSet()
                    SyncSnapshot(
                        items = sessions,
                        hasPendingWrites = snapshot.metadata.hasPendingWrites(),
                        isFromCache = snapshot.metadata.isFromCache,
                        pendingDocIds = pendingIds
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeEntries(
        userId: String,
        sessionId: String
    ): Flow<SyncSnapshot<List<OpnameEntry>>> = flow {
        require(userId.isNotBlank() && sessionId.isNotBlank()) { "ID sesi tidak valid" }
        val path = "users/$userId/opname_sessions/$sessionId/entries"
        emitAll(
            entriesCollection(userId, sessionId)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val entries = snapshot.documents
                        .mapNotNull { doc ->
                            doc.toObject(
                                OpnameEntry::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                        }
                        .sortedByDescending { it.updatedAt ?: it.countedAt ?: Timestamp(0, 0) }
                    val pendingIds = snapshot.documents
                        .filter { it.metadata.hasPendingWrites() }
                        .map { it.id }
                        .toSet()
                    SyncSnapshot(
                        items = entries,
                        hasPendingWrites = snapshot.metadata.hasPendingWrites(),
                        isFromCache = snapshot.metadata.isFromCache,
                        pendingDocIds = pendingIds
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    // --- Offline-friendly mutations ---
    // Note: Firestore's .await() on write completes only when the server acknowledges.
    // When offline, the write is immediately committed to the local disk cache and queued.
    // We use withTimeoutOrNull(WRITE_ACK_TIMEOUT_MS) only when checking sync; actually returning
    // immediately after enqueueing via non-blocking commit when offline keeps UI blazing fast!

    private suspend fun awaitWriteOrQueued(
        task: com.google.android.gms.tasks.Task<Void>,
        isOnline: Boolean
    ): Boolean {
        if (!isOnline) {
            // Write is already written to local persistent cache & queued for sync.
            return false
        }
        return withTimeoutOrNull(ONLINE_ACK_TIMEOUT_MS) {
            task.await()
            true
        } ?: false
    }

    suspend fun saveMasterItem(
        draft: MasterItemDraft,
        isOnline: Boolean
    ): Result<String> {
        var docPath = "users/unauthenticated/master_items"
        return try {
            val uid = requireUserId()
            val sku = draft.sku.trim().take(64)
            val name = draft.name.trim().take(120)
            val unit = draft.unit.trim().ifBlank { "Pcs" }.take(24)
            val barcode = draft.barcode.trim().take(64)
            val category = draft.category.trim().take(60)
            val location = draft.location.trim().take(60)
            val systemStock = draft.systemStock.coerceIn(0L, 1_000_000_000L)

            require(sku.isNotEmpty()) { "SKU wajib diisi" }
            require(name.isNotEmpty()) { "Nama barang wajib diisi" }

            val col = masterCollection(uid)
            val isCreate = draft.id.isNullOrBlank()
            val docRef = if (isCreate) col.document() else col.document(draft.id!!)
            docPath = docRef.path

            val writeTask = if (isCreate) {
                val payload = mapOf(
                    "sku" to sku,
                    "barcode" to barcode,
                    "name" to name,
                    "category" to category,
                    "unit" to unit,
                    "location" to location,
                    "systemStock" to systemStock,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload)
            } else {
                val payload = mapOf(
                    "sku" to sku,
                    "barcode" to barcode,
                    "name" to name,
                    "category" to category,
                    "unit" to unit,
                    "location" to location,
                    "systemStock" to systemStock,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(payload)
            }

            awaitWriteOrQueued(writeTask, isOnline)
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                if (draft.id.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE,
                docPath
            )
            Result.failure(e)
        }
    }

    suspend fun deleteMasterItem(itemId: String, isOnline: Boolean): Result<Unit> {
        var docPath = "users/unauthenticated/master_items/$itemId"
        return try {
            val uid = requireUserId()
            require(itemId.isNotBlank()) { "ID barang tidak valid" }
            val docRef = masterCollection(uid).document(itemId)
            docPath = docRef.path
            awaitWriteOrQueued(docRef.delete(), isOnline)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun importMasterItems(
        items: List<MasterItemDraft>,
        existingItems: List<MasterItem>,
        isOnline: Boolean
    ): Result<Int> {
        var path = "users/unauthenticated/master_items"
        return try {
            val uid = requireUserId()
            path = "users/$uid/master_items"
            if (items.isEmpty()) return Result.success(0)

            val existingBySku = existingItems.associateBy { it.sku.trim().lowercase() }
            val chunks = items.chunked(400)
            var count = 0
            for (chunk in chunks) {
                val batch = db.batch()
                for (draft in chunk) {
                    val sku = draft.sku.trim().take(64)
                    val name = draft.name.trim().take(120)
                    if (sku.isEmpty() || name.isEmpty()) continue
                    val unit = draft.unit.trim().ifBlank { "Pcs" }.take(24)
                    val barcode = draft.barcode.trim().take(64)
                    val category = draft.category.trim().take(60)
                    val location = draft.location.trim().take(60)
                    val stock = draft.systemStock.coerceIn(0L, 1_000_000_000L)

                    val existing = existingBySku[sku.lowercase()]
                    if (existing != null) {
                        batch.update(
                            masterCollection(uid).document(existing.id),
                            mapOf(
                                "barcode" to barcode,
                                "name" to name,
                                "category" to category,
                                "unit" to unit,
                                "location" to location,
                                "systemStock" to stock,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    } else {
                        val docRef = masterCollection(uid).document()
                        batch.set(
                            docRef,
                            mapOf(
                                "sku" to sku,
                                "barcode" to barcode,
                                "name" to name,
                                "category" to category,
                                "unit" to unit,
                                "location" to location,
                                "systemStock" to stock,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                    count++
                }
                awaitWriteOrQueued(batch.commit(), isOnline)
            }
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun createSession(
        draft: SessionDraft,
        isOnline: Boolean
    ): Result<String> {
        var docPath = "users/unauthenticated/opname_sessions"
        return try {
            val uid = requireUserId()
            val title = draft.title.trim().take(100)
            val date = draft.sessionDate.trim()
            val picCounter = draft.picCounter.trim().take(80)
            val picChecker = draft.picChecker.trim().take(80)
            val warehouse = draft.warehouse.trim().take(80)
            val notes = draft.notes.trim().take(400)

            require(DATE_REGEX.matches(date)) { "Format tanggal harus YYYY-MM-DD" }
            require(title.isNotEmpty()) { "Judul sesi wajib diisi" }
            require(picCounter.isNotEmpty()) { "PIC Counter wajib diisi" }
            require(picChecker.isNotEmpty()) { "PIC Checker wajib diisi" }

            val docRef = sessionsCollection(uid).document()
            docPath = docRef.path
            val payload = mapOf(
                "sessionDate" to date,
                "title" to title,
                "warehouse" to warehouse,
                "picCounter" to picCounter,
                "picChecker" to picChecker,
                "notes" to notes,
                "status" to SessionStatus.DRAFT.wireValue,
                "totalItems" to 0L,
                "matchedItems" to 0L,
                "varianceItems" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            awaitWriteOrQueued(docRef.set(payload), isOnline)
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateSessionMetadata(
        draft: SessionDraft,
        isOnline: Boolean
    ): Result<Unit> {
        val sessionId = draft.id ?: return Result.failure(IllegalArgumentException("ID sesi kosong"))
        var docPath = "users/unauthenticated/opname_sessions/$sessionId"
        return try {
            val uid = requireUserId()
            val title = draft.title.trim().take(100)
            val date = draft.sessionDate.trim()
            val picCounter = draft.picCounter.trim().take(80)
            val picChecker = draft.picChecker.trim().take(80)
            val warehouse = draft.warehouse.trim().take(80)
            val notes = draft.notes.trim().take(400)

            require(DATE_REGEX.matches(date)) { "Format tanggal harus YYYY-MM-DD" }
            require(title.isNotEmpty()) { "Judul sesi wajib diisi" }
            require(picCounter.isNotEmpty()) { "PIC Counter wajib diisi" }
            require(picChecker.isNotEmpty()) { "PIC Checker wajib diisi" }

            val docRef = sessionsCollection(uid).document(sessionId)
            docPath = docRef.path
            val payload = mapOf(
                "sessionDate" to date,
                "title" to title,
                "warehouse" to warehouse,
                "picCounter" to picCounter,
                "picChecker" to picChecker,
                "notes" to notes,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            awaitWriteOrQueued(docRef.update(payload), isOnline)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateSessionStatus(
        sessionId: String,
        newStatus: SessionStatus,
        isOnline: Boolean
    ): Result<Unit> {
        var docPath = "users/unauthenticated/opname_sessions/$sessionId"
        return try {
            val uid = requireUserId()
            val docRef = sessionsCollection(uid).document(sessionId)
            docPath = docRef.path
            val payload = mapOf(
                "status" to newStatus.wireValue,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            awaitWriteOrQueued(docRef.update(payload), isOnline)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteSession(
        sessionId: String,
        entryIds: List<String>,
        isOnline: Boolean
    ): Result<Unit> {
        var docPath = "users/unauthenticated/opname_sessions/$sessionId"
        return try {
            val uid = requireUserId()
            docPath = sessionsCollection(uid).document(sessionId).path
            val chunks = entryIds.chunked(400)
            for (chunk in chunks) {
                val batch = db.batch()
                chunk.forEach { eid ->
                    batch.delete(entriesCollection(uid, sessionId).document(eid))
                }
                awaitWriteOrQueued(batch.commit(), isOnline)
            }
            awaitWriteOrQueued(sessionsCollection(uid).document(sessionId).delete(), isOnline)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertEntry(
        sessionId: String,
        masterItem: MasterItem,
        actualStock: Long,
        note: String,
        currentEntries: List<OpnameEntry>,
        isOnline: Boolean
    ): Result<Unit> {
        var docPath = "users/unauthenticated/opname_sessions/$sessionId/entries/${masterItem.id}"
        return try {
            val uid = requireUserId()
            require(sessionId.isNotBlank() && masterItem.id.isNotBlank()) {
                "ID sesi atau master barang tidak valid"
            }

            val clampedActual = actualStock.coerceIn(0L, 1_000_000_000L)
            val systemStock = masterItem.systemStock.coerceIn(0L, 1_000_000_000L)
            val variance = clampedActual - systemStock
            val cleanNote = note.trim().take(240)
            val entryId = masterItem.id
            val existingEntry = currentEntries.firstOrNull { it.id == entryId }

            val entryRef = entriesCollection(uid, sessionId).document(entryId)
            val sessionRef = sessionsCollection(uid).document(sessionId)
            docPath = entryRef.path

            val projectedList = currentEntries
                .filterNot { it.id == entryId } + OpnameEntry(
                id = entryId,
                masterItemId = masterItem.id,
                sku = masterItem.sku,
                barcode = masterItem.barcode,
                itemName = masterItem.name,
                category = masterItem.category,
                unit = masterItem.unit,
                location = masterItem.location,
                systemStock = systemStock,
                actualStock = clampedActual,
                variance = variance,
                note = cleanNote
            )
            val counts = SessionSummaryCounts.fromEntries(projectedList)

            val batch = db.batch()
            if (existingEntry == null) {
                batch.set(
                    entryRef,
                    mapOf(
                        "masterItemId" to masterItem.id,
                        "sku" to masterItem.sku.take(64),
                        "barcode" to masterItem.barcode.take(64),
                        "itemName" to masterItem.name.take(120),
                        "category" to masterItem.category.take(60),
                        "unit" to masterItem.unit.ifBlank { "Pcs" }.take(24),
                        "location" to masterItem.location.take(60),
                        "systemStock" to systemStock,
                        "actualStock" to clampedActual,
                        "variance" to variance,
                        "note" to cleanNote,
                        "countedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.update(
                    entryRef,
                    mapOf(
                        "sku" to masterItem.sku.take(64),
                        "barcode" to masterItem.barcode.take(64),
                        "itemName" to masterItem.name.take(120),
                        "category" to masterItem.category.take(60),
                        "unit" to masterItem.unit.ifBlank { "Pcs" }.take(24),
                        "location" to masterItem.location.take(60),
                        "systemStock" to systemStock,
                        "actualStock" to clampedActual,
                        "variance" to variance,
                        "note" to cleanNote,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            batch.update(
                sessionRef,
                mapOf(
                    "totalItems" to counts.totalItems,
                    "matchedItems" to counts.matchedItems,
                    "varianceItems" to counts.varianceItems,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            awaitWriteOrQueued(batch.commit(), isOnline)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateExistingEntry(
        sessionId: String,
        entry: OpnameEntry,
        newActualStock: Long,
        newNote: String,
        currentEntries: List<OpnameEntry>,
        isOnline: Boolean
    ): Result<Unit> {
        var docPath = "users/unauthenticated/opname_sessions/$sessionId/entries/${entry.id}"
        return try {
            val uid = requireUserId()
            val clampedActual = newActualStock.coerceIn(0L, 1_000_000_000L)
            val systemStock = entry.systemStock.coerceIn(0L, 1_000_000_000L)
            val variance = clampedActual - systemStock
            val cleanNote = newNote.trim().take(240)

            val entryRef = entriesCollection(uid, sessionId).document(entry.id)
            val sessionRef = sessionsCollection(uid).document(sessionId)
            docPath = entryRef.path

            val projectedList = currentEntries.map {
                if (it.id == entry.id) {
                    it.copy(actualStock = clampedActual, variance = variance, note = cleanNote)
                } else it
            }
            val counts = SessionSummaryCounts.fromEntries(projectedList)

            val batch = db.batch()
            batch.update(
                entryRef,
                mapOf(
                    "actualStock" to clampedActual,
                    "variance" to variance,
                    "note" to cleanNote,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                sessionRef,
                mapOf(
                    "totalItems" to counts.totalItems,
                    "matchedItems" to counts.matchedItems,
                    "varianceItems" to counts.varianceItems,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            awaitWriteOrQueued(batch.commit(), isOnline)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteEntry(
        sessionId: String,
        entryId: String,
        currentEntries: List<OpnameEntry>,
        isOnline: Boolean
    ): Result<Unit> {
        var docPath = "users/unauthenticated/opname_sessions/$sessionId/entries/$entryId"
        return try {
            val uid = requireUserId()
            val entryRef = entriesCollection(uid, sessionId).document(entryId)
            val sessionRef = sessionsCollection(uid).document(sessionId)
            docPath = entryRef.path

            val projected = currentEntries.filterNot { it.id == entryId }
            val counts = SessionSummaryCounts.fromEntries(projected)

            val batch = db.batch()
            batch.delete(entryRef)
            batch.update(
                sessionRef,
                mapOf(
                    "totalItems" to counts.totalItems,
                    "matchedItems" to counts.matchedItems,
                    "varianceItems" to counts.varianceItems,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            awaitWriteOrQueued(batch.commit(), isOnline)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun getEntriesForExport(sessionId: String): Result<List<OpnameEntry>> {
        var path = "users/unauthenticated/opname_sessions/$sessionId/entries"
        return try {
            val uid = requireUserId()
            path = "users/$uid/opname_sessions/$sessionId/entries"
            val snapshot = entriesCollection(uid, sessionId)
                .get(Source.DEFAULT)
                .await()
            val items = snapshot.documents
                .mapNotNull { doc ->
                    doc.toObject(
                        OpnameEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .sortedWith(compareBy({ it.sku.lowercase() }, { it.itemName.lowercase() }))
            Result.success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun syncPendingWrites(): Result<Boolean> {
        return try {
            requireUserId()
            val completed = withTimeoutOrNull(SYNC_TIMEOUT_MS) {
                db.waitForPendingWrites().await()
                true
            } ?: false
            Result.success(completed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "waitForPendingWrites")
            Result.failure(e)
        }
    }

    companion object {
        private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
        private const val ONLINE_ACK_TIMEOUT_MS = 2500L
        private const val SYNC_TIMEOUT_MS = 10000L
    }
}
