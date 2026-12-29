package com.example.data

import android.content.Context
import java.io.File

/**
 * Automatically prunes temporary exported files (XLSX, PDF, ZIP, PNG, JSON)
 * from `cacheDir/exports` so device storage never grows unbounded over time.
 */
object ExportCacheCleaner {

    const val EXPORTS_DIR_NAME = "exports"
    const val DEFAULT_MAX_AGE_MS = 24L * 60L * 60L * 1000L // 24 hours

    fun exportsDir(context: Context): File =
        File(context.cacheDir, EXPORTS_DIR_NAME).apply { mkdirs() }

    /**
     * Deletes files older than [maxAgeMs] inside [dir]. Returns count of deleted files.
     */
    fun pruneOldFiles(
        dir: File,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_MAX_AGE_MS
    ): Int {
        if (!dir.exists() || !dir.isDirectory) return 0
        val cutoff = nowMs - maxAgeMs
        var deleted = 0
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff) {
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    deleted++
                }
            }
        }
        return deleted
    }

    fun pruneOldExports(
        context: Context,
        maxAgeMs: Long = DEFAULT_MAX_AGE_MS
    ): Int = runCatching {
        val dir = File(context.cacheDir, EXPORTS_DIR_NAME)
        pruneOldFiles(dir, maxAgeMs = maxAgeMs)
    }.getOrDefault(0)
}
