package com.example.docviewer.parser

import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.PptxSlide
import com.example.docviewer.model.SlideElement
import com.example.docviewer.model.SlideParagraph
import com.example.docviewer.model.TextRun
import com.example.docviewer.parser.OoxmlUtils.attr
import com.example.docviewer.parser.OoxmlUtils.childElements
import com.example.docviewer.parser.OoxmlUtils.descendantElements
import com.example.docviewer.parser.OoxmlUtils.firstChildElement
import com.example.docviewer.parser.OoxmlUtils.localTag
import com.example.docviewer.parser.OoxmlUtils.relIdAttr
import org.w3c.dom.Element
import java.io.InputStream

object PptxParser {
    fun parse(inputStream: InputStream): DocumentContent.Pptx {
        val entries = OoxmlUtils.readZipEntries(inputStream)
        val slidePaths = resolveSlidePaths(entries)
        if (slidePaths.isEmpty()) {
            throw IllegalArgumentException("Not a valid PPTX file (no slides found).")
        }

        val slides = slidePaths.mapIndexed { idx, slidePath ->
            parseSlide(index = idx + 1, slidePath = slidePath, entries = entries)
        }
        return DocumentContent.Pptx(slides)
    }

    private fun resolveSlidePaths(entries: Map<String, ByteArray>): List<String> {
        val presBytes = OoxmlUtils.getEntry(entries, "ppt/presentation.xml")
        if (presBytes != null) {
            val rels = OoxmlUtils.parseRelationships(
                OoxmlUtils.getEntry(entries, "ppt/_rels/presentation.xml.rels"),
                "ppt",
            )
            val doc = OoxmlUtils.parseXml(presBytes)
            val ordered = ArrayList<String>()
            for (sldId in doc.documentElement.descendantElements("sldId")) {
                val rId = sldId.relIdAttr() ?: continue
                val target = rels[rId] ?: continue
                if (OoxmlUtils.getEntry(entries, target) != null) ordered.add(target)
            }
            if (ordered.isNotEmpty()) return ordered
        }

        return entries.keys
            .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
            .sortedWith(compareBy { extractSlideNumber(it) })
    }

    private fun parseSlide(
        index: Int,
        slidePath: String,
        entries: Map<String, ByteArray>,
    ): PptxSlide {
        val slideBytes = OoxmlUtils.getEntry(entries, slidePath)
            ?: return PptxSlide(index = index, title = null, elements = emptyList())

        val slideFileName = slidePath.substringAfterLast('/')
        val slideDir = slidePath.substringBeforeLast('/', "")
        val relsPath = if (slideDir.isEmpty()) "_rels/$slideFileName.rels" else "$slideDir/_rels/$slideFileName.rels"
        val relsBytes = OoxmlUtils.getEntry(entries, relsPath)
        val slideRels = runCatching { OoxmlUtils.parseRelationships(relsBytes, slideDir) }.getOrDefault(emptyMap())
        val externalRels = runCatching { OoxmlUtils.parseExternalRelationships(relsBytes) }.getOrDefault(emptyMap())

        val doc = OoxmlUtils.parseXml(slideBytes)
        val spTree = doc.documentElement
            .firstChildElement("cSld")
            ?.firstChildElement("spTree")

        var title: String? = null
        val elements = ArrayList<SlideElement>()

        if (spTree != null) {
            extractShapeTree(
                container = spTree,
                entries = entries,
                slideRels = slideRels,
                externalRels = externalRels,
                elements = elements,
                onTitleFound = { found -> if (title == null) title = found },
            )
        }

        val notesPath = slideRels.values.firstOrNull { it.contains("notesSlides/notesSlide", ignoreCase = true) }
        val notes = notesPath?.let { OoxmlUtils.getEntry(entries, it) }?.let { runCatching { extractNotes(it) }.getOrNull() }

        return PptxSlide(
            index = index,
            title = title,
            elements = elements,
            notes = notes,
        )
    }

