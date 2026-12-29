package com.example

import com.example.data.ExportCacheCleaner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ExportCacheCleanerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun pruneOldFiles_deletesExpiredFilesAndKeepsRecentFiles() {
        val dir = tempFolder.newFolder("exports")
        val now = 1_700_000_000_000L
        val maxAge = ExportCacheCleaner.DEFAULT_MAX_AGE_MS

        val oldFile = File(dir, "old_export.xlsx").apply {
            writeText("old")
            setLastModified(now - maxAge - 10_000L)
        }
        val freshFile = File(dir, "fresh_export.xlsx").apply {
            writeText("fresh")
            setLastModified(now - 60_000L)
        }

        val deleted = ExportCacheCleaner.pruneOldFiles(dir, nowMs = now, maxAgeMs = maxAge)
        assertEquals(1, deleted)
        assertFalse(oldFile.exists())
        assertTrue(freshFile.exists())
    }

    @Test
    fun pruneOldFiles_handlesMissingDirectoryGracefully() {
        val missing = File(tempFolder.root, "does_not_exist")
        assertEquals(0, ExportCacheCleaner.pruneOldFiles(missing))
    }
}
