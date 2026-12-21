package com.example.docviewer.parser

import com.example.docviewer.converter.DocumentWriters
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.DocxBlock
import com.example.docviewer.model.DocumentType
import com.example.docviewer.model.PptxSlide
import com.example.docviewer.model.SheetRow
import com.example.docviewer.model.SlideElement
import com.example.docviewer.model.SlideParagraph
import com.example.docviewer.model.SpreadsheetSheet
import com.example.docviewer.model.TextRun
import jxl.Workbook
import jxl.write.Label
import jxl.write.Number as JxlNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentParsersTest {

    @Test
    fun detectDocumentTypeByMimeAndExtension() {
        assertEquals(DocumentType.PDF, DocumentType.detect("report.pdf", "application/pdf"))
        assertEquals(
            DocumentType.DOCX,
            DocumentType.detect("notes.docx", "application/octet-stream"),
        )
        assertEquals(
            DocumentType.XLSX,
            DocumentType.detect("data", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
        )
        assertEquals(
            DocumentType.XLS,
            DocumentType.detect("legacy_report.xls", "application/vnd.ms-excel"),
        )
        assertEquals(
            DocumentType.PPTX,
            DocumentType.detect("deck.PPTX", null),
        )
        assertEquals(DocumentType.UNKNOWN, DocumentType.detect("photo.png", "image/png"))
    }

    @Test
    fun docxParserExtractsHeadingsFormattingBulletsTablesAndImages() {
        val documentXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                  <w:r><w:t>Annual Report</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr></w:pPr>
                  <w:r><w:rPr><w:b/><w:color w:val="1565C0"/></w:rPr><w:t>Bold Point</w:t></w:r>
                  <w:r><w:rPr><w:i/></w:rPr><w:t> and italic</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r>
                    <w:drawing>
                      <a:blip r:embed="rImg1"/>
                    </w:drawing>
                  </w:r>
                </w:p>
                <w:tbl>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Col A</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Col B</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Val 1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Val 2</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val relsXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rImg1" Target="media/logo.png"/>
            </Relationships>
        """.trimIndent()

        val fakePng = byteArrayOf(1, 2, 3, 4)
        val bytes = buildZip(
            mapOf(
                "word/document.xml" to documentXml.toByteArray(),
                "word/_rels/document.xml.rels" to relsXml.toByteArray(),
                "word/media/logo.png" to fakePng,
            ),
        )

        val result = DocxParser.parse(ByteArrayInputStream(bytes))
        assertEquals(4, result.blocks.size)

        val heading = result.blocks[0] as DocxBlock.Paragraph
        assertEquals(1, heading.headingLevel)
        assertEquals("Annual Report", heading.plainText)

        val bullet = result.blocks[1] as DocxBlock.Paragraph
        assertTrue(bullet.isBullet)
        assertEquals(2, bullet.runs.size)
        assertTrue(bullet.runs[0].bold)
        assertEquals("1565C0", bullet.runs[0].colorHex)
        assertTrue(bullet.runs[1].italic)
        assertFalse(bullet.runs[1].bold)

        val image = result.blocks[2] as DocxBlock.Image
        assertTrue(fakePng.contentEquals(image.bytes))

        val table = result.blocks[3] as DocxBlock.Table
        assertEquals(listOf(listOf("Col A", "Col B"), listOf("Val 1", "Val 2")), table.rows)
    }

    @Test
    fun xlsxParserExtractsMultipleSheetsSharedStringsInlineStringsAndSparseCells() {
        val workbookXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="Sales" sheetId="1" r:id="rId1"/>
                <sheet name="Flags" sheetId="2" r:id="rId2"/>
              </sheets>
            </workbook>
        """.trimIndent()

        val relsXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="worksheets/sheet1.xml"/>
              <Relationship Id="rId2" Target="worksheets/sheet2.xml"/>
            </Relationships>
        """.trimIndent()

        val sharedStringsXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <si><t>Item</t></si>
              <si><t>Total</t></si>
              <si><r><t>Rich </t></r><r><t>Widget</t></r></si>
            </sst>
        """.trimIndent()

        val sheet1Xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="s"><v>0</v></c>
                  <c r="C1" t="s"><v>1</v></c>
                </row>
                <row r="2">
                  <c r="A2" t="s"><v>2</v></c>
                  <c r="B2" t="inlineStr"><is><t>InlineNote</t></is></c>
                  <c r="C2"><v>42.50</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val sheet2Xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="b"><v>1</v></c>
                  <c r="B1" t="b"><v>0</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "xl/workbook.xml" to workbookXml.toByteArray(),
                "xl/_rels/workbook.xml.rels" to relsXml.toByteArray(),
                "xl/sharedStrings.xml" to sharedStringsXml.toByteArray(),
                "xl/worksheets/sheet1.xml" to sheet1Xml.toByteArray(),
                "xl/worksheets/sheet2.xml" to sheet2Xml.toByteArray(),
            ),
        )

        val result = XlsxParser.parse(ByteArrayInputStream(bytes))
        assertEquals(2, result.sheets.size)

        val sales = result.sheets[0]
        assertEquals("Sales", sales.name)
        assertEquals(3, sales.columnCount)
        assertEquals(listOf("Item", "", "Total"), sales.rows[0].cells)
        assertEquals(listOf("Rich Widget", "InlineNote", "42.5"), sales.rows[1].cells)

        val flags = result.sheets[1]
        assertEquals("Flags", flags.name)
        assertEquals(listOf("TRUE", "FALSE"), flags.rows[0].cells)

        assertEquals(0, XlsxParser.columnIndexFromRef("A1"))
        assertEquals(26, XlsxParser.columnIndexFromRef("AA5"))
        assertEquals("AA", XlsxParser.columnNameFromIndex(26))
    }

    @Test
    fun pptxParserExtractsOrderedSlidesTitlesBulletsTablesAndNotes() {
        val presXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <p:sldIdLst>
                <p:sldId id="256" r:id="rId2"/>
                <p:sldId id="257" r:id="rId1"/>
              </p:sldIdLst>
            </p:presentation>
        """.trimIndent()

        val presRels = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="slides/slide1.xml"/>
              <Relationship Id="rId2" Target="slides/slide2.xml"/>
            </Relationships>
        """.trimIndent()

        val slide2Xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld>
                <p:spTree>
                  <p:sp>
                    <p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
                    <p:txBody><a:p><a:r><a:t>First In Order</a:t></a:r></a:p></p:txBody>
                  </p:sp>
                  <p:sp>
                    <p:nvSpPr><p:nvPr><p:ph type="body"/></p:nvPr></p:nvSpPr>
                    <p:txBody>
                      <a:p><a:r><a:rPr b="1"/><a:t>Key takeaway</a:t></a:r></a:p>
                    </p:txBody>
                  </p:sp>
                </p:spTree>
              </p:cSld>
            </p:sld>
        """.trimIndent()

        val slide2Rels = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rNote" Target="../notesSlides/notesSlide2.xml"/>
            </Relationships>
        """.trimIndent()

        val notes2Xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                     xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld>
                <p:spTree>
                  <p:sp>
                    <p:nvSpPr><p:nvPr><p:ph type="body"/></p:nvPr></p:nvSpPr>
                    <p:txBody><a:p><a:r><a:t>Speaker note here</a:t></a:r></a:p></p:txBody>
                  </p:sp>
                </p:spTree>
              </p:cSld>
            </p:notes>
        """.trimIndent()

        val slide1Xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld>
                <p:spTree>
                  <p:sp>
                    <p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
                    <p:txBody><a:p><a:r><a:t>Second In Order</a:t></a:r></a:p></p:txBody>
                  </p:sp>
                  <p:graphicFrame>
                    <a:tbl>
                      <a:tr>
                        <a:tc><a:txBody><a:p><a:r><a:t>K</a:t></a:r></a:p></a:txBody></a:tc>
                        <a:tc><a:txBody><a:p><a:r><a:t>V</a:t></a:r></a:p></a:txBody></a:tc>
                      </a:tr>
                    </a:tbl>
                  </p:graphicFrame>
                </p:spTree>
              </p:cSld>
            </p:sld>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "ppt/presentation.xml" to presXml.toByteArray(),
                "ppt/_rels/presentation.xml.rels" to presRels.toByteArray(),
                "ppt/slides/slide1.xml" to slide1Xml.toByteArray(),
                "ppt/slides/slide2.xml" to slide2Xml.toByteArray(),
                "ppt/slides/_rels/slide2.xml.rels" to slide2Rels.toByteArray(),
                "ppt/notesSlides/notesSlide2.xml" to notes2Xml.toByteArray(),
            ),
        )

        val result = PptxParser.parse(ByteArrayInputStream(bytes))
        assertEquals(2, result.slides.size)

        assertEquals("First In Order", result.slides[0].title)
        assertEquals("Speaker note here", result.slides[0].notes)
        val firstBlock = result.slides[0].elements[0] as SlideElement.TextBlock
        assertEquals("Key takeaway", firstBlock.paragraphs[0].plainText)
        assertTrue(firstBlock.paragraphs[0].runs[0].bold)

        assertEquals("Second In Order", result.slides[1].title)
        val secondTable = result.slides[1].elements[0] as SlideElement.Table
        assertEquals(listOf(listOf("K", "V")), secondTable.rows)
    }

    @Test
    fun xlsParserReadsBinaryBiff8Workbook() {
        val baos = ByteArrayOutputStream()
        val wb = Workbook.createWorkbook(baos)
        val s1 = wb.createSheet("Orders", 0)
        s1.addCell(Label(0, 0, "Order ID"))
        s1.addCell(Label(1, 0, "Amount"))
        s1.addCell(Label(0, 1, "ORD-001"))
        s1.addCell(JxlNumber(1, 1, 125.5))
        val s2 = wb.createSheet("Totals", 1)
        s2.addCell(Label(0, 0, "Count"))
        s2.addCell(JxlNumber(1, 0, 1.0))
        wb.write()
        wb.close()

        val result = XlsParser.parse(ByteArrayInputStream(baos.toByteArray()))
        assertEquals(2, result.sheets.size)
        assertEquals("Orders", result.sheets[0].name)
        assertEquals(listOf("Order ID", "Amount"), result.sheets[0].rows[0].cells)
        assertEquals(listOf("ORD-001", "125.5"), result.sheets[0].rows[1].cells)
        assertEquals("Totals", result.sheets[1].name)
    }

    @Test
    fun xlsParserReadsHtmlTableExportedAsXls() {
        val html = """
            <html><body><table>
              <tr><th>Name</th><th>Score</th></tr>
              <tr><td>Alice &amp; Bob</td><td>98</td></tr>
            </table></body></html>
        """.trimIndent()
        val result = XlsParser.parse(ByteArrayInputStream(html.toByteArray()))
        assertEquals(1, result.sheets.size)
        assertEquals(listOf("Name", "Score"), result.sheets[0].rows[0].cells)
        assertEquals(listOf("Alice & Bob", "98"), result.sheets[0].rows[1].cells)
    }

    @Test
    fun xlsxParserFormatsExcelDateSerialUsingStylesXml() {
        val stylesXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <cellXfs count="2">
                <xf numFmtId="0"/>
                <xf numFmtId="14"/>
              </cellXfs>
            </styleSheet>
        """.trimIndent()

        val sheet1Xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" s="1"><v>45658</v></c>
                  <c r="B1" s="0"><v>45658</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "xl/styles.xml" to stylesXml.toByteArray(),
                "xl/worksheets/sheet1.xml" to sheet1Xml.toByteArray(),
            ),
        )
        val result = XlsxParser.parse(ByteArrayInputStream(bytes))
        assertEquals(listOf("2025-01-01", "45658"), result.sheets[0].rows[0].cells)
    }

    @Test
    fun parsersExtractExternalHyperlinksInDocxAndPptx() {
        val docxXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>
                <w:p>
                  <w:hyperlink r:id="rLink1"><w:r><w:t>Visit Portal</w:t></w:r></w:hyperlink>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val docxRels = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rLink1" Target="https://example.org/docs" TargetMode="External"/>
            </Relationships>
        """.trimIndent()
        val docxBytes = buildZip(
            mapOf(
                "word/document.xml" to docxXml.toByteArray(),
                "word/_rels/document.xml.rels" to docxRels.toByteArray(),
            ),
        )
        val docx = DocxParser.parse(ByteArrayInputStream(docxBytes))
        val p = docx.blocks[0] as DocxBlock.Paragraph
        assertEquals("https://example.org/docs", p.runs[0].linkUrl)

        val slideXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                   xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <p:cSld>
                <p:spTree>
                  <p:sp>
                    <p:nvSpPr><p:nvPr><p:ph type="body"/></p:nvPr></p:nvSpPr>
                    <p:txBody>
                      <a:p>
                        <a:r>
                          <a:rPr><a:hlinkClick r:id="rSlideLink"/></a:rPr>
                          <a:t>Open Video</a:t>
                        </a:r>
                      </a:p>
                    </p:txBody>
                  </p:sp>
                </p:spTree>
              </p:cSld>
            </p:sld>
        """.trimIndent()
        val slideRels = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rSlideLink" Target="https://youtu.be/demo" TargetMode="External"/>
            </Relationships>
        """.trimIndent()
        val pptxBytes = buildZip(
            mapOf(
                "ppt/slides/slide1.xml" to slideXml.toByteArray(),
                "ppt/slides/_rels/slide1.xml.rels" to slideRels.toByteArray(),
            ),
        )
        val pptx = PptxParser.parse(ByteArrayInputStream(pptxBytes))
        val tb = pptx.slides[0].elements[0] as SlideElement.TextBlock
        assertEquals("https://youtu.be/demo", tb.paragraphs[0].runs[0].linkUrl)
    }

    @Test
    fun offlineWritersRoundTripDocxXlsxXlsPptxAndCsv() {
        // DOCX write -> parse round-trip
        val origDocx = DocumentContent.Docx(
            blocks = listOf(
                DocxBlock.Paragraph(runs = listOf(TextRun("Quarterly Plan", bold = true)), headingLevel = 1),
                DocxBlock.Paragraph(
                    runs = listOf(TextRun("Visit Docs", linkUrl = "https://example.com")),
                    isBullet = true,
                ),
                DocxBlock.Table(rows = listOf(listOf("Task", "Owner"), listOf("Launch", "Kusal"))),
            ),
        )
        val docxOut = ByteArrayOutputStream()
        DocumentWriters.writeDocx(origDocx, docxOut)
        val parsedDocx = DocxParser.parse(ByteArrayInputStream(docxOut.toByteArray()))
        assertEquals(3, parsedDocx.blocks.size)
        assertEquals("Quarterly Plan", (parsedDocx.blocks[0] as DocxBlock.Paragraph).plainText)
        assertEquals("https://example.com", (parsedDocx.blocks[1] as DocxBlock.Paragraph).runs[0].linkUrl)

        // XLS <-> XLSX cross-conversion & CSV round-trip
        val sheet = SpreadsheetSheet(
            name = "Budget",
            rows = listOf(
                SheetRow(1, listOf("Item", "Cost")),
                SheetRow(2, listOf("Hosting, Cloud", "0")),
            ),
            columnCount = 2,
        )
        val sheetDoc = DocumentContent.Spreadsheet(listOf(sheet))
        val xlsxOut = ByteArrayOutputStream()
        DocumentWriters.writeXlsx(sheetDoc, xlsxOut)
        val parsedXlsx = XlsxParser.parse(ByteArrayInputStream(xlsxOut.toByteArray()))
        assertEquals("Budget", parsedXlsx.sheets[0].name)
        assertEquals(listOf("Hosting, Cloud", "0"), parsedXlsx.sheets[0].rows[1].cells)

        val xlsOut = ByteArrayOutputStream()
        DocumentWriters.writeXls(parsedXlsx, xlsOut)
        val parsedXls = XlsParser.parse(ByteArrayInputStream(xlsOut.toByteArray()))
        assertEquals("Budget", parsedXls.sheets[0].name)
        assertEquals("Hosting, Cloud", parsedXls.sheets[0].rows[1].cells[0])

        val csvOut = ByteArrayOutputStream()
        DocumentWriters.writeCsv(sheet, csvOut)
        val csvText = csvOut.toString(Charsets.UTF_8.name())
        assertTrue(csvText.contains("\"Hosting, Cloud\",0"))

        // PPTX write -> parse round-trip
        val origPptx = DocumentContent.Pptx(
            slides = listOf(
                PptxSlide(
                    index = 1,
                    title = "Launch Deck",
                    elements = listOf(
                        SlideElement.TextBlock(
                            listOf(
                                SlideParagraph(
                                    runs = listOf(TextRun("Offline Pro", bold = true, linkUrl = "https://github.com/Kusal5094/DocViewer")),
                                    isBullet = true,
                                )
                            )
                        )
                    ),
                    notes = "Remember to demo pinch zoom.",
                )
            )
        )
        val pptxOut = ByteArrayOutputStream()
        DocumentWriters.writePptx(origPptx, pptxOut)
        val parsedPptx = PptxParser.parse(ByteArrayInputStream(pptxOut.toByteArray()))
        assertEquals(1, parsedPptx.slides.size)
        assertEquals("Launch Deck", parsedPptx.slides[0].title)
        assertEquals("Remember to demo pinch zoom.", parsedPptx.slides[0].notes)
        val firstRun = (parsedPptx.slides[0].elements[0] as SlideElement.TextBlock).paragraphs[0].runs[0]
        assertEquals("https://github.com/Kusal5094/DocViewer", firstRun.linkUrl)
    }

    private fun buildZip(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((path, content) in entries) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
