package com.example

import com.example.data.MasterImportParser
import com.example.data.redactSensitiveText
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityHardeningTest {

    @Test
    fun parseMasterFile_rejectsOversizedUpload() {
        val oversized = ByteArray(MasterImportParser.MAX_IMPORT_FILE_BYTES + 1)
        val result = MasterImportParser.parseMasterFile("big.csv", oversized)
        assertTrue(result.items.isEmpty())
        assertNotNull(result.errorHint)
        assertTrue(result.errorHint!!.contains("10 MB"))
    }

    @Test
    fun parseMasterXlsx_rejectsArchiveWithTooManyEntries() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            repeat(MasterImportParser.MAX_ZIP_ENTRIES + 5) { idx ->
                zip.putNextEntry(ZipEntry("xl/extra/file_$idx.xml"))
                zip.write("<x/>".toByteArray())
                zip.closeEntry()
            }
        }
        val result = MasterImportParser.parseMasterXlsx(baos.toByteArray())
        assertTrue(result.items.isEmpty())
        assertNotNull(result.errorHint)
        assertTrue(result.errorHint!!.contains("${MasterImportParser.MAX_ZIP_ENTRIES}"))
    }

    @Test
    fun parseMasterCsv_rejectsExcessiveRowCount() {
        val sb = StringBuilder()
        sb.appendLine("Warehouse,Item,Description,U/M,Location,Location On Hand")
        repeat(MasterImportParser.MAX_IMPORT_ROWS + 30) { i ->
            sb.appendLine("DPIL,ITEM-$i,Desc $i,PCS,RM,1")
        }
        val result = MasterImportParser.parseMasterCsv(sb.toString())
        assertTrue(result.items.isEmpty())
        assertNotNull(result.errorHint)
        assertTrue(result.errorHint!!.contains("${MasterImportParser.MAX_IMPORT_ROWS}"))
    }

    @Test
    fun parseMasterXlsx_validWorkbookStillParsesCleanly() {
        val baos = ByteArrayOutputStream()
        val sheetXml = """
            <worksheet>
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>Warehouse</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>Item</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>Description</t></is></c>
                  <c r="D1" t="inlineStr"><is><t>U/M</t></is></c>
                  <c r="E1" t="inlineStr"><is><t>Location</t></is></c>
                  <c r="F1" t="inlineStr"><is><t>Location On Hand</t></is></c>
                </row>
                <row r="2">
                  <c r="A2" t="inlineStr"><is><t>DPIL</t></is></c>
                  <c r="B2" t="inlineStr"><is><t>DP-001</t></is></c>
                  <c r="C2" t="inlineStr"><is><t>Seal Part</t></is></c>
                  <c r="D2" t="inlineStr"><is><t>PCS</t></is></c>
                  <c r="E2" t="inlineStr"><is><t>RM</t></is></c>
                  <c r="F2"><v>5</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()
        ZipOutputStream(baos).use { zip ->
            zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zip.write(sheetXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("xl/media/ignored.bin"))
            zip.write(ByteArray(128))
            zip.closeEntry()
        }
        val result = MasterImportParser.parseMasterXlsx(baos.toByteArray())
        assertNull(result.errorHint)
        assertEquals(1, result.items.size)
        assertEquals("DP-001", result.items[0].itemCode)
    }

    @Test
    fun redactSensitiveText_masksInlineEmails() {
        val raw = "Permission denied at member_invites/pic.user@gmail.com/workspaces/ws1"
        val redacted = redactSensitiveText(raw)
        assertEquals(
            "Permission denied at member_invites/[redacted-email]/workspaces/ws1",
            redacted
        )
    }
}
