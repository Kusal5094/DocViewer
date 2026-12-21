package com.example.docviewer.parser

import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.SheetRow
import com.example.docviewer.model.SpreadsheetSheet
import com.example.docviewer.parser.OoxmlUtils.attr
import com.example.docviewer.parser.OoxmlUtils.childElements
import com.example.docviewer.parser.OoxmlUtils.descendantElements
import com.example.docviewer.parser.OoxmlUtils.firstChildElement
import com.example.docviewer.parser.OoxmlUtils.relIdAttr
import org.w3c.dom.Element
import java.io.InputStream
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

object XlsxParser {
    private const val MAX_COLUMNS = 200
    private const val MAX_ROWS_PER_SHEET = 5_000

    private val BUILTIN_DATE_FORMAT_IDS = setOf(14, 15, 16, 17, 18, 19, 20, 21, 22, 45, 46, 47)

    fun parse(inputStream: InputStream): DocumentContent.Spreadsheet {
        val entries = OoxmlUtils.readZipEntries(inputStream)
        val sharedStrings = parseSharedStrings(OoxmlUtils.getEntry(entries, "xl/sharedStrings.xml"))
        val dateStyleIndices = parseDateStyleIndices(OoxmlUtils.getEntry(entries, "xl/styles.xml"))
        val sheetTargets = resolveSheetTargets(entries)

        if (sheetTargets.isEmpty()) {
            throw IllegalArgumentException("Not a valid XLSX file (no worksheets found).")
        }

        val sheets = sheetTargets.map { (name, path) ->
            val xmlBytes = OoxmlUtils.getEntry(entries, path)
            if (xmlBytes != null) {
                parseWorksheet(name, xmlBytes, sharedStrings, dateStyleIndices)
            } else {
                SpreadsheetSheet(name = name, rows = emptyList(), columnCount = 0)
            }
        }
        return DocumentContent.Spreadsheet(sheets)
    }

    private fun parseSharedStrings(bytes: ByteArray?): List<String> {
        if (bytes == null) return emptyList()
        val doc = OoxmlUtils.parseXml(bytes)
        val result = ArrayList<String>()
        for (si in doc.documentElement.childElements("si")) {
            val text = si.descendantElements("t").joinToString("") { it.textContent ?: "" }
            result.add(text)
        }
        return result
    }

    /**
     * Parses xl/styles.xml to identify cell style indices (s="...") that use
     * Excel date/time number formats so serial numbers like 45678 render as dates.
     */
    private fun parseDateStyleIndices(bytes: ByteArray?): Set<Int> {
        if (bytes == null) return emptySet()
        return runCatching {
            val doc = OoxmlUtils.parseXml(bytes)
            val customDateFmtIds = HashSet<Int>()
            val numFmts = doc.documentElement.firstChildElement("numFmts")
            if (numFmts != null) {
                for (nf in numFmts.childElements("numFmt")) {
                    val id = nf.attr("numFmtId")?.toIntOrNull() ?: continue
                    val code = nf.attr("formatCode").orEmpty().lowercase(Locale.US)
                    val stripped = code.replace(Regex("\"[^\"]*\""), "").replace(Regex("\\[[^\\]]*]"), "")
                    if (stripped.contains("yy") || stripped.contains("dd") ||
                        (stripped.contains("mm") && (stripped.contains("/") || stripped.contains("-")))
                    ) {
                        customDateFmtIds.add(id)
                    }
                }
            }

            val dateStyleIndices = HashSet<Int>()
            val cellXfs = doc.documentElement.firstChildElement("cellXfs")
            if (cellXfs != null) {
                cellXfs.childElements("xf").forEachIndexed { idx, xf ->
                    val numFmtId = xf.attr("numFmtId")?.toIntOrNull()
                    if (numFmtId != null && (numFmtId in BUILTIN_DATE_FORMAT_IDS || numFmtId in customDateFmtIds)) {
                        dateStyleIndices.add(idx)
                    }
                }
            }
            dateStyleIndices
        }.getOrDefault(emptySet())
    }

    private fun resolveSheetTargets(entries: Map<String, ByteArray>): List<Pair<String, String>> {
        val workbookBytes = OoxmlUtils.getEntry(entries, "xl/workbook.xml")
        if (workbookBytes != null) {
            val rels = OoxmlUtils.parseRelationships(
                OoxmlUtils.getEntry(entries, "xl/_rels/workbook.xml.rels"),
                "xl",
            )
            val doc = OoxmlUtils.parseXml(workbookBytes)
            val result = ArrayList<Pair<String, String>>()
            for (sheetEl in doc.documentElement.descendantElements("sheet")) {
                val name = sheetEl.attr("name") ?: "Sheet ${result.size + 1}"
                val rId = sheetEl.relIdAttr()
                val target = rId?.let { rels[it] }
                if (target != null && OoxmlUtils.getEntry(entries, target) != null) {
                    result.add(name to target)
                }
            }
            if (result.isNotEmpty()) return result
        }

        // Fallback: discover worksheets directly by filename
        return entries.keys
            .filter { it.lowercase(Locale.US).startsWith("xl/worksheets/sheet") && it.lowercase(Locale.US).endsWith(".xml") }
            .sortedWith(compareBy { extractTrailingNumber(it) })
            .mapIndexed { index, path -> "Sheet ${index + 1}" to path }
    }

