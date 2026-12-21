package com.example.docviewer.parser

import com.example.docviewer.model.DocxBlock
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.TextAlignMode
import com.example.docviewer.model.TextRun
import com.example.docviewer.parser.OoxmlUtils.attr
import com.example.docviewer.parser.OoxmlUtils.childElements
import com.example.docviewer.parser.OoxmlUtils.descendantElements
import com.example.docviewer.parser.OoxmlUtils.firstChildElement
import com.example.docviewer.parser.OoxmlUtils.localTag
import com.example.docviewer.parser.OoxmlUtils.relIdAttr
import org.w3c.dom.Element
import java.io.InputStream

object DocxParser {
    fun parse(inputStream: InputStream): DocumentContent.Docx {
        val entries = OoxmlUtils.readZipEntries(inputStream)
        val documentXml = OoxmlUtils.getEntry(entries, "word/document.xml")
            ?: throw IllegalArgumentException("Not a valid DOCX file (missing word/document.xml).")

        val relsBytes = OoxmlUtils.getEntry(entries, "word/_rels/document.xml.rels")
        val rels = runCatching { OoxmlUtils.parseRelationships(relsBytes, "word") }.getOrDefault(emptyMap())
        val externalRels = runCatching { OoxmlUtils.parseExternalRelationships(relsBytes) }.getOrDefault(emptyMap())
        val doc = OoxmlUtils.parseXml(documentXml)
        val body = doc.documentElement.firstChildElement("body")
            ?: throw IllegalArgumentException("DOCX document has no body element.")

        val blocks = ArrayList<DocxBlock>()
        parseContainer(body, entries, rels, externalRels, blocks)
        return DocumentContent.Docx(blocks)
    }

    private fun parseContainer(
        container: Element,
        entries: Map<String, ByteArray>,
        rels: Map<String, String>,
        externalRels: Map<String, String>,
        blocks: MutableList<DocxBlock>,
    ) {
        for (child in container.childElements()) {
            when (child.localTag()) {
                "p" -> parseParagraph(child, entries, rels, externalRels, blocks)
                "tbl" -> {
                    val table = parseTable(child)
                    if (table.rows.isNotEmpty()) blocks.add(table)
                }
                "sdt" -> {
                    val sdtContent = child.firstChildElement("sdtContent")
                    if (sdtContent != null) {
                        parseContainer(sdtContent, entries, rels, externalRels, blocks)
                    }
                }
            }
        }
    }

    private fun parseParagraph(
        p: Element,
        entries: Map<String, ByteArray>,
        rels: Map<String, String>,
        externalRels: Map<String, String>,
        blocks: MutableList<DocxBlock>,
    ) {
        val pPr = p.firstChildElement("pPr")
        val headingLevel = detectHeadingLevel(pPr)
        val alignment = detectAlignment(pPr)
        val isBullet = pPr?.firstChildElement("numPr") != null

        val runs = ArrayList<TextRun>()
        val embeddedImages = ArrayList<DocxBlock.Image>()

        for (child in p.childElements()) {
            when (child.localTag()) {
                "r" -> extractRun(child, entries, rels, runs, embeddedImages, linkUrl = null)
                "hyperlink" -> {
                    val linkUrl = child.relIdAttr()?.let { externalRels[it] }
                    for (sub in child.childElements()) {
                        if (sub.localTag() == "r") {
                            extractRun(sub, entries, rels, runs, embeddedImages, linkUrl = linkUrl)
                        }
                    }
                }
                "ins", "smartTag" -> {
                    for (sub in child.childElements()) {
                        if (sub.localTag() == "r") {
                            extractRun(sub, entries, rels, runs, embeddedImages, linkUrl = null)
                        }
                    }
                }
                "sdt" -> {
                    val sdtContent = child.firstChildElement("sdtContent")
                    sdtContent?.descendantElements("r")?.forEach { r ->
                        extractRun(r, entries, rels, runs, embeddedImages, linkUrl = null)
                    }
                }
            }
        }

        if (runs.any { it.text.isNotEmpty() }) {
            blocks.add(
                DocxBlock.Paragraph(
                    runs = runs,
                    headingLevel = headingLevel,
                    alignment = alignment,
                    isBullet = isBullet,
                )
            )
        }
        blocks.addAll(embeddedImages)
    }

