package com.example

import com.example.data.ExcelExporter
import com.example.data.MasterItem
import com.example.data.MasterItemDraft
import com.example.data.MasterItemKey
import com.example.data.OpnameAggregations
import com.example.data.OpnameEntry
import com.example.data.OpnameSession
import com.example.data.QtyUtils
import com.example.data.SessionSummaryCounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class OpnameOptimizationTest {

    @Test
    fun masterItemKey_distinguishesSameCodeAcrossGudangAndLocation() {
        val k1 = MasterItemKey.of("DP-001", "DPIL", "PFG")
        val k2 = MasterItemKey.of("DP-001", "DPIL", "WH2")
        val k3 = MasterItemKey.of("DP-001", "GUDANG-B", "PFG")
        val k1Normalized = MasterItemKey.of("  dp-001 ", "dpil", "pfg ")

        assertEquals(k1, k1Normalized)
        assertNotEquals(k1, k2)
        assertNotEquals(k1, k3)
        assertNotEquals(k2, k3)

        val draft = MasterItemDraft(
            itemCode = "DP-001",
            description = "Test",
            um = "RL",
            location = "PFG",
            gudang = "DPIL",
            qty = 10.0
        )
        val item = MasterItem(
            id = "m1",
            itemCode = "dp-001",
            description = "Test",
            um = "RL",
            location = " pfg",
            gudang = "DPIL ",
            qty = 5.0
        )
        assertEquals(MasterItemKey.of(draft), MasterItemKey.of(item))
    }

    @Test
    fun sessionSummary_aggregatesMultiLineItemWithoutFalseVariance() {
        val entries = listOf(
            // Item A: system 100, counted across 2 lines (60 + 40 = 100) -> net variance 0 (Sesuai)
            OpnameEntry(
                id = "e1",
                masterItemId = "itemA",
                itemCode = "A-001",
                description = "Barang A",
                systemQty = 100.0,
                actualQty = 60.0,
                variance = -40.0
            ),
            OpnameEntry(
                id = "e2",
                masterItemId = "itemA",
                itemCode = "A-001",
                description = "Barang A",
                systemQty = 100.0,
                actualQty = 40.0,
                variance = -60.0
            ),
            // Item B: system 50, counted across 2 lines (30 + 25 = 55) -> net variance +5 (Selisih)
            OpnameEntry(
                id = "e3",
                masterItemId = "itemB",
                itemCode = "B-001",
                description = "Barang B",
                systemQty = 50.0,
                actualQty = 30.0,
                variance = -20.0
            ),
            OpnameEntry(
                id = "e4",
                masterItemId = "itemB",
                itemCode = "B-001",
                description = "Barang B",
                systemQty = 50.0,
                actualQty = 25.0,
                variance = -25.0
            ),
            // Item C: system 10, counted once (10) -> Sesuai
            OpnameEntry(
                id = "e5",
                masterItemId = "itemC",
                itemCode = "C-001",
                description = "Barang C",
                systemQty = 10.0,
                actualQty = 10.0,
                variance = 0.0
            )
        )

        val summaries = OpnameAggregations.summarizeByItem(entries)
        assertEquals(3, summaries.size)

        val sumA = summaries.first { it.masterKey == "itemA" }
        assertEquals(100.0, sumA.systemQty, 0.0001)
        assertEquals(100.0, sumA.totalActualQty, 0.0001)
        assertEquals(0.0, sumA.netVariance, 0.0001)
        assertEquals(2, sumA.lineCount)

        val sumB = summaries.first { it.masterKey == "itemB" }
        assertEquals(50.0, sumB.systemQty, 0.0001)
        assertEquals(55.0, sumB.totalActualQty, 0.0001)
        assertEquals(5.0, sumB.netVariance, 0.0001)
        assertEquals(2, sumB.lineCount)

        val counts = SessionSummaryCounts.fromEntries(entries)
        assertEquals(3L, counts.totalItems)
        assertEquals(2L, counts.matchedItems)
        assertEquals(1L, counts.varianceItems)
    }

    @Test
    fun qtyUtils_handlesDecimalParsingRoundingFormattingAndUnlistedIds() {
        assertEquals(12.5, QtyUtils.parseInputQty("12.5")!!, 0.0001)
        assertEquals(12.5, QtyUtils.parseInputQty("12,5")!!, 0.0001)
        assertEquals(1234.56, QtyUtils.parseSpreadsheetQty("1,234.56"), 0.0001)
        assertEquals(1234.56, QtyUtils.parseSpreadsheetQty("1.234,56"), 0.0001)
        assertEquals(0.2, QtyUtils.computeVariance(0.3, 0.1), 0.0001)
        assertTrue(QtyUtils.isZero(0.3 - 0.1 - 0.2))
        assertEquals("10", QtyUtils.formatQty(10.0))
        assertEquals("10.5", QtyUtils.formatQty(10.5))
        assertEquals("10.255", QtyUtils.formatQty(10.255))
        assertEquals("+2.5", QtyUtils.formatSignedQty(2.5))
        assertEquals("-0.75", QtyUtils.formatSignedQty(-0.75))

        val id1 = QtyUtils.unlistedMasterItemId("TMN-01", "DPIL", "Rak A")
        val id2 = QtyUtils.unlistedMasterItemId("tmn-01", "dpil", "rak a ")
        val id3 = QtyUtils.unlistedMasterItemId("TMN-01", "DPIL", "Rak B")
        assertEquals(id1, id2)
        assertNotEquals(id1, id3)
        assertTrue(id1.matches(Regex("^unlisted_[a-f0-9]{24}$")))
    }

    @Test
    fun sessionSummary_excludesUnlistedFromMatchedCountAndHandlesDecimals() {
        val entries = listOf(
            OpnameEntry(
                id = "e1",
                masterItemId = "itemA",
                itemCode = "A-001",
                description = "Minyak",
                systemQty = 10.3,
                actualQty = 10.3,
                variance = 0.0
            ),
            OpnameEntry(
                id = "e2",
                masterItemId = "unlisted_abc123",
                itemCode = "TMN-001",
                description = "Temuan Zero",
                systemQty = 0.0,
                actualQty = 0.0,
                variance = 0.0,
                unlisted = true
            ),
            OpnameEntry(
                id = "e3",
                masterItemId = "unlisted_def456",
                itemCode = "TMN-002",
                description = "Temuan Kabel",
                systemQty = 0.0,
                actualQty = 2.75,
                variance = 2.75,
                unlisted = true
            )
        )
        val counts = SessionSummaryCounts.fromEntries(entries)
        assertEquals(3L, counts.totalItems)
        assertEquals(1L, counts.matchedItems)
        assertEquals(2L, counts.varianceItems)

        val summaries = OpnameAggregations.summarizeByItem(entries)
        val tmn = summaries.first { it.masterKey == "unlisted_def456" }
        assertTrue(tmn.unlisted)
        assertEquals(0.0, tmn.systemQty, 0.0001)
        assertEquals(2.75, tmn.totalActualQty, 0.0001)
        assertFalse(summaries.first { it.masterKey == "itemA" }.unlisted)
    }

    @Test
    fun excelExporter_includesRekapPerItemSheetWithUniqueSystemQtyDecimalsAndTemuan() {
        val session = OpnameSession(
            id = "s1",
            sessionDate = "2026-12-27",
            title = "Opname Uji",
            warehouse = "DPIL",
            picCounter = "Budi",
            picChecker = "Andi"
        )
        val entries = listOf(
            OpnameEntry(
                id = "e1",
                masterItemId = "itemA",
                itemCode = "DP-001",
                description = "Roll A",
                um = "RL",
                location = "PFG",
                gudang = "DPIL",
                systemQty = 100.5,
                actualQty = 60.25,
                variance = -40.25
            ),
            OpnameEntry(
                id = "e2",
                masterItemId = "itemA",
                itemCode = "DP-001",
                description = "Roll A",
                um = "RL",
                location = "PFG",
                gudang = "DPIL",
                systemQty = 100.5,
                actualQty = 40.25,
                variance = -60.25
            ),
            OpnameEntry(
                id = "e3",
                masterItemId = "unlisted_001",
                itemCode = "TMN-001",
                description = "Kabel Temuan",
                um = "Meter",
                location = "Rak Z",
                gudang = "DPIL",
                systemQty = 0.0,
                actualQty = 3.5,
                variance = 3.5,
                unlisted = true
            )
        )

        val bytes = ExcelExporter.buildSessionWorkbookBytes(session, entries)
        assertTrue(bytes.isNotEmpty())

        val zipEntries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                zipEntries[entry.name] = zis.bufferedReader(Charsets.UTF_8).readText()
                entry = zis.nextEntry
            }
        }

        assertTrue(zipEntries.containsKey("xl/worksheets/sheet1.xml"))
        assertTrue(zipEntries.containsKey("xl/worksheets/sheet2.xml"))
        assertTrue(zipEntries.containsKey("xl/worksheets/sheet3.xml"))
        assertTrue(zipEntries["xl/workbook.xml"].orEmpty().contains("Rekap Per Item"))
        // Sheet 1 should report decimal totals & unlisted row.
        val sheet1 = zipEntries["xl/worksheets/sheet1.xml"].orEmpty()
        assertTrue(sheet1.contains("Total Item Unik"))
        assertTrue(sheet1.contains("Item Temuan"))
        assertTrue(sheet1.contains("<v>100.5</v>"))
        assertTrue(sheet1.contains("<v>104</v>"))
        assertTrue(sheet1.contains("<v>3.5</v>"))
        // Sheet 2 should contain SESUAI for itemA and TEMUAN for unlisted_001.
        val sheet2 = zipEntries["xl/worksheets/sheet2.xml"].orEmpty()
        assertTrue(sheet2.contains("SESUAI"))
        assertTrue(sheet2.contains("TEMUAN"))
        assertTrue(sheet2.contains("J5-I5"))
        // Sheet 3 should mark unlisted row with TEMUAN status.
        val sheet3 = zipEntries["xl/worksheets/sheet3.xml"].orEmpty()
        assertTrue(sheet3.contains("TEMUAN"))
    }
}
