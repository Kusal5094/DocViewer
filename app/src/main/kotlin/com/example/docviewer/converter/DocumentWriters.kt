package com.example.docviewer.converter

import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.DocxBlock
import com.example.docviewer.model.SlideElement
import com.example.docviewer.model.SpreadsheetSheet
import com.example.docviewer.model.TextAlignMode
import com.example.docviewer.model.TextRun
import com.example.docviewer.parser.XlsxParser
import jxl.Workbook
import jxl.write.Label
import jxl.write.Number as JxlNumber
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure offline writers for DOCX, XLSX, XLS, PPTX, CSV, and TXT.
 * Produces valid Office Open XML / BIFF8 / RFC-4180 files with zero server calls.
 */
object DocumentWriters {

    fun writeDocx(content: DocumentContent.Docx, outputStream: OutputStream) {
        val entries = LinkedHashMap<String, ByteArray>()
        val rels = ArrayList<Triple<String, String, Boolean>>() // (rId, target, isExternal)
        var nextRelId = 1
        var nextImgId = 1

        val bodyXml = StringBuilder()
        for (block in content.blocks) {
            when (block) {
                is DocxBlock.Paragraph -> {
                    bodyXml.append("<w:p>")
                    val hasPPr = block.headingLevel > 0 || block.alignment != TextAlignMode.START || block.isBullet
                    if (hasPPr) {
                        bodyXml.append("<w:pPr>")
                        if (block.headingLevel in 1..4) {
                            bodyXml.append("""<w:pStyle w:val="Heading${block.headingLevel}"/>""")
                        }
                        if (block.isBullet) {
                            bodyXml.append("""<w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr>""")
                        }
                        when (block.alignment) {
                            TextAlignMode.CENTER -> bodyXml.append("""<w:jc w:val="center"/>""")
                            TextAlignMode.END -> bodyXml.append("""<w:jc w:val="right"/>""")
                            TextAlignMode.JUSTIFY -> bodyXml.append("""<w:jc w:val="both"/>""")
                            TextAlignMode.START -> Unit
                        }
                        bodyXml.append("</w:pPr>")
                    }
                    for (run in block.runs) {
                        val linkUrl = run.linkUrl
                        if (!linkUrl.isNullOrBlank()) {
                            val rId = "rId${nextRelId++}"
                            rels.add(Triple(rId, linkUrl, true))
                            bodyXml.append("""<w:hyperlink r:id="$rId">""")
                            appendWordRun(bodyXml, run)
                            bodyXml.append("</w:hyperlink>")
                        } else {
                            appendWordRun(bodyXml, run)
                        }
                    }
                    bodyXml.append("</w:p>")
                }
                is DocxBlock.Table -> {
                    bodyXml.append("<w:tbl>")
                    for (row in block.rows) {
                        bodyXml.append("<w:tr>")
                        for (cell in row) {
                            bodyXml.append("<w:tc>")
                            val lines = cell.split('\n')
                            for (line in lines) {
                                bodyXml.append("""<w:p><w:r><w:t xml:space="preserve">${escapeXml(line)}</w:t></w:r></w:p>""")
                            }
                            bodyXml.append("</w:tc>")
                        }
                        bodyXml.append("</w:tr>")
                    }
                    bodyXml.append("</w:tbl>")
                }
                is DocxBlock.Image -> {
                    val (ext, _) = detectImageFormat(block.bytes)
                    val imgName = "image${nextImgId++}.$ext"
                    val rId = "rId${nextRelId++}"
                    entries["word/media/$imgName"] = block.bytes
                    rels.add(Triple(rId, "media/$imgName", false))
                    bodyXml.append(
                        """<w:p><w:r><w:drawing><wp:inline xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing">""" +
                            """<wp:extent cx="4572000" cy="3048000"/>""" +
                            """<wp:docPr id="$nextImgId" name="$imgName"/>""" +
                            """<a:graphic xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">""" +
                            """<a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">""" +
                            """<pic:pic xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">""" +
                            """<pic:blipFill><a:blip r:embed="$rId"/></pic:blipFill>""" +
                            """</pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"""
                    )
                }
            }
        }

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <w:body>$bodyXml</w:body>
</w:document>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Default Extension="png" ContentType="image/png"/>
  <Default Extension="jpg" ContentType="image/jpeg"/>
  <Default Extension="gif" ContentType="image/gif"/>
  <Default Extension="webp" ContentType="image/webp"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        val docRelsBuilder = StringBuilder(
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">"""
        )
        for ((rId, target, isExt) in rels) {
            if (isExt) {
                docRelsBuilder.append(
                    """<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="${escapeXml(target)}" TargetMode="External"/>"""
                )
            } else {
                docRelsBuilder.append(
                    """<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="${escapeXml(target)}"/>"""
                )
            }
        }
        docRelsBuilder.append("</Relationships>")

        entries["[Content_Types].xml"] = contentTypes.toByteArray(StandardCharsets.UTF_8)
        entries["_rels/.rels"] = rootRels.toByteArray(StandardCharsets.UTF_8)
        entries["word/document.xml"] = documentXml.toByteArray(StandardCharsets.UTF_8)
        entries["word/_rels/document.xml.rels"] = docRelsBuilder.toString().toByteArray(StandardCharsets.UTF_8)
        writeZip(entries, outputStream)
    }