    private fun extractRun(
        r: Element,
        entries: Map<String, ByteArray>,
        rels: Map<String, String>,
        runs: MutableList<TextRun>,
        images: MutableList<DocxBlock.Image>,
        linkUrl: String?,
    ) {
        val rPr = r.firstChildElement("rPr")
        val bold = rPr?.firstChildElement("b")?.let { isToggleOn(it) } ?: false
        val italic = rPr?.firstChildElement("i")?.let { isToggleOn(it) } ?: false
        val underline = rPr?.firstChildElement("u")?.let { el ->
            val v = el.attr("val")
            v == null || !v.equals("none", ignoreCase = true)
        } ?: false
        val strike = rPr?.firstChildElement("strike")?.let { isToggleOn(it) } ?: false
        val colorHex = rPr?.firstChildElement("color")?.attr("val")?.takeIf { OoxmlUtils.isValidHexColor(it) }
        val fontSizeSp = rPr?.firstChildElement("sz")?.attr("val")?.toFloatOrNull()?.div(2f)

        val sb = StringBuilder()
        for (child in r.childElements()) {
            when (child.localTag()) {
                "t" -> sb.append(child.textContent ?: "")
                "tab" -> sb.append("    ")
                "br", "cr" -> sb.append("\n")
                "drawing", "pict" -> extractImagesFromDrawing(child, entries, rels, images)
                "AlternateContent" -> {
                    val chosen = child.firstChildElement("Choice") ?: child.firstChildElement("Fallback")
                    chosen?.childElements()?.forEach { sub ->
                        if (sub.localTag() == "drawing" || sub.localTag() == "pict") {
                            extractImagesFromDrawing(sub, entries, rels, images)
                        }
                    }
                }
            }
        }

        if (sb.isNotEmpty()) {
            runs.add(
                TextRun(
                    text = sb.toString(),
                    bold = bold,
                    italic = italic,
                    underline = underline,
                    strikethrough = strike,
                    colorHex = colorHex,
                    fontSizeSp = fontSizeSp,
                    linkUrl = linkUrl,
                )
            )
        }
    }

    private fun extractImagesFromDrawing(
        drawingEl: Element,
        entries: Map<String, ByteArray>,
        rels: Map<String, String>,
        images: MutableList<DocxBlock.Image>,
    ) {
        val blips = drawingEl.descendantElements("blip")
        for (blip in blips) {
            val rId = blip.attr("embed") ?: blip.attr("link") ?: continue
            val targetPath = rels[rId] ?: continue
            val bytes = OoxmlUtils.getEntry(entries, targetPath) ?: continue
            val desc = drawingEl.descendantElements("docPr").firstOrNull()?.attr("descr")
            images.add(DocxBlock.Image(bytes = bytes, description = desc))
        }
        if (blips.isEmpty()) {
            for (imgData in drawingEl.descendantElements("imagedata")) {
                val rId = imgData.relIdAttr() ?: continue
                val targetPath = rels[rId] ?: continue
                val bytes = OoxmlUtils.getEntry(entries, targetPath) ?: continue
                images.add(DocxBlock.Image(bytes = bytes))
            }
        }
    }

    private fun parseTable(tbl: Element): DocxBlock.Table {
        val rows = ArrayList<List<String>>()
        for (tr in tbl.childElements("tr")) {
            val cells = ArrayList<String>()
            for (tc in tr.childElements("tc")) {
                val cellText = tc.childElements("p")
                    .map { p ->
                        buildString {
                            for (r in p.descendantElements("r")) {
                                for (child in r.childElements()) {
                                    when (child.localTag()) {
                                        "t" -> append(child.textContent ?: "")
                                        "tab" -> append("    ")
                                        "br", "cr" -> append("\n")
                                    }
                                }
                            }
                        }
                    }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
                cells.add(cellText)
            }
            if (cells.isNotEmpty()) rows.add(cells)
        }
        return DocxBlock.Table(rows)
    }

    private fun detectHeadingLevel(pPr: Element?): Int {
        val style = pPr?.firstChildElement("pStyle")?.attr("val")?.lowercase() ?: return 0
        return when {
            style == "title" || style == "heading1" || style == "heading 1" || style == "1" -> 1
            style == "subtitle" || style == "heading2" || style == "heading 2" || style == "2" -> 2
            style == "heading3" || style == "heading 3" || style == "3" -> 3
            style.startsWith("heading") -> {
                style.removePrefix("heading").trim().toIntOrNull()?.coerceIn(1, 4) ?: 2
            }
            else -> 0
        }
    }

    private fun detectAlignment(pPr: Element?): TextAlignMode {
        return when (pPr?.firstChildElement("jc")?.attr("val")?.lowercase()) {
            "center" -> TextAlignMode.CENTER
            "right", "end" -> TextAlignMode.END
            "both", "distribute" -> TextAlignMode.JUSTIFY
            else -> TextAlignMode.START
        }
    }

    private fun isToggleOn(el: Element): Boolean {
        val v = el.attr("val") ?: return true
        return v != "0" && !v.equals("false", ignoreCase = true)
    }
}
