package com.example

import com.example.data.BackupAndReportHelper
import com.example.data.MasterItem
import com.example.data.OpnameAggregations
import com.example.data.OpnameEntry
import com.example.data.OpnameSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupAndAnalyticsTest {

    @Test
    fun parseAndValidateBackupJson_parsesValidPayloadAndSanitizesFields() {
        val json = """
            {
              "appName": "StokOpname",
              "workspaceTitle": "Gudang Utama",
              "exportedAt": "2026-12-30T10:00:00Z",
              "masterItems": [
                {
                  "itemCode": "A-01",
                  "description": "Item MFG",
                  "um": "PCS",
                  "gudang": "DPIL",
                  "location": "MFG",
                  "customer": "PT Maju",
                  "qty": 10
                },
                {
                  "itemCode": "B-01",
                  "description": "Item RM",
                  "um": "PCS",
                  "gudang": "DPIL",
                  "location": "RM",
                  "customer": "ShouldStrip",
                  "qty": 5
                }
              ],
              "sessions": [
                {
                  "title": "Opname Q4",
                  "sessionDate": "2026-12-20",
                  "status": "SELESAI",
                  "createdByEmail": "admin@example.com",
                  "entries": [
                    {
                      "masterItemId": "m1",
                      "itemCode": "A-01",
                      "description": "Item MFG",
                      "um": "PCS",
                      "gudang": "DPIL",
                      "location": "MFG",
                      "customer": "PT Maju",
                      "systemQty": 10,
                      "actualQty": 8,
                      "variance": 999
                    },
                    {
                      "masterItemId": "u1",
                      "itemCode": "X-99",
                      "description": "Temuan",
                      "um": "PCS",
                      "gudang": "DPIL",
                      "location": "PFG",
                      "customer": "ShouldStrip",
                      "systemQty": 50,
                      "actualQty": 3,
                      "unlisted": true
                    }
                  ]
                }
              ]
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val result = BackupAndReportHelper.parseAndValidateBackupJson(json)
        assertTrue(result.isSuccess)
        val payload = result.getOrThrow()
        assertEquals("Gudang Utama", payload.workspaceTitle)
        assertEquals(2, payload.masterItems.size)
        assertEquals("PT Maju", payload.masterItems[0].customer)
        assertEquals("", payload.masterItems[1].customer)
        assertEquals(1, payload.sessions.size)
        assertEquals("SELESAI", payload.sessions[0].status)
        assertEquals(2, payload.totalEntryCount)
        assertEquals(-2.0, payload.sessions[0].entries[0].variance, 0.0001)
        assertEquals(0.0, payload.sessions[0].entries[1].systemQty, 0.0001)
        assertEquals(3.0, payload.sessions[0].entries[1].variance, 0.0001)
        assertEquals("", payload.sessions[0].entries[1].customer)
    }

    @Test
    fun parseAndValidateBackupJson_rejectsEmptyOversizedAndInvalid() {
        assertTrue(BackupAndReportHelper.parseAndValidateBackupJson(ByteArray(0)).isFailure)
        val oversized = ByteArray(BackupAndReportHelper.MAX_BACKUP_FILE_BYTES + 1)
        val overRes = BackupAndReportHelper.parseAndValidateBackupJson(oversized)
        assertTrue(overRes.isFailure)
        assertTrue(overRes.exceptionOrNull()?.message.orEmpty().contains("10 MB"))
        assertTrue(BackupAndReportHelper.parseAndValidateBackupJson("{\"foo\":\"bar\"}".toByteArray()).isFailure)
        assertTrue(BackupAndReportHelper.parseAndValidateBackupJson("{\"masterItems\":[],\"sessions\":[]}".toByteArray()).isFailure)
    }

    @Test
    fun summarizeProgressByLocation_computesCoverageAndExcludesUnlisted() {
        val masters = listOf(
            MasterItem(id = "m1", itemCode = "A1", gudang = "DPIL", location = "MFG"),
            MasterItem(id = "m2", itemCode = "A2", gudang = "DPIL", location = "MFG"),
            MasterItem(id = "m3", itemCode = "B1", gudang = "DPIL", location = "RM")
        )
        val entries = listOf(
            OpnameEntry(id = "e1", masterItemId = "m1", itemCode = "A1", gudang = "DPIL", location = "MFG", systemQty = 10.0, actualQty = 10.0, unlisted = false),
            OpnameEntry(id = "e2", masterItemId = "m2", itemCode = "A2", gudang = "DPIL", location = "MFG", systemQty = 10.0, actualQty = 7.0, unlisted = false),
            OpnameEntry(id = "e3", masterItemId = "u1", itemCode = "U1", gudang = "DPIL", location = "RM", systemQty = 0.0, actualQty = 2.0, unlisted = true)
        )
        val rows = OpnameAggregations.summarizeProgressByLocation(masters, entries)
        assertEquals(2, rows.size)
        assertEquals("MFG", rows[0].location)
        assertEquals(2, rows[0].totalMaster)
        assertEquals(2, rows[0].countedMaster)
        assertEquals(1, rows[0].matchedItems)
        assertEquals(1, rows[0].varianceItems)
        assertEquals(100, rows[0].percent)
        assertEquals("RM", rows[1].location)
        assertEquals(0, rows[1].countedMaster)
        assertEquals(1, rows[1].remainingMaster)
        assertEquals(0, rows[1].percent)
    }

    @Test
    fun computePeriodComparison_returnsNewestFirstWithChronologicalDeltas() {
        val sessions = listOf(
            OpnameSession(id = "s2", sessionDate = "2026-11-01", title = "Nov", totalItems = 10, matchedItems = 9, varianceItems = 1),
            OpnameSession(id = "s1", sessionDate = "2026-10-01", title = "Okt", totalItems = 10, matchedItems = 8, varianceItems = 2),
            OpnameSession(id = "s3", sessionDate = "2026-12-01", title = "Des", totalItems = 10, matchedItems = 7, varianceItems = 3)
        )
        val rows = OpnameAggregations.computePeriodComparison(sessions)
        assertEquals(3, rows.size)
        assertEquals("s3", rows[0].sessionId)
        assertEquals(70.0, rows[0].accuracyPercent, 0.001)
        assertEquals(-20.0, rows[0].accuracyDeltaPercent ?: 999.0, 0.001)
        assertEquals("s2", rows[1].sessionId)
        assertEquals(90.0, rows[1].accuracyPercent, 0.001)
        assertEquals(10.0, rows[1].accuracyDeltaPercent ?: 999.0, 0.001)
        assertEquals("s1", rows[2].sessionId)
        assertEquals(80.0, rows[2].accuracyPercent, 0.001)
        assertNull(rows[2].accuracyDeltaPercent)
    }
}
