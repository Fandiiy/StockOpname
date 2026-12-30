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

    /**
     * Progress rollup grouped by (Gudang, Location) combining Master Data coverage
     * and counted entry accuracy. Unlisted items are excluded from master coverage denominator.
     */
    fun summarizeProgressByLocation(
        masterItems: List<MasterItem>,
        entries: List<OpnameEntry>
    ): List<LocationProgressSummary> {
        if (masterItems.isEmpty()) return emptyList()
        val itemSummaryByMasterId = summarizeMapByItem(entries.filter { !it.unlisted })
        val countedIds = itemSummaryByMasterId.keys

        return masterItems
            .groupBy { item ->
                val wh = item.gudang.trim()
                val loc = item.location.trim()
                wh to loc
            }
            .entries
            .map { (pair, group) ->
                val (wh, loc) = pair
                var counted = 0
                var matched = 0
                var variance = 0
                group.forEach { master ->
                    val summary = itemSummaryByMasterId[master.id]
                    if (summary != null || countedIds.contains(master.id)) {
                        counted++
                        if (summary != null && QtyUtils.isZero(summary.netVariance)) {
                            matched++
                        } else {
                            variance++
                        }
                    }
                }
                LocationProgressSummary(
                    gudang = wh,
                    location = loc,
                    totalMaster = group.size,
                    countedMaster = counted,
                    matchedItems = matched,
                    varianceItems = variance
                )
            }
            .sortedWith(
                compareBy<LocationProgressSummary> { it.gudang.lowercase() }
                    .thenBy { it.location.lowercase() }
            )
    }

    /**
     * Builds period-over-period accuracy comparisons across sessions.
     * Computes deltas in chronological order (oldest -> newest) and returns rows newest first.
     */
    fun computePeriodComparison(sessions: List<OpnameSession>): List<PeriodComparisonRow> {
        if (sessions.isEmpty()) return emptyList()
        val chronological = sessions.sortedWith(
            compareBy<OpnameSession> { it.sessionDate }.thenBy { it.title.lowercase() }
        )
        var prevAccuracy: Double? = null
        val rows = chronological.map { s ->
            val total = s.totalItems.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            val matched = s.matchedItems.coerceIn(0L, total.toLong()).toInt()
            val variance = s.varianceItems.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            val accuracy = if (total > 0) (matched.toDouble() * 100.0) / total.toDouble() else 0.0
            val delta = if (total > 0 && prevAccuracy != null) accuracy - prevAccuracy!! else null
            if (total > 0) prevAccuracy = accuracy
            PeriodComparisonRow(
                sessionId = s.id,
                sessionDate = s.sessionDate,
                title = s.title,
                warehouse = s.warehouse,
                status = s.status,
                totalItems = total,
                matchedItems = matched,
                varianceItems = variance,
                accuracyPercent = accuracy,
                accuracyDeltaPercent = delta
            )
        }
        return rows.reversed()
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

/**
 * Progress coverage & accuracy rollup per (Gudang, Location) pair.
 */
data class LocationProgressSummary(
    val gudang: String,
    val location: String,
    val totalMaster: Int,
    val countedMaster: Int,
    val matchedItems: Int,
    val varianceItems: Int
) {
    val remainingMaster: Int get() = (totalMaster - countedMaster).coerceAtLeast(0)
    val fraction: Float
        get() = if (totalMaster > 0) (countedMaster.toFloat() / totalMaster.toFloat()).coerceIn(0f, 1f) else 0f
    val percent: Int get() = (fraction * 100f).toInt().coerceIn(0, 100)
    val displayGudang: String get() = gudang.ifBlank { "(Tanpa Gudang)" }
    val displayLocation: String get() = location.ifBlank { "(Tanpa Lokasi)" }
}

/**
 * Period-over-period accuracy comparison entry across opname sessions.
 */
data class PeriodComparisonRow(
    val sessionId: String,
    val sessionDate: String,
    val title: String,
    val warehouse: String,
    val status: String,
    val totalItems: Int,
    val matchedItems: Int,
    val varianceItems: Int,
    val accuracyPercent: Double,
    val accuracyDeltaPercent: Double?
)
