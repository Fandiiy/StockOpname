package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class SessionStatus(val wireValue: String, val label: String) {
    DRAFT("DRAFT", "Draft"),
    SELESAI("SELESAI", "Selesai");

    companion object {
        fun fromWire(raw: String?): SessionStatus =
            entries.firstOrNull { it.wireValue == raw } ?: DRAFT
    }
}

enum class UserRole(val wireValue: String, val label: String, val shortDesc: String) {
    ADMIN(
        wireValue = "ADMIN",
        label = "Admin",
        shortDesc = "Akses penuh: Master Data, barcode, sesi opname, ekspor Excel & kelola akun."
    ),
    PIC(
        wireValue = "PIC",
        label = "PIC",
        shortDesc = "Dapat menambah sesi opname & input Qty Aktual dari Master Barang tanpa menampilkan Qty Sistem."
    );

    companion object {
        fun fromWire(raw: String?): UserRole =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: PIC
    }
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class SyncSnapshot<T>(
    val items: T,
    val hasPendingWrites: Boolean = false,
    val isFromCache: Boolean = false,
    val pendingDocIds: Set<String> = emptySet()
)

@Keep
@IgnoreExtraProperties
data class MasterItem(
    @DocumentId val id: String = "",
    val itemCode: String = "",
    val description: String = "",
    val um: String = "Pcs",
    val location: String = "",
    val gudang: String = "",
    val customer: String = "",
    val qty: Double = 0.0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class OpnameSession(
    @DocumentId val id: String = "",
    val sessionDate: String = "",
    val title: String = "",
    val warehouse: String = "",
    val picCounter: String = "",
    val picChecker: String = "",
    val notes: String = "",
    val status: String = SessionStatus.DRAFT.wireValue,
    val totalItems: Long = 0L,
    val matchedItems: Long = 0L,
    val varianceItems: Long = 0L,
    val createdByRole: String = "",
    val createdByEmail: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedStatus: SessionStatus
        get() = SessionStatus.fromWire(status)

    val isCreatedByPic: Boolean
        get() = createdByRole.equals(UserRole.PIC.wireValue, ignoreCase = true)

    fun isCreatedBy(userEmail: String?): Boolean {
        val creator = createdByEmail.trim().lowercase()
        val current = userEmail?.trim()?.lowercase().orEmpty()
        return creator.isNotEmpty() && current.isNotEmpty() && creator == current
    }

    val creatorLabel: String
        get() = when {
            isCreatedByPic && createdByEmail.isNotBlank() -> "PIC ($createdByEmail)"
            isCreatedByPic -> "PIC"
            createdByEmail.isNotBlank() -> createdByEmail
            else -> "sesi lama (pembuat tidak tercatat)"
        }
}

@Keep
@IgnoreExtraProperties
data class OpnameEntry(
    @DocumentId val id: String = "",
    val masterItemId: String = "",
    val itemCode: String = "",
    val description: String = "",
    val um: String = "Pcs",
    val location: String = "",
    val gudang: String = "",
    val customer: String = "",
    val systemQty: Double = 0.0,
    val actualQty: Double = 0.0,
    val variance: Double = 0.0,
    val note: String = "",
    val unlisted: Boolean = false,
    @ServerTimestamp val countedAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class MasterItemDraft(
    val id: String? = null,
    val itemCode: String,
    val description: String,
    val um: String,
    val location: String,
    val gudang: String,
    val qty: Double,
    val customer: String = ""
)

data class UnlistedItemDraft(
    val itemCode: String,
    val description: String,
    val um: String,
    val location: String,
    val gudang: String,
    val actualQty: Double,
    val note: String,
    val customer: String = ""
)

data class SessionDraft(
    val id: String? = null,
    val sessionDate: String,
    val title: String,
    val warehouse: String,
    val picCounter: String,
    val picChecker: String,
    val notes: String
)

data class SessionSummaryCounts(
    val totalItems: Long,
    val matchedItems: Long,
    val varianceItems: Long
) {
    companion object {
        fun fromEntries(entries: List<OpnameEntry>): SessionSummaryCounts {
            val summaries = OpnameAggregations.summarizeByItem(entries)
            val total = summaries.size.toLong()
            val matched = summaries.count { !it.unlisted && QtyUtils.isZero(it.netVariance) }.toLong()
            val variance = total - matched
            return SessionSummaryCounts(total, matched, variance)
        }
    }
}

@Keep
@IgnoreExtraProperties
data class WorkspaceMember(
    @DocumentId val id: String = "",
    val email: String = "",
    val displayName: String = "",
    val role: String = UserRole.PIC.wireValue,
    val workspaceTitle: String = "",
    val addedByUid: String = "",
    val addedByEmail: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedRole: UserRole
        get() = UserRole.fromWire(role)
}

@Keep
@IgnoreExtraProperties
data class MemberInvite(
    @DocumentId val id: String = "",
    val workspaceId: String = "",
    val workspaceTitle: String = "",
    val ownerEmail: String = "",
    val role: String = UserRole.PIC.wireValue,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedRole: UserRole
        get() = UserRole.fromWire(role)
}

data class WorkspaceInfo(
    val workspaceId: String,
    val title: String,
    val ownerEmail: String,
    val role: UserRole,
    val isOwner: Boolean
)

data class MemberDraft(
    val email: String,
    val displayName: String,
    val role: UserRole,
    val isEdit: Boolean = false
)

object AppConfig {
    const val DEFAULT_ADMIN_EMAIL = "muhamadirfandi09@gmail.com"
    const val DEFAULT_WORKSPACE_TITLE = "Gudang Utama"
    const val APP_VERSION = "2.1.1"
    const val ARCHIVE_RETENTION_DAYS = 30

    fun isDefaultAdminEmail(email: String?): Boolean =
        email?.trim()?.lowercase() == DEFAULT_ADMIN_EMAIL

    fun isDpilMfg(gudang: String?, location: String?): Boolean =
        gudang?.trim().equals("DPIL", ignoreCase = true) &&
            location?.trim().equals("MFG", ignoreCase = true)

    fun normalizeCustomerForItem(gudang: String?, location: String?, customer: String?): String =
        if (isDpilMfg(gudang, location)) customer?.trim().orEmpty().take(120) else ""
}

data class PrimaryWorkspaceConfig(
    val workspaceId: String = "",
    val workspaceTitle: String = AppConfig.DEFAULT_WORKSPACE_TITLE
)

enum class AuditCategory(val wireValue: String, val label: String) {
    SESSION("SESSION", "Sesi"),
    MASTER("MASTER", "Master Data"),
    MEMBER("MEMBER", "Otoritas Akun"),
    WORKSPACE("WORKSPACE", "Workspace"),
    BACKUP("BACKUP", "Backup"),
    ARCHIVE("ARCHIVE", "Arsip");

    companion object {
        fun fromWire(raw: String?): AuditCategory =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: SESSION
    }
}

@Keep
@IgnoreExtraProperties
data class AuditLogEntry(
    @DocumentId val id: String = "",
    val action: String = "",
    val category: String = AuditCategory.SESSION.wireValue,
    val target: String = "",
    val detail: String = "",
    val actorEmail: String = "",
    val actorRole: String = "CO_ADMIN",
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    val parsedCategory: AuditCategory
        get() = AuditCategory.fromWire(category)

    val actorRoleLabel: String
        get() = if (actorRole == "ADMIN_UTAMA") "Admin Utama" else "Co-Admin"
}

@Keep
@IgnoreExtraProperties
data class ArchivedSession(
    @DocumentId val id: String = "",
    val originalSessionId: String = "",
    val sessionDate: String = "",
    val title: String = "",
    val warehouse: String = "",
    val picCounter: String = "",
    val picChecker: String = "",
    val notes: String = "",
    val status: String = SessionStatus.DRAFT.wireValue,
    val totalItems: Long = 0L,
    val matchedItems: Long = 0L,
    val varianceItems: Long = 0L,
    val createdByRole: String = UserRole.ADMIN.wireValue,
    val createdByEmail: String = "",
    val entryCount: Long = 0L,
    val archivedByEmail: String = "",
    @ServerTimestamp val archivedAt: Timestamp? = null,
    val expiresAt: Timestamp? = null
) {
    val parsedStatus: SessionStatus
        get() = SessionStatus.fromWire(status)
}

enum class SessionSortOption(val label: String) {
    DATE_DESC("Tanggal Terbaru"),
    DATE_ASC("Tanggal Terlama"),
    CREATED_DESC("Terbaru Dibuat"),
    CREATED_ASC("Terlama Dibuat"),
    TITLE_ASC("Judul A–Z"),
    VARIANCE_DESC("Selisih Terbanyak")
}

enum class MasterSortOption(val label: String) {
    CODE_ASC("Item Code A–Z"),
    CODE_DESC("Item Code Z–A"),
    DESC_ASC("Deskripsi A–Z"),
    GUDANG_ASC("Gudang A–Z"),
    LOCATION_ASC("Location A–Z"),
    QTY_DESC("Qty Terbesar"),
    QTY_ASC("Qty Terkecil")
}

sealed interface WorkspaceAccessState {
    data object Checking : WorkspaceAccessState
    data class Authorized(val workspace: WorkspaceInfo) : WorkspaceAccessState
    data class Unauthorized(val email: String, val displayName: String) : WorkspaceAccessState
}

sealed interface AccountAccessCheck {
    data object Allowed : AccountAccessCheck
    data class Denied(val email: String) : AccountAccessCheck
    data class OfflineError(val message: String) : AccountAccessCheck
}
