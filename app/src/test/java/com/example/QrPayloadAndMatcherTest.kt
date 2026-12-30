package com.example

import com.example.data.MasterItem
import com.example.data.QrCodeGenerator
import com.example.data.QrPayloadHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPayloadAndMatcherTest {

    @Test
    fun encodeAndParse_roundTripsPlainAndStructuredPayloads() {
        val plain = QrPayloadHelper.encodeItemPayload("DP-001", "DPIL", "MFG", includeLocation = false)
        assertFalse(plain.isStructured)
        assertFalse(plain.fellBackToPlain)
        assertEquals("DP-001", plain.text)

        val smart = QrPayloadHelper.encodeItemPayload("DP-001", "DPIL", "MFG", includeLocation = true)
        assertTrue(smart.isStructured)
        assertFalse(smart.fellBackToPlain)
        assertEquals("SO1|DP-001|DPIL|MFG", smart.text)
        assertNotNull(QrCodeGenerator.encode(smart.text))

        val parsed = QrPayloadHelper.parse(smart.text)
        assertTrue(parsed.isStructured)
        assertEquals("DP-001", parsed.itemCode)
        assertEquals("DPIL", parsed.gudang)
        assertEquals("MFG", parsed.location)
    }

    @Test
    fun encodeAndParse_escapesPipesAndBackslashes() {
        val smart = QrPayloadHelper.encodeItemPayload("A|B\\C", "G|1", "LOC\\2", includeLocation = true)
        assertTrue(smart.isStructured)
        val parsed = QrPayloadHelper.parse(smart.text)
        assertEquals("A|B\\C", parsed.itemCode)
        assertEquals("G|1", parsed.gudang)
        assertEquals("LOC\\2", parsed.location)
    }

    @Test
    fun encodeItemPayload_fallsBackToPlainWhenExceeding106Bytes() {
        val longCode = "X".repeat(60)
        val longGudang = "G".repeat(40)
        val longLoc = "L".repeat(40)
        val encoded = QrPayloadHelper.encodeItemPayload(longCode, longGudang, longLoc, includeLocation = true)
        assertFalse(encoded.isStructured)
        assertTrue(encoded.fellBackToPlain)
        assertEquals(longCode, encoded.text)
    }

    @Test
    fun parse_passesThroughLegacyPlainCodes() {
        val parsed = QrPayloadHelper.parse("  ITM-2026-99  ")
        assertFalse(parsed.isStructured)
        assertEquals("ITM-2026-99", parsed.itemCode)
        assertEquals("", parsed.gudang)
        assertEquals("", parsed.location)
    }

    @Test
    fun findMatchingMasters_resolvesExactWarehouseAndLocationOnSmartQr() {
        val masters = listOf(
            MasterItem(id = "m1", itemCode = "DP-001", gudang = "DPIL", location = "MFG"),
            MasterItem(id = "m2", itemCode = "DP-001", gudang = "DPIL", location = "PFG"),
            MasterItem(id = "m3", itemCode = "DP-001", gudang = "GDB", location = "RM")
        )

        val smartPfg = QrPayloadHelper.encodeItemPayload("DP-001", "DPIL", "PFG", includeLocation = true).text
        val exactMatch = QrPayloadHelper.findMatchingMasters(smartPfg, masters)
        assertEquals(1, exactMatch.size)
        assertEquals("m2", exactMatch.first().id)

        // Plain code returns all 3 duplicates
        val plainMatch = QrPayloadHelper.findMatchingMasters("DP-001", masters)
        assertEquals(3, plainMatch.size)

        // Unknown location falls back safely to all items sharing itemCode
        val unknownLocQr = QrPayloadHelper.encodeItemPayload("DP-001", "OTHER", "ZZZ", includeLocation = true).text
        val fallbackMatch = QrPayloadHelper.findMatchingMasters(unknownLocQr, masters)
        assertEquals(3, fallbackMatch.size)
    }
}