    private fun extractShapeTree(
        container: Element,
        entries: Map<String, ByteArray>,
        slideRels: Map<String, String>,
        externalRels: Map<String, String>,
        elements: MutableList<SlideElement>,
        onTitleFound: (String) -> Unit,
    ) {
        for (child in container.childElements()) {
            when (child.localTag()) {
                "sp" -> {
                    val nvSpPr = child.firstChildElement("nvSpPr")
                    val phType = nvSpPr
                        ?.firstChildElement("nvPr")
                        ?.firstChildElement("ph")
                        ?.attr("type")
                        ?.lowercase()
                    val isTitlePlaceholder = phType == "title" || phType == "ctrtitle"
                    val isSlideNumber = phType == "sldnum"
                    if (isSlideNumber) continue

                    val shapeLinkUrl = nvSpPr
                        ?.firstChildElement("cNvPr")
                        ?.firstChildElement("hlinkClick")
                        ?.relIdAttr()
                        ?.let { externalRels[it] }

                    val txBody = child.firstChildElement("txBody") ?: continue
                    val paragraphs = extractParagraphs(
                        txBody = txBody,
                        defaultBullets = phType == "body",
                        externalRels = externalRels,
                        shapeLinkUrl = shapeLinkUrl,
                    )
                    if (paragraphs.isEmpty()) continue

                    if (isTitlePlaceholder) {
                        val titleText = paragraphs.joinToString(" ") { it.plainText }.trim()
                        if (titleText.isNotEmpty()) {
                            onTitleFound(titleText)
                        }
                    } else {
                        elements.add(SlideElement.TextBlock(paragraphs))
                    }
                }
                "pic" -> {
                    for (blip in child.descendantElements("blip")) {
                        val rId = blip.attr("embed") ?: blip.attr("link") ?: continue
                        val target = slideRels[rId] ?: continue
                        val imgBytes = OoxmlUtils.getEntry(entries, target) ?: continue
                        elements.add(SlideElement.Image(imgBytes))
                    }
                }
                "graphicFrame" -> {
                    for (tbl in child.descendantElements("tbl")) {
                        val rows = ArrayList<List<String>>()
                        for (tr in tbl.childElements("tr")) {
                            val cells = tr.childElements("tc").map { tc ->
                                val txBody = tc.firstChildElement("txBody")
                                if (txBody != null) {
                                    txBody.childElements("p")
                                        .map { p -> p.descendantElements("t").joinToString("") { it.textContent ?: "" }.trim() }
                                        .filter { it.isNotEmpty() }
                                        .joinToString("\n")
                                } else {
                                    tc.descendantElements("t").joinToString("") { it.textContent ?: "" }.trim()
                                }
                            }
                            if (cells.isNotEmpty()) rows.add(cells)
                        }
                        if (rows.isNotEmpty()) elements.add(SlideElement.Table(rows))
                    }
                    // Extract native PowerPoint chart data as a readable table if present
                    for (chartEl in child.descendantElements("chart")) {
                        val rId = chartEl.relIdAttr() ?: continue
                        val target = slideRels[rId] ?: continue
                        val chartBytes = OoxmlUtils.getEntry(entries, target) ?: continue
                        parseChartAsTable(chartBytes)?.let { elements.add(it) }
                    }
                }
                "grpSp" -> {
                    extractShapeTree(child, entries, slideRels, externalRels, elements, onTitleFound)
                }
                "AlternateContent" -> {
                    val chosen = child.firstChildElement("Choice") ?: child.firstChildElement("Fallback")
                    if (chosen != null) {
                        extractShapeTree(chosen, entries, slideRels, externalRels, elements, onTitleFound)
                    }
                }
            }
        }
    }

