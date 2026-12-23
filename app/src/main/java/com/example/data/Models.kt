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
    val sku: String = "",
    val barcode: String = "",
    val name: String = "",
    val category: String = "",
    val unit: String = "Pcs",
    val location: String = "",
    val systemStock: Long = 0L,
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
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedStatus: SessionStatus
        get() = SessionStatus.fromWire(status)
}

@Keep
@IgnoreExtraProperties
data class OpnameEntry(
    @DocumentId val id: String = "",
    val masterItemId: String = "",
    val sku: String = "",
    val barcode: String = "",
    val itemName: String = "",
    val category: String = "",
    val unit: String = "Pcs",
    val location: String = "",
    val systemStock: Long = 0L,
    val actualStock: Long = 0L,
    val variance: Long = 0L,
    val note: String = "",
    @ServerTimestamp val countedAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class MasterItemDraft(
    val id: String? = null,
    val sku: String,
    val barcode: String,
    val name: String,
    val category: String,
    val unit: String,
    val location: String,
    val systemStock: Long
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
            val total = entries.size.toLong()
            val matched = entries.count { it.variance == 0L }.toLong()
            val variance = total - matched
            return SessionSummaryCounts(total, matched, variance)
        }
    }
}
