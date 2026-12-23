package com.example.docviewer.model

import androidx.compose.ui.graphics.Color

enum class DocumentType(
    val label: String,
    val shortLabel: String,
    val extension: String,
    val primaryMimeType: String,
    val accentColor: Color,
    val containerColor: Color,
) {
    PDF(
        label = "PDF Document",
        shortLabel = "PDF",
        extension = "pdf",
        primaryMimeType = "application/pdf",
        accentColor = Color(0xFFD32F2F),
        containerColor = Color(0xFFFFEBEE),
    ),
    DOCX(
        label = "Word Document",
        shortLabel = "DOCX",
        extension = "docx",
        primaryMimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        accentColor = Color(0xFF1565C0),
        containerColor = Color(0xFFE3F2FD),
    ),
    XLSX(
        label = "Excel Spreadsheet",
        shortLabel = "XLSX",
        extension = "xlsx",
        primaryMimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        accentColor = Color(0xFF2E7D32),
        containerColor = Color(0xFFE8F5E9),
    ),
    XLS(
        label = "Excel 97–2003 (.xls)",
        shortLabel = "XLS",
        extension = "xls",
        primaryMimeType = "application/vnd.ms-excel",
        accentColor = Color(0xFF00695C),
        containerColor = Color(0xFFE0F2F1),
    ),
    PPTX(
        label = "PowerPoint Presentation",
        shortLabel = "PPTX",
        extension = "pptx",
        primaryMimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        accentColor = Color(0xFFD84315),
        containerColor = Color(0xFFFBE9E7),
    ),
    UNKNOWN(
        label = "Unsupported File",
        shortLabel = "FILE",
        extension = "",
        primaryMimeType = "*/*",
        accentColor = Color(0xFF546E7A),
        containerColor = Color(0xFFECEFF1),
    );

    companion object {
        val supportedTypes: List<DocumentType> = listOf(PDF, DOCX, XLSX, XLS, PPTX)

        // Allow selecting any file in the system picker so files with missing or
        // non-standard MIME types (common for .xls/.docx from Downloads/WhatsApp)
        // are never grayed out. Unsupported files are validated cleanly on open.
        val pickerMimeTypes: Array<String> = arrayOf("*/*")

        fun detect(fileName: String?, mimeType: String?): DocumentType {
            val ext = fileName?.substringAfterLast('.', "")?.lowercase()?.trim()
            when (ext) {
                "pdf" -> return PDF
                "docx" -> return DOCX
                "xlsx" -> return XLSX
                "xls" -> return XLS
                "pptx" -> return PPTX
            }
            val normalizedMime = mimeType?.lowercase()?.trim()
            return when (normalizedMime) {
                "application/pdf" -> PDF
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> DOCX
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> XLSX
                "application/vnd.ms-excel",
                "application/msexcel",
                "application/x-msexcel",
                "application/x-excel",
                -> XLS
                "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> PPTX
                else -> UNKNOWN
            }
        }
    }
}

val PRESET_DOCUMENT_TAGS: List<String> = listOf("Work", "Study", "IDs", "Bills", "Personal")

data class DocumentItem(
    val uriString: String,
    val displayName: String,
    val type: DocumentType,
    val sizeBytes: Long = -1L,
    val lastOpenedMillis: Long = System.currentTimeMillis(),
    val isStarred: Boolean = false,
    val tag: String = "",
)

/**
 * Saved last-read position for a document so DocViewer can ask whether
 * the user wants to resume right where they left off.
 * - PDF: primaryIndex = pageIndex (0-based)
 * - PPTX: primaryIndex = slideIndex (0-based)
 * - DOCX: primaryIndex = blockIndex (0-based)
 * - XLSX/XLS: primaryIndex = rowIndex (0-based in sheet), secondaryIndex = sheetIndex (0-based)
 */
data class SavedPosition(
    val primaryIndex: Int,
    val secondaryIndex: Int = 0,
    val label: String,
    val updatedAtMillis: Long = System.currentTimeMillis(),
)

data class DocumentBookmark(
    val id: String,
    val primaryIndex: Int,
    val secondaryIndex: Int = 0,
    val label: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
)

enum class TextAlignMode {
    START,
    CENTER,
    END,
    JUSTIFY,
}

data class TextRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val colorHex: String? = null,
    val fontSizeSp: Float? = null,
    val linkUrl: String? = null,
)

sealed interface DocxBlock {
    data class Paragraph(
        val runs: List<TextRun>,
        val headingLevel: Int = 0,
        val alignment: TextAlignMode = TextAlignMode.START,
        val isBullet: Boolean = false,
    ) : DocxBlock {
        val plainText: String get() = runs.joinToString("") { it.text }
    }

    data class Table(
        val rows: List<List<String>>,
    ) : DocxBlock

    data class Image(
        val bytes: ByteArray,
        val description: String? = null,
    ) : DocxBlock {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Image) return false
            return bytes.contentEquals(other.bytes) && description == other.description
        }

        override fun hashCode(): Int {
            var result = bytes.contentHashCode()
            result = 31 * result + (description?.hashCode() ?: 0)
            return result
        }
    }
}

data class SheetRow(
    val rowNumber: Int,
    val cells: List<String>,
)

data class SpreadsheetSheet(
    val name: String,
    val rows: List<SheetRow>,
    val columnCount: Int,
    val totalRowCount: Int = rows.size,
    val isTruncated: Boolean = false,
)

data class SlideParagraph(
    val runs: List<TextRun>,
    val isBullet: Boolean = false,
    val level: Int = 0,
) {
    val plainText: String get() = runs.joinToString("") { it.text }
}

sealed interface SlideElement {
    data class TextBlock(val paragraphs: List<SlideParagraph>) : SlideElement
    data class Table(val rows: List<List<String>>) : SlideElement
    data class Image(val bytes: ByteArray) : SlideElement {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Image) return false
            return bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int = bytes.contentHashCode()
    }
}

data class PptxSlide(
    val index: Int,
    val title: String?,
    val elements: List<SlideElement>,
    val notes: String? = null,
)

data class AttachedScanImage(
    val bytes: ByteArray,
    val label: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AttachedScanImage) return false
        return bytes.contentEquals(other.bytes) && label == other.label
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + label.hashCode()
        return result
    }
}

sealed interface DocumentContent {
    data class Pdf(
        val cacheFilePath: String,
        val pageCount: Int,
    ) : DocumentContent

    data class Docx(
        val blocks: List<DocxBlock>,
    ) : DocumentContent

    data class Spreadsheet(
        val sheets: List<SpreadsheetSheet>,
        val attachedScans: List<AttachedScanImage> = emptyList(),
    ) : DocumentContent

    data class Pptx(
        val slides: List<PptxSlide>,
    ) : DocumentContent
}
