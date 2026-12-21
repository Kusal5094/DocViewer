package com.example.docviewer.parser

import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.SheetRow
import com.example.docviewer.model.SpreadsheetSheet
import com.example.docviewer.parser.OoxmlUtils.attr
import com.example.docviewer.parser.OoxmlUtils.childElements
import com.example.docviewer.parser.OoxmlUtils.descendantElements
import jxl.Workbook
import jxl.WorkbookSettings
import jxl.read.biff.BiffException
import jxl.read.biff.PasswordException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets

/**
 * Parses legacy Excel (.xls) files:
 * - Standard Excel 97–2003 BIFF8/BIFF5 binary files via JExcelApi
 * - Mislabeled .xlsx (ZIP) files saved with a .xls extension
 * - Excel 2003 XML SpreadsheetML (.xls) and HTML-table web exports (.xls)
 */
object XlsParser {
    private const val MAX_ROWS_PER_SHEET = 5_000
    private const val MAX_COLUMNS = 200
    private const val MAX_FILE_BYTES = 40L * 1024L * 1024L // 40 MB safety cap

    fun parse(inputStream: InputStream): DocumentContent.Spreadsheet {
        val bytes = readBytesCapped(inputStream, MAX_FILE_BYTES)
        if (bytes.isEmpty()) {
            throw IllegalArgumentException("The selected XLS file is empty.")
        }

        // Case 1: Actually an OOXML .xlsx ZIP renamed to .xls
        if (bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            return XlsxParser.parse(ByteArrayInputStream(bytes))
        }

        // Case 2: Standard OLE2 / BIFF binary .xls file (magic: D0 CF 11 E0 A1 B1 1A E1)
        if (isOle2Header(bytes)) {
            return parseBiffWorkbook(bytes)
        }

        // Case 3: SpreadsheetML XML or HTML table saved as .xls (common from bank/ERP exports)
        val preview = String(bytes, 0, minOf(bytes.size, 2048), StandardCharsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (preview.startsWith("<?xml", ignoreCase = true) || preview.contains("<Workbook", ignoreCase = true)) {
            return parseSpreadsheetMlXml(bytes)
        }
        if (preview.contains("<table", ignoreCase = true) || preview.startsWith("<html", ignoreCase = true) || preview.startsWith("<!doctype", ignoreCase = true)) {
            return parseHtmlTableXls(String(bytes, StandardCharsets.UTF_8))
        }

        // Fallback: try BIFF parser anyway (e.g., older BIFF5 stream without OLE2 wrapper)
        return parseBiffWorkbook(bytes)
    }

    private fun readBytesCapped(inputStream: InputStream, maxBytes: Long): ByteArray {
        val baos = ByteArrayOutputStream()
        val buffer = ByteArray(16384)
        var total = 0L
        while (true) {
            val read = inputStream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException(
                    "This Excel file is too large to open safely on mobile (exceeds ${maxBytes / (1024 * 1024)} MB)."
                )
            }
            baos.write(buffer, 0, read)
        }
        return baos.toByteArray()
    }