    private fun appendWordRun(sb: StringBuilder, run: TextRun) {
        sb.append("<w:r>")
        val hasRPr = run.bold || run.italic || run.underline || run.strikethrough ||
            run.colorHex != null || run.fontSizeSp != null
        if (hasRPr) {
            sb.append("<w:rPr>")
            if (run.bold) sb.append("<w:b/>")
            if (run.italic) sb.append("<w:i/>")
            if (run.underline) sb.append("""<w:u w:val="single"/>""")
            if (run.strikethrough) sb.append("<w:strike/>")
            if (run.colorHex != null) sb.append("""<w:color w:val="${escapeXml(run.colorHex)}"/>""")
            if (run.fontSizeSp != null) sb.append("""<w:sz w:val="${(run.fontSizeSp * 2f).toInt()}"/>""")
            sb.append("</w:rPr>")
        }
        val lines = run.text.split('\n')
        lines.forEachIndexed { idx, part ->
            if (idx > 0) sb.append("<w:br/>")
            if (part.isNotEmpty()) {
                sb.append("""<w:t xml:space="preserve">${escapeXml(part)}</w:t>""")
            }
        }
        sb.append("</w:r>")
    }

    fun writeXlsx(content: DocumentContent.Spreadsheet, outputStream: OutputStream) {
        val entries = LinkedHashMap<String, ByteArray>()
        val sheetsXml = StringBuilder()
        val wbRelsXml = StringBuilder()
        val overridesXml = StringBuilder()

        val safeSheets = content.sheets.ifEmpty {
            listOf(SpreadsheetSheet(name = "Sheet1", rows = emptyList(), columnCount = 0))
        }

        safeSheets.forEachIndexed { idx, sheet ->
            val sheetNum = idx + 1
            val rId = "rId$sheetNum"
            val safeName = sanitizeSheetName(sheet.name, sheetNum)
            sheetsXml.append("""<sheet name="${escapeXml(safeName)}" sheetId="$sheetNum" r:id="$rId"/>""")
            wbRelsXml.append(
                """<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$sheetNum.xml"/>"""
            )
            overridesXml.append(
                """<Override PartName="/xl/worksheets/sheet$sheetNum.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
            )

            val sheetData = StringBuilder()
            for (row in sheet.rows) {
                sheetData.append("""<row r="${row.rowNumber}">""")
                row.cells.forEachIndexed { colIdx, value ->
                    if (value.isNotEmpty()) {
                        val ref = "${XlsxParser.columnNameFromIndex(colIdx)}${row.rowNumber}"
                        val num = parseNumericCellIfSafe(value)
                        if (num != null) {
                            sheetData.append("""<c r="$ref"><v>$value</v></c>""")
                        } else {
                            sheetData.append("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">${escapeXml(value)}</t></is></c>""")
                        }
                    }
                }
                sheetData.append("</row>")
            }

            val wsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>$sheetData</sheetData>
</worksheet>"""
            entries["xl/worksheets/sheet$sheetNum.xml"] = wsXml.toByteArray(StandardCharsets.UTF_8)
        }

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  $overridesXml
</Types>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>$sheetsXml</sheets>
</workbook>"""

        val wbRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $wbRelsXml
