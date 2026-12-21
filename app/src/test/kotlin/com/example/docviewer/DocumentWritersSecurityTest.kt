package com.example.docviewer

import com.example.docviewer.converter.DocumentWriters
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.SheetRow
import com.example.docviewer.model.SpreadsheetSheet
import com.example.docviewer.parser.OoxmlUtils
import com.example.docviewer.parser.XlsParser
import com.example.docviewer.parser.XlsxParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class DocumentWritersSecurityTest {

    @Test
    fun `parseNumericCellIfSafe preserves Sri Lankan phone numbers, NICs, and D-F suffixes as text`() {
        assertEquals(0.0, DocumentWriters.parseNumericCellIfSafe("0")!!, 0.0001)
        assertEquals(0.5, DocumentWriters.parseNumericCellIfSafe("0.5")!!, 0.0001)
        assertEquals(-42.5, DocumentWriters.parseNumericCellIfSafe("-42.5")!!, 0.0001)
        assertEquals(500.0, DocumentWriters.parseNumericCellIfSafe("500")!!, 0.0001)

        assertNull(DocumentWriters.parseNumericCellIfSafe("0700000000"))
        assertNull(DocumentWriters.parseNumericCellIfSafe("+94700000000"))
        assertNull(DocumentWriters.parseNumericCellIfSafe("200012345678"))
        assertNull(DocumentWriters.parseNumericCellIfSafe("001234567890123"))
        assertNull(DocumentWriters.parseNumericCellIfSafe("123D"))
        assertNull(DocumentWriters.parseNumericCellIfSafe("10F"))
        assertNull(DocumentWriters.parseNumericCellIfSafe("42d"))
    }

    @Test
    fun `escapeXml strips illegal XML 1_0 control characters`() {
        val raw = "Hello\u0000\u0007\u001F\tWorld\n<ok>&"
        val escaped = DocumentWriters.escapeXml(raw)
        assertEquals("Hello\tWorld\n&lt;ok&gt;&amp;", escaped)
    }

    @Test
    fun `writeXlsx and writeXls deduplicate 31-char sheet names and survive sparse high row numbers`() {
        val longA = "Q1 Sales Report 2026 - North Region"
        val longB = "Q1 Sales Report 2026 - South Region"
        val doc = DocumentContent.Spreadsheet(
            sheets = listOf(
                SpreadsheetSheet(
                    name = longA,
                    rows = listOf(SheetRow(rowNumber = 70_000, cells = listOf("123D", "Hello\u0007"))),
                    columnCount = 2,
                ),
                SpreadsheetSheet(
                    name = longB,
                    rows = listOf(SheetRow(rowNumber = 1, cells = listOf("500", "OK"))),
                    columnCount = 2,
                ),
            )
        )
        val xlsxOut = ByteArrayOutputStream()
        DocumentWriters.writeXlsx(doc, xlsxOut)
        val parsedXlsx = XlsxParser.parse(ByteArrayInputStream(xlsxOut.toByteArray()))
        assertEquals(2, parsedXlsx.sheets.size)
        assertTrue(parsedXlsx.sheets[0].name != parsedXlsx.sheets[1].name)
        assertEquals("123D", parsedXlsx.sheets[0].rows[0].cells[0])
        assertEquals("Hello", parsedXlsx.sheets[0].rows[0].cells[1])

        val xlsOut = ByteArrayOutputStream()
        DocumentWriters.writeXls(doc, xlsOut)
        val parsedXls = XlsParser.parse(ByteArrayInputStream(xlsOut.toByteArray()))
        assertEquals(2, parsedXls.sheets.size)
        assertEquals("123D", parsedXls.sheets[0].rows[0].cells[0])
    }

    @Test
    fun `detectImageFormat identifies JPEG PNG GIF and WebP bytes`() {
        assertEquals("jpg" to "image/jpeg", DocumentWriters.detectImageFormat(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertEquals("png" to "image/png", DocumentWriters.detectImageFormat(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)))
        assertEquals("gif" to "image/gif", DocumentWriters.detectImageFormat("GIF89a".toByteArray()))
        assertEquals("webp" to "image/webp", DocumentWriters.detectImageFormat("RIFF0000WEBP".toByteArray()))
    }

    @Test(expected = SecurityException::class)
    fun `OoxmlUtils parseXml blocks DOCTYPE and ENTITY declarations`() {
        val xxe = """<?xml version="1.0"?><!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><root>&xxe;</root>"""
        OoxmlUtils.parseXml(xxe.toByteArray(Charsets.UTF_8))
    }

    @Test(expected = SecurityException::class)
    fun `OoxmlUtils parseXml blocks UTF-16LE and over 8KB comment-padded DOCTYPE`() {
        val padded = """<?xml version="1.0"?><!-- ${"x".repeat(9000)} --><!DOCTYPE foo><root/>"""
        val bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        OoxmlUtils.parseXml(bom + padded.toByteArray(Charsets.UTF_16LE))
    }

    @Test
    fun `XlsParser linear HTML parser handles Unicode expanding chars like Turkish I without crash`() {
        val html = "<table><tr><th>İstanbul</th><th>Qty</th></tr><tr><td>İzmir</td><td>5</td></tr>" +
            "<tr><td>Unclosed".repeat(200) + "</table>"
        val sheet = XlsParser.parse(ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)))
        assertEquals(1, sheet.sheets.size)
        assertEquals("İstanbul", sheet.sheets[0].rows[0].cells[0])
        assertEquals("İzmir", sheet.sheets[0].rows[1].cells[0])
        assertTrue(sheet.sheets[0].rows.size >= 2)
    }
}