    private fun parseBiffWorkbook(bytes: ByteArray): DocumentContent.Spreadsheet {
        val settings = WorkbookSettings().apply {
            setSuppressWarnings(true)
            encoding = "Cp1252"
        }
        val workbook = try {
            Workbook.getWorkbook(ByteArrayInputStream(bytes), settings)
        } catch (_: PasswordException) {
            throw IllegalArgumentException("This Excel file is password-protected and cannot be opened.")
        } catch (e: BiffException) {
            throw IllegalArgumentException("Unable to read legacy Excel file: ${e.message ?: "unsupported BIFF format"}.")
        }

        return try {
            val sheets = workbook.sheets.map { sheet ->
                val totalRows = sheet.rows
                val colCount = sheet.columns.coerceAtMost(MAX_COLUMNS)
                val rowLimit = totalRows.coerceAtMost(MAX_ROWS_PER_SHEET)
                val parsedRows = ArrayList<SheetRow>(rowLimit.coerceAtMost(256))
                var actualMaxCol = 0

                for (r in 0 until rowLimit) {
                    val rowCells = ArrayList<String>(colCount)
                    var hasAnyContent = false
                    for (c in 0 until colCount) {
                        val text = runCatching { sheet.getCell(c, r).contents.orEmpty() }.getOrDefault("")
                        rowCells.add(text)
                        if (text.isNotEmpty()) {
                            hasAnyContent = true
                            if (c + 1 > actualMaxCol) actualMaxCol = c + 1
                        }
                    }
                    if (hasAnyContent) {
                        parsedRows.add(SheetRow(rowNumber = r + 1, cells = rowCells))
                    }
                }

                val normalizedRows = if (actualMaxCol < colCount) {
                    parsedRows.map { row -> row.copy(cells = row.cells.take(actualMaxCol)) }
                } else {
                    parsedRows
                }

                SpreadsheetSheet(
                    name = sheet.name.ifBlank { "Sheet" },
                    rows = normalizedRows,
                    columnCount = actualMaxCol,
                    totalRowCount = totalRows,
                    isTruncated = totalRows > MAX_ROWS_PER_SHEET,
                )
            }
            if (sheets.isEmpty()) {
                throw IllegalArgumentException("This Excel workbook contains no worksheets.")
            }
            DocumentContent.Spreadsheet(sheets)
        } finally {
            runCatching { workbook.close() }
        }
    }

    private fun parseSpreadsheetMlXml(bytes: ByteArray): DocumentContent.Spreadsheet {
        val doc = OoxmlUtils.parseXml(bytes)
        val worksheets = doc.documentElement.descendantElements("Worksheet")
        if (worksheets.isEmpty()) {
            throw IllegalArgumentException("No worksheets found in XML spreadsheet.")
        }

        val sheets = worksheets.mapIndexed { idx, ws ->
            val name = ws.attr("Name") ?: "Sheet ${idx + 1}"
            val xmlRows = ws.descendantElements("Row")
            val totalRows = xmlRows.size
            val parsedRows = ArrayList<SheetRow>()
            var maxCols = 0

            var rowCursor = 1
            xmlRows.take(MAX_ROWS_PER_SHEET).forEach { rowEl ->
                val rowNum = rowEl.attr("Index")?.toIntOrNull() ?: rowCursor
                rowCursor = rowNum + 1
                val cellMap = HashMap<Int, String>()
                var colCursor = 0
                for (cellEl in rowEl.childElements("Cell")) {
                    val explicitIndex = cellEl.attr("Index")?.toIntOrNull()
                    val colIdx = if (explicitIndex != null) explicitIndex - 1 else colCursor
                    colCursor = colIdx + 1
                    if (colIdx < 0 || colIdx >= MAX_COLUMNS) continue
                    val value = cellEl.descendantElements("Data").firstOrNull()?.textContent.orEmpty()
                    if (value.isNotEmpty()) {
                        cellMap[colIdx] = value
                        if (colIdx + 1 > maxCols) maxCols = colIdx + 1
                    }
                }
                if (cellMap.isNotEmpty()) {
                    val cells = List(maxCols) { c -> cellMap[c].orEmpty() }
                    parsedRows.add(SheetRow(rowNumber = rowNum, cells = cells))
                }
            }

            val normalizedRows = parsedRows.map { row ->
                if (row.cells.size < maxCols) {
                    row.copy(cells = row.cells + List(maxCols - row.cells.size) { "" })
                } else {
                    row
                }
            }

            SpreadsheetSheet(
                name = name,
                rows = normalizedRows,
                columnCount = maxCols,
                totalRowCount = totalRows,
                isTruncated = totalRows > MAX_ROWS_PER_SHEET,
            )
        }
        return DocumentContent.Spreadsheet(sheets)
    }

