package com.example.docviewer.ui

import android.app.Application
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.docviewer.converter.DocumentWriters
import com.example.docviewer.converter.PdfExportConverter
import com.example.docviewer.converter.PdfPageEditSpec
import com.example.docviewer.converter.SignaturePayload
import com.example.docviewer.converter.TextAnnotationPayload
import com.example.docviewer.data.AppLanguage
import com.example.docviewer.data.DocumentProgressRepository
import com.example.docviewer.data.ReadingPreferencesRepository
import com.example.docviewer.data.ReadingSettings
import com.example.docviewer.data.ReadingTheme
import com.example.docviewer.data.RecentFilesRepository
import com.example.docviewer.model.AttachedScanImage
import com.example.docviewer.model.DocumentBookmark
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.DocumentItem
import com.example.docviewer.model.DocumentType
import com.example.docviewer.model.DocxBlock
import com.example.docviewer.model.PptxSlide
import com.example.docviewer.model.SavedPosition
import com.example.docviewer.model.SheetRow
import com.example.docviewer.model.SlideElement
import com.example.docviewer.model.SlideParagraph
import com.example.docviewer.model.SpreadsheetSheet
import com.example.docviewer.model.TextRun
import com.example.docviewer.parser.DocumentLoader
import com.example.docviewer.ui.scanner.ScanOutputResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class ShareExportPayload(
    val uri: Uri,
    val mimeType: String,
    val fileName: String,
)

sealed interface ViewerUiState {
    data object Idle : ViewerUiState
    data class Loading(val item: DocumentItem) : ViewerUiState
    data class Loaded(
        val item: DocumentItem,
        val content: DocumentContent,
        val resumeOffer: SavedPosition? = null,
        val bookmarks: List<DocumentBookmark> = emptyList(),
        val hasUnsavedEdits: Boolean = false,
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
        val startInEditMode: Boolean = false,
    ) : ViewerUiState

    data class Error(val item: DocumentItem, val message: String) : ViewerUiState
}

class DocViewerViewModel(application: Application) : AndroidViewModel(application) {
    private val recentRepo = RecentFilesRepository(application.applicationContext)
    private val readingPrefs = ReadingPreferencesRepository(application.applicationContext)
    private val progressRepo = DocumentProgressRepository(application.applicationContext)

    val recentFiles: StateFlow<List<DocumentItem>> = recentRepo.recentFiles
    val readingSettings: StateFlow<ReadingSettings> = readingPrefs.settings

    private val _exportStatus = MutableStateFlow<String?>(null)
    val exportStatus: StateFlow<String?> = _exportStatus.asStateFlow()

    private val _sharePayload = MutableStateFlow<ShareExportPayload?>(null)
    val sharePayload: StateFlow<ShareExportPayload?> = _sharePayload.asStateFlow()

    private val _selectedFilter = MutableStateFlow<DocumentType?>(null)
    val selectedFilter: StateFlow<DocumentType?> = _selectedFilter.asStateFlow()

    private val _viewerState = MutableStateFlow<ViewerUiState>(ViewerUiState.Idle)
    val viewerState: StateFlow<ViewerUiState> = _viewerState.asStateFlow()

    private var activeLoadJob: Job? = null
    private var activePdfCachePath: String? = null
    private var cleanContentRef: DocumentContent? = null
    private val undoStack = ArrayDeque<DocumentContent>()
    private val redoStack = ArrayDeque<DocumentContent>()
    private var lastEditBucketKey: String? = null
    private var lastEditTimestampMs: Long = 0L

    init {
        viewModelScope.launch(Dispatchers.IO) {
            DocumentLoader.cleanupStaleCaches(application.applicationContext)
        }
    }

    private fun clearEditHistory() {
        cleanContentRef = null
        undoStack.clear()
        redoStack.clear()
        lastEditBucketKey = null
        lastEditTimestampMs = 0L
    }

