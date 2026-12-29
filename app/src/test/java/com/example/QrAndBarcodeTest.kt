package com.example

import com.example.data.BarcodeGenerator
import com.example.data.BarcodeGenerator.LabelFormat
import com.example.data.ExcelExporter
import com.example.data.MasterItem
import com.example.data.OpnameAggregations
import com.example.data.OpnameEntry
import com.example.data.OpnameSession
import com.example.data.QrCodeGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class QrAndBarcodeTest {

    @Test
    fun qrCode_reedSolomonZeroSyndrome() {
        val data = intArrayOf(0x40, 0xD2, 0x75, 0x47, 0x76, 0x17, 0x32, 0x06, 0x27, 0x26, 0x96, 0xC6, 0xC6, 0x96, 0x70, 0xEC)
        val ecLen = 10
        val ec = QrCodeGenerator.rsComputeEC(data, ecLen)
        assertEquals(ecLen, ec.size)

        // Evaluating codeword polynomial at alpha^0 .. alpha^(ecLen-1) must yield 0
        val codeword = data + ec
        fun gfMul(a: Int, b: Int): Int {
            var x = a
            var y = b
            var res = 0
            while (y > 0) {
                if ((y and 1) != 0) res = res xor x
                x = x shl 1
                if ((x and 0x100) != 0) x = x xor 0x11d
                y = y ushr 1
            }
            return res
        }

        var alpha = 1
        for (i in 0 until ecLen) {
            var acc = 0
            for (cw in codeword) {
                acc = gfMul(acc, alpha) xor cw
            }
            assertEquals("Syndrome at root $i must be 0", 0, acc)
            alpha = gfMul(alpha, 2)
        }
    }

    @Test
    fun qrCode_versionSizesAndStructuralPatterns() {
        assertNull(QrCodeGenerator.encode(""))
        assertNull(QrCodeGenerator.encode("   "))
        assertNull(QrCodeGenerator.encode("A".repeat(107)))

        val expected = listOf(
            "DP-01" to (1 to 21),
            "A".repeat(20) to (2 to 25),
            "A".repeat(35) to (3 to 29),
            "A".repeat(55) to (4 to 33),
            "A".repeat(75) to (5 to 37),
            "A".repeat(100) to (6 to 41)
        )

        for ((text, pair) in expected) {
            val (expVer, expSize) = pair
            val qr = QrCodeGenerator.encode(text)
            assertNotNull("Expected valid QR for len=${text.length}", qr)
            qr!!
            assertEquals(expVer, qr.version)
            assertEquals(expSize, qr.size)
            assertEquals(expSize, qr.modules.size)
            assertEquals(QrCodeGenerator.DEFAULT_QUIET_ZONE, 4)

            // Verify dark module at (4*version + 9, 8)
            assertTrue("Dark module must be set", qr.modules[4 * expVer + 9][8])

            // Verify 7x7 finder outer corners at TL, TR, BL
            val origins = listOf(0 to 0, 0 to (expSize - 7), (expSize - 7) to 0)
            for ((r0, c0) in origins) {
                for (i in 0..6) {
                    assertTrue(qr.modules[r0][c0 + i])
                    assertTrue(qr.modules[r0 + 6][c0 + i])
                    assertTrue(qr.modules[r0 + i][c0])
                    assertTrue(qr.modules[r0 + i][c0 + 6])
                }
                assertTrue(qr.modules[r0 + 3][c0 + 3])
            }

            // Verify timing patterns alternating on row 6 and col 6
            for (pos in 8 until expSize - 8) {
                val expectDark = (pos % 2 == 0)
                assertEquals(expectDark, qr.modules[6][pos])
                assertEquals(expectDark, qr.modules[pos][6])
            }
        }
    }

    @Test
    fun barcodeGenerator_quietZoneFormatResolutionAndCrispWidth() {
        assertEquals(12, BarcodeGenerator.QUIET_ZONE_MODULES)
        assertEquals(LabelFormat.CODE128, BarcodeGenerator.resolveLabelFormat("DP-001", LabelFormat.AUTO))
        assertEquals(LabelFormat.QR, BarcodeGenerator.resolveLabelFormat("DP-AP-FG-2101TV+RBY-BL-005", LabelFormat.AUTO))
        assertEquals(LabelFormat.QR, BarcodeGenerator.resolveLabelFormat("DP-001", LabelFormat.QR))
        assertEquals(LabelFormat.CODE128, BarcodeGenerator.resolveLabelFormat("DP-AP-FG-2101TV+RBY-BL-005", LabelFormat.CODE128))

        // Crisp module width snaps down to integer pixels when room allows
        assertEquals(3f, BarcodeGenerator.computeCrispModuleWidth(350f, 100), 0.0001f)
        assertEquals(2f, BarcodeGenerator.computeCrispModuleWidth(299f, 100), 0.0001f)
        assertEquals(1f, BarcodeGenerator.computeCrispModuleWidth(100f, 100), 0.0001f)

        assertTrue(BarcodeGenerator.suggestedPngFileName("DP-001", LabelFormat.CODE128).startsWith("Barcode_"))
        assertTrue(BarcodeGenerator.suggestedPngFileName("DP-AP-FG-2101TV+RBY-BL-005", LabelFormat.AUTO).startsWith("QR_"))
        assertTrue(BarcodeGenerator.suggestedPngFileName("DP-001", LabelFormat.QR).startsWith("QR_"))

        assertEquals("DP-001", BarcodeGenerator.sanitizeItemCode("  DP-001\n "))
    }

    @Test
    fun barcodeGenerator_pdfColumnAutoSelectionAndPageCount() {
        val shortItems = listOf(MasterItem(id = "1", itemCode = "DP-001", description = "Short"))
        val longItems = listOf(MasterItem(id = "2", itemCode = "DP-AP-FG-2101TV+RBY-BL-005", description = "Long"))

        assertEquals(3, BarcodeGenerator.resolvePdfColumns(shortItems, LabelFormat.CODE128, 0))
        assertEquals(2, BarcodeGenerator.resolvePdfColumns(longItems, LabelFormat.CODE128, 0))
        assertEquals(3, BarcodeGenerator.resolvePdfColumns(longItems, LabelFormat.QR, 0))
        assertEquals(2, BarcodeGenerator.resolvePdfColumns(shortItems, LabelFormat.CODE128, 2))
        assertEquals(3, BarcodeGenerator.resolvePdfColumns(longItems, LabelFormat.CODE128, 3))

        assertEquals(1, BarcodeGenerator.estimatedA4PageCount(10, 2))
        assertEquals(2, BarcodeGenerator.estimatedA4PageCount(11, 2))
        assertEquals(1, BarcodeGenerator.estimatedA4PageCount(18, 3))
        assertEquals(2, BarcodeGenerator.estimatedA4PageCount(19, 3))
    }

    @Test
    fun summarizeByCustomer_strictDpilMfgGatingAndNoDoubleCount() {
        val entries = listOf(
            OpnameEntry(
                id = "e1", masterItemId = "m1", itemCode = "A-01",
                gudang = "DPIL", location = "MFG", customer = "PT Astra",
                systemQty = 100.0, actualQty = 60.0, variance = -40.0
            ),
            OpnameEntry(
                id = "e2", masterItemId = "m1", itemCode = "A-01",
                gudang = "DPIL", location = "MFG", customer = "PT Astra",
                systemQty = 100.0, actualQty = 40.0, variance = -60.0
            ),
            OpnameEntry(
                id = "e3", masterItemId = "m2", itemCode = "B-01",
                gudang = "DPIL", location = "MFG", customer = "",
                systemQty = 10.0, actualQty = 12.0, variance = 2.0
            ),
            // Must be excluded: wrong location
            OpnameEntry(
                id = "e4", masterItemId = "m3", itemCode = "C-01",
                gudang = "DPIL", location = "PFG", customer = "Ignored",
                systemQty = 50.0, actualQty = 50.0, variance = 0.0
            ),
            // Must be excluded: wrong gudang
            OpnameEntry(
                id = "e5", masterItemId = "m4", itemCode = "D-01",
                gudang = "GDB", location = "MFG", customer = "Ignored",
                systemQty = 20.0, actualQty = 20.0, variance = 0.0
            )
        )

        val summary = OpnameAggregations.summarizeByCustomer(entries)
        assertEquals(2, summary.size)

        val astra = summary[0]
        assertEquals("PT Astra", astra.customer)
        assertEquals(1, astra.uniqueItemCount)
        assertEquals(2, astra.lineCount)
        assertEquals(100.0, astra.systemQty, 0.0001)
        assertEquals(100.0, astra.totalActualQty, 0.0001)
        assertEquals(0.0, astra.netVariance, 0.0001)
        assertEquals(1, astra.matchedItems)

        val unassigned = summary[1]
        assertEquals(OpnameAggregations.UNASSIGNED_CUSTOMER_LABEL, unassigned.customer)
        assertEquals(1, unassigned.uniqueItemCount)
        assertEquals(2.0, unassigned.netVariance, 0.0001)
        assertEquals(1, unassigned.surplusItems)
    }

    @Test
    fun excelExporter_addsSheet4OnlyWhenDpilMfgEntriesExist() {
        val session = OpnameSession(
            id = "s1", sessionDate = "2026-12-29", title = "Uji Customer",
            warehouse = "DPIL", picCounter = "Budi", picChecker = "Andi"
        )

        val nonDpilEntries = listOf(
            OpnameEntry(
                id = "e1", masterItemId = "m1", itemCode = "X-01",
                gudang = "GDB", location = "EP", systemQty = 10.0, actualQty = 10.0
            )
        )
        val zip3 = readZipEntries(ExcelExporter.buildSessionWorkbookBytes(session, nonDpilEntries))
        assertTrue(zip3.containsKey("xl/worksheets/sheet3.xml"))
        assertFalse(zip3.containsKey("xl/worksheets/sheet4.xml"))
        assertFalse(zip3["xl/workbook.xml"].orEmpty().contains("Rekap Customer DPIL-MFG"))

        val dpilMfgEntries = listOf(
            OpnameEntry(
                id = "e2", masterItemId = "m2", itemCode = "Y-01",
                gudang = "DPIL", location = "MFG", customer = "PT Toyo",
                systemQty = 25.0, actualQty = 30.0, variance = 5.0
            )
        )
        val zip4 = readZipEntries(ExcelExporter.buildSessionWorkbookBytes(session, dpilMfgEntries))
        assertTrue(zip4.containsKey("xl/worksheets/sheet4.xml"))
        assertTrue(zip4["xl/workbook.xml"].orEmpty().contains("Rekap Customer DPIL-MFG"))
        assertTrue(zip4["[Content_Types].xml"].orEmpty().contains("sheet4.xml"))
        assertTrue(zip4["xl/_rels/workbook.xml.rels"].orEmpty().contains("sheet4.xml"))
        val sheet4 = zip4["xl/worksheets/sheet4.xml"].orEmpty()
        assertTrue(sheet4.contains("PT Toyo"))
        assertTrue(sheet4.contains("TOTAL DPIL-MFG"))
        assertTrue(sheet4.contains("SUM(E5:E5)"))
    }

    private fun readZipEntries(bytes: ByteArray): Map<String, String> {
        val out = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                out[entry.name] = zis.bufferedReader(Charsets.UTF_8).readText()
                entry = zis.nextEntry
            }
        }
        return out
    }
}
