package com.example.docviewer

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.DocumentType
import com.example.docviewer.parser.DocumentLoader
import jxl.Workbook
import jxl.write.Label
import jxl.write.Number as JxlNumber
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class DocumentLoaderInstrumentedTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun loadPdfOnAndroidRuntime() = runBlocking {
        val uri = createTestFixture(DocumentType.PDF)
        val content = DocumentLoader.load(context, uri, DocumentType.PDF)
        assertTrue(content is DocumentContent.Pdf)
        val pdf = content as DocumentContent.Pdf
        assertTrue("Expected >= 2 pages, got ${pdf.pageCount}", pdf.pageCount >= 2)
    }

    @Test
    fun loadDocxOnAndroidRuntime() = runBlocking {
        val uri = createTestFixture(DocumentType.DOCX)
        val content = DocumentLoader.load(context, uri, DocumentType.DOCX)
        assertTrue(content is DocumentContent.Docx)
        val docx = content as DocumentContent.Docx
        assertTrue("Expected DOCX blocks, got ${docx.blocks.size}", docx.blocks.size >= 2)
    }

    @Test
    fun loadXlsxOnAndroidRuntime() = runBlocking {
        val uri = createTestFixture(DocumentType.XLSX)
        val content = DocumentLoader.load(context, uri, DocumentType.XLSX)
        assertTrue(content is DocumentContent.Spreadsheet)
        val sheetDoc = content as DocumentContent.Spreadsheet
        assertTrue("Expected 1 sheet, got ${sheetDoc.sheets.size}", sheetDoc.sheets.size == 1)
        assertTrue("Expected rows in sheet 1", sheetDoc.sheets[0].rows.size >= 2)
    }

    @Test
    fun loadLegacyXlsOnAndroidRuntime() = runBlocking {
        val uri = createTestFixture(DocumentType.XLS)
        val content = DocumentLoader.load(context, uri, DocumentType.XLS)
        assertTrue(content is DocumentContent.Spreadsheet)
        val sheetDoc = content as DocumentContent.Spreadsheet
        assertTrue("Expected 1 sheet in XLS, got ${sheetDoc.sheets.size}", sheetDoc.sheets.size == 1)
        assertTrue("Expected rows in XLS sheet 1", sheetDoc.sheets[0].rows.size >= 2)
    }

    @Test
    fun loadPptxOnAndroidRuntime() = runBlocking {
        val uri = createTestFixture(DocumentType.PPTX)
        val content = DocumentLoader.load(context, uri, DocumentType.PPTX)
        assertTrue(content is DocumentContent.Pptx)
        val pptx = content as DocumentContent.Pptx
        assertTrue("Expected 1 slide, got ${pptx.slides.size}", pptx.slides.size == 1)
        assertTrue("Expected slide 1 title", !pptx.slides[0].title.isNullOrBlank())
    }

    @Test
    fun sniffUnknownTypeForAllFiveFormats() = runBlocking {
        for (type in DocumentType.supportedTypes) {
            val uri = createTestFixture(type)
            val content = DocumentLoader.load(context, uri, DocumentType.UNKNOWN)
            when (type) {
                DocumentType.PDF -> assertTrue(content is DocumentContent.Pdf)
                DocumentType.DOCX -> assertTrue(content is DocumentContent.Docx)
                DocumentType.XLSX, DocumentType.XLS -> assertTrue(content is DocumentContent.Spreadsheet)
                DocumentType.PPTX -> assertTrue(content is DocumentContent.Pptx)
                DocumentType.UNKNOWN -> Unit
            }
        }
    }

    private fun createTestFixture(type: DocumentType): Uri {
        // Use the test APK's own cache dir so DocumentLoader.isSafeExternalUri() treats it as an
        // external test file without weakening production security checks.
        val fixtureContext = InstrumentationRegistry.getInstrumentation().context
        val dir = File(fixtureContext.cacheDir, "test_fixtures").apply { mkdirs() }
        val file = when (type) {
            DocumentType.PDF -> File(dir, "fixture.pdf").also { writePdf(it) }
            DocumentType.DOCX -> File(dir, "fixture.docx").also { writeDocx(it) }
            DocumentType.XLSX -> File(dir, "fixture.xlsx").also { writeXlsx(it) }
            DocumentType.XLS -> File(dir, "fixture.xls").also { writeXls(it) }
            DocumentType.PPTX -> File(dir, "fixture.pptx").also { writePptx(it) }
            DocumentType.UNKNOWN -> throw IllegalArgumentException("Unsupported fixture type")
        }
        return Uri.fromFile(file)
    }

    private fun writePdf(file: File) {
        val pdf = PdfDocument()
        try {
            val paint = Paint().apply { color = Color.BLACK; textSize = 18f }
            for (pageNum in 1..2) {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNum).create())
                page.canvas.drawText("Test Page $pageNum", 40f, 80f, paint)
                pdf.finishPage(page)
            }
            FileOutputStream(file).use { pdf.writeTo(it) }
        } finally {
            pdf.close()
        }
    }

    private fun writeDocx(file: File) {
        val xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Title</w:t></w:r></w:p>
                <w:p><w:r><w:t>Hello Android</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        writeZip(file, mapOf("word/document.xml" to xml.toByteArray()))
    }

    private fun writeXlsx(file: File) {
        val sheet = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1"><c r="A1" t="inlineStr"><is><t>Col</t></is></c></row>
                <row r="2"><c r="A2"><v>123</v></c></row>
              </sheetData>
            </worksheet>
        """.trimIndent()
        writeZip(file, mapOf("xl/worksheets/sheet1.xml" to sheet.toByteArray()))
    }

    private fun writeXls(file: File) {
        val wb = Workbook.createWorkbook(file)
        try {
            val s = wb.createSheet("Data", 0)
            s.addCell(Label(0, 0, "Header"))
            s.addCell(JxlNumber(0, 1, 42.0))
            wb.write()
        } finally {
            runCatching { wb.close() }
        }
    }

    private fun writePptx(file: File) {
        val slide = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld>
                <p:spTree>
                  <p:sp>
                    <p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
                    <p:txBody><a:p><a:r><a:t>Test Slide</a:t></a:r></a:p></p:txBody>
                  </p:sp>
                </p:spTree>
              </p:cSld>
            </p:sld>
        """.trimIndent()
        writeZip(file, mapOf("ppt/slides/slide1.xml" to slide.toByteArray()))
    }

    private fun writeZip(file: File, entries: Map<String, ByteArray>) {
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            for ((path, bytes) in entries) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }
}