    private fun extractParagraphs(
        txBody: Element,
        defaultBullets: Boolean,
        externalRels: Map<String, String>,
        shapeLinkUrl: String?,
    ): List<SlideParagraph> {
        val result = ArrayList<SlideParagraph>()
        for (p in txBody.childElements("p")) {
            val pPr = p.firstChildElement("pPr")
            val level = pPr?.attr("lvl")?.toIntOrNull()?.coerceIn(0, 4) ?: 0
            val hasExplicitBullet = pPr?.firstChildElement("buChar") != null ||
                pPr?.firstChildElement("buAutoNum") != null
            val hasBuNone = pPr?.firstChildElement("buNone") != null
            val isBullet = when {
                hasBuNone -> false
                hasExplicitBullet -> true
                else -> defaultBullets
            }

            val runs = ArrayList<TextRun>()
            for (child in p.childElements()) {
                when (child.localTag()) {
                    "r", "fld" -> {
                        val text = child.firstChildElement("t")?.textContent.orEmpty()
                        if (text.isNotEmpty()) {
                            val rPr = child.firstChildElement("rPr")
                            val bold = rPr?.attr("b") == "1"
                            val italic = rPr?.attr("i") == "1"
                            val underline = rPr?.attr("u")?.let { it != "none" } ?: false
                            val strike = rPr?.attr("strike")?.let { it != "noStrike" } ?: false
                            val fontSizeSp = rPr?.attr("sz")?.toFloatOrNull()?.div(100f)
                            val colorHex = rPr?.firstChildElement("solidFill")
                                ?.firstChildElement("srgbClr")
                                ?.attr("val")
                                ?.takeIf { OoxmlUtils.isValidHexColor(it) }
                            val runLinkUrl = rPr?.firstChildElement("hlinkClick")
                                ?.relIdAttr()
                                ?.let { externalRels[it] }
                                ?: shapeLinkUrl
                            runs.add(
                                TextRun(
                                    text = text,
                                    bold = bold,
                                    italic = italic,
                                    underline = underline,
                                    strikethrough = strike,
                                    colorHex = colorHex,
                                    fontSizeSp = fontSizeSp,
                                    linkUrl = runLinkUrl,
                                )
                            )
                        }
                    }
                    "br" -> runs.add(TextRun("\n"))
                }
            }

            if (runs.any { it.text.isNotBlank() }) {
                result.add(SlideParagraph(runs = runs, isBullet = isBullet, level = level))
            }
        }
        return result
    }

    private fun extractNotes(notesBytes: ByteArray): String? {
        val doc = OoxmlUtils.parseXml(notesBytes)
        val lines = ArrayList<String>()
        for (sp in doc.documentElement.descendantElements("sp")) {
            val phType = sp.firstChildElement("nvSpPr")
                ?.firstChildElement("nvPr")
                ?.firstChildElement("ph")
                ?.attr("type")
                ?.lowercase()
            if (phType == "body") {
                val txBody = sp.firstChildElement("txBody") ?: continue
                for (p in txBody.childElements("p")) {
                    val line = p.descendantElements("t").joinToString("") { it.textContent ?: "" }.trim()
                    if (line.isNotEmpty()) lines.add(line)
                }
            }
        }
        return lines.joinToString("\n").takeIf { it.isNotBlank() }
    }

    private fun parseChartAsTable(chartBytes: ByteArray): SlideElement.Table? = runCatching {
        val doc = OoxmlUtils.parseXml(chartBytes)
        val seriesEls = doc.documentElement.descendantElements("ser")
        if (seriesEls.isEmpty()) return null

        val categories = ArrayList<String>()
        val seriesData = ArrayList<Pair<String, List<String>>>()

        for ((sIdx, ser) in seriesEls.withIndex()) {
            val seriesName = ser.firstChildElement("tx")
                ?.descendantElements("v")
                ?.firstOrNull()
                ?.textContent
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: "Series ${sIdx + 1}"

            if (categories.isEmpty()) {
                val catEl = ser.firstChildElement("cat")
                if (catEl != null) {
                    val pts = catEl.descendantElements("pt")
                    for (pt in pts) {
                        categories.add(pt.firstChildElement("v")?.textContent?.trim().orEmpty())
                    }
                }
            }

            val values = ArrayList<String>()
            val valEl = ser.firstChildElement("val")
            if (valEl != null) {
                for (pt in valEl.descendantElements("pt")) {
                    values.add(pt.firstChildElement("v")?.textContent?.trim().orEmpty())
                }
            }
            if (values.isNotEmpty()) {
                seriesData.add(seriesName to values)
            }
        }

        if (seriesData.isEmpty()) return null
        val rowCount = maxOf(categories.size, seriesData.maxOf { it.second.size })
        val header = listOf("Category") + seriesData.map { it.first }
        val rows = ArrayList<List<String>>(rowCount + 1).apply { add(header) }
        for (i in 0 until rowCount) {
            val cat = categories.getOrElse(i) { "${i + 1}" }
            val vals = seriesData.map { it.second.getOrElse(i) { "" } }
            rows.add(listOf(cat) + vals)
        }
        SlideElement.Table(rows)
    }.getOrNull()

    private fun extractSlideNumber(path: String): Int {
        val digits = path.substringAfterLast('/').filter { it.isDigit() }
        return digits.toIntOrNull() ?: Int.MAX_VALUE
    }
}
