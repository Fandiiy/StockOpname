package com.example

import com.example.data.MasterImportParser
import com.example.data.SearchMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun masterTemplateRoundTrip_keepsAllSixYellowColumns() {
        val bytes = MasterImportParser.buildMasterTemplateBytes()
        assertTrue(bytes.isNotEmpty())

        val result = MasterImportParser.parseMasterFile(
            MasterImportParser.TEMPLATE_FILE_NAME,
            bytes
        )
        assertEquals(
            listOf("Warehouse", "Item", "Description", "U/M", "Location", "Customer", "Location On Hand"),
            result.matchedColumns
        )
        assertEquals(0, result.ignoredColumnCount)
        assertEquals(3, result.items.size)

        val first = result.items[0]
        assertEquals("DPIL", first.gudang)
        assertEquals("DP-330S-T", first.itemCode)
        assertEquals("330S 50M", first.description)
        assertEquals("RL", first.um)
        assertEquals("PFG", first.location)
        assertEquals(995.0, first.qty, 0.0001)

        val mfgRow = result.items[2]
        assertEquals("DPIL", mfgRow.gudang)
        assertEquals("MFG", mfgRow.location)
        assertEquals("PT Contoh Customer", mfgRow.customer)
    }

    @Test
    fun erpWideCsv_extractsYellowColumnsAndIgnoresUnmatchedColumns() {
        val csv = buildString {
            appendLine(
                "Warehouse,Name,Warehouse,Item,Description,Item On Hand,U/M,Lot Track,S/N Track,Issue By,Rank,Location,Location Description,Location Type,Non-Nettable,Permanent,Location On Hand,Cost Type,Unit Cost,Reason,Description"
            )
            appendLine(
                "DPIL,DPIL,995,DP-330S-T,330S 50M,995,RL,0,0,LOT,1,PFG,Purchase,Stock,0,1,995,Actual,0,,Purchase Finished Good"
            )
            appendLine(
                "DPIL,DPIL,807,DP-330S-T2,330S 75M,807,RL,0,0,LOT,1,PFG,Purchase,Stock,0,1,807,Actual,0,,Purchase Finished Good"
            )
        }
        val result = MasterImportParser.parseMasterCsv(csv)
        assertEquals(2, result.items.size)
        assertEquals(15, result.ignoredColumnCount)

        val first = result.items[0]
        assertEquals("DPIL", first.gudang)
        assertEquals("DP-330S-T", first.itemCode)
        assertEquals("330S 50M", first.description)
        assertEquals("RL", first.um)
        assertEquals("PFG", first.location)
        assertEquals(995.0, first.qty, 0.0001)
    }

    @Test
    fun semicolonCsvWithUm_readsOptionalUmColumn() {
        val csv = """
            Warehouse;Item;Description;Location;Location On Hand;U/M
            DPIL;DP-S20MK;THINNER;PFG;9;CAN
        """.trimIndent()
        val result = MasterImportParser.parseMasterCsv(csv)
        assertEquals(1, result.items.size)
        assertEquals("DPIL", result.items[0].gudang)
        assertEquals("DP-S20MK", result.items[0].itemCode)
        assertEquals("THINNER", result.items[0].description)
        assertEquals("PFG", result.items[0].location)
        assertEquals(9.0, result.items[0].qty, 0.0001)
        assertEquals("CAN", result.items[0].um)
    }

    @Test
    fun truncatedLocationHeader_stillMapsLocationOnHand() {
        val csv = """
            Warehouse	Item	Description	Location	Location O
            DPIL	DP-AP040	AP-0401 2	PFG	48.25
        """.trimIndent()
        val result = MasterImportParser.parseMasterCsv(csv)
        assertEquals(1, result.items.size)
        assertEquals(48.25, result.items[0].qty, 0.0001)
    }

    @Test
    fun searchMatcher_plainSubstringIsCaseInsensitive() {
        assertTrue(SearchMatcher.matchesAny("", "DP-330S-T", "330S 50M"))
        assertTrue(SearchMatcher.matchesAny("  dp-330 ", "DP-330S-T", "330S 50M"))
        assertTrue(SearchMatcher.matchesAny("50m", "DP-330S-T", "330S 50M"))
        assertFalse(SearchMatcher.matchesAny("999", "DP-330S-T", "330S 50M"))
    }

    @Test
    fun searchMatcher_wildcardMatchesOrderedFragmentsAndCrossField() {
        assertTrue(SearchMatcher.matchesAny("DP*001", "DP-DT-I-1-5015-ST-001", "5015 1200MMX50M EX-CORE"))
        assertTrue(SearchMatcher.matchesAny("5015*50M", "DP-DT-I-1-5015-ST-001", "5015 1200MMX50M EX-CORE"))
        assertTrue(SearchMatcher.matchesAny("DP*50*EX", "DP-DT-I-1-5015-ST-001", "5015 1200MMX50M EX-CORE"))
        assertTrue(SearchMatcher.matchesAny("*50M", "DP-330S-T", "330S 50M"))
        assertTrue(SearchMatcher.matchesAny("DP*", "DP-330S-T", "330S 50M"))
        assertTrue(SearchMatcher.matchesAny("*", "DP-330S-T", "330S 50M"))
        assertTrue(SearchMatcher.matchesAny("***", "DP-330S-T", "330S 50M"))
        assertTrue(SearchMatcher.matchesAny("DP-330*50M", "DP-330S-T", "330S 50M"))
        assertFalse(SearchMatcher.matchesAny("001*DP", "DP-DT-I-1-5015-ST-001", "5015 1200MMX50M EX-CORE"))
    }

    @Test
    fun searchMatcher_treatsRegexSpecialCharsLiterally() {
        assertTrue(SearchMatcher.matchesAny("ST.01*A+B(1)", "ITEM-ST.01-X", "SPEC A+B(1) [OK]"))
        assertFalse(SearchMatcher.matchesAny("STX01*A+B(1)", "ITEM-ST.01-X", "SPEC A+B(1) [OK]"))
    }
}
