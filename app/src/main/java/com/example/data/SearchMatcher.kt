package com.example.data

/**
 * Matches search queries against item fields with optional wildcard (*) support.
 *
 * - Without `*`: performs a case-insensitive substring check across any field.
 * - With `*`: splits the query on `*` and checks that all non-empty fragments appear
 *   in order within a field (or across the combined item code + description text),
 *   so patterns like `DP*001`, `5015*CORE`, `*50M`, or `DP*50*EX` work safely without
 *   regex escaping issues or backtracking overhead.
 */
object SearchMatcher {

    fun matchesAny(rawQuery: String, vararg fields: String): Boolean {
        val query = rawQuery.trim().lowercase()
        if (query.isEmpty()) return true

        val nonBlankFields = fields.map { it.lowercase() }
        if (!query.contains('*')) {
            return nonBlankFields.any { it.contains(query) }
        }

        val parts = query.split('*').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return true

        if (nonBlankFields.any { matchesOrderedParts(it, parts) }) {
            return true
        }

        // Also match across combined fields so queries like "DP-330*50M" (code + description) work.
        val combined = nonBlankFields.filter { it.isNotEmpty() }.joinToString(" ")
        return matchesOrderedParts(combined, parts)
    }

    private fun matchesOrderedParts(text: String, parts: List<String>): Boolean {
        var searchFrom = 0
        for (part in parts) {
            val idx = text.indexOf(part, startIndex = searchFrom)
            if (idx == -1) return false
            searchFrom = idx + part.length
        }
        return true
    }
}