    private fun parseWorksheet(
        name: String,
        xmlBytes: ByteArray,
        sharedStrings: List<String>,
        dateStyleIndices: Set<Int>,
    ): SpreadsheetSheet {
        val doc = OoxmlUtils.parseXml(xmlBytes)
        val sheetData = doc.documentElement.firstChildElement("sheetData")
            ?: return SpreadsheetSheet(name = name, rows = emptyList(), columnCount = 0)

        val allRowElements = sheetData.childElements("row")
        val totalRows = allRowElements.size
        val parsedRows = ArrayList<Pair<Int, Map<Int, String>>>()
        var maxColIndex = -1

        var fallbackRowNum = 0
        for (rowEl in allRowElements.take(MAX_ROWS_PER_SHEET)) {
            fallbackRowNum++
            val rowNum = rowEl.attr("r")?.toIntOrNull() ?: fallbackRowNum
            val cellMap = HashMap<Int, String>()
            var fallbackColIndex = 0

            for (cellEl in rowEl.childElements("c")) {
                val ref = cellEl.attr("r")
                val colIndex = if (ref != null) columnIndexFromRef(ref) else fallbackColIndex
                fallbackColIndex = colIndex + 1
                if (colIndex < 0 || colIndex >= MAX_COLUMNS) continue

                val value = extractCellValue(cellEl, sharedStrings, dateStyleIndices)
                if (value.isNotEmpty()) {
                    cellMap[colIndex] = value
                    if (colIndex > maxColIndex) maxColIndex = colIndex
                }
            }
            if (cellMap.isNotEmpty()) {
                parsedRows.add(rowNum to cellMap)
            }
        }

        val colCount = (maxColIndex + 1).coerceAtLeast(0)
        val rows = parsedRows.map { (rowNum, cellMap) ->
            val cells = List(colCount) { col -> cellMap[col].orEmpty() }
            SheetRow(rowNumber = rowNum, cells = cells)
        }
        return SpreadsheetSheet(
            name = name,
            rows = rows,
            columnCount = colCount,
            totalRowCount = totalRows,
            isTruncated = totalRows > MAX_ROWS_PER_SHEET,
        )
    }

    private fun extractCellValue(
        cellEl: Element,
        sharedStrings: List<String>,
        dateStyleIndices: Set<Int>,
    ): String {
        val type = cellEl.attr("t")
        return when (type) {
            "s" -> {
                val idx = cellEl.firstChildElement("v")?.textContent?.trim()?.toIntOrNull()
                if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
            }
            "inlineStr" -> {
                val isEl = cellEl.firstChildElement("is") ?: return ""
                isEl.descendantElements("t").joinToString("") { it.textContent ?: "" }
            }
            "b" -> {
                val v = cellEl.firstChildElement("v")?.textContent?.trim()
                if (v == "1") "TRUE" else "FALSE"
            }
            "str", "e" -> {
                cellEl.firstChildElement("v")?.textContent.orEmpty()
            }
            else -> {
                val raw = cellEl.firstChildElement("v")?.textContent?.trim().orEmpty()
                if (raw.isEmpty()) return ""
                val styleIdx = cellEl.attr("s")?.toIntOrNull()
                if (styleIdx != null && styleIdx in dateStyleIndices) {
                    formatExcelDate(raw) ?: formatNumericValue(raw)
                } else {
                    formatNumericValue(raw)
                }
            }
        }
    }

    private fun formatExcelDate(raw: String): String? {
        val serial = raw.toDoubleOrNull() ?: return null
        if (serial < 1.0 || serial > 2958465.0) return null
        val wholeDays = serial.toInt()
        // Excel 1900 epoch has a leap-year bug for Feb 29, 1900 (day 60)
        val adjustedDays = if (wholeDays > 60) wholeDays - 1 else wholeDays
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(1899, Calendar.DECEMBER, 31, 0, 0, 0)
            add(Calendar.DAY_OF_YEAR, adjustedDays)
        }
        val fracDay = serial - wholeDays
        val pattern = if (fracDay > 0.0001) {
            val totalSeconds = (fracDay * 86400.0).toInt()
            cal.add(Calendar.SECOND, totalSeconds)
            "yyyy-MM-dd HH:mm"
        } else {
            "yyyy-MM-dd"
        }
        return SimpleDateFormat(pattern, Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(cal.time)
    }

    private fun formatNumericValue(raw: String): String {
        if (raw.isEmpty()) return ""
        return try {
            val bd = BigDecimal(raw).stripTrailingZeros()
            if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
        } catch (_: NumberFormatException) {
            raw
        }
    }

    fun columnIndexFromRef(ref: String): Int {
        var index = 0
        var hasLetter = false
        for (ch in ref) {
            val upper = ch.uppercaseChar()
            if (upper in 'A'..'Z') {
                hasLetter = true
                index = index * 26 + (upper - 'A' + 1)
            } else {
                break
            }
        }
        return if (hasLetter) index - 1 else -1
    }

    fun columnNameFromIndex(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun extractTrailingNumber(path: String): Int {
        val digits = path.substringAfterLast('/').filter { it.isDigit() }
        return digits.toIntOrNull() ?: Int.MAX_VALUE
    }
}
