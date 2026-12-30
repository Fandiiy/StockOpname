package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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

    private fun auditLogsCollection(workspaceId: String) =
        workspaceRoot(workspaceId).collection("audit_logs")

    private fun archivedSessionsCollection(workspaceId: String) =
        workspaceRoot(workspaceId).collection("archived_sessions")

    private fun archivedEntriesCollection(workspaceId: String, archiveId: String) =
        archivedSessionsCollection(workspaceId).document(archiveId).collection("entries")

    private fun primaryConfigDoc() = db.collection("app_config").document("primary_workspace")

    suspend fun ensurePrimaryWorkspace(
        workspaceId: String,
        workspaceTitle: String,
        isOnline: Boolean
    ): Result<Unit> {
        val path = "app_config/primary_workspace"
        return try {
            requireUserId()
            // Do not overwrite an existing workspaceTitle that Admin Utama or Co-Admin may have renamed.
            val existing = try {
                primaryConfigDoc().get(Source.DEFAULT).await()
            } catch (_: Exception) {
                null
            }
            if (existing != null && existing.exists() && !existing.getString("workspaceId").isNullOrBlank()) {
                return Result.success(Unit)
            }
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

    suspend fun updateWorkspaceTitle(
        workspaceId: String,
        newTitle: String,
        isOnline: Boolean
    ): Result<String> {
        val path = "app_config/primary_workspace"
        return try {
            requireUserId()
            val cleanTitle = newTitle.trim().take(100)
            require(cleanTitle.isNotEmpty()) { "Nama workspace wajib diisi." }
            val payload = mapOf(
                "workspaceId" to workspaceId,
                "workspaceTitle" to cleanTitle,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            awaitWriteOrQueued(primaryConfigDoc().update(payload), isOnline)
            Result.success(cleanTitle)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observePrimaryWorkspaceConfig(): Flow<PrimaryWorkspaceConfig?> = flow {
        val path = "app_config/primary_workspace"
        emitAll(
            primaryConfigDoc()
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val wsId = snapshot.getString("workspaceId")?.takeIf { it.isNotBlank() }
                    if (wsId == null) {
                        null
                    } else {
                        val title = snapshot.getString("workspaceTitle")
                            ?.trim()
                            ?.takeIf { it.isNotBlank() }
                            ?: AppConfig.DEFAULT_WORKSPACE_TITLE
                        PrimaryWorkspaceConfig(workspaceId = wsId, workspaceTitle = title)
                    }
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

    fun observePrimaryWorkspaceId(): Flow<String?> =
        observePrimaryWorkspaceConfig().map { it?.workspaceId }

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
        suspend fun queryOnce(): AccountAccessCheck {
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
            return if (matched) AccountAccessCheck.Allowed else AccountAccessCheck.Denied(email)
        }

        return try {
            val first = queryOnce()
            if (first is AccountAccessCheck.Denied && isOnline) {
                // Guard against stale auth token / eventual consistency right after switching accounts.
                runCatching { auth.currentUser?.getIdToken(true)?.await() }
                delay(250L)
                queryOnce()
            } else {
                first
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isOnline) {
                AccountAccessCheck.OfflineError(
                    "Tidak dapat memverifikasi pendaftaran akun saat offline. Hubungkan internet lalu coba masuk kembali."
                )
            } else {
                // Retry once after forcing an Auth token refresh (common right after logout -> re-login).
                try {
                    runCatching { auth.currentUser?.getIdToken(true)?.await() }
                    delay(300L)
                    queryOnce()
                } catch (retryError: CancellationException) {
                    throw retryError
                } catch (retryError: Exception) {
                    try {
                        val cachedSnap = invitesCollection(email).get(Source.CACHE).await()
                        if (!cachedSnap.isEmpty) {
                            AccountAccessCheck.Allowed
                        } else {
                            handleFirestoreError(retryError, OperationType.LIST, "member_invites/$email/workspaces")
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
    }

    fun observeMemberInvitesSnapshot(userEmail: String): Flow<SyncSnapshot<List<MemberInvite>>> = flow {
        val normalized = userEmail.trim().lowercase()
        if (normalized.isEmpty()) {
            emit(SyncSnapshot(items = emptyList(), isFromCache = false))
            return@flow
        }
        val path = "member_invites/$normalized/workspaces"
        emitAll(
            invitesCollection(normalized)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val invites = snapshot.documents
                        .mapNotNull { doc ->
                            doc.toObject(
                                MemberInvite::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                        }
                        .sortedBy { it.workspaceTitle.lowercase() }
                    SyncSnapshot(
                        items = invites,
                        hasPendingWrites = snapshot.metadata.hasPendingWrites(),
                        isFromCache = snapshot.metadata.isFromCache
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

    fun observeMemberInvites(userEmail: String): Flow<List<MemberInvite>> =
        observeMemberInvitesSnapshot(userEmail).map { it.items }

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

    fun observeSessions(
        workspaceId: String,
        maxSessions: Long = 0L
    ): Flow<SyncSnapshot<List<OpnameSession>>> = flow {
        require(workspaceId.isNotBlank()) { "Workspace ID tidak valid" }
        val path = "users/$workspaceId/opname_sessions"
        val baseQuery = if (maxSessions > 0L) {
            sessionsCollection(workspaceId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(maxSessions)
        } else {
            sessionsCollection(workspaceId)
        }
        emitAll(
            baseQuery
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
            val customer = AppConfig.normalizeCustomerForItem(gudang, location, draft.customer)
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
                        "customer" to customer,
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
                        "customer" to customer,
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
                val loc = draft.location.trim().take(60)
                val wh = draft.gudang.trim().take(80)
                dedupedByKey[key] = draft.copy(
                    itemCode = itemCode,
                    description = description,
                    um = draft.um.trim().ifBlank { "Pcs" }.take(24),
                    location = loc,
                    gudang = wh,
                    customer = AppConfig.normalizeCustomerForItem(wh, loc, draft.customer),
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
                                "customer" to draft.customer,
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
                                "customer" to draft.customer,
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
        isOnline: Boolean,
        customer: String = masterItem.customer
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
            val cleanCustomer = AppConfig.normalizeCustomerForItem(
                masterItem.gudang,
                masterItem.location,
                customer
            )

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
                customer = cleanCustomer,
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
                    "customer" to cleanCustomer,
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
            val customer = AppConfig.normalizeCustomerForItem(gudang, location, draft.customer)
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
                customer = customer,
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
                    "customer" to customer,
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
        isOnline: Boolean,
        newCustomer: String = entry.customer
    ): Result<Unit> {
        var docPath = "users/$workspaceId/opname_sessions/$sessionId/entries/${entry.id}"
        return try {
            requireUserId()
            val clampedActual = QtyUtils.clampQty(newActualQty)
            val systemQty = if (entry.unlisted) 0.0 else QtyUtils.clampQty(entry.systemQty)
            val variance = QtyUtils.computeVariance(clampedActual, systemQty)
            val cleanNote = newNote.trim().take(240)
            val cleanCustomer = AppConfig.normalizeCustomerForItem(
                entry.gudang,
                entry.location,
                newCustomer
            )

            val entryRef = entriesCollection(workspaceId, sessionId).document(entry.id)
            val sessionRef = sessionsCollection(workspaceId).document(sessionId)
            docPath = entryRef.path

            val projectedList = currentEntries.map {
                if (it.id == entry.id) {
                    it.copy(
                        actualQty = clampedActual,
                        variance = variance,
                        note = cleanNote,
                        customer = cleanCustomer
                    )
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
                    "customer" to cleanCustomer,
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

    fun observeAuditLogs(
        workspaceId: String,
        maxLogs: Long = 200L
    ): Flow<SyncSnapshot<List<AuditLogEntry>>> = flow {
        require(workspaceId.isNotBlank()) { "Workspace ID tidak valid" }
        val path = "users/$workspaceId/audit_logs"
        emitAll(
            auditLogsCollection(workspaceId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(maxLogs.coerceAtLeast(1L))
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val logs = snapshot.documents.mapNotNull { doc ->
                        doc.toObject(
                            AuditLogEntry::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                    val pendingIds = snapshot.documents
                        .filter { it.metadata.hasPendingWrites() }
                        .map { it.id }
                        .toSet()
                    SyncSnapshot(
                        items = logs,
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

    suspend fun recordAuditLog(
        workspaceId: String,
        action: String,
        category: AuditCategory,
        target: String,
        detail: String,
        isDefaultAdmin: Boolean,
        isOnline: Boolean
    ) {
        try {
            val email = auth.currentUser?.email.orEmpty().trim().lowercase()
            if (email.isEmpty() || workspaceId.isBlank()) return
            val docRef = auditLogsCollection(workspaceId).document()
            val payload = mapOf(
                "action" to action.trim().ifBlank { "ACTION" }.take(60),
                "category" to category.wireValue,
                "target" to target.trim().take(160),
                "detail" to detail.trim().take(400),
                "actorEmail" to email,
                "actorRole" to if (isDefaultAdmin) "ADMIN_UTAMA" else "CO_ADMIN",
                "createdAt" to FieldValue.serverTimestamp()
            )
            awaitWriteOrQueued(docRef.set(payload), isOnline)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("StockRepository", "Audit log gagal dicatat (non-fatal): ${e.localizedMessage}")
        }
    }

    fun observeArchivedSessions(
        workspaceId: String,
        maxArchives: Long = 100L
    ): Flow<SyncSnapshot<List<ArchivedSession>>> = flow {
        require(workspaceId.isNotBlank()) { "Workspace ID tidak valid" }
        val path = "users/$workspaceId/archived_sessions"
        emitAll(
            archivedSessionsCollection(workspaceId)
                .orderBy("archivedAt", Query.Direction.DESCENDING)
                .limit(maxArchives.coerceAtLeast(1L))
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val archives = snapshot.documents.mapNotNull { doc ->
                        doc.toObject(
                            ArchivedSession::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                    val pendingIds = snapshot.documents
                        .filter { it.metadata.hasPendingWrites() }
                        .map { it.id }
                        .toSet()
                    SyncSnapshot(
                        items = archives,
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

    suspend fun archiveSessionWithEntries(
        workspaceId: String,
        session: OpnameSession,
        entries: List<OpnameEntry>,
        isOnline: Boolean
    ): Result<String> {
        var docPath = "users/$workspaceId/archived_sessions"
        return try {
            requireUserId()
            val actorEmail = auth.currentUser?.email.orEmpty().trim().lowercase()
            require(actorEmail.isNotEmpty()) { "Email akun tidak ditemukan." }

            val archiveRef = archivedSessionsCollection(workspaceId).document()
            val archiveId = archiveRef.id
            docPath = archiveRef.path

            val expiresAt = Timestamp(
                Date(System.currentTimeMillis() + AppConfig.ARCHIVE_RETENTION_DAYS * 24L * 60L * 60L * 1000L)
            )
            val safeCreatedByRole = if (session.createdByRole.equals(UserRole.PIC.wireValue, ignoreCase = true)) {
                UserRole.PIC.wireValue
            } else {
                UserRole.ADMIN.wireValue
            }
            val safeStatus = if (session.parsedStatus == SessionStatus.SELESAI) {
                SessionStatus.SELESAI.wireValue
            } else {
                SessionStatus.DRAFT.wireValue
            }

            val archivePayload = mapOf(
                "originalSessionId" to session.id,
                "sessionDate" to session.sessionDate.take(10),
                "title" to session.title.trim().take(100),
                "warehouse" to session.warehouse.trim().take(80),
                "picCounter" to session.picCounter.trim().take(80),
                "picChecker" to session.picChecker.trim().take(80),
                "notes" to session.notes.trim().take(400),
                "status" to safeStatus,
                "totalItems" to session.totalItems.coerceAtLeast(0L),
                "matchedItems" to session.matchedItems.coerceAtLeast(0L),
                "varianceItems" to session.varianceItems.coerceAtLeast(0L),
                "createdByRole" to safeCreatedByRole,
                "createdByEmail" to session.createdByEmail.trim().lowercase().take(120),
                "entryCount" to entries.size.toLong(),
                "archivedByEmail" to actorEmail,
                "archivedAt" to FieldValue.serverTimestamp(),
                "expiresAt" to expiresAt
            )
            awaitWriteOrQueued(archiveRef.set(archivePayload), isOnline)

            val now = Timestamp.now()
            for (chunk in entries.chunked(350)) {
                val batch = db.batch()
                chunk.forEach { entry ->
                    val targetRef = archivedEntriesCollection(workspaceId, archiveId).document(entry.id)
                    val safeMasterId = entry.masterItemId.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                        .ifBlank { entry.id }
                        .take(128)
                    val systemQty = if (entry.unlisted) 0.0 else QtyUtils.clampQty(entry.systemQty)
                    val actualQty = QtyUtils.clampQty(entry.actualQty)
                    val variance = QtyUtils.computeVariance(actualQty, systemQty)
                    val entryMap = mutableMapOf<String, Any>(
                        "masterItemId" to safeMasterId,
                        "itemCode" to entry.itemCode.trim().take(64).ifBlank { "ITEM" },
                        "description" to entry.description.trim().take(160).ifBlank { "-" },
                        "um" to entry.um.trim().ifBlank { "Pcs" }.take(24),
                        "location" to entry.location.trim().take(60),
                        "gudang" to entry.gudang.trim().take(80),
                        "customer" to AppConfig.normalizeCustomerForItem(entry.gudang, entry.location, entry.customer),
                        "systemQty" to systemQty,
                        "actualQty" to actualQty,
                        "variance" to variance,
                        "note" to entry.note.trim().take(240),
                        "countedAt" to (entry.countedAt?.takeIf { it.seconds <= now.seconds } ?: FieldValue.serverTimestamp()),
                        "updatedAt" to (entry.updatedAt?.takeIf { it.seconds <= now.seconds } ?: FieldValue.serverTimestamp())
                    )
                    if (entry.unlisted) {
                        entryMap["unlisted"] = true
                    }
                    batch.set(targetRef, entryMap)
                }
                awaitWriteOrQueued(batch.commit(), isOnline)
            }

            // Delete original entries & session header
            for (chunk in entries.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { entry ->
                    batch.delete(entriesCollection(workspaceId, session.id).document(entry.id))
                }
                awaitWriteOrQueued(batch.commit(), isOnline)
            }
            awaitWriteOrQueued(sessionsCollection(workspaceId).document(session.id).delete(), isOnline)

            Result.success(archiveId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun restoreArchivedSession(
        workspaceId: String,
        archive: ArchivedSession,
        isOnline: Boolean
    ): Result<String> {
        var docPath = "users/$workspaceId/opname_sessions"
        return try {
            requireUserId()
            val actorEmail = auth.currentUser?.email.orEmpty().trim().lowercase()
            require(actorEmail.isNotEmpty()) { "Email akun tidak ditemukan." }

            val archivedSnap = archivedEntriesCollection(workspaceId, archive.id)
                .get(Source.DEFAULT)
                .await()
            val archivedEntries = archivedSnap.documents.mapNotNull { doc ->
                doc.toObject(
                    OpnameEntry::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }

            val counts = SessionSummaryCounts.fromEntries(archivedEntries)
            val newSessionRef = sessionsCollection(workspaceId).document()
            val newSessionId = newSessionRef.id
            docPath = newSessionRef.path

            val originalCreatorNote = if (
                archive.createdByEmail.isNotBlank() &&
                !archive.createdByEmail.equals(actorEmail, ignoreCase = true)
            ) {
                " [Dipulihkan dari arsip; pembuat awal: ${archive.createdByEmail}]"
            } else {
                ""
            }
            val combinedNotes = (archive.notes.trim() + originalCreatorNote).trim().take(400)

            val sessionPayload = mapOf(
                "sessionDate" to archive.sessionDate.take(10),
                "title" to archive.title.trim().take(100),
                "warehouse" to archive.warehouse.trim().take(80),
                "picCounter" to archive.picCounter.trim().take(80),
                "picChecker" to archive.picChecker.trim().take(80),
                "notes" to combinedNotes,
                "status" to SessionStatus.DRAFT.wireValue,
                "totalItems" to counts.totalItems,
                "matchedItems" to counts.matchedItems,
                "varianceItems" to counts.varianceItems,
                "createdByRole" to UserRole.ADMIN.wireValue,
                "createdByEmail" to actorEmail,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            awaitWriteOrQueued(newSessionRef.set(sessionPayload), isOnline)

            for (chunk in archivedEntries.chunked(350)) {
                val batch = db.batch()
                chunk.forEach { entry ->
                    val entryRef = entriesCollection(workspaceId, newSessionId).document()
                    val safeMasterId = entry.masterItemId.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                        .ifBlank { entryRef.id }
                        .take(128)
                    val systemQty = if (entry.unlisted) 0.0 else QtyUtils.clampQty(entry.systemQty)
                    val actualQty = QtyUtils.clampQty(entry.actualQty)
                    val variance = QtyUtils.computeVariance(actualQty, systemQty)
                    val entryMap = mutableMapOf<String, Any>(
                        "masterItemId" to safeMasterId,
                        "itemCode" to entry.itemCode.trim().take(64).ifBlank { "ITEM" },
                        "description" to entry.description.trim().take(160).ifBlank { "-" },
                        "um" to entry.um.trim().ifBlank { "Pcs" }.take(24),
                        "location" to entry.location.trim().take(60),
                        "gudang" to entry.gudang.trim().take(80),
                        "customer" to AppConfig.normalizeCustomerForItem(entry.gudang, entry.location, entry.customer),
                        "systemQty" to systemQty,
                        "actualQty" to actualQty,
                        "variance" to variance,
                        "note" to entry.note.trim().take(240),
                        "countedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (entry.unlisted) {
                        entryMap["unlisted"] = true
                    }
                    batch.set(entryRef, entryMap)
                }
                awaitWriteOrQueued(batch.commit(), isOnline)
            }

            // Clean up archive document and its entries
            for (chunk in archivedSnap.documents.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { doc ->
                    batch.delete(doc.reference)
                }
                awaitWriteOrQueued(batch.commit(), isOnline)
            }
            awaitWriteOrQueued(archivedSessionsCollection(workspaceId).document(archive.id).delete(), isOnline)

            Result.success(newSessionId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun permanentlyDeleteArchivedSession(
        workspaceId: String,
        archiveId: String,
        isOnline: Boolean
    ): Result<Unit> {
        val docPath = "users/$workspaceId/archived_sessions/$archiveId"
        return try {
            requireUserId()
            val entriesSnap = archivedEntriesCollection(workspaceId, archiveId)
                .get(Source.DEFAULT)
                .await()
            for (chunk in entriesSnap.documents.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { doc -> batch.delete(doc.reference) }
                awaitWriteOrQueued(batch.commit(), isOnline)
            }
            awaitWriteOrQueued(archivedSessionsCollection(workspaceId).document(archiveId).delete(), isOnline)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun cleanupExpiredArchives(
        workspaceId: String,
        archivedSessions: List<ArchivedSession>,
        isOnline: Boolean
    ): Result<Int> {
        return try {
            requireUserId()
            val nowMs = System.currentTimeMillis()
            val expired = archivedSessions.filter { archive ->
                val expMs = archive.expiresAt?.toDate()?.time ?: 0L
                expMs in 1..nowMs
            }
            var deleted = 0
            for (archive in expired) {
                val res = permanentlyDeleteArchivedSession(workspaceId, archive.id, isOnline)
                if (res.isSuccess) deleted++
            }
            Result.success(deleted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/$workspaceId/archived_sessions")
            Result.failure(e)
        }
    }

    suspend fun getMasterItemsCount(workspaceId: String): Result<Long> {
        return try {
            requireUserId()
            val snap = masterCollection(workspaceId)
                .count()
                .get(AggregateSource.SERVER)
                .await()
            Result.success(snap.count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users/$workspaceId/master_items")
            Result.failure(e)
        }
    }

    suspend fun getSessionsCount(workspaceId: String): Result<Long> {
        return try {
            requireUserId()
            val snap = sessionsCollection(workspaceId)
                .count()
                .get(AggregateSource.SERVER)
                .await()
            Result.success(snap.count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users/$workspaceId/opname_sessions")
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

    suspend fun restoreWorkspaceBackup(
        workspaceId: String,
        payload: BackupAndReportHelper.BackupRestorePayload,
        existingMasterItems: List<MasterItem>,
        isOnline: Boolean,
        onProgress: (done: Int, total: Int, detail: String) -> Unit = { _, _, _ -> }
    ): Result<BackupRestoreResult> {
        var docPath = "users/$workspaceId"
        return try {
            requireUserId()
            val actorEmail = auth.currentUser?.email.orEmpty().trim().lowercase()
            require(actorEmail.isNotEmpty()) { "Email akun tidak ditemukan." }

            // Deduplicate incoming master items by composite key (Item + Gudang + Location)
            val dedupedMaster = linkedMapOf<String, MasterItemDraft>()
            for (draft in payload.masterItems) {
                val itemCode = draft.itemCode.trim().take(64)
                val description = draft.description.trim().take(160)
                if (itemCode.isEmpty() || description.isEmpty()) continue
                val wh = draft.gudang.trim().take(80)
                val loc = draft.location.trim().take(60)
                val key = MasterItemKey.of(itemCode, wh, loc)
                dedupedMaster[key] = draft.copy(
                    itemCode = itemCode,
                    description = description,
                    um = draft.um.trim().ifBlank { "Pcs" }.take(24),
                    location = loc,
                    gudang = wh,
                    customer = AppConfig.normalizeCustomerForItem(wh, loc, draft.customer),
                    qty = QtyUtils.clampQty(draft.qty)
                )
            }
            val uniqueMasters = dedupedMaster.values.toList()
            val totalSteps = (uniqueMasters.size + payload.totalEntryCount + payload.sessions.size).coerceAtLeast(1)
            var doneSteps = 0

            val existingIdByKey = existingMasterItems.associateBy(
                keySelector = { MasterItemKey.of(it) },
                valueTransform = { it.id }
            ).toMutableMap()

            var masterCreated = 0
            var masterUpdated = 0
            docPath = "users/$workspaceId/master_items"
            for (chunk in uniqueMasters.chunked(350)) {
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
                                "customer" to draft.customer,
                                "qty" to draft.qty,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        masterUpdated++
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
                                "customer" to draft.customer,
                                "qty" to draft.qty,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        masterCreated++
                    }
                    doneSteps++
                }
                awaitWriteOrQueued(batch.commit(), isOnline)
                onProgress(
                    doneSteps,
                    totalSteps,
                    "Memulihkan Master Data ($doneSteps/${uniqueMasters.size})…"
                )
            }

            var sessionsRestored = 0
            var entriesRestored = 0
            for (session in payload.sessions) {
                val newSessionRef = sessionsCollection(workspaceId).document()
                val newSessionId = newSessionRef.id
                docPath = newSessionRef.path

                val mappedEntries = session.entries.map { entry ->
                    val wh = entry.gudang.trim().take(80)
                    val loc = entry.location.trim().take(60)
                    val key = MasterItemKey.of(entry.itemCode, wh, loc)
                    val resolvedMasterId = if (!entry.unlisted) {
                        existingIdByKey[key] ?: entry.masterItemId
                    } else {
                        entry.masterItemId
                    }
                    OpnameEntry(
                        masterItemId = resolvedMasterId,
                        itemCode = entry.itemCode,
                        description = entry.description,
                        um = entry.um,
                        location = loc,
                        gudang = wh,
                        customer = AppConfig.normalizeCustomerForItem(wh, loc, entry.customer),
                        systemQty = if (entry.unlisted) 0.0 else QtyUtils.clampQty(entry.systemQty),
                        actualQty = QtyUtils.clampQty(entry.actualQty),
                        variance = QtyUtils.computeVariance(
                            QtyUtils.clampQty(entry.actualQty),
                            if (entry.unlisted) 0.0 else QtyUtils.clampQty(entry.systemQty)
                        ),
                        note = entry.note,
                        unlisted = entry.unlisted
                    )
                }
                val counts = SessionSummaryCounts.fromEntries(mappedEntries)
                val originNote = buildString {
                    append(" [Dipulihkan dari backup")
                    if (session.createdByEmail.isNotBlank() && !session.createdByEmail.equals(actorEmail, ignoreCase = true)) {
                        append("; pembuat awal: ")
                        append(session.createdByEmail)
                    }
                    append("]")
                }
                val combinedNotes = (session.notes.trim() + originNote).trim().take(400)

                val sessionMap = mapOf(
                    "sessionDate" to session.sessionDate.take(10),
                    "title" to session.title.trim().take(100),
                    "warehouse" to session.warehouse.trim().take(80),
                    "picCounter" to session.picCounter.trim().ifBlank { "-" }.take(80),
                    "picChecker" to session.picChecker.trim().ifBlank { "-" }.take(80),
                    "notes" to combinedNotes,
                    "status" to SessionStatus.DRAFT.wireValue,
                    "totalItems" to counts.totalItems,
                    "matchedItems" to counts.matchedItems,
                    "varianceItems" to counts.varianceItems,
                    "createdByRole" to UserRole.ADMIN.wireValue,
                    "createdByEmail" to actorEmail,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                awaitWriteOrQueued(newSessionRef.set(sessionMap), isOnline)

                for (chunk in mappedEntries.chunked(350)) {
                    val batch = db.batch()
                    chunk.forEach { entry ->
                        val entryRef = entriesCollection(workspaceId, newSessionId).document()
                        val safeMasterId = entry.masterItemId.trim()
                            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                            .ifBlank { entryRef.id }
                            .take(128)
                        val entryMap = mutableMapOf<String, Any>(
                            "masterItemId" to safeMasterId,
                            "itemCode" to entry.itemCode.trim().take(64).ifBlank { "ITEM" },
                            "description" to entry.description.trim().take(160).ifBlank { "-" },
                            "um" to entry.um.trim().ifBlank { "Pcs" }.take(24),
                            "location" to entry.location.trim().take(60),
                            "gudang" to entry.gudang.trim().take(80),
                            "customer" to AppConfig.normalizeCustomerForItem(entry.gudang, entry.location, entry.customer),
                            "systemQty" to entry.systemQty,
                            "actualQty" to entry.actualQty,
                            "variance" to entry.variance,
                            "note" to entry.note.trim().take(240),
                            "countedAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        if (entry.unlisted) {
                            entryMap["unlisted"] = true
                        }
                        batch.set(entryRef, entryMap)
                        entriesRestored++
                        doneSteps++
                    }
                    awaitWriteOrQueued(batch.commit(), isOnline)
                    onProgress(doneSteps, totalSteps, "Memulihkan sesi \"${session.title}\"…")
                }

                if (session.status.equals(SessionStatus.SELESAI.wireValue, ignoreCase = true)) {
                    awaitWriteOrQueued(
                        newSessionRef.update(
                            mapOf(
                                "status" to SessionStatus.SELESAI.wireValue,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ),
                        isOnline
                    )
                }
                sessionsRestored++
                doneSteps++
                onProgress(doneSteps, totalSteps, "Sesi $sessionsRestored/${payload.sessions.size} selesai…")
            }

            Result.success(
                BackupRestoreResult(
                    masterCreated = masterCreated,
                    masterUpdated = masterUpdated,
                    sessionsRestored = sessionsRestored,
                    entriesRestored = entriesRestored
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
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

data class BackupRestoreResult(
    val masterCreated: Int,
    val masterUpdated: Int,
    val sessionsRestored: Int,
    val entriesRestored: Int
)
