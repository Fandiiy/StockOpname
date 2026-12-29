package com.example.data

/**
 * Composite uniqueness key for Master Data records so the same Item Code stored
 * in different warehouses (Gudang) or locations does not overwrite one another.
 */
object MasterItemKey {
    fun of(itemCode: String, gudang: String, location: String): String {
        val code = itemCode.trim().lowercase()
        val wh = gudang.trim().lowercase()
        val loc = location.trim().lowercase()
        return "$code\u0000$wh\u0000$loc"
    }

    fun of(item: MasterItem): String = of(item.itemCode, item.gudang, item.location)

    fun of(draft: MasterItemDraft): String = of(draft.itemCode, draft.gudang, draft.location)
}

/**
 * Item-level rollup across all opname lines belonging to the same master item.
 * Prevents double-counting systemQty when an item is inputted across multiple rows.
 */
data class ItemOpnameSummary(
    val masterKey: String,
    val itemCode: String,
    val description: String,
    val um: String,
    val location: String,
    val gudang: String,
    val customer: String = "",
    val systemQty: Double,
    val totalActualQty: Double,
    val netVariance: Double,
    val lineCount: Int,
    val unlisted: Boolean = false,
    val latestEntry: OpnameEntry
)

/**
 * Progress indicator payload for long-running imports, exports, and bulk deletes.
 */
data class OperationProgress(
    val title: String,
    val detail: String = "",
    val current: Int = 0,
    val total: Int = 0
) {
    val isDeterminate: Boolean get() = total > 0
    val fraction: Float
        get() = if (total > 0) (current.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
}

object OpnameAggregations {

    /**
     * Groups individual opname lines into one summary per unique master item (or unlisted item key).
     * System Qty is counted once per item; Actual Qty is summed across all lines.
     */
    fun summarizeByItem(entries: List<OpnameEntry>): List<ItemOpnameSummary> {
        if (entries.isEmpty()) return emptyList()
        return entries
            .groupBy { it.masterItemId.ifBlank { it.id } }
            .entries
            .map { (key, group) ->
                val latest = group.maxByOrNull {
                    it.updatedAt?.toDate()?.time ?: it.countedAt?.toDate()?.time ?: 0L
                } ?: group.first()
                val isUnlisted = group.any { it.unlisted }
                val systemQty = if (isUnlisted) 0.0 else QtyUtils.roundQty(latest.systemQty)
                val totalActual = QtyUtils.roundQty(group.sumOf { it.actualQty })
                ItemOpnameSummary(
                    masterKey = key,
                    itemCode = latest.itemCode,
                    description = latest.description,
                    um = latest.um,
                    location = latest.location,
                    gudang = latest.gudang,
                    customer = AppConfig.normalizeCustomerForItem(latest.gudang, latest.location, latest.customer),
                    systemQty = systemQty,
                    totalActualQty = totalActual,
                    netVariance = QtyUtils.computeVariance(totalActual, systemQty),
                    lineCount = group.size,
                    unlisted = isUnlisted,
                    latestEntry = latest
                )
            }
            .sortedWith(compareBy({ it.itemCode.lowercase() }, { it.description.lowercase() }))
    }

    /**
     * Computes map of masterKey -> ItemOpnameSummary for fast lookup in UI cards.
     */
    fun summarizeMapByItem(entries: List<OpnameEntry>): Map<String, ItemOpnameSummary> =
        summarizeByItem(entries).associateBy { it.masterKey }

    const val UNASSIGNED_CUSTOMER_LABEL = "(Tanpa Customer)"

    /**
     * Aggregates DPIL + MFG entries grouped by customer name.
     * System Qty is counted once per unique item within each customer group
     * to prevent double-counting when an item has multiple input rows.
     */
    fun summarizeByCustomer(entries: List<OpnameEntry>): List<CustomerOpnameSummary> {
        val dpilMfgEntries = entries.filter { AppConfig.isDpilMfg(it.gudang, it.location) }
        if (dpilMfgEntries.isEmpty()) return emptyList()

        return dpilMfgEntries
            .groupBy { entry ->
                AppConfig.normalizeCustomerForItem(entry.gudang, entry.location, entry.customer)
                    .trim()
                    .ifBlank { UNASSIGNED_CUSTOMER_LABEL }
            }
            .entries
            .map { (customerName, group) ->
                val itemSummaries = summarizeByItem(group)
                val systemQty = QtyUtils.roundQty(itemSummaries.sumOf { it.systemQty })
                val totalActual = QtyUtils.roundQty(itemSummaries.sumOf { it.totalActualQty })
                val matched = itemSummaries.count { !it.unlisted && QtyUtils.isZero(it.netVariance) }
                val surplus = itemSummaries.count { !it.unlisted && it.netVariance > QtyUtils.EPSILON }
                val shortage = itemSummaries.count { !it.unlisted && it.netVariance < -QtyUtils.EPSILON }
                val unlisted = itemSummaries.count { it.unlisted }
                CustomerOpnameSummary(
                    customer = customerName,
                    uniqueItemCount = itemSummaries.size,
                    lineCount = group.size,
                    systemQty = systemQty,
                    totalActualQty = totalActual,
                    netVariance = QtyUtils.computeVariance(totalActual, systemQty),
                    matchedItems = matched,
                    surplusItems = surplus,
                    shortageItems = shortage,
                    unlistedItems = unlisted
                )
            }
            .sortedWith(
                compareBy<CustomerOpnameSummary> { it.customer == UNASSIGNED_CUSTOMER_LABEL }
                    .thenBy { it.customer.lowercase() }
            )
    }
}

/**
 * Customer-level rollup strictly for DPIL + MFG items.
 */
data class CustomerOpnameSummary(
    val customer: String,
    val uniqueItemCount: Int,
    val lineCount: Int,
    val systemQty: Double,
    val totalActualQty: Double,
    val netVariance: Double,
    val matchedItems: Int,
    val surplusItems: Int,
    val shortageItems: Int,
    val unlistedItems: Int
)
