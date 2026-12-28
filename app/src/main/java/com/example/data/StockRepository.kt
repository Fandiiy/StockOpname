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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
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

    private fun workspaceRoot(workspaceId: String) = db.collection("users").document(workspaceId)

    private fun membersCollection(workspaceId: String) = workspaceRoot(workspaceId).collection("members")

    private fun invitesCollection(normalizedEmail: String) =
        db.collection("member_invites").document(normalizedEmail).collection("workspaces")

    private fun masterCollection(workspaceId: String) = workspaceRoot(workspaceId).collection("master_items")

    private fun sessionsCollection(workspaceId: String) = workspaceRoot(workspaceId).collection("opname_sessions")

    private fun entriesCollection(workspaceId: String, sessionId: String) =
        sessionsCollection(workspaceId).document(sessionId).collection("entries")

    private fun primaryConfigDoc() = db.collection("app_config").document("primary_workspace")

    suspend fun ensurePrimaryWorkspace(
        workspaceId: String,
        workspaceTitle: String,
        isOnline: Boolean
    ): Result<Unit> {
        val path = "app_config/primary_workspace"
        return try {
            requireUserId()
            val cleanTitle = workspaceTitle.trim().ifBlank { AppConfig.DEFAULT_WORKSPACE_TITLE }.take(100)
            val payload = mapOf(
                "workspaceId" to workspaceId,
                "workspaceTitle" to cleanTitle,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            awaitWriteOrQueued(primaryConfigDoc().set(payload), isOnline)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observePrimaryWorkspaceId(): Flow<String?> = flow {
        val path = "app_config/primary_workspace"
        emitAll(
            primaryConfigDoc()
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    snapshot.getString("workspaceId")?.takeIf { it.isNotBlank() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser != null) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    emit(null)
                }
        )
    }

    /**
     * Strictly verifies whether a signed-in Google account is allowed to enter the app.
     * - Default Admin (muhamadirfandi09@gmail.com) is always Allowed.
     * - Other accounts MUST have a valid registration invite for the primary workspace.
     * - Offline unregistered accounts cannot bypass verification.
     */
    suspend fun verifyAccountAccess(
        rawEmail: String,
        isOnline: Boolean
    ): AccountAccessCheck {
        val email = rawEmail.trim().lowercase()
        if (email.isEmpty()) {
            return AccountAccessCheck.Denied(rawEmail)
        }
        if (AppConfig.isDefaultAdminEmail(email)) {
            return AccountAccessCheck.Allowed
        }

        val source = if (isOnline) Source.SERVER else Source.CACHE
        return try {
            val primaryWsId = try {
                primaryConfigDoc().get(source).await().getString("workspaceId")?.takeIf { it.isNotBlank() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

            val inviteSnap = invitesCollection(email).get(source).await()
            val invites = inviteSnap.documents.mapNotNull { doc ->
                doc.toObject(MemberInvite::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            val matched = if (!primaryWsId.isNullOrBlank()) {
                invites.any { it.workspaceId == primaryWsId }
            } else {
                invites.isNotEmpty()
            }
            if (matched) AccountAccessCheck.Allowed else AccountAccessCheck.Denied(email)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isOnline) {
                AccountAccessCheck.OfflineError(
                    "Tidak dapat memverifikasi pendaftaran akun saat offline. Hubungkan internet lalu coba masuk kembali."
                )
            } else {
                // Retry once against default source if server had a transient error, otherwise block.
                try {
                    val cachedSnap = invitesCollection(email).get(Source.CACHE).await()
                    if (!cachedSnap.isEmpty) {
                        AccountAccessCheck.Allowed
                    } else {
                        handleFirestoreError(e, OperationType.LIST, "member_invites/$email/workspaces")
                        AccountAccessCheck.OfflineError(
                            "Gagal memverifikasi akses akun. Pastikan koneksi internet stabil lalu coba lagi."
                        )
                    }
                } catch (_: Exception) {
                    handleFirestoreError(e, OperationType.LIST, "member_invites/$email/workspaces")
                    AccountAccessCheck.OfflineError(
                        "Gagal memverifikasi akses akun. Pastikan koneksi internet stabil lalu coba lagi."
                    )
                }
            }
        }
    }

    fun observeMemberInvites(userEmail: String): Flow<List<MemberInvite>> = flow {
        val normalized = userEmail.trim().lowercase()
        if (normalized.isEmpty()) {
            emit(emptyList())
            return@flow
        }
        val path = "member_invites/$normalized/workspaces"
        emitAll(
            invitesCollection(normalized)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    snapshot.documents
                        .mapNotNull { doc ->
                            doc.toObject(
                                MemberInvite::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                        }
                        .sortedBy { it.workspaceTitle.lowercase() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser != null) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeWorkspaceMembers(workspaceId: String): Flow<SyncSnapshot<List<WorkspaceMember>>> = flow {
        require(workspaceId.isNotBlank()) { "Workspace ID tidak valid" }
        val path = "users/$workspaceId/members"
        emitAll(
            membersCollection(workspaceId)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val members = snapshot.documents
                        .mapNotNull { doc ->
                            doc.toObject(
                                WorkspaceMember::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                        }
                        .sortedWith(
                            compareBy<WorkspaceMember> { if (it.parsedRole == UserRole.ADMIN) 0 else 1 }
                                .thenBy { it.displayName.lowercase() }
                        )
                    val pendingIds = snapshot.documents
                        .filter { it.metadata.hasPendingWrites() }
                        .map { it.id }
                        .toSet()
                    SyncSnapshot(
                        items = members,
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
                    if (toLog != null && auth.currentUser != null) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertWorkspaceMember(
        workspaceId: String,
        ownerEmail: String,
        workspaceTitle: String,
        draft: MemberDraft,
        existingMember: WorkspaceMember? = null,
        isOnline: Boolean
    ): Result<Unit> {
        val email = draft.email.trim().lowercase()
        var docPath = "users/$workspaceId/members/$email"
        return try {
            val actorUid = requireUserId()
            val actorEmail = auth.currentUser?.email.orEmpty().trim().lowercase()
            require(EMAIL_REGEX.matches(email)) { "Format email Google tidak valid." }
            val displayName = draft.displayName.trim().take(80)
            require(displayName.isNotEmpty()) { "Nama / keterangan akun wajib diisi." }
            val cleanTitle = workspaceTitle.trim().take(100)
            val cleanOwnerEmail = ownerEmail.trim().lowercase().take(120)

            val memberRef = membersCollection(workspaceId).document(email)
            val inviteRef = invitesCollection(email).document(workspaceId)
            docPath = memberRef.path

            val batch = db.batch()
            if (existingMember == null) {
                batch.set(
                    memberRef,
                    mapOf(
                        "email" to email,
                        "displayName" to displayName,
                        "role" to draft.role.wireValue,
                        "workspaceTitle" to cleanTitle,
                        "addedByUid" to actorUid,
                        "addedByEmail" to actorEmail,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    inviteRef,
                    mapOf(
                        "workspaceId" to workspaceId,
                        "workspaceTitle" to cleanTitle,
                        "ownerEmail" to cleanOwnerEmail,
                        "role" to draft.role.wireValue,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.update(
                    memberRef,
                    mapOf(
                        "displayName" to displayName,
                        "role" to draft.role.wireValue,
                        "workspaceTitle" to cleanTitle,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    inviteRef,
                    mapOf(
                        "workspaceTitle" to cleanTitle,
                        "ownerEmail" to cleanOwnerEmail,
                        "role" to draft.role.wireValue,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            awaitWriteOrQueued(batch.commit(), isOnline)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                if (existingMember == null) OperationType.CREATE else OperationType.UPDATE,
                docPath
            )
            Result.failure(e)
        }
    }

    suspend fun removeWorkspaceMember(
        workspaceId: String,
        memberEmail: String,
        isOnline: Boolean
    ): Result<Unit> {
        val email = memberEmail.trim().lowercase()
        var docPath = "users/$workspaceId/members/$email"
        return try {
            requireUserId()
            require(email.isNotEmpty()) { "Email anggota tidak valid" }
            val memberRef = membersCollection(workspaceId).document(email)
            val inviteRef = invitesCollection(email).document(workspaceId)
            docPath = memberRef.path

            val batch = db.batch()
            batch.delete(memberRef)
            batch.delete(inviteRef)
            awaitWriteOrQueued(batch.commit(), isOnline)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    fun observeMasterItems(workspaceId: String): Flow<SyncSnapshot<List<MasterItem>>> = flow {
        require(workspaceId.isNotBlank()) { "Workspace ID tidak valid" }
        val path = "users/$workspaceId/master_items"
        emitAll(
            masterCollection(workspaceId)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val items = snapshot.documents
                        .mapNotNull { doc ->
                            doc.toObject(
                                MasterItem::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                        }
                        .sortedWith(compareBy({ it.itemCode.lowercase() }, { it.description.lowercase() }))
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
                    if (toLog != null && auth.currentUser != null) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
                .flowOn(Dispatchers.Default)
        )
    }

    fun observeSessions(workspaceId: String): Flow<SyncSnapshot<List<OpnameSession>>> = flow {
        require(workspaceId.isNotBlank()) { "Workspace ID tidak valid" }
        val path = "users/$workspaceId/opname_sessions"
        emitAll(
            sessionsCollection(workspaceId)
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
                    if (toLog != null && auth.currentUser != null) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
                .flowOn(Dispatchers.Default)
        )
    }

    fun observeEntries(
        workspaceId: String,
        sessionId: String
    ): Flow<SyncSnapshot<List<OpnameEntry>>> = flow {
        require(workspaceId.isNotBlank() && sessionId.isNotBlank()) { "ID sesi tidak valid" }
        val path = "users/$workspaceId/opname_sessions/$sessionId/entries"
        emitAll(
            entriesCollection(workspaceId, sessionId)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val entries = snapshot.documents
                        .mapNotNull { doc ->
                            doc.toObject(
                                OpnameEntry::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                        }
                        .sortedWith(
                            compareByDescending<OpnameEntry> { it.updatedAt ?: it.countedAt ?: Timestamp(0, 0) }
                                .thenByDescending { it.countedAt ?: Timestamp(0, 0) }
                        )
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
                    if (toLog != null && auth.currentUser != null) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
                .flowOn(Dispatchers.Default)
        )
    }

    private suspend fun awaitWriteOrQueued(
        task: com.google.android.gms.tasks.Task<Void>,
        isOnline: Boolean
    ): Boolean {
        if (!isOnline) {
            return false
        }
        return withTimeoutOrNull(ONLINE_ACK_TIMEOUT_MS) {
            task.await()
            true
        } ?: false
    }

    suspend fun saveMasterItem(
        workspaceId: String,
        draft: MasterItemDraft,
        isOnline: Boolean
    ): Result<String> {
        var docPath = "users/$workspaceId/master_items"
        return try {
            requireUserId()
            val itemCode = draft.itemCode.trim().take(64)
            val description = draft.description.trim().take(160)
            val um = draft.um.trim().ifBlank { "Pcs" }.take(24)
            val location = draft.location.trim().take(60)
            val gudang = draft.gudang.trim().take(80)
            val qty = QtyUtils.clampQty(draft.qty)

            require(itemCode.isNotEmpty()) { "Item Code wajib diisi" }
            require(description.isNotEmpty()) { "Description wajib diisi" }

            val col = masterCollection(workspaceId)
            val isCreate = draft.id.isNullOrBlank()
            val docRef = if (isCreate) col.document() else col.document(draft.id!!)
            docPath = docRef.path

            val writeTask = if (isCreate) {
                docRef.set(
                    mapOf(
                        "itemCode" to itemCode,
                        "description" to description,
                        "um" to um,
                        "location" to location,
                        "gudang" to gudang,
                        "qty" to qty,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                docRef.update(
                    mapOf(
                        "itemCode" to itemCode,
                        "description" to description,
                        "um" to um,
                        "location" to location,
                        "gudang" to gudang,
                        "qty" to qty,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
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

    suspend fun deleteMasterItem(
        workspaceId: String,
        itemId: String,
        isOnline: Boolean
    ): Result<Unit> {
        var docPath = "users/$workspaceId/master_items/$itemId"
        return try {
            requireUserId()
            require(itemId.isNotBlank()) { "ID barang tidak valid" }
            val docRef = masterCollection(workspaceId).document(itemId)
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

    suspend fun deleteAllMasterItems(
        workspaceId: String,
        itemIds: List<String>,
        isOnline: Boolean,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<Int> {
        val path = "users/$workspaceId/master_items"
        return try {
            requireUserId()
            val validIds = itemIds.filter { it.isNotBlank() }.distinct()
            if (validIds.isEmpty()) return Result.success(0)

            var deleted = 0
            onProgress(0, validIds.size)
            for (chunk in validIds.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { id ->
                    batch.delete(masterCollection(workspaceId).document(id))
                }
                awaitWriteOrQueued(batch.commit(), isOnline)
                deleted += chunk.size
                onProgress(deleted, validIds.size)
            }
            Result.success(deleted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun importMasterItems(
        workspaceId: String,
        items: List<MasterItemDraft>,
        existingItems: List<MasterItem>,
        isOnline: Boolean,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<Int> {
        val path = "users/$workspaceId/master_items"
        return try {
            requireUserId()
            if (items.isEmpty()) return Result.success(0)

            // Deduplicate within the incoming file using composite key (Item + Gudang + Location).
            // Keeping last occurrence ensures duplicate rows in one Excel file never create duplicate docs.
            val dedupedByKey = linkedMapOf<String, MasterItemDraft>()
            for (draft in items) {
                val itemCode = draft.itemCode.trim().take(64)
                val description = draft.description.trim().take(160)
                if (itemCode.isEmpty() || description.isEmpty()) continue
                val key = MasterItemKey.of(itemCode, draft.gudang, draft.location)
                dedupedByKey[key] = draft.copy(
                    itemCode = itemCode,
                    description = description,
                    um = draft.um.trim().ifBlank { "Pcs" }.take(24),
                    location = draft.location.trim().take(60),
                    gudang = draft.gudang.trim().take(80),
                    qty = QtyUtils.clampQty(draft.qty)
                )
            }
            val uniqueItems = dedupedByKey.values.toList()
            if (uniqueItems.isEmpty()) return Result.success(0)

            val existingIdByKey = existingItems.associateBy(
                keySelector = { MasterItemKey.of(it) },
                valueTransform = { it.id }
            ).toMutableMap()

            val chunks = uniqueItems.chunked(400)
            var count = 0
            onProgress(0, uniqueItems.size)
            for (chunk in chunks) {
                val batch = db.batch()
                for (draft in chunk) {
                    val key = MasterItemKey.of(draft)
                    val existingId = existingIdByKey[key]
                    if (existingId != null) {
                        batch.update(
                            masterCollection(workspaceId).document(existingId),
                            mapOf(
                                "itemCode" to draft.itemCode,
                                "description" to draft.description,
                                "um" to draft.um,
                                "location" to draft.location,
                                "gudang" to draft.gudang,
                                "qty" to draft.qty,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    } else {
                        val docRef = masterCollection(workspaceId).document()
                        existingIdByKey[key] = docRef.id
                        batch.set(
                            docRef,
                            mapOf(
                                "itemCode" to draft.itemCode,
                                "description" to draft.description,
                                "um" to draft.um,
                                "location" to draft.location,
                                "gudang" to draft.gudang,
                                "qty" to draft.qty,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                    count++
                }
                awaitWriteOrQueued(batch.commit(), isOnline)
                onProgress(count, uniqueItems.size)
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
        workspaceId: String,
        draft: SessionDraft,
        createdByRole: UserRole,
        isOnline: Boolean
    ): Result<String> {
        var docPath = "users/$workspaceId/opname_sessions"
        return try {
            requireUserId()
            val creatorEmail = auth.currentUser?.email.orEmpty().trim().lowercase().take(120)
            require(creatorEmail.isNotEmpty()) { "Email akun tidak ditemukan untuk mencatat pembuat sesi." }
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

            val docRef = sessionsCollection(workspaceId).document()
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
                "createdByRole" to createdByRole.wireValue,
                "createdByEmail" to creatorEmail,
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
        workspaceId: String,
        draft: SessionDraft,
        isOnline: Boolean
    ): Result<Unit> {
        val sessionId = draft.id ?: return Result.failure(IllegalArgumentException("ID sesi kosong"))
        var docPath = "users/$workspaceId/opname_sessions/$sessionId"
        return try {
            requireUserId()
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

            val docRef = sessionsCollection(workspaceId).document(sessionId)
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
        workspaceId: String,
        sessionId: String,
        newStatus: SessionStatus,
        isOnline: Boolean
    ): Result<Unit> {
        var docPath = "users/$workspaceId/opname_sessions/$sessionId"
        return try {
            requireUserId()
            val docRef = sessionsCollection(workspaceId).document(sessionId)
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
        workspaceId: String,
        sessionId: String,
        entryIds: List<String>,
        isOnline: Boolean
    ): Result<Unit> {
        var docPath = "users/$workspaceId/opname_sessions/$sessionId"
        return try {
            requireUserId()
            docPath = sessionsCollection(workspaceId).document(sessionId).path
            val chunks = entryIds.chunked(400)
            for (chunk in chunks) {
                val batch = db.batch()
                chunk.forEach { eid ->
                    batch.delete(entriesCollection(workspaceId, sessionId).document(eid))
                }
                awaitWriteOrQueued(batch.commit(), isOnline)
            }
            awaitWriteOrQueued(sessionsCollection(workspaceId).document(sessionId).delete(), isOnline)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertEntry(
        workspaceId: String,
        sessionId: String,
        masterItem: MasterItem,
        actualQty: Double,
        note: String,
        currentEntries: List<OpnameEntry>,
        isOnline: Boolean
    ): Result<Unit> {
        var docPath = "users/$workspaceId/opname_sessions/$sessionId/entries"
        return try {
            requireUserId()
            require(sessionId.isNotBlank() && masterItem.id.isNotBlank()) {
                "ID sesi atau master barang tidak valid"
            }

            val clampedActual = QtyUtils.clampQty(actualQty)
            val systemQty = QtyUtils.clampQty(masterItem.qty)
            val variance = QtyUtils.computeVariance(clampedActual, systemQty)
            val cleanNote = note.trim().take(240)

            // Always create a new entry document so repeated inputs for the same item
            // appear as separate lines instead of overwriting or summing.
            val entryRef = entriesCollection(workspaceId, sessionId).document()
            val entryId = entryRef.id
            val sessionRef = sessionsCollection(workspaceId).document(sessionId)
            docPath = entryRef.path

            val projectedList = currentEntries + OpnameEntry(
                id = entryId,
                masterItemId = masterItem.id,
                itemCode = masterItem.itemCode,
                description = masterItem.description,
                um = masterItem.um,
                location = masterItem.location,
                gudang = masterItem.gudang,
                systemQty = systemQty,
                actualQty = clampedActual,
                variance = variance,
                note = cleanNote,
                unlisted = false
            )
            val counts = SessionSummaryCounts.fromEntries(projectedList)

            val batch = db.batch()
            batch.set(
                entryRef,
                mapOf(
                    "masterItemId" to masterItem.id,
                    "itemCode" to masterItem.itemCode.take(64),
                    "description" to masterItem.description.take(160),
                    "um" to masterItem.um.ifBlank { "Pcs" }.take(24),
                    "location" to masterItem.location.take(60),
                    "gudang" to masterItem.gudang.take(80),
                    "systemQty" to systemQty,
                    "actualQty" to clampedActual,
                    "variance" to variance,
                    "note" to cleanNote,
                    "countedAt" to FieldValue.serverTimestamp(),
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
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addUnlistedEntry(
        workspaceId: String,
        sessionId: String,
        draft: UnlistedItemDraft,
        currentEntries: List<OpnameEntry>,
        isOnline: Boolean
    ): Result<String> {
        var docPath = "users/$workspaceId/opname_sessions/$sessionId/entries"
        return try {
            requireUserId()
            require(sessionId.isNotBlank()) { "ID sesi tidak valid" }
            val description = draft.description.trim().take(160)
            require(description.isNotEmpty()) { "Nama / deskripsi barang temuan wajib diisi." }

            val itemCode = draft.itemCode.trim()
                .ifBlank { QtyUtils.generateUnlistedItemCode(description) }
                .take(64)
            val um = draft.um.trim().ifBlank { "Pcs" }.take(24)
            val location = draft.location.trim().take(60)
            val gudang = draft.gudang.trim().take(80)
            val clampedActual = QtyUtils.clampQty(draft.actualQty)
            val systemQty = 0.0
            val variance = QtyUtils.computeVariance(clampedActual, systemQty)
            val cleanNote = draft.note.trim().take(240)
            val masterItemId = QtyUtils.unlistedMasterItemId(itemCode, gudang, location)

            val entryRef = entriesCollection(workspaceId, sessionId).document()
            val entryId = entryRef.id
            val sessionRef = sessionsCollection(workspaceId).document(sessionId)
            docPath = entryRef.path

            val projectedList = currentEntries + OpnameEntry(
                id = entryId,
                masterItemId = masterItemId,
                itemCode = itemCode,
                description = description,
                um = um,
                location = location,
                gudang = gudang,
                systemQty = systemQty,
                actualQty = clampedActual,
                variance = variance,
                note = cleanNote,
                unlisted = true
            )
            val counts = SessionSummaryCounts.fromEntries(projectedList)

            val batch = db.batch()
            batch.set(
                entryRef,
                mapOf(
                    "masterItemId" to masterItemId,
                    "itemCode" to itemCode,
                    "description" to description,
                    "um" to um,
                    "location" to location,
                    "gudang" to gudang,
                    "systemQty" to systemQty,
                    "actualQty" to clampedActual,
                    "variance" to variance,
                    "note" to cleanNote,
                    "unlisted" to true,
                    "countedAt" to FieldValue.serverTimestamp(),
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
            Result.success(itemCode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateExistingEntry(
        workspaceId: String,
        sessionId: String,
        entry: OpnameEntry,
        newActualQty: Double,
        newNote: String,
        currentEntries: List<OpnameEntry>,
        isOnline: Boolean
    ): Result<Unit> {
        var docPath = "users/$workspaceId/opname_sessions/$sessionId/entries/${entry.id}"
        return try {
            requireUserId()
            val clampedActual = QtyUtils.clampQty(newActualQty)
            val systemQty = if (entry.unlisted) 0.0 else QtyUtils.clampQty(entry.systemQty)
            val variance = QtyUtils.computeVariance(clampedActual, systemQty)
            val cleanNote = newNote.trim().take(240)

            val entryRef = entriesCollection(workspaceId, sessionId).document(entry.id)
            val sessionRef = sessionsCollection(workspaceId).document(sessionId)
            docPath = entryRef.path

            val projectedList = currentEntries.map {
                if (it.id == entry.id) {
                    it.copy(actualQty = clampedActual, variance = variance, note = cleanNote)
                } else it
            }
            val counts = SessionSummaryCounts.fromEntries(projectedList)

            val batch = db.batch()
            batch.update(
                entryRef,
                mapOf(
                    "actualQty" to clampedActual,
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
        workspaceId: String,
        sessionId: String,
        entryId: String,
        currentEntries: List<OpnameEntry>,
        isOnline: Boolean
    ): Result<Unit> {
        var docPath = "users/$workspaceId/opname_sessions/$sessionId/entries/$entryId"
        return try {
            requireUserId()
            val entryRef = entriesCollection(workspaceId, sessionId).document(entryId)
            val sessionRef = sessionsCollection(workspaceId).document(sessionId)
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

    suspend fun getEntriesForExport(
        workspaceId: String,
        sessionId: String
    ): Result<List<OpnameEntry>> {
        val path = "users/$workspaceId/opname_sessions/$sessionId/entries"
        return try {
            requireUserId()
            val snapshot = entriesCollection(workspaceId, sessionId)
                .get(Source.DEFAULT)
                .await()
            val items = snapshot.documents
                .mapNotNull { doc ->
                    doc.toObject(
                        OpnameEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .sortedWith(
                    compareBy<OpnameEntry>({ it.itemCode.lowercase() }, { it.description.lowercase() })
                        .thenBy { it.countedAt ?: it.updatedAt ?: Timestamp(0, 0) }
                )
            Result.success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    /**
     * Reads authoritative session entries and reconciles totalItems/matchedItems/varianceItems
     * on the session header so rapid consecutive scans never leave stale summary counters.
     */
    suspend fun reconcileSessionSummary(
        workspaceId: String,
        sessionId: String,
        isOnline: Boolean
    ): Result<SessionSummaryCounts> {
        val path = "users/$workspaceId/opname_sessions/$sessionId"
        return try {
            requireUserId()
            val snapshot = entriesCollection(workspaceId, sessionId)
                .get(Source.DEFAULT)
                .await()
            val entries = snapshot.documents.mapNotNull { doc ->
                doc.toObject(
                    OpnameEntry::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            val counts = SessionSummaryCounts.fromEntries(entries)
            val sessionRef = sessionsCollection(workspaceId).document(sessionId)
            val sessionSnap = sessionRef.get(Source.DEFAULT).await()
            val isDraft = sessionSnap.getString("status") == SessionStatus.DRAFT.wireValue
            val changed = sessionSnap.getLong("totalItems") != counts.totalItems ||
                sessionSnap.getLong("matchedItems") != counts.matchedItems ||
                sessionSnap.getLong("varianceItems") != counts.varianceItems
            if (isDraft && changed) {
                awaitWriteOrQueued(
                    sessionRef.update(
                        mapOf(
                            "totalItems" to counts.totalItems,
                            "matchedItems" to counts.matchedItems,
                            "varianceItems" to counts.varianceItems,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ),
                    isOnline
                )
            }
            Result.success(counts)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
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
        private val EMAIL_REGEX = Regex("^[a-z0-9_.+\\-]+@[a-z0-9\\-]+(\\.[a-z0-9\\-]+)+$")
        private const val ONLINE_ACK_TIMEOUT_MS = 2500L
        private const val SYNC_TIMEOUT_MS = 10000L
    }
}