    private fun openOutputStreamTruncated(ctx: android.content.Context, uri: Uri): java.io.OutputStream {
        // On Android 10+ (API 29+), default "w" mode does NOT truncate existing files, leaving stale
        // trailing bytes that corrupt overwritten ZIP/OOXML or PDF files. Always prefer "wt".
        return runCatching { ctx.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: ctx.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Could not open output file for writing.")
    }

    private fun recordUndoSnapshot(current: DocumentContent, bucketKey: String?) {
        val now = System.currentTimeMillis()
        val shouldCoalesce = bucketKey != null && bucketKey == lastEditBucketKey && (now - lastEditTimestampMs) < 900L
        if (!shouldCoalesce) {
            undoStack.addLast(current)
            if (undoStack.size > 25) undoStack.removeFirst()
            redoStack.clear()
        }
        lastEditBucketKey = bucketKey
        lastEditTimestampMs = now
    }

    fun undoEdit() {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        if (undoStack.isEmpty()) return
        val previous = undoStack.removeLast()
        redoStack.addLast(loaded.content)
        lastEditBucketKey = null
        _viewerState.value = loaded.copy(
            content = previous,
            hasUnsavedEdits = previous !== cleanContentRef,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
    }

    fun redoEdit() {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        if (redoStack.isEmpty()) return
        val next = redoStack.removeLast()
        undoStack.addLast(loaded.content)
        lastEditBucketKey = null
        _viewerState.value = loaded.copy(
            content = next,
            hasUnsavedEdits = next !== cleanContentRef,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
    }

    fun clearSharePayload() {
        _sharePayload.value = null
    }

    fun setAppLanguage(language: AppLanguage) {
        readingPrefs.updateLanguage(language)
    }

    fun createNewDocument(type: DocumentType, rawTitle: String) {
        activeLoadJob?.cancel()
        cleanupActivePdfCache()
        clearEditHistory()

        val cleanTitle = rawTitle.trim().ifBlank {
            when (type) {
                DocumentType.DOCX -> "Untitled Document"
                DocumentType.XLSX -> "Untitled Spreadsheet"
                DocumentType.PPTX -> "Untitled Presentation"
                else -> "Untitled"
            }
        }
        val ext = when (type) {
            DocumentType.DOCX -> "docx"
            DocumentType.XLSX -> "xlsx"
            DocumentType.PPTX -> "pptx"
            else -> "docx"
        }
        val fileName = if (cleanTitle.endsWith(".$ext", ignoreCase = true)) cleanTitle else "$cleanTitle.$ext"
        val draftItem = DocumentItem(
            uriString = "draft://${System.currentTimeMillis()}/$fileName",
            displayName = fileName,
            type = type,
            sizeBytes = 0L,
            lastOpenedMillis = System.currentTimeMillis(),
            isStarred = false,
        )
        val content: DocumentContent = when (type) {
            DocumentType.DOCX -> DocumentContent.Docx(
                blocks = listOf(
                    DocxBlock.Paragraph(runs = listOf(TextRun(cleanTitle, bold = true)), headingLevel = 1),
                    DocxBlock.Paragraph(runs = listOf(TextRun(""))),
                )
            )
            DocumentType.XLSX -> DocumentContent.Spreadsheet(
                sheets = listOf(
                    SpreadsheetSheet(
                        name = "Sheet1",
                        rows = (1..8).map { r -> SheetRow(rowNumber = r, cells = List(4) { "" }) },
                        columnCount = 4,
                        totalRowCount = 8,
                    )
                )
            )
            DocumentType.PPTX -> DocumentContent.Pptx(
                slides = listOf(
                    PptxSlide(
                        index = 1,
                        title = cleanTitle,
                        elements = listOf(
                            SlideElement.TextBlock(
                                paragraphs = listOf(SlideParagraph(runs = listOf(TextRun("")), isBullet = true))
                            )
                        ),
                        notes = null,
                    )
                )
            )
            else -> DocumentContent.Docx(listOf(DocxBlock.Paragraph(listOf(TextRun("")))))
        }
        _viewerState.value = ViewerUiState.Loaded(
            item = draftItem,
            content = content,
            hasUnsavedEdits = true,
            canUndo = false,
            canRedo = false,
            startInEditMode = true,
        )
    }

    fun setFilter(type: DocumentType?) {
        _selectedFilter.value = type
    }

    fun openUri(uri: Uri, takePersistablePermission: Boolean = true) {
        activeLoadJob?.cancel()
        cleanupActivePdfCache()
        clearEditHistory()

        val ctx = getApplication<Application>().applicationContext
        if (!DocumentLoader.isSafeExternalUri(ctx, uri)) {
            _exportStatus.value = "Blocked access to internal application storage."
            _viewerState.value = ViewerUiState.Idle
            return
        }
        val item = recentRepo.resolveDocumentItem(uri, takePersistablePermission)
        _viewerState.value = ViewerUiState.Loading(item)

        activeLoadJob = viewModelScope.launch {
            var loadedPdfPath: String? = null
            try {
                val content = DocumentLoader.load(ctx, uri, item.type)
                if (content is DocumentContent.Pdf) {
                    loadedPdfPath = content.cacheFilePath
                }
                val resolvedType = when (content) {
                    is DocumentContent.Pdf -> DocumentType.PDF
                    is DocumentContent.Docx -> DocumentType.DOCX
                    is DocumentContent.Spreadsheet -> {
                        if (item.displayName.endsWith(".xls", ignoreCase = true)) DocumentType.XLS else DocumentType.XLSX
                    }
                    is DocumentContent.Pptx -> DocumentType.PPTX
                }
                val resolvedItem = (if (item.type == DocumentType.UNKNOWN) item.copy(type = resolvedType) else item)
                    .copy(isStarred = recentRepo.isStarred(item.uriString))
                if (content is DocumentContent.Pdf) {
                    activePdfCachePath = content.cacheFilePath
                    loadedPdfPath = null
                }
                cleanContentRef = content
                recentRepo.recordOpened(resolvedItem)

                val savedPos = progressRepo.getLastPosition(resolvedItem.uriString)
                val meaningfulResume = savedPos?.takeIf { isMeaningfulResumePosition(content, it) }
                val bookmarks = progressRepo.getBookmarks(resolvedItem.uriString)

                _viewerState.value = ViewerUiState.Loaded(
                    item = resolvedItem,
                    content = content,
                    resumeOffer = meaningfulResume,
                    bookmarks = bookmarks,
                )
            } catch (e: CancellationException) {
                loadedPdfPath?.let { path -> runCatching { File(path).delete() } }
                throw e
            } catch (e: Exception) {
                loadedPdfPath?.let { path -> runCatching { File(path).delete() } }
                _viewerState.value = ViewerUiState.Error(
                    item = item,
                    message = e.message ?: "Failed to open document.",
                )
            }
        }
    }

    private fun isMeaningfulResumePosition(content: DocumentContent, pos: SavedPosition): Boolean {
        return when (content) {
            is DocumentContent.Pdf -> pos.primaryIndex > 0 && pos.primaryIndex < content.pageCount
            is DocumentContent.Pptx -> pos.primaryIndex > 0 && pos.primaryIndex < content.slides.size
            is DocumentContent.Docx -> pos.primaryIndex >= 2 && pos.primaryIndex < content.blocks.size
            is DocumentContent.Spreadsheet -> {
                val validSheet = pos.secondaryIndex in content.sheets.indices
                validSheet && (pos.secondaryIndex > 0 || pos.primaryIndex >= 3)
            }
        }
    }

    fun dismissResumeOffer() {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        if (loaded.resumeOffer != null) {
            _viewerState.value = loaded.copy(resumeOffer = null)
        }
    }

    fun savePosition(uriString: String, primaryIndex: Int, secondaryIndex: Int = 0, label: String) {
        if (uriString.startsWith("draft://")) return
        progressRepo.saveLastPosition(
            uriString,
            SavedPosition(
                primaryIndex = primaryIndex,
                secondaryIndex = secondaryIndex,
                label = label,
            ),
        )
    }

    fun toggleBookmark(uriString: String, primaryIndex: Int, secondaryIndex: Int = 0, label: String) {
        if (uriString.startsWith("draft://")) {
            _exportStatus.value = "Save this new document first to add bookmarks."
            return
        }
        val updated = progressRepo.toggleBookmark(uriString, primaryIndex, secondaryIndex, label)
        val loaded = _viewerState.value as? ViewerUiState.Loaded
        if (loaded != null && loaded.item.uriString == uriString) {
            _viewerState.value = loaded.copy(bookmarks = updated)
        }
    }

    fun removeBookmark(uriString: String, bookmarkId: String) {
        if (uriString.startsWith("draft://")) return
        val updated = progressRepo.removeBookmark(uriString, bookmarkId)
        val loaded = _viewerState.value as? ViewerUiState.Loaded
        if (loaded != null && loaded.item.uriString == uriString) {
            _viewerState.value = loaded.copy(bookmarks = updated)
        }
    }

    fun toggleStar(uriString: String) {
        if (uriString.startsWith("draft://")) {
            _exportStatus.value = "Save this new document first to star it."
            return
        }
        val newStarred = recentRepo.toggleStar(uriString)
        val loaded = _viewerState.value as? ViewerUiState.Loaded
        if (loaded != null && loaded.item.uriString == uriString) {
            _viewerState.value = loaded.copy(item = loaded.item.copy(isStarred = newStarred))
        }
    }

    fun setDocumentTag(uriString: String, tag: String) {
        recentRepo.setTag(uriString, tag)
        val loaded = _viewerState.value as? ViewerUiState.Loaded
        if (loaded != null && loaded.item.uriString == uriString) {
            _viewerState.value = loaded.copy(item = loaded.item.copy(tag = tag.trim()))
        }
    }

    fun openRecent(item: DocumentItem) {
        openUri(Uri.parse(item.uriString), takePersistablePermission = false)
    }

    fun retryCurrent() {
        val item = when (val state = _viewerState.value) {
            is ViewerUiState.Error -> state.item
            is ViewerUiState.Loaded -> state.item
            is ViewerUiState.Loading -> state.item
            ViewerUiState.Idle -> null
        } ?: return
        if (item.uriString.startsWith("draft://")) return
        openUri(Uri.parse(item.uriString), takePersistablePermission = false)
    }

    fun closeDocument() {
        activeLoadJob?.cancel()
        cleanupActivePdfCache()
        clearEditHistory()
        _viewerState.value = ViewerUiState.Idle
    }

    fun removeRecent(uriString: String) {
        recentRepo.removeRecent(uriString)
    }

    fun clearRecents() {
        recentRepo.clearUnstarred()
    }

    fun setReadingTheme(theme: ReadingTheme) {
        readingPrefs.updateTheme(theme)
    }

    fun setDefaultTextScale(scale: Float) {
        readingPrefs.updateDefaultTextScale(scale)
    }

    fun setRelaxedLineSpacing(relaxed: Boolean) {
        readingPrefs.updateRelaxedLineSpacing(relaxed)
    }

    fun setKeepScreenOn(keepOn: Boolean) {
        readingPrefs.updateKeepScreenOn(keepOn)
    }

    fun clearExportStatus() {
        _exportStatus.value = null
    }

    fun updateDocxParagraphText(blockIndex: Int, newText: String) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val docx = loaded.content as? DocumentContent.Docx ?: return
        if (blockIndex !in docx.blocks.indices) return
        val orig = docx.blocks[blockIndex] as? DocxBlock.Paragraph ?: return
        val nonBlankRuns = orig.runs.filter { it.text.isNotBlank() }.ifEmpty { orig.runs }
        // Only preserve run formatting that was uniform across the paragraph (never spread a partial link/bold to all text)
        val uniformRun = TextRun(
            text = newText,
            bold = nonBlankRuns.isNotEmpty() && nonBlankRuns.all { it.bold },
            italic = nonBlankRuns.isNotEmpty() && nonBlankRuns.all { it.italic },
            underline = nonBlankRuns.isNotEmpty() && nonBlankRuns.all { it.underline },
            strikethrough = nonBlankRuns.isNotEmpty() && nonBlankRuns.all { it.strikethrough },
            colorHex = nonBlankRuns.map { it.colorHex }.distinct().singleOrNull(),
            fontSizeSp = nonBlankRuns.map { it.fontSizeSp }.distinct().singleOrNull(),
            linkUrl = null,
        )
        recordUndoSnapshot(docx, bucketKey = "docx-p-$blockIndex")
        val updatedBlocks = docx.blocks.toMutableList()
        updatedBlocks[blockIndex] = orig.copy(runs = listOf(uniformRun))
        _viewerState.value = loaded.copy(
            content = DocumentContent.Docx(updatedBlocks),
            hasUnsavedEdits = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
    }

    fun addDocxBlock(headingLevel: Int = 0, isBullet: Boolean = false): Int {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return -1
        val docx = loaded.content as? DocumentContent.Docx ?: return -1
        recordUndoSnapshot(docx, bucketKey = null)
        val newBlock = DocxBlock.Paragraph(
            runs = listOf(TextRun("")),
            headingLevel = headingLevel,
            isBullet = isBullet,
        )
        val updated = docx.blocks + newBlock
        _viewerState.value = loaded.copy(
            content = DocumentContent.Docx(updated),
            hasUnsavedEdits = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
        return updated.lastIndex
    }

    fun deleteDocxBlock(blockIndex: Int) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val docx = loaded.content as? DocumentContent.Docx ?: return
        if (blockIndex !in docx.blocks.indices) return
        recordUndoSnapshot(docx, bucketKey = null)
        val updated = docx.blocks.toMutableList().apply { removeAt(blockIndex) }
        _viewerState.value = loaded.copy(
            content = DocumentContent.Docx(updated),
            hasUnsavedEdits = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
    }

    fun updateDocxTableCell(blockIndex: Int, rowIndex: Int, colIndex: Int, newText: String) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val docx = loaded.content as? DocumentContent.Docx ?: return
        val table = docx.blocks.getOrNull(blockIndex) as? DocxBlock.Table ?: return
        if (rowIndex !in table.rows.indices) return
        recordUndoSnapshot(docx, bucketKey = "docx-tbl-$blockIndex-$rowIndex-$colIndex")
        val updatedRows = table.rows.mapIndexed { rIdx, row ->
            if (rIdx == rowIndex) {
                val targetSize = maxOf(row.size, colIndex + 1)
                MutableList(targetSize) { c -> if (c == colIndex) newText else row.getOrElse(c) { "" } }
            } else {
                row
            }
        }
        val updatedBlocks = docx.blocks.toMutableList()
        updatedBlocks[blockIndex] = DocxBlock.Table(updatedRows)
        _viewerState.value = loaded.copy(
            content = DocumentContent.Docx(updatedBlocks),
            hasUnsavedEdits = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
    }

    fun addDocxTableRow(blockIndex: Int) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val docx = loaded.content as? DocumentContent.Docx ?: return
        val table = docx.blocks.getOrNull(blockIndex) as? DocxBlock.Table ?: return
        recordUndoSnapshot(docx, bucketKey = null)
        val cols = (table.rows.maxOfOrNull { it.size } ?: 2).coerceAtLeast(1)
        val updatedBlocks = docx.blocks.toMutableList()
        updatedBlocks[blockIndex] = DocxBlock.Table(table.rows + listOf(List(cols) { "" }))
        _viewerState.value = loaded.copy(
            content = DocumentContent.Docx(updatedBlocks),
            hasUnsavedEdits = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
    }

    fun updateSpreadsheetCell(sheetIndex: Int, rowNumber: Int, colIndex: Int, newValue: String) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val sheetDoc = loaded.content as? DocumentContent.Spreadsheet ?: return
        if (sheetIndex !in sheetDoc.sheets.indices) return
        recordUndoSnapshot(sheetDoc, bucketKey = "xls-$sheetIndex-$rowNumber-$colIndex")
        val sheets = sheetDoc.sheets.toMutableList()
        val sheet = sheets[sheetIndex]
        val updatedRows = sheet.rows.map { row ->
            if (row.rowNumber == rowNumber) {
                val targetSize = maxOf(row.cells.size, colIndex + 1, sheet.columnCount)
                val cells = MutableList(targetSize) { idx -> row.cells.getOrElse(idx) { "" } }
                cells[colIndex] = newValue
                row.copy(cells = cells)
            } else {
                row
            }
        }
        sheets[sheetIndex] = sheet.copy(
            rows = updatedRows,
            columnCount = maxOf(sheet.columnCount, colIndex + 1),
        )
        _viewerState.value = loaded.copy(
            content = DocumentContent.Spreadsheet(sheets),
            hasUnsavedEdits = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
    }

    fun addSpreadsheetRow(sheetIndex: Int): Int {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return -1
        val sheetDoc = loaded.content as? DocumentContent.Spreadsheet ?: return -1
        if (sheetIndex !in sheetDoc.sheets.indices) return -1
        recordUndoSnapshot(sheetDoc, bucketKey = null)
        val sheets = sheetDoc.sheets.toMutableList()
        val sheet = sheets[sheetIndex]
        val nextRowNum = (sheet.rows.maxOfOrNull { it.rowNumber } ?: 0) + 1
        val colCount = sheet.columnCount.coerceAtLeast(1)
        val newRow = SheetRow(
            rowNumber = nextRowNum,
            cells = List(colCount) { "" },
        )
        sheets[sheetIndex] = sheet.copy(
            rows = sheet.rows + newRow,
            columnCount = colCount,
            totalRowCount = sheet.totalRowCount + 1,
        )
        _viewerState.value = loaded.copy(
            content = DocumentContent.Spreadsheet(sheets),
            hasUnsavedEdits = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
        return nextRowNum
    }

    fun updatePptxSlide(slideIndex: Int, title: String, bodyLines: List<String>, notes: String) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val pptx = loaded.content as? DocumentContent.Pptx ?: return
        if (slideIndex !in pptx.slides.indices) return
        recordUndoSnapshot(pptx, bucketKey = "pptx-$slideIndex")
        val slides = pptx.slides.toMutableList()
        val orig = slides[slideIndex]
        val existingBodyLines = orig.elements.filterIsInstance<SlideElement.TextBlock>()
            .flatMap { it.paragraphs }
            .map { it.plainText.trimEnd() }
            .filter { it.isNotBlank() }
        // Only rebuild text blocks if body text actually changed, preserving bold/color/links/order
        // when editing only Slide Title or Speaker Notes.
        val newElements = if (bodyLines == existingBodyLines) {
            orig.elements
        } else {
            val nonTextElements = orig.elements.filterNot { it is SlideElement.TextBlock }
            buildList {
                if (bodyLines.isNotEmpty()) {
                    add(
                        SlideElement.TextBlock(
                            paragraphs = bodyLines.map { line ->
                                SlideParagraph(runs = listOf(TextRun(line)), isBullet = true)
                            }
                        )
                    )
                }
                addAll(nonTextElements)
            }
        }
        slides[slideIndex] = orig.copy(
            title = title.ifBlank { null },
            elements = newElements,
            notes = notes.ifBlank { null },
        )
        _viewerState.value = loaded.copy(
            content = DocumentContent.Pptx(slides),
            hasUnsavedEdits = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
    }

    fun updatePptxTableCell(slideIndex: Int, elementIndex: Int, rowIndex: Int, colIndex: Int, newText: String) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val pptx = loaded.content as? DocumentContent.Pptx ?: return
        val slide = pptx.slides.getOrNull(slideIndex) ?: return
        val table = slide.elements.getOrNull(elementIndex) as? SlideElement.Table ?: return
        if (rowIndex !in table.rows.indices) return
        recordUndoSnapshot(pptx, bucketKey = "pptx-tbl-$slideIndex-$elementIndex-$rowIndex-$colIndex")
        val updatedRows = table.rows.mapIndexed { rIdx, row ->
            if (rIdx == rowIndex) {
                val targetSize = maxOf(row.size, colIndex + 1)
                MutableList(targetSize) { c -> if (c == colIndex) newText else row.getOrElse(c) { "" } }
            } else {
                row
            }
        }
        val updatedElements = slide.elements.toMutableList()
        updatedElements[elementIndex] = SlideElement.Table(updatedRows)
        val updatedSlides = pptx.slides.toMutableList()
        updatedSlides[slideIndex] = slide.copy(elements = updatedElements)
        _viewerState.value = loaded.copy(
            content = DocumentContent.Pptx(updatedSlides),
            hasUnsavedEdits = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
    }

    fun addPptxTableRow(slideIndex: Int, elementIndex: Int) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val pptx = loaded.content as? DocumentContent.Pptx ?: return
        val slide = pptx.slides.getOrNull(slideIndex) ?: return
        val table = slide.elements.getOrNull(elementIndex) as? SlideElement.Table ?: return
        recordUndoSnapshot(pptx, bucketKey = null)
        val cols = (table.rows.maxOfOrNull { it.size } ?: 2).coerceAtLeast(1)
        val updatedElements = slide.elements.toMutableList()
        updatedElements[elementIndex] = SlideElement.Table(table.rows + listOf(List(cols) { "" }))
        val updatedSlides = pptx.slides.toMutableList()
        updatedSlides[slideIndex] = slide.copy(elements = updatedElements)
        _viewerState.value = loaded.copy(
            content = DocumentContent.Pptx(updatedSlides),
            hasUnsavedEdits = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
    }

    fun addPptxSlide(): Int {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return -1
        val pptx = loaded.content as? DocumentContent.Pptx ?: return -1
        recordUndoSnapshot(pptx, bucketKey = null)
        val nextNum = pptx.slides.size + 1
        val newSlide = PptxSlide(
            index = nextNum,
            title = "",
            elements = listOf(
                SlideElement.TextBlock(
                    paragraphs = listOf(SlideParagraph(runs = listOf(TextRun("")), isBullet = true))
                )
            ),
            notes = null,
        )
        val updated = pptx.slides + newSlide
        _viewerState.value = loaded.copy(
            content = DocumentContent.Pptx(updated),
            hasUnsavedEdits = true,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
        return updated.lastIndex
    }

    private fun writeExportToStream(
        content: DocumentContent,
        action: ExportAction,
        out: java.io.OutputStream,
        activeSheetIndex: Int,
        pdfStartPage: Int,
        pdfEndPage: Int,
        pdfCurrentPage0Based: Int,
        signature: SignaturePayload?,
    ) {
        when (action) {
            ExportAction.DOCX_TO_PDF -> PdfExportConverter.convertDocxToPdf(content as DocumentContent.Docx, out)
            ExportAction.DOCX_TO_TXT -> DocumentWriters.writePlainText(content, out)
            ExportAction.SAVE_DOCX -> DocumentWriters.writeDocx(content as DocumentContent.Docx, out)
            ExportAction.SHEET_TO_PDF -> PdfExportConverter.convertSpreadsheetToPdf(content as DocumentContent.Spreadsheet, out)
            ExportAction.SHEET_TO_XLSX -> DocumentWriters.writeXlsx(content as DocumentContent.Spreadsheet, out)
            ExportAction.SHEET_TO_XLS -> DocumentWriters.writeXls(content as DocumentContent.Spreadsheet, out)
            ExportAction.SHEET_TO_CSV -> {
                val doc = content as DocumentContent.Spreadsheet
                val sheet = doc.sheets.getOrElse(activeSheetIndex) {
                    doc.sheets.firstOrNull()
                        ?: throw IllegalStateException("This spreadsheet has no sheets to export.")
                }
                DocumentWriters.writeCsv(sheet, out)
            }
            ExportAction.PPTX_TO_PDF -> PdfExportConverter.convertPptxToPdf(content as DocumentContent.Pptx, out)
            ExportAction.PPTX_TO_TXT -> DocumentWriters.writePlainText(content, out)
            ExportAction.SAVE_PPTX -> DocumentWriters.writePptx(content as DocumentContent.Pptx, out)
            ExportAction.SAVE_PDF -> {
                val pdf = content as DocumentContent.Pdf
                File(pdf.cacheFilePath).inputStream().use { input -> input.copyTo(out) }
            }
            ExportAction.PDF_SPLIT_RANGE -> {
                val pdf = content as DocumentContent.Pdf
                PdfExportConverter.extractPdfPageRange(pdf.cacheFilePath, pdfStartPage, pdfEndPage, out)
            }
            ExportAction.PDF_PAGE_TO_PNG -> {
                val pdf = content as DocumentContent.Pdf
                PdfExportConverter.exportPdfPageToPng(pdf.cacheFilePath, pdfCurrentPage0Based, out)
            }
            ExportAction.PDF_SIGN_PAGE -> {
                val pdf = content as DocumentContent.Pdf
                val sig = signature ?: throw IllegalStateException("Signature is missing.")
                PdfExportConverter.signPdfPage(pdf.cacheFilePath, sig, out)
            }
            ExportAction.PDF_ORGANIZE_PAGES, ExportAction.PDF_ADD_TEXT -> {
                throw IllegalStateException("Use dedicated PDF tool flow.")
            }
        }
    }

    fun organizePdfToUri(specs: List<PdfPageEditSpec>, outputUri: Uri) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val pdf = loaded.content as? DocumentContent.Pdf ?: return
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Organizing PDF pages..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    openOutputStreamTruncated(ctx, outputUri).use { out ->
                        PdfExportConverter.organizePdfPages(pdf.cacheFilePath, specs, out)
                    }
                }
            }
            _exportStatus.value = if (res.isSuccess) {
                "Organized PDF saved successfully!"
            } else {
                "Organize PDF failed: ${res.exceptionOrNull()?.message ?: "unknown error"}"
            }
        }
    }

    fun shareOrganizedPdf(specs: List<PdfPageEditSpec>) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val pdf = loaded.content as? DocumentContent.Pdf ?: return
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Preparing organized PDF to share..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val shareDir = prepareShareDir(ctx)
                    val baseName = loaded.item.displayName.substringBeforeLast('.')
                        .replace(Regex("""[^A-Za-z0-9._ -]"""), "_")
                        .ifBlank { "Document" }
                    val outFile = File(shareDir, "${baseName}_organized_${System.currentTimeMillis() % 100000}.pdf")
                    FileOutputStream(outFile).use { out ->
                        PdfExportConverter.organizePdfPages(pdf.cacheFilePath, specs, out)
                    }
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
                    ShareExportPayload(uri = uri, mimeType = "application/pdf", fileName = outFile.name)
                }
            }
            res.onSuccess { payload ->
                _exportStatus.value = null
                _sharePayload.value = payload
            }.onFailure { err ->
                _exportStatus.value = "Share failed: ${err.message ?: "unknown error"}"
            }
        }
    }

    fun annotatePdfToUri(annotation: TextAnnotationPayload, outputUri: Uri) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val pdf = loaded.content as? DocumentContent.Pdf ?: return
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Applying PDF stamp..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    openOutputStreamTruncated(ctx, outputUri).use { out ->
                        PdfExportConverter.annotatePdfWithText(pdf.cacheFilePath, annotation, out)
                    }
                }
            }
            _exportStatus.value = if (res.isSuccess) {
                "Annotated PDF saved successfully!"
            } else {
                "Stamp failed: ${res.exceptionOrNull()?.message ?: "unknown error"}"
            }
        }
    }

    fun shareAnnotatedPdf(annotation: TextAnnotationPayload) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val pdf = loaded.content as? DocumentContent.Pdf ?: return
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Preparing stamped PDF to share..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val shareDir = prepareShareDir(ctx)
                    val baseName = loaded.item.displayName.substringBeforeLast('.')
                        .replace(Regex("""[^A-Za-z0-9._ -]"""), "_")
                        .ifBlank { "Document" }
                    val outFile = File(shareDir, "${baseName}_stamped_${System.currentTimeMillis() % 100000}.pdf")
                    FileOutputStream(outFile).use { out ->
                        PdfExportConverter.annotatePdfWithText(pdf.cacheFilePath, annotation, out)
                    }
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
                    ShareExportPayload(uri = uri, mimeType = "application/pdf", fileName = outFile.name)
                }
            }
            res.onSuccess { payload ->
                _exportStatus.value = null
                _sharePayload.value = payload
            }.onFailure { err ->
                _exportStatus.value = "Share failed: ${err.message ?: "unknown error"}"
            }
        }
    }

    fun exportDocumentToUri(
        action: ExportAction,
        outputUri: Uri,
        activeSheetIndex: Int = 0,
        pdfStartPage: Int = 1,
        pdfEndPage: Int = 1,
        pdfCurrentPage0Based: Int = 0,
        signature: SignaturePayload? = null,
    ) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Exporting (${action.title})..."

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    openOutputStreamTruncated(ctx, outputUri).use { out ->
                        writeExportToStream(
                            content = loaded.content,
                            action = action,
                            out = out,
                            activeSheetIndex = activeSheetIndex,
                            pdfStartPage = pdfStartPage,
                            pdfEndPage = pdfEndPage,
                            pdfCurrentPage0Based = pdfCurrentPage0Based,
                            signature = signature,
                        )
                    }
                }
            }
            if (result.isSuccess) {
                val isNativeSave = action in setOf(
                    ExportAction.SAVE_DOCX,
                    ExportAction.SHEET_TO_XLSX,
                    ExportAction.SHEET_TO_XLS,
                    ExportAction.SAVE_PPTX,
                    ExportAction.SAVE_PDF,
                )
                val sheetHasUnembeddedScans = loaded.content is DocumentContent.Spreadsheet &&
                    loaded.content.attachedScans.isNotEmpty() &&
                    (action == ExportAction.SHEET_TO_XLSX || action == ExportAction.SHEET_TO_XLS)

                val cur = _viewerState.value as? ViewerUiState.Loaded
                if (cur != null && isNativeSave && cur.item.uriString == loaded.item.uriString) {
                    val savedType = when (action) {
                        ExportAction.SHEET_TO_XLS -> DocumentType.XLS
                        ExportAction.SHEET_TO_XLSX -> DocumentType.XLSX
                        else -> cur.item.type
                    }
                    val updatedItem = if (cur.item.uriString.startsWith("draft://")) {
                        val resolved = recentRepo.resolveDocumentItem(outputUri, takePersistablePermission = true)
                            .copy(type = savedType)
                        recentRepo.recordOpened(resolved)
                        resolved
                    } else {
                        cur.item
                    }
                    val contentStillMatches = cur.content === loaded.content
                    if (contentStillMatches && !sheetHasUnembeddedScans) {
                        cleanContentRef = cur.content
                    }
                    _viewerState.value = cur.copy(
                        item = updatedItem,
                        startInEditMode = false,
                        hasUnsavedEdits = if (contentStillMatches && !sheetHasUnembeddedScans) false else cur.hasUnsavedEdits,
                    )
                }
                _exportStatus.value = if (sheetHasUnembeddedScans) {
                    "Spreadsheet saved! Note: attached scans are only embedded when you Export to PDF."
                } else {
                    "Saved successfully!"
                }
            } else {
                _exportStatus.value = "Export failed: ${result.exceptionOrNull()?.message ?: "unknown error"}"
            }
        }
    }

    fun shareExportedDocument(
        action: ExportAction,
        activeSheetIndex: Int = 0,
        pdfStartPage: Int = 1,
        pdfEndPage: Int = 1,
        pdfCurrentPage0Based: Int = 0,
        signature: SignaturePayload? = null,
    ) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Preparing ${action.extension.uppercase()} to share..."

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val shareDir = prepareShareDir(ctx)
                    val baseName = loaded.item.displayName.substringBeforeLast('.')
                        .replace(Regex("""[^A-Za-z0-9._ -]"""), "_")
                        .ifBlank { "Document" }
                    val fileName = "${baseName}_${System.currentTimeMillis() % 100000}.${action.extension}"
                    val outFile = File(shareDir, fileName)
                    FileOutputStream(outFile).use { out ->
                        writeExportToStream(
                            content = loaded.content,
                            action = action,
                            out = out,
                            activeSheetIndex = activeSheetIndex,
                            pdfStartPage = pdfStartPage,
                            pdfEndPage = pdfEndPage,
                            pdfCurrentPage0Based = pdfCurrentPage0Based,
                            signature = signature,
                        )
                    }
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
                    ShareExportPayload(uri = uri, mimeType = action.mimeType, fileName = fileName)
                }
            }
            result.onSuccess { payload ->
                _exportStatus.value = null
                _sharePayload.value = payload
            }.onFailure { err ->
                _exportStatus.value = "Share failed: ${err.message ?: "unknown error"}"
            }
        }
    }

    fun convertImagesToPdfToUri(imageUris: List<Uri>, outputUri: Uri) {
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Creating PDF from ${imageUris.size} image(s)..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    openOutputStreamTruncated(ctx, outputUri).use { out ->
                        PdfExportConverter.convertImagesToPdf(ctx, imageUris, out)
                    }
                }
            }
            _exportStatus.value = if (res.isSuccess) {
                "Images converted to PDF successfully!"
            } else {
                "Image-to-PDF failed: ${res.exceptionOrNull()?.message ?: "unknown error"}"
            }
        }
    }

    fun shareImagesAsPdf(imageUris: List<Uri>) {
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Creating PDF from ${imageUris.size} image(s)..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val shareDir = prepareShareDir(ctx)
                    val outFile = File(shareDir, "Images_to_PDF_${System.currentTimeMillis() % 100000}.pdf")
                    FileOutputStream(outFile).use { out ->
                        PdfExportConverter.convertImagesToPdf(ctx, imageUris, out)
                    }
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
                    ShareExportPayload(uri = uri, mimeType = "application/pdf", fileName = outFile.name)
                }
            }
            res.onSuccess { payload ->
                _exportStatus.value = null
                _sharePayload.value = payload
            }.onFailure { err ->
                _exportStatus.value = "Image-to-PDF failed: ${err.message ?: "unknown error"}"
            }
        }
    }

    fun mergePdfsToUri(pdfUris: List<Uri>, outputUri: Uri) {
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Merging ${pdfUris.size} PDF files..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    openOutputStreamTruncated(ctx, outputUri).use { out ->
                        PdfExportConverter.mergePdfs(ctx, pdfUris, out)
                    }
                }
            }
            _exportStatus.value = if (res.isSuccess) {
                "PDFs merged successfully!"
            } else {
                "Merge PDFs failed: ${res.exceptionOrNull()?.message ?: "unknown error"}"
            }
        }
    }

    fun shareMergedPdfs(pdfUris: List<Uri>) {
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Merging ${pdfUris.size} PDF files..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val shareDir = prepareShareDir(ctx)
                    val outFile = File(shareDir, "Merged_Document_${System.currentTimeMillis() % 100000}.pdf")
                    FileOutputStream(outFile).use { out ->
                        PdfExportConverter.mergePdfs(ctx, pdfUris, out)
                    }
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
                    ShareExportPayload(uri = uri, mimeType = "application/pdf", fileName = outFile.name)
                }
            }
            res.onSuccess { payload ->
                _exportStatus.value = null
                _sharePayload.value = payload
            }.onFailure { err ->
                _exportStatus.value = "Merge PDFs failed: ${err.message ?: "unknown error"}"
            }
        }
    }

    fun saveScanAsPdfToUri(scan: ScanOutputResult, outputUri: Uri) {
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Saving scanned PDF..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    openOutputStreamTruncated(ctx, outputUri).use { out ->
                        PdfExportConverter.convertImageBytesToPdf(scan.pageJpegBytes, out)
                    }
                }
            }
            _exportStatus.value = if (res.isSuccess) {
                "Scanned PDF saved successfully!"
            } else {
                "Failed to save scan PDF: ${res.exceptionOrNull()?.message ?: "unknown error"}"
            }
        }
    }

    fun saveScanAsImageToUri(scan: ScanOutputResult, outputUri: Uri) {
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Saving scanned image..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    openOutputStreamTruncated(ctx, outputUri).use { out ->
                        out.write(scan.primaryPngBytes)
                        out.flush()
                    }
                }
            }
            _exportStatus.value = if (res.isSuccess) {
                "Scanned image saved successfully!"
            } else {
                "Failed to save scan image: ${res.exceptionOrNull()?.message ?: "unknown error"}"
            }
        }
    }

    fun shareScanAsPdf(scan: ScanOutputResult) {
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Preparing scanned PDF to share..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val shareDir = prepareShareDir(ctx)
                    val outFile = File(shareDir, "${scan.title}_${System.currentTimeMillis() % 100000}.pdf")
                    FileOutputStream(outFile).use { out ->
                        PdfExportConverter.convertImageBytesToPdf(scan.pageJpegBytes, out)
                    }
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
                    ShareExportPayload(uri = uri, mimeType = "application/pdf", fileName = outFile.name)
                }
            }
            res.onSuccess { payload ->
                _exportStatus.value = null
                _sharePayload.value = payload
            }.onFailure { err ->
                _exportStatus.value = "Share failed: ${err.message ?: "unknown error"}"
            }
        }
    }

    fun shareScanAsImage(scan: ScanOutputResult) {
        val ctx = getApplication<Application>().applicationContext
        _exportStatus.value = "Preparing scanned image to share..."
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val shareDir = prepareShareDir(ctx)
                    val outFile = File(shareDir, "${scan.title}_${System.currentTimeMillis() % 100000}.png")
                    FileOutputStream(outFile).use { out ->
                        out.write(scan.primaryPngBytes)
                    }
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
                    ShareExportPayload(uri = uri, mimeType = "image/png", fileName = outFile.name)
                }
            }
            res.onSuccess { payload ->
                _exportStatus.value = null
                _sharePayload.value = payload
            }.onFailure { err ->
                _exportStatus.value = "Share failed: ${err.message ?: "unknown error"}"
            }
        }
    }

    fun attachScanToCurrentDocument(scan: ScanOutputResult) {
        val loaded = _viewerState.value as? ViewerUiState.Loaded ?: return
        val label = if (scan.isTwoSideIdCard) "ID Card (Front & Back)" else "Scanned Document"

        when (val content = loaded.content) {
            is DocumentContent.Docx -> {
                recordUndoSnapshot(content, bucketKey = null)
                val newBlocks = scan.pageJpegBytes.mapIndexed { idx, bytes ->
                    DocxBlock.Image(
                        bytes = bytes,
                        description = if (scan.pageJpegBytes.size == 1) label else "$label — Page ${idx + 1}",
                    )
                }
                _viewerState.value = loaded.copy(
                    content = DocumentContent.Docx(content.blocks + newBlocks),
                    hasUnsavedEdits = true,
                    canUndo = undoStack.isNotEmpty(),
                    canRedo = redoStack.isNotEmpty(),
                )
                _exportStatus.value = "Scan attached to Word document! Tap Save to keep a copy."
            }

            is DocumentContent.Pptx -> {
                recordUndoSnapshot(content, bucketKey = null)
                var nextIdx = content.slides.size + 1
                val addedSlides = scan.pageJpegBytes.mapIndexed { idx, bytes ->
                    PptxSlide(
                        index = nextIdx++,
                        title = if (scan.pageJpegBytes.size == 1) label else "$label (${idx + 1})",
                        elements = listOf(SlideElement.Image(bytes = bytes)),
                        notes = null,
                    )
                }
                _viewerState.value = loaded.copy(
                    content = DocumentContent.Pptx(content.slides + addedSlides),
                    hasUnsavedEdits = true,
                    canUndo = undoStack.isNotEmpty(),
                    canRedo = redoStack.isNotEmpty(),
                )
                _exportStatus.value = "Scan attached as new slide(s)! Tap Save to keep a copy."
            }

            is DocumentContent.Spreadsheet -> {
                recordUndoSnapshot(content, bucketKey = null)
                val added = scan.pageJpegBytes.mapIndexed { idx, bytes ->
                    AttachedScanImage(
                        bytes = bytes,
                        label = if (scan.pageJpegBytes.size == 1) label else "$label (${idx + 1})",
                    )
                }
                _viewerState.value = loaded.copy(
                    content = content.copy(attachedScans = content.attachedScans + added),
                    hasUnsavedEdits = true,
                    canUndo = undoStack.isNotEmpty(),
                    canRedo = redoStack.isNotEmpty(),
                )
                _exportStatus.value = "Scan attached to spreadsheet! Export to PDF to include scan."
            }

            is DocumentContent.Pdf -> {
                val ctx = getApplication<Application>().applicationContext
                val expectedUri = loaded.item.uriString
                val expectedCachePath = content.cacheFilePath
                _exportStatus.value = "Attaching scan to PDF..."
                viewModelScope.launch {
                    val res = withContext(Dispatchers.IO) {
                        var updatedFile: File? = null
                        runCatching {
                            val pdfCacheDir = File(ctx.cacheDir, "pdf_preview").apply { mkdirs() }
                            val created = File.createTempFile("doc_attached_", ".pdf", pdfCacheDir)
                            updatedFile = created
                            val newPageCount = FileOutputStream(created).use { out ->
                                PdfExportConverter.appendImageBytesToPdf(
                                    existingPdfPath = expectedCachePath,
                                    extraImageBytes = scan.pageJpegBytes,
                                    outputStream = out,
                                )
                            }
                            created.absolutePath to newPageCount
                        }.onFailure {
                            updatedFile?.let { f -> runCatching { f.delete() } }
                        }
                    }
                    res.onSuccess { (newPath, newPageCount) ->
                        val cur = _viewerState.value as? ViewerUiState.Loaded
                        val curPdf = cur?.content as? DocumentContent.Pdf
                        if (cur != null && curPdf != null &&
                            cur.item.uriString == expectedUri &&
                            curPdf.cacheFilePath == expectedCachePath
                        ) {
                            val oldPath = activePdfCachePath
                            activePdfCachePath = newPath
                            _viewerState.value = cur.copy(
                                content = DocumentContent.Pdf(cacheFilePath = newPath, pageCount = newPageCount),
                                hasUnsavedEdits = true,
                            )
                            if (oldPath != null && oldPath != newPath) {
                                // Delete old cache file asynchronously after Compose switches to the new PdfRenderer
                                viewModelScope.launch(Dispatchers.IO) {
                                    kotlinx.coroutines.delay(800L)
                                    runCatching { File(oldPath).delete() }
                                }
                            }
                            _exportStatus.value = "Attached! PDF now has $newPageCount pages. Use Save PDF in Pro Tools."
                        } else {
                            // User switched or closed document while attaching; discard orphaned temp file
                            runCatching { File(newPath).delete() }
                        }
                    }.onFailure { err ->
                        _exportStatus.value = "Could not attach scan to PDF: ${err.message ?: "unknown error"}"
                    }
                }
            }
        }
    }

    private fun prepareShareDir(ctx: android.content.Context): File {
        val dir = File(ctx.cacheDir, "shared_exports").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 15 * 60 * 1000L
        dir.listFiles()?.forEach { f ->
            if (f.lastModified() < cutoff) runCatching { f.delete() }
        }
        return dir
    }

    private fun cleanupActivePdfCache() {
        val path = activePdfCachePath
        activePdfCachePath = null
        if (path != null) {
            runCatching { File(path).delete() }
        }
    }

    override fun onCleared() {
        super.onCleared()
        cleanupActivePdfCache()
    }
}