</Relationships>"""

        entries["[Content_Types].xml"] = contentTypes.toByteArray(StandardCharsets.UTF_8)
        entries["_rels/.rels"] = rootRels.toByteArray(StandardCharsets.UTF_8)
        entries["xl/workbook.xml"] = workbookXml.toByteArray(StandardCharsets.UTF_8)
        entries["xl/_rels/workbook.xml.rels"] = wbRels.toByteArray(StandardCharsets.UTF_8)
        writeZip(entries, outputStream)
    }

    fun writeXls(content: DocumentContent.Spreadsheet, outputStream: OutputStream) {
        val wb = Workbook.createWorkbook(outputStream)
        try {
            val safeSheets = content.sheets.ifEmpty {
                listOf(SpreadsheetSheet(name = "Sheet1", rows = emptyList(), columnCount = 0))
            }
            safeSheets.forEachIndexed { idx, sheet ->
                val ws = wb.createSheet(sanitizeSheetName(sheet.name, idx + 1), idx)
                sheet.rows.forEachIndexed { rowIdx, row ->
                    val targetRow = (row.rowNumber - 1).coerceAtLeast(rowIdx)
                    row.cells.forEachIndexed { colIdx, value ->
                        if (value.isNotEmpty()) {
                            val num = parseNumericCellIfSafe(value)
                            if (num != null) {
                                ws.addCell(JxlNumber(colIdx, targetRow, num))
                            } else {
                                ws.addCell(Label(colIdx, targetRow, value))
                            }
                        }
                    }
                }
            }
            wb.write()
        } finally {
            runCatching { wb.close() }
        }
    }

    fun writeCsv(sheet: SpreadsheetSheet, outputStream: OutputStream) {
        // UTF-8 BOM ensures Excel opens Sinhala / non-ASCII text properly
        outputStream.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
        val sb = StringBuilder()
        for (row in sheet.rows) {
            row.cells.forEachIndexed { idx, cell ->
                if (idx > 0) sb.append(',')
                val needsQuotes = cell.contains(',') || cell.contains('"') || cell.contains('\n') || cell.contains('\r')
                if (needsQuotes) {
                    sb.append('"').append(cell.replace("\"", "\"\"")).append('"')
                } else {
                    sb.append(cell)
                }
            }
            sb.append("\r\n")
        }
        outputStream.write(sb.toString().toByteArray(StandardCharsets.UTF_8))
        outputStream.flush()
    }

    fun writePptx(content: DocumentContent.Pptx, outputStream: OutputStream) {
        val entries = LinkedHashMap<String, ByteArray>()
        val sldIdLst = StringBuilder()
        val presRels = StringBuilder()
        val overrides = StringBuilder()
        var nextImgId = 1

        content.slides.forEachIndexed { idx, slide ->
            val slideNum = idx + 1
            val rId = "rId$slideNum"
            sldIdLst.append("""<p:sldId id="${256 + idx}" r:id="$rId"/>""")
            presRels.append(
                """<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide$slideNum.xml"/>"""
            )
            overrides.append(
                """<Override PartName="/ppt/slides/slide$slideNum.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>"""
            )

            val slideRels = ArrayList<Triple<String, String, String>>() // (rId, type, target/external)
            var nextSlideRelId = 1
            val shapes = StringBuilder()
            var shapeId = 2

            if (!slide.title.isNullOrBlank()) {
                shapes.append(
                    """<p:sp><p:nvSpPr><p:cNvPr id="${shapeId++}" name="Title"/><p:cNvSpPr/><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>""" +
                        """<p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>${escapeXml(slide.title)}</a:t></a:r></a:p></p:txBody></p:sp>"""
                )
            }

            for (el in slide.elements) {
                when (el) {
                    is SlideElement.TextBlock -> {
                        shapes.append(
                            """<p:sp><p:nvSpPr><p:cNvPr id="${shapeId++}" name="Content"/><p:cNvSpPr/><p:nvPr><p:ph type="body"/></p:nvPr></p:nvSpPr><p:txBody><a:bodyPr/><a:lstStyle/>"""
                        )
                        for (para in el.paragraphs) {
                            shapes.append("""<a:p><a:pPr lvl="${para.level}">""")
                            if (!para.isBullet) shapes.append("<a:buNone/>")
                            shapes.append("</a:pPr>")
                            for (run in para.runs) {
                                shapes.append("<a:r><a:rPr")
                                if (run.bold) shapes.append(""" b="1"""")
                                if (run.italic) shapes.append(""" i="1"""")
                                if (run.underline) shapes.append(""" u="sng"""")
                                if (run.fontSizeSp != null) shapes.append(""" sz="${(run.fontSizeSp * 100f).toInt()}"""")
                                shapes.append(">")
                                if (run.colorHex != null) {
                                    shapes.append("""<a:solidFill><a:srgbClr val="${escapeXml(run.colorHex)}"/></a:solidFill>""")
                                }
                                if (!run.linkUrl.isNullOrBlank()) {
                                    val linkRId = "rId${nextSlideRelId++}"
                                    slideRels.add(Triple(linkRId, "hyperlink", run.linkUrl))
                                    shapes.append("""<a:hlinkClick r:id="$linkRId"/>""")
                                }
                                shapes.append("</a:rPr><a:t>${escapeXml(run.text)}</a:t></a:r>")
                            }
                            shapes.append("</a:p>")
                        }
                        shapes.append("</p:txBody></p:sp>")
                    }
                    is SlideElement.Table -> {
                        shapes.append("""<p:graphicFrame><a:graphic><a:graphicData><a:tbl>""")
                        for (row in el.rows) {
                            shapes.append("<a:tr>")
                            for (cell in row) {
                                shapes.append("<a:tc><a:txBody><a:bodyPr/><a:lstStyle/>")
                                for (line in cell.split('\n')) {
                                    shapes.append("<a:p><a:r><a:t>${escapeXml(line)}</a:t></a:r></a:p>")
                                }
                                shapes.append("</a:txBody></a:tc>")
                            }
                            shapes.append("</a:tr>")
                        }
                        shapes.append("</a:tbl></a:graphicData></a:graphic></p:graphicFrame>")
                    }
                    is SlideElement.Image -> {
                        val (ext, _) = detectImageFormat(el.bytes)
                        val imgName = "image${nextImgId++}.$ext"
                        val imgRId = "rId${nextSlideRelId++}"
                        entries["ppt/media/$imgName"] = el.bytes
                        slideRels.add(Triple(imgRId, "image", "../media/$imgName"))
                        shapes.append(
                            """<p:pic><p:nvPicPr><p:cNvPr id="${shapeId++}" name="$imgName"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr>""" +
                                """<p:blipFill><a:blip r:embed="$imgRId"/></p:blipFill></p:pic>"""
                        )
                    }
                }
            }

            if (!slide.notes.isNullOrBlank()) {
                val noteRId = "rId${nextSlideRelId++}"
                slideRels.add(Triple(noteRId, "notesSlide", "../notesSlides/notesSlide$slideNum.xml"))
                val notesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
         xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
  <p:cSld><p:spTree><p:sp>
    <p:nvSpPr><p:cNvPr id="2" name="Notes"/><p:cNvSpPr/><p:nvPr><p:ph type="body"/></p:nvPr></p:nvSpPr>
    <p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>${escapeXml(slide.notes)}</a:t></a:r></a:p></p:txBody>
  </p:sp></p:spTree></p:cSld>
</p:notes>"""
                entries["ppt/notesSlides/notesSlide$slideNum.xml"] = notesXml.toByteArray(StandardCharsets.UTF_8)
            }

            val slideXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
       xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <p:cSld><p:spTree>$shapes</p:spTree></p:cSld>
</p:sld>"""
            entries["ppt/slides/slide$slideNum.xml"] = slideXml.toByteArray(StandardCharsets.UTF_8)

            if (slideRels.isNotEmpty()) {
                val relSb = StringBuilder(
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">"""
                )
                for ((relId, kind, target) in slideRels) {
                    when (kind) {
                        "hyperlink" -> relSb.append(
                            """<Relationship Id="$relId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="${escapeXml(target)}" TargetMode="External"/>"""
                        )
                        "image" -> relSb.append(
                            """<Relationship Id="$relId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="${escapeXml(target)}"/>"""
                        )
                        "notesSlide" -> relSb.append(
                            """<Relationship Id="$relId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide" Target="${escapeXml(target)}"/>"""
                        )
                    }
                }
                relSb.append("</Relationships>")
                entries["ppt/slides/_rels/slide$slideNum.xml.rels"] = relSb.toString().toByteArray(StandardCharsets.UTF_8)
            }
        }

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Default Extension="png" ContentType="image/png"/>
  <Default Extension="jpg" ContentType="image/jpeg"/>
  <Default Extension="gif" ContentType="image/gif"/>
  <Default Extension="webp" ContentType="image/webp"/>
  <Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>
  $overrides
</Types>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""

        val presentationXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <p:sldIdLst>$sldIdLst</p:sldIdLst>
</p:presentation>"""

        val presentationRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $presRels
</Relationships>"""

        entries["[Content_Types].xml"] = contentTypes.toByteArray(StandardCharsets.UTF_8)
        entries["_rels/.rels"] = rootRels.toByteArray(StandardCharsets.UTF_8)
        entries["ppt/presentation.xml"] = presentationXml.toByteArray(StandardCharsets.UTF_8)
        entries["ppt/_rels/presentation.xml.rels"] = presentationRels.toByteArray(StandardCharsets.UTF_8)
        writeZip(entries, outputStream)
    }

    fun writePlainText(content: DocumentContent, outputStream: OutputStream) {
        val sb = StringBuilder()
        when (content) {
            is DocumentContent.Docx -> {
                for (block in content.blocks) {
                    when (block) {
                        is DocxBlock.Paragraph -> {
                            val prefix = if (block.isBullet) "• " else ""
                            sb.append(prefix).append(block.plainText).append("\n\n")
                        }
                        is DocxBlock.Table -> {
                            for (row in block.rows) {
                                sb.append(row.joinToString("\t")).append('\n')
                            }
                            sb.append('\n')
                        }
                        is DocxBlock.Image -> sb.append("[Image]\n\n")
                    }
                }
            }
            is DocumentContent.Pptx -> {
                for (slide in content.slides) {
                    sb.append("=== Slide ${slide.index}")
                    if (!slide.title.isNullOrBlank()) sb.append(": ${slide.title}")
                    sb.append(" ===\n")
                    for (el in slide.elements) {
                        when (el) {
                            is SlideElement.TextBlock -> el.paragraphs.forEach { p ->
                                sb.append(if (p.isBullet) "• " else "").append(p.plainText).append('\n')
                            }
                            is SlideElement.Table -> el.rows.forEach { r ->
                                sb.append(r.joinToString("\t")).append('\n')
                            }
                            is SlideElement.Image -> sb.append("[Image]\n")
                        }
                    }
                    if (!slide.notes.isNullOrBlank()) {
                        sb.append("Notes: ${slide.notes}\n")
                    }
                    sb.append('\n')
                }
            }
            is DocumentContent.Spreadsheet -> {
                for (sheet in content.sheets) {
                    sb.append("=== ${sheet.name} ===\n")
                    for (row in sheet.rows) {
                        sb.append(row.cells.joinToString("\t")).append('\n')
                    }
                    sb.append('\n')
                }
            }
            is DocumentContent.Pdf -> sb.append("PDF Document (${content.pageCount} pages)\n")
        }
        outputStream.write(sb.toString().toByteArray(StandardCharsets.UTF_8))
        outputStream.flush()
    }

    private fun writeZip(entries: Map<String, ByteArray>, outputStream: OutputStream) {
        ZipOutputStream(outputStream).use { zos ->
            for ((path, bytes) in entries) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    /**
     * Parses a cell value as a numeric Double ONLY when it will not lose formatting:
     * preserves phone numbers (+94..., 07...), 12-digit NICs / account numbers (>11 digits),
     * and leading-zero codes as text while accurately keeping 0, 0.5, -42.5, etc. as numbers.
     */
    internal fun parseNumericCellIfSafe(value: String): Double? {
        if (value.isEmpty() || value != value.trim()) return null
        if (value.startsWith("+")) return null
        val unsigned = if (value.startsWith("-")) value.substring(1) else value
        if (unsigned.isEmpty()) return null
        if (unsigned.startsWith("0") && unsigned != "0" && !unsigned.startsWith("0.")) return null
        val digitCount = unsigned.count { it.isDigit() }
        if (digitCount > 11) return null
        val num = value.toDoubleOrNull() ?: return null
        return if (num.isFinite()) num else null
    }

    internal fun detectImageFormat(bytes: ByteArray): Pair<String, String> {
        if (bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8 &&
            (bytes[2].toInt() and 0xFF) == 0xFF
        ) {
            return "jpg" to "image/jpeg"
        }
        if (bytes.size >= 4 &&
            bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte()
        ) {
            return "gif" to "image/gif"
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return "webp" to "image/webp"
        }
        return "png" to "image/png"
    }

    private fun sanitizeSheetName(name: String, index: Int): String {
        val cleaned = name.replace(Regex("""[:\\/?*\[\]]"""), " ").trim().take(31)
        return cleaned.ifBlank { "Sheet$index" }
    }

    private fun escapeXml(input: String): String = buildString(input.length) {
        for (ch in input) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
}