    private fun parseHtmlTableXls(html: String): DocumentContent.Spreadsheet {
        // 1:1 ASCII-only lowercase guarantees lower.length == html.length (avoids Unicode 'İ' expansion index mismatch)
        val lower = CharArray(html.length) { i ->
            val c = html[i]
            if (c in 'A'..'Z') (c.code + 32).toChar() else c
        }.concatToString()
        val rows = ArrayList<SheetRow>()
        var maxCols = 0
        var totalRows = 0
        var isTruncated = false

        // Linear indexOf scan avoids O(N^2) catastrophic regex backtracking on malformed/unclosed HTML
        var pos = 0
        val len = lower.length
        while (pos < len) {
            val trStart = findOpenTag(lower, "tr", pos)
            if (trStart < 0) break
            val trBodyStart = lower.indexOf('>', trStart)
            if (trBodyStart < 0) break
            val trEnd = lower.indexOf("</tr", trBodyStart + 1)
            val rowEnd = if (trEnd >= 0) trEnd else len

            totalRows++
            if (rows.size < MAX_ROWS_PER_SHEET) {
                val cells = extractHtmlRowCells(html, lower, trBodyStart + 1, rowEnd)
                if (cells.any { it.isNotEmpty() }) {
                    if (cells.size > maxCols) maxCols = cells.size
                    rows.add(SheetRow(rowNumber = rows.size + 1, cells = cells))
                }
            } else {
                isTruncated = true
                break
            }
            pos = if (trEnd >= 0) (lower.indexOf('>', trEnd).takeIf { it >= 0 }?.plus(1) ?: len) else len
        }

        if (rows.isEmpty()) {
            throw IllegalArgumentException("Could not extract table data from this .xls file.")
        }

        val normalized = rows.map { row ->
            if (row.cells.size < maxCols) {
                row.copy(cells = row.cells + List(maxCols - row.cells.size) { "" })
            } else {
                row
            }
        }
        return DocumentContent.Spreadsheet(
            listOf(
                SpreadsheetSheet(
                    name = "Sheet 1",
                    rows = normalized,
                    columnCount = maxCols,
                    totalRowCount = totalRows,
                    isTruncated = isTruncated,
                )
            )
        )
    }

    private fun findOpenTag(lower: String, tag: String, startIndex: Int): Int {
        val needle = "<$tag"
        var idx = lower.indexOf(needle, startIndex)
        while (idx >= 0) {
            val nextPos = idx + needle.length
            if (nextPos < lower.length) {
                val ch = lower[nextPos]
                if (ch == '>' || ch.isWhitespace() || ch == '/') return idx
            }
            idx = lower.indexOf(needle, nextPos)
        }
        return -1
    }

    private fun extractHtmlRowCells(html: String, lower: String, start: Int, end: Int): List<String> {
        val cells = ArrayList<String>()
        var pos = start
        while (pos < end && cells.size < MAX_COLUMNS) {
            val tdIdx = findOpenTag(lower, "td", pos).takeIf { it in pos until end } ?: -1
            val thIdx = findOpenTag(lower, "th", pos).takeIf { it in pos until end } ?: -1
            val cellStart = when {
                tdIdx >= 0 && thIdx >= 0 -> minOf(tdIdx, thIdx)
                tdIdx >= 0 -> tdIdx
                thIdx >= 0 -> thIdx
                else -> break
            }
            val isTh = cellStart == thIdx
            val bodyStart = lower.indexOf('>', cellStart).takeIf { it in cellStart until end } ?: break
            val closeTag = if (isTh) "</th" else "</td"
            val closeIdx = lower.indexOf(closeTag, bodyStart + 1).takeIf { it in (bodyStart + 1) until end }
            val cellEnd = closeIdx ?: end
            val rawCell = stripHtmlTags(html, bodyStart + 1, cellEnd)
            cells.add(decodeHtmlEntities(rawCell).trim())
            pos = if (closeIdx != null) {
                lower.indexOf('>', closeIdx).takeIf { it in closeIdx until end }?.plus(1) ?: end
            } else {
                end
            }
        }
        return cells
    }

    private fun stripHtmlTags(src: String, start: Int, end: Int): String {
        val sb = StringBuilder(end - start)
        var inTag = false
        for (i in start until end) {
            val ch = src[i]
            when {
                ch == '<' -> inTag = true
                ch == '>' -> inTag = false
                !inTag -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun decodeHtmlEntities(input: String): String = input
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")

    fun isOle2Header(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        return bytes[0] == 0xD0.toByte() &&
            bytes[1] == 0xCF.toByte() &&
            bytes[2] == 0x11.toByte() &&
            bytes[3] == 0xE0.toByte() &&
            bytes[4] == 0xA1.toByte() &&
            bytes[5] == 0xB1.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0xE1.toByte()
    }
}
