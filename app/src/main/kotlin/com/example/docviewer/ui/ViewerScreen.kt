package com.example.docviewer.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.docviewer.converter.PdfPageEditSpec
import com.example.docviewer.converter.SignaturePayload
import com.example.docviewer.converter.TextAnnotationPayload
import com.example.docviewer.data.ReadingSettings
import com.example.docviewer.data.ReadingTheme
import com.example.docviewer.model.DocumentBookmark
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.DocumentItem
import com.example.docviewer.model.DocumentType
import com.example.docviewer.model.DocxBlock
import com.example.docviewer.model.SlideElement
import com.example.docviewer.ui.scanner.DocumentScannerDialog
import com.example.docviewer.ui.scanner.ScanOutputResult
import com.example.docviewer.ui.viewers.DocumentSpeaker
import com.example.docviewer.ui.viewers.DocxViewer
import com.example.docviewer.ui.viewers.JumpTarget
import com.example.docviewer.ui.viewers.PdfPageOrganizerDialog
import com.example.docviewer.ui.viewers.PdfSignatureDialog
import com.example.docviewer.ui.viewers.PdfTextAnnotationDialog
import com.example.docviewer.ui.viewers.PdfViewer
import com.example.docviewer.ui.viewers.PptxViewer
import com.example.docviewer.ui.viewers.XlsxViewer
import kotlinx.coroutines.delay
import java.util.Locale

private val StarGoldColor = Color(0xFFF59E0B)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(
    state: ViewerUiState,
    readingSettings: ReadingSettings,
    exportStatus: String?,
    onClearExportStatus: () -> Unit,
    onSetReadingTheme: (ReadingTheme) -> Unit,
    onSetDefaultTextScale: (Float) -> Unit,
    onSetRelaxedLineSpacing: (Boolean) -> Unit,
    onSetKeepScreenOn: (Boolean) -> Unit,
    onSavePosition: (uriString: String, primaryIndex: Int, secondaryIndex: Int, label: String) -> Unit,
    onDismissResumeOffer: () -> Unit,
    onToggleBookmark: (uriString: String, primaryIndex: Int, secondaryIndex: Int, label: String) -> Unit,
    onRemoveBookmark: (uriString: String, bookmarkId: String) -> Unit,
    onToggleStar: (uriString: String) -> Unit,
    onUpdateDocxParagraph: (blockIndex: Int, newText: String) -> Unit,
    onAddDocxBlock: (headingLevel: Int, isBullet: Boolean) -> Int,
    onDeleteDocxBlock: (blockIndex: Int) -> Unit,
    onUpdateDocxTableCell: (blockIndex: Int, rowIndex: Int, colIndex: Int, newText: String) -> Unit,
    onAddDocxTableRow: (blockIndex: Int) -> Unit,
    onUpdateSpreadsheetCell: (sheetIndex: Int, rowNumber: Int, colIndex: Int, newValue: String) -> Unit,
    onAddSpreadsheetRow: (sheetIndex: Int) -> Int,
    onUpdatePptxSlide: (slideIndex: Int, title: String, bodyLines: List<String>, notes: String) -> Unit,
    onUpdatePptxTableCell: (slideIndex: Int, elementIndex: Int, rowIndex: Int, colIndex: Int, newText: String) -> Unit,
    onAddPptxTableRow: (slideIndex: Int, elementIndex: Int) -> Unit,
    onAddPptxSlide: () -> Int,
    onUndoEdit: () -> Unit,
    onRedoEdit: () -> Unit,
    onExportToUri: (ExportAction, Uri, Int, Int, Int, Int, SignaturePayload?) -> Unit,
    onShareExport: (ExportAction, Int, Int, Int, Int, SignaturePayload?) -> Unit,
    onOrganizePdfToUri: (List<PdfPageEditSpec>, Uri) -> Unit,
    onShareOrganizedPdf: (List<PdfPageEditSpec>) -> Unit,
    onAnnotatePdfToUri: (TextAnnotationPayload, Uri) -> Unit,
    onShareAnnotatedPdf: (TextAnnotationPayload) -> Unit,
    onSaveScanAsPdf: (ScanOutputResult, Uri) -> Unit,
    onSaveScanAsImage: (ScanOutputResult, Uri) -> Unit,
    onShareScanAsPdf: (ScanOutputResult) -> Unit,
    onShareScanAsImage: (ScanOutputResult) -> Unit,
    onAttachScanToDocument: (ScanOutputResult) -> Unit,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val printScope = rememberCoroutineScope()
    val item: DocumentItem? = when (state) {
        is ViewerUiState.Loading -> state.item
        is ViewerUiState.Loaded -> state.item
        is ViewerUiState.Error -> state.item
        ViewerUiState.Idle -> null
    }
    val loadedState = state as? ViewerUiState.Loaded

    var searchExpanded by rememberSaveable(item?.uriString) { mutableStateOf(false) }
    var searchQuery by rememberSaveable(item?.uriString) { mutableStateOf("") }
    var pdfZoom by rememberSaveable(item?.uriString) { mutableFloatStateOf(1f) }
    // PPTX opens at crisp 100% Fit-to-Screen by default; DOCX/Excel inherit saved reading zoom
    val initialScale = if (item?.type == DocumentType.PPTX) 1f else readingSettings.defaultTextScale.coerceAtLeast(0.85f)
    var textScale by rememberSaveable(item?.uriString) { mutableFloatStateOf(initialScale) }
    var fullscreen by rememberSaveable(item?.uriString) { mutableStateOf(false) }
    var isEditing by rememberSaveable(item?.uriString) { mutableStateOf(loadedState?.startInEditMode == true) }
    var showDisplaySheet by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showProToolsSheet by remember { mutableStateOf(false) }
    var showPdfSplitDialog by remember { mutableStateOf(false) }
    var showPdfSignDialog by remember { mutableStateOf(false) }
    var showPdfOrganizeDialog by remember { mutableStateOf(false) }
    var showPdfTextDialog by remember { mutableStateOf(false) }
    var pendingOrganizeSpecs by remember { mutableStateOf<List<PdfPageEditSpec>?>(null) }
    var pendingTextAnnotation by remember { mutableStateOf<TextAnnotationPayload?>(null) }
    var showScannerDialog by rememberSaveable(item?.uriString) { mutableStateOf(false) }
    var pendingScanToSave by remember { mutableStateOf<ScanOutputResult?>(null) }
    var pendingScanSaveAsImage by remember { mutableStateOf(false) }
    var pendingExportAction by remember { mutableStateOf<ExportAction?>(null) }
    var pendingShareAfterSplit by remember { mutableStateOf(false) }
    var pendingPdfRange by remember { mutableStateOf(1 to 1) }
    var pendingSignature by remember { mutableStateOf<SignaturePayload?>(null) }
    var showInfoDialog by rememberSaveable(item?.uriString) { mutableStateOf(false) }
    var activeSlideIndex by rememberSaveable(item?.uriString) { mutableIntStateOf(0) }

    LaunchedEffect(loadedState?.startInEditMode, item?.uriString) {
        if (loadedState?.startInEditMode == true) {
            isEditing = true
        }
    }

    LaunchedEffect(isEditing) {
        if (isEditing) {
            searchExpanded = false
            searchQuery = ""
        }
    }

    LaunchedEffect(exportStatus) {
        if (!exportStatus.isNullOrBlank()) {
            Toast.makeText(context, exportStatus, Toast.LENGTH_SHORT).show()
            onClearExportStatus()
        }
    }

    // Track current reading position & programmatic jump commands (for Resume & Bookmarks)
    var currentPrimary by remember(item?.uriString) { mutableIntStateOf(0) }
    var currentSecondary by remember(item?.uriString) { mutableIntStateOf(0) }
    var currentLabel by remember(item?.uriString) { mutableStateOf("") }
    var jumpSeq by remember(item?.uriString) { mutableIntStateOf(0) }
    var jumpTarget by remember(item?.uriString) { mutableStateOf<JumpTarget?>(null) }

    val createScanFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { outUri: Uri? ->
        val scan = pendingScanToSave
        val asImg = pendingScanSaveAsImage
        pendingScanToSave = null
        if (outUri != null && scan != null) {
            if (asImg) onSaveScanAsImage(scan, outUri) else onSaveScanAsPdf(scan, outUri)
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { outputUri: Uri? ->
        val action = pendingExportAction
        val sig = pendingSignature
        pendingExportAction = null
        pendingSignature = null
        if (outputUri != null && action != null) {
            onExportToUri(
                action,
                outputUri,
                currentSecondary,
                pendingPdfRange.first,
                pendingPdfRange.second,
                currentPrimary,
                sig,
            )
        }
    }

    val organizePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { outUri: Uri? ->
        val specs = pendingOrganizeSpecs
        pendingOrganizeSpecs = null
        if (outUri != null && !specs.isNullOrEmpty()) {
            onOrganizePdfToUri(specs, outUri)
        }
    }

    val annotatePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { outUri: Uri? ->
        val ann = pendingTextAnnotation
        pendingTextAnnotation = null
        if (outUri != null && ann != null) {
            onAnnotatePdfToUri(ann, outUri)
        }
    }

    fun startExportFlow(action: ExportAction) {
        val baseName = (item?.displayName ?: "Document").substringBeforeLast('.')
        if (action == ExportAction.PDF_ORGANIZE_PAGES) {
            showProToolsSheet = false
            showPdfOrganizeDialog = true
            return
        }
        if (action == ExportAction.PDF_ADD_TEXT) {
            showProToolsSheet = false
            showPdfTextDialog = true
            return
        }
        if (action == ExportAction.PDF_SPLIT_RANGE) {
            pendingShareAfterSplit = false
            showProToolsSheet = false
            showPdfSplitDialog = true
            return
        }
        if (action == ExportAction.PDF_SIGN_PAGE) {
            showProToolsSheet = false
            showPdfSignDialog = true
            return
        }
        pendingExportAction = action
        showProToolsSheet = false
        createDocumentLauncher.launch("${baseName}_exported.${action.extension}")
    }

    fun startShareFlow(action: ExportAction) {
        if (action == ExportAction.PDF_ORGANIZE_PAGES) {
            showProToolsSheet = false
            showPdfOrganizeDialog = true
            return
        }
        if (action == ExportAction.PDF_ADD_TEXT) {
            showProToolsSheet = false
            showPdfTextDialog = true
            return
        }
        if (action == ExportAction.PDF_SPLIT_RANGE) {
            pendingShareAfterSplit = true
            showProToolsSheet = false
            showPdfSplitDialog = true
            return
        }
        if (action == ExportAction.PDF_SIGN_PAGE) {
            showProToolsSheet = false
            showPdfSignDialog = true
            return
        }
        showProToolsSheet = false
        onShareExport(
            action,
            currentSecondary,
            pendingPdfRange.first,
            pendingPdfRange.second,
            currentPrimary,
            null,
        )
    }

    val speaker = remember(context) { DocumentSpeaker(context) }
    val isSpeaking by speaker.isSpeaking.collectAsStateWithLifecycle()

    DisposableEffect(speaker) {
        onDispose { speaker.shutdown() }
    }

    // Keep screen awake while reading if enabled
    DisposableEffect(readingSettings.keepScreenOn) {
        val window = context.findActivity()?.window
        if (readingSettings.keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Debounce saving reading position ONLY once any resume prompt has been answered
    val canAutoSavePosition = loadedState != null && loadedState.resumeOffer == null && currentLabel.isNotBlank()
    var showUnsavedExitDialog by remember { mutableStateOf(false) }

    LaunchedEffect(loadedState?.item?.uriString, currentPrimary, currentSecondary, currentLabel, canAutoSavePosition) {
        if (canAutoSavePosition) {
            val uriStr = loadedState.item.uriString
            delay(450L)
            onSavePosition(uriStr, currentPrimary, currentSecondary, currentLabel)
        }
    }

    fun closeViewerImmediately() {
        if (canAutoSavePosition) {
            onSavePosition(loadedState.item.uriString, currentPrimary, currentSecondary, currentLabel)
        }
        speaker.stop()
        onClose()
    }

    fun closeViewer() {
        if (loadedState?.hasUnsavedEdits == true) {
            showUnsavedExitDialog = true
        } else {
            closeViewerImmediately()
        }
    }

    fun startSaveCurrentFormat() {
        val loaded = loadedState ?: return
        val action = when (loaded.content) {
            is DocumentContent.Docx -> ExportAction.SAVE_DOCX
            is DocumentContent.Pptx -> ExportAction.SAVE_PPTX
            is DocumentContent.Spreadsheet -> {
                if (loaded.item.type == DocumentType.XLS) ExportAction.SHEET_TO_XLS else ExportAction.SHEET_TO_XLSX
            }
            is DocumentContent.Pdf -> ExportAction.SAVE_PDF
        }
        startExportFlow(action)
    }

    BackHandler {
        when {
            fullscreen -> fullscreen = false
            isEditing -> isEditing = false
            else -> closeViewer()
        }
    }

    val supportsTextSearch = item?.type in setOf(
        DocumentType.DOCX,
        DocumentType.XLSX,
        DocumentType.XLS,
        DocumentType.PPTX,
    )
    val isPdf = item?.type == DocumentType.PDF
    val isPptx = item?.type == DocumentType.PPTX
    val supportsReadAloud = loadedState != null && loadedState.content !is DocumentContent.Pdf

    val currentScale = if (isPdf) pdfZoom else textScale
    val minScale = if (isPdf || isPptx) 0.75f else 0.7f
    val maxScale = if (isPdf || isPptx) 3.5f else 2.5f

    LaunchedEffect(textScale, isPptx) {
        if (!isPptx) {
            delay(350L)
            onSetDefaultTextScale(textScale.coerceIn(0.85f, 2.5f))
        }
    }

    fun updateScale(newScale: Float) {
        val clamped = newScale.coerceIn(minScale, maxScale)
        if (isPdf) {
            pdfZoom = clamped
        } else {
            textScale = clamped
        }
    }

    fun triggerJump(primaryIndex: Int, secondaryIndex: Int = 0) {
        jumpSeq += 1
        jumpTarget = JumpTarget(primaryIndex = primaryIndex, secondaryIndex = secondaryIndex, seq = jumpSeq)
    }

    fun triggerReadAloud() {
        if (isSpeaking) {
            speaker.stop()
            return
        }
        val loaded = loadedState ?: return
        val spokenText = extractSpeakableText(loaded.content, activeSlideIndex, currentSecondary)
        if (spokenText.isBlank()) {
            Toast.makeText(context, "No readable text found on this page.", Toast.LENGTH_SHORT).show()
        } else {
            speaker.speak(spokenText)
        }
    }

    val isCurrentSpotBookmarked = loadedState?.bookmarks?.any {
        it.primaryIndex == currentPrimary && it.secondaryIndex == currentSecondary
    } == true

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (fullscreen) readingSettings.theme.background else MaterialTheme.colorScheme.background,
        topBar = {
            if (!fullscreen) {
                Column {
                    TopAppBar(
                        navigationIcon = {
                            IconButton(onClick = { closeViewer() }) {
                                Icon(AppIcons.ArrowBack, contentDescription = "Back")
                            }
                        },
                        title = {
                            Column {
                                Text(
                                    text = item?.displayName ?: "Document",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (item != null) {
                                    Text(
                                        text = item.type.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (androidx.compose.foundation.isSystemInDarkTheme()) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            item.type.accentColor
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        },
                        actions = {
                            if (loadedState != null) {
                                if (isEditing) {
                                    IconButton(
                                        enabled = loadedState.canUndo,
                                        onClick = onUndoEdit,
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.Undo,
                                            contentDescription = "Undo edit",
                                        )
                                    }
                                    IconButton(
                                        enabled = loadedState.canRedo,
                                        onClick = onRedoEdit,
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.Redo,
                                            contentDescription = "Redo edit",
                                        )
                                    }
                                }
                                if (supportsTextSearch && !isEditing) {
                                    IconButton(
                                        onClick = {
                                            searchExpanded = !searchExpanded
                                            if (!searchExpanded) searchQuery = ""
                                        },
                                    ) {
                                        Icon(
                                            imageVector = if (searchExpanded) AppIcons.Close else AppIcons.Search,
                                            contentDescription = if (searchExpanded) "Close search" else "Search",
                                        )
                                    }
                                }
                                IconButton(onClick = { showProToolsSheet = true }) {
                                    Icon(
                                        imageVector = if (isPdf) AppIcons.SwapHoriz else AppIcons.Edit,
                                        contentDescription = if (isPdf) "PDF Tools and Convert" else "Edit and Convert",
                                        tint = if (loadedState.hasUnsavedEdits) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                }
                                if (!isEditing) {
                                    IconButton(onClick = { showBookmarksSheet = true }) {
                                        Icon(
                                            imageVector = if (isCurrentSpotBookmarked) AppIcons.Bookmark else AppIcons.BookmarkBorder,
                                            contentDescription = "Bookmarks and star",
                                            tint = if (isCurrentSpotBookmarked || loadedState.bookmarks.isNotEmpty()) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                        )
                                    }
                                    IconButton(onClick = { showDisplaySheet = true }) {
                                        Icon(
                                            imageVector = AppIcons.TextFormat,
                                            contentDescription = "Zoom and reading settings",
                                        )
                                    }
                                    IconButton(onClick = { fullscreen = true }) {
                                        Icon(
                                            imageVector = AppIcons.Fullscreen,
                                            contentDescription = "Fullscreen reading mode",
                                        )
                                    }
                                }
                            }
                        },
                    )

                    if (searchExpanded && supportsTextSearch) {
                        Surface(tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search text in document...") },
                                singleLine = true,
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(AppIcons.Close, contentDescription = "Clear search")
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            when (state) {
                ViewerUiState.Idle -> Unit
                is ViewerUiState.Loading -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Opening ${state.item.displayName}...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                is ViewerUiState.Error -> {
                    ErrorContent(
                        item = state.item,
                        message = state.message,
                        onRetry = onRetry,
                        onOpenExternally = { openExternally(context, state.item) },
                    )
                }
                is ViewerUiState.Loaded -> {
                    when (val content = state.content) {
                        is DocumentContent.Pdf -> PdfViewer(
                            content = content,
                            zoomScale = pdfZoom,
                            readingTheme = readingSettings.theme,
                            jumpTarget = jumpTarget,
                            onZoomChange = { pdfZoom = it.coerceIn(0.75f, 3.5f) },
                            onPositionChanged = { p, s, lbl ->
                                currentPrimary = p
                                currentSecondary = s
                                currentLabel = lbl
                            },
                        )
                        is DocumentContent.Docx -> DocxViewer(
                            content = content,
                            searchQuery = searchQuery,
                            fontScale = textScale,
                            readingTheme = readingSettings.theme,
                            relaxedLineSpacing = readingSettings.relaxedLineSpacing,
                            isEditing = isEditing,
                            jumpTarget = jumpTarget,
                            onScaleChange = { updateScale(it) },
                            onUpdateParagraph = onUpdateDocxParagraph,
                            onAddBlock = onAddDocxBlock,
                            onDeleteBlock = onDeleteDocxBlock,
                            onUpdateTableCell = onUpdateDocxTableCell,
                            onAddTableRow = onAddDocxTableRow,
                            onSaveEdits = { startSaveCurrentFormat() },
                            onDoneEditing = { isEditing = false },
                            onPositionChanged = { p, s, lbl ->
                                currentPrimary = p
                                currentSecondary = s
                                currentLabel = lbl
                            },
                        )
                        is DocumentContent.Spreadsheet -> XlsxViewer(
                            documentKey = state.item.uriString,
                            content = content,
                            searchQuery = searchQuery,
                            fontScale = textScale,
                            readingTheme = readingSettings.theme,
                            isEditing = isEditing,
                            jumpTarget = jumpTarget,
                            onScaleChange = { updateScale(it) },
                            onSpeakText = { text -> speaker.speak(text) },
                            onCellValueChanged = onUpdateSpreadsheetCell,
                            onAddRow = onAddSpreadsheetRow,
                            onSaveEdits = { startSaveCurrentFormat() },
                            onDoneEditing = { isEditing = false },
                            onEnterEditMode = { isEditing = true },
                            onPositionChanged = { p, s, lbl ->
                                currentPrimary = p
                                currentSecondary = s
                                currentLabel = lbl
                            },
                        )
                        is DocumentContent.Pptx -> PptxViewer(
                            content = content,
                            searchQuery = searchQuery,
                            fontScale = textScale,
                            readingTheme = readingSettings.theme,
                            relaxedLineSpacing = readingSettings.relaxedLineSpacing,
                            isEditing = isEditing,
                            jumpTarget = jumpTarget,
                            onScaleChange = { updateScale(it) },
                            onUpdateSlide = onUpdatePptxSlide,
                            onUpdateTableCell = onUpdatePptxTableCell,
                            onAddTableRow = onAddPptxTableRow,
                            onAddSlide = onAddPptxSlide,
                            onSaveEdits = { startSaveCurrentFormat() },
                            onDoneEditing = { isEditing = false },
                            onActiveSlideIndexChanged = { activeSlideIndex = it },
                            onPositionChanged = { p, s, lbl ->
                                currentPrimary = p
                                currentSecondary = s
                                currentLabel = lbl
                            },
                        )
                    }
                }
            }

            // Floating stop-TTS pill (visible even outside fullscreen when speaking)
            if (isSpeaking && !fullscreen) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(20.dp),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .clickable { speaker.stop() },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = AppIcons.StopCircle,
                            contentDescription = "Stop reading aloud",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Stop Audio",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            // Floating exit-fullscreen controls (Scaffold innerPadding already applies status bar inset)
            if (fullscreen) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                ) {
                    if (isSpeaking) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = CircleShape,
                            shadowElevation = 4.dp,
                        ) {
                            IconButton(onClick = { speaker.stop() }) {
                                Icon(
                                    imageVector = AppIcons.StopCircle,
                                    contentDescription = "Stop reading aloud",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.82f),
                        shape = CircleShape,
                        shadowElevation = 4.dp,
                    ) {
                        IconButton(onClick = { fullscreen = false }) {
                            Icon(
                                imageVector = AppIcons.FullscreenExit,
                                contentDescription = "Exit fullscreen",
                                tint = MaterialTheme.colorScheme.inverseOnSurface,
                            )
                        }
                    }
                }
            }
        }
    }

    // Resume Reading prompt when reopening a document with a saved position
    val resumeOffer = loadedState?.resumeOffer
    if (resumeOffer != null) {
        AlertDialog(
            onDismissRequest = onDismissResumeOffer,
            icon = { Icon(AppIcons.Bookmark, contentDescription = null) },
            title = { Text("Continue where you left off?") },
            text = {
                Text(
                    text = "You were last at ${resumeOffer.label}. Would you like to jump there now?",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        triggerJump(resumeOffer.primaryIndex, resumeOffer.secondaryIndex)
                        onDismissResumeOffer()
                    },
                ) {
                    Text("Go There")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissResumeOffer) {
                    Text("Stay at Start")
                }
            },
        )
    }

    // Bookmarks & Starred Document sheet
    if (showBookmarksSheet && loadedState != null) {
        BookmarksAndStarSheet(
            item = loadedState.item,
            bookmarks = loadedState.bookmarks,
            currentLabel = currentLabel.ifBlank { "Current Position" },
            isCurrentSpotBookmarked = isCurrentSpotBookmarked,
            onToggleCurrentBookmark = {
                val label = currentLabel.ifBlank { "Saved Spot" }
                onToggleBookmark(loadedState.item.uriString, currentPrimary, currentSecondary, label)
            },
            onJumpToBookmark = { bm ->
                showBookmarksSheet = false
                triggerJump(bm.primaryIndex, bm.secondaryIndex)
            },
            onRemoveBookmark = { bmId ->
                onRemoveBookmark(loadedState.item.uriString, bmId)
            },
            onToggleStar = { onToggleStar(loadedState.item.uriString) },
            onDismiss = { showBookmarksSheet = false },
        )
    }

    if (showDisplaySheet && loadedState != null) {
        DisplayAccessibilitySheet(
            isPdf = isPdf,
            currentScale = currentScale,
            minScale = minScale,
            maxScale = maxScale,
            readingSettings = readingSettings,
            isSpeaking = isSpeaking,
            supportsReadAloud = supportsReadAloud,
            supportsLineSpacing = loadedState.content is DocumentContent.Docx || loadedState.content is DocumentContent.Pptx,
            onScaleChange = { updateScale(it) },
            onSelectTheme = onSetReadingTheme,
            onToggleLineSpacing = onSetRelaxedLineSpacing,
            onToggleKeepScreenOn = onSetKeepScreenOn,
            onToggleReadAloud = { triggerReadAloud() },
            onShowInfo = {
                showDisplaySheet = false
                showInfoDialog = true
            },
            onOpenExternally = {
                showDisplaySheet = false
                openExternally(context, loadedState.item)
            },
            onDismiss = { showDisplaySheet = false },
        )
    }

    if (showInfoDialog && loadedState != null) {
        DocumentInfoDialog(
            item = loadedState.item,
            content = loadedState.content,
            onDismiss = { showInfoDialog = false },
        )
    }

    if (showProToolsSheet && loadedState != null) {
        ProToolsBottomSheet(
            content = loadedState.content,
            docType = loadedState.item.type,
            hasUnsavedEdits = loadedState.hasUnsavedEdits,
            onSelectExport = { action -> startExportFlow(action) },
            onShareExport = { action -> startShareFlow(action) },
            onOpenScannerToAttach = {
                showProToolsSheet = false
                showScannerDialog = true
            },
            onPrintDocument = {
                showProToolsSheet = false
                val jobName = (loadedState.item.displayName).substringBeforeLast('.').ifBlank { "DocViewer_Document" }
                PrintHelper.printDocumentContent(context, printScope, loadedState.content, jobName)
            },
            onOpenEditor = {
                showProToolsSheet = false
                isEditing = true
            },
            onAddNewRowOrSlide = {
                showProToolsSheet = false
                isEditing = true
                when (loadedState.content) {
                    is DocumentContent.Docx -> {
                        val idx = onAddDocxBlock(0, false)
                        if (idx >= 0) triggerJump(idx, 0)
                    }
                    is DocumentContent.Pptx -> {
                        val idx = onAddPptxSlide()
                        if (idx >= 0) triggerJump(idx, 0)
                    }
                    else -> Unit
                }
            },
            onDismiss = { showProToolsSheet = false },
        )
    }

    if (showUnsavedExitDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedExitDialog = false },
            title = { Text("Unsaved Changes") },
            text = {
                Text("You have unsaved edits in this document. Save a copy before closing, or discard your changes?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUnsavedExitDialog = false
                        startSaveCurrentFormat()
                    },
                ) {
                    Text("Save Copy")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showUnsavedExitDialog = false }) {
                        Text("Keep Editing")
                    }
                    TextButton(
                        onClick = {
                            showUnsavedExitDialog = false
                            closeViewerImmediately()
                        },
                    ) {
                        Text("Discard")
                    }
                }
            },
        )
    }

    if (showPdfSplitDialog && loadedState?.content is DocumentContent.Pdf) {
        PdfSplitRangeDialog(
            pageCount = loadedState.content.pageCount,
            currentPage = currentPrimary + 1,
            isShareFlow = pendingShareAfterSplit,
            onConfirmRange = { startPage, endPage ->
                pendingPdfRange = startPage to endPage
                if (pendingShareAfterSplit) {
                    pendingShareAfterSplit = false
                    onShareExport(
                        ExportAction.PDF_SPLIT_RANGE,
                        currentSecondary,
                        startPage,
                        endPage,
                        currentPrimary,
                        null,
                    )
                } else {
                    pendingExportAction = ExportAction.PDF_SPLIT_RANGE
                    val baseName = (item?.displayName ?: "Document").substringBeforeLast('.')
                    createDocumentLauncher.launch("${baseName}_p${startPage}-${endPage}.pdf")
                }
            },
            onDismiss = { showPdfSplitDialog = false },
        )
    }

    if (showPdfOrganizeDialog && loadedState?.content is DocumentContent.Pdf) {
        PdfPageOrganizerDialog(
            cacheFilePath = loadedState.content.cacheFilePath,
            pageCount = loadedState.content.pageCount,
            onConfirmSave = { specs ->
                showPdfOrganizeDialog = false
                pendingOrganizeSpecs = specs
                val baseName = (item?.displayName ?: "Document").substringBeforeLast('.')
                organizePdfLauncher.launch("${baseName}_organized.pdf")
            },
            onConfirmShare = { specs ->
                showPdfOrganizeDialog = false
                onShareOrganizedPdf(specs)
            },
            onDismiss = { showPdfOrganizeDialog = false },
        )
    }

    if (showPdfTextDialog && loadedState?.content is DocumentContent.Pdf) {
        PdfTextAnnotationDialog(
            pageCount = loadedState.content.pageCount,
            currentPage1Based = currentPrimary + 1,
            onConfirmSave = { payload ->
                showPdfTextDialog = false
                pendingTextAnnotation = payload
                val baseName = (item?.displayName ?: "Document").substringBeforeLast('.')
                annotatePdfLauncher.launch("${baseName}_stamped.pdf")
            },
            onConfirmShare = { payload ->
                showPdfTextDialog = false
                onShareAnnotatedPdf(payload)
            },
            onDismiss = { showPdfTextDialog = false },
        )
    }

    if (showPdfSignDialog && loadedState?.content is DocumentContent.Pdf) {
        PdfSignatureDialog(
            pageCount = loadedState.content.pageCount,
            currentPage1Based = currentPrimary + 1,
            onConfirmSave = { payload ->
                showPdfSignDialog = false
                pendingSignature = payload
                pendingExportAction = ExportAction.PDF_SIGN_PAGE
                val baseName = (item?.displayName ?: "Document").substringBeforeLast('.')
                createDocumentLauncher.launch("${baseName}_signed.pdf")
            },
            onConfirmShare = { payload ->
                showPdfSignDialog = false
                onShareExport(
                    ExportAction.PDF_SIGN_PAGE,
                    currentSecondary,
                    1,
                    1,
                    currentPrimary,
                    payload,
                )
            },
            onDismiss = { showPdfSignDialog = false },
        )
    }

    if (showScannerDialog && loadedState != null) {
        val targetLabel = when (loadedState.content) {
            is DocumentContent.Pdf -> "Attach Scan as New PDF Page"
            is DocumentContent.Docx -> "Attach Scan to Word Document"
            is DocumentContent.Pptx -> "Attach Scan as New Slide"
            is DocumentContent.Spreadsheet -> "Attach Scan to Spreadsheet"
        }
        DocumentScannerDialog(
            attachTargetLabel = targetLabel,
            onSaveAsPdf = { result ->
                showScannerDialog = false
                pendingScanToSave = result
                pendingScanSaveAsImage = false
                createScanFileLauncher.launch("${result.title}.pdf")
            },
            onSaveAsImage = { result ->
                showScannerDialog = false
                pendingScanToSave = result
                pendingScanSaveAsImage = true
                createScanFileLauncher.launch("${result.title}.png")
            },
            onShareAsPdf = { result ->
                showScannerDialog = false
                onShareScanAsPdf(result)
            },
            onShareAsImage = { result ->
                showScannerDialog = false
                onShareScanAsImage(result)
            },
            onAttachToDocument = { result ->
                showScannerDialog = false
                onAttachScanToDocument(result)
            },
            onDismiss = { showScannerDialog = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookmarksAndStarSheet(
    item: DocumentItem,
    bookmarks: List<DocumentBookmark>,
    currentLabel: String,
    isCurrentSpotBookmarked: Boolean,
    onToggleCurrentBookmark: () -> Unit,
    onJumpToBookmark: (DocumentBookmark) -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onToggleStar: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "Bookmarks & Favorites",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            // Star / Pin entire document on Home Screen
            OutlinedCard(
                onClick = onToggleStar,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Icon(
                        imageVector = if (item.isStarred) AppIcons.Star else AppIcons.StarOutline,
                        contentDescription = null,
                        tint = if (item.isStarred) StarGoldColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (item.isStarred) "Starred Document" else "Star this Document",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (item.isStarred) {
                                "Pinned at the top of your Home screen"
                            } else {
                                "Pin this file to Starred on your Home screen"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Add / Remove bookmark for the current page / slide / row / section
            Button(
                onClick = onToggleCurrentBookmark,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = if (isCurrentSpotBookmarked) AppIcons.Bookmark else AppIcons.BookmarkBorder,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = if (isCurrentSpotBookmarked) {
                        "Remove Bookmark ($currentLabel)"
                    } else {
                        "Bookmark $currentLabel"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            HorizontalDivider()

            Text(
                text = "Saved Bookmarks (${bookmarks.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            if (bookmarks.isEmpty()) {
                Text(
                    text = "No bookmarks saved in this document yet. Tap the button above to bookmark your current spot.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (bm in bookmarks) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onJumpToBookmark(bm) },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            ) {
                                Icon(
                                    imageVector = AppIcons.Bookmark,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = bm.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { onRemoveBookmark(bm.id) }) {
                                    Icon(
                                        imageVector = AppIcons.Close,
                                        contentDescription = "Delete bookmark",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DisplayAccessibilitySheet(
    isPdf: Boolean,
    currentScale: Float,
    minScale: Float,
    maxScale: Float,
    readingSettings: ReadingSettings,
    isSpeaking: Boolean,
    supportsReadAloud: Boolean,
    supportsLineSpacing: Boolean,
    onScaleChange: (Float) -> Unit,
    onSelectTheme: (ReadingTheme) -> Unit,
    onToggleLineSpacing: (Boolean) -> Unit,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    onToggleReadAloud: () -> Unit,
    onShowInfo: () -> Unit,
    onOpenExternally: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "Display & Reading Comfort",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            // Zoom / Text size slider + quick large-print presets
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (isPdf) "Page Zoom (also pinch with 2 fingers)" else "Document Zoom (also pinch with 2 fingers)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    )
                    Text(
                        text = "${(currentScale * 100).toInt()}%",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                Slider(
                    value = currentScale.coerceIn(minScale, maxScale),
                    onValueChange = onScaleChange,
                    valueRange = minScale..maxScale,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val presets = listOf(1.0f to "100%", 1.3f to "130%", 1.7f to "170%", 2.2f to "220%")
                    for ((scaleVal, label) in presets) {
                        val selected = kotlin.math.abs(currentScale - scaleVal) < 0.06f
                        FilterChip(
                            selected = selected,
                            onClick = { onScaleChange(scaleVal) },
                            label = {
                                Text(
                                    text = label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            HorizontalDivider()

            // Eye-comfort Reading Themes (Light / Sepia / Dark / High Contrast)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isPdf) "Reading Theme (Dark & High Contrast invert PDF)" else "Reading Theme",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    for (theme in ReadingTheme.entries) {
                        val selected = readingSettings.theme == theme
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(theme.surface)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else theme.border,
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { onSelectTheme(theme) },
                                )
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                        ) {
                            Text(
                                text = "Aa",
                                fontWeight = FontWeight.Bold,
                                color = theme.text,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = if (theme == ReadingTheme.HIGH_CONTRAST) "Contrast" else theme.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            if (supportsLineSpacing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Relaxed Line Spacing", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            text = "Adds extra space between lines for easier reading",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = readingSettings.relaxedLineSpacing,
                        onCheckedChange = onToggleLineSpacing,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Keep Screen Awake", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(
                        text = "Prevents screen from dimming while you read",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = readingSettings.keepScreenOn,
                    onCheckedChange = onToggleKeepScreenOn,
                )
            }

            if (supportsReadAloud) {
                Button(
                    onClick = onToggleReadAloud,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = if (isSpeaking) AppIcons.StopCircle else AppIcons.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(if (isSpeaking) "Stop Reading Aloud" else "Read Document Aloud")
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(
                    onClick = onShowInfo,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(AppIcons.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("File Info")
                }
                OutlinedButton(
                    onClick = onOpenExternally,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(AppIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Other App")
                }
            }
        }
    }
}

private fun extractSpeakableText(
    content: DocumentContent,
    activeSlideIndex: Int,
    activeSheetIndex: Int = 0,
): String {
    return when (content) {
        is DocumentContent.Pdf -> ""
        is DocumentContent.Docx -> {
            content.blocks.mapNotNull { block ->
                when (block) {
                    is DocxBlock.Paragraph -> block.plainText.takeIf { it.isNotBlank() }
                    is DocxBlock.Table -> block.rows.joinToString(". ") { row ->
                        row.filter { it.isNotBlank() }.joinToString(", ")
                    }.takeIf { it.isNotBlank() }
                    is DocxBlock.Image -> null
                }
            }.joinToString(". ").take(12_000)
        }
        is DocumentContent.Pptx -> {
            val slide = content.slides.getOrNull(activeSlideIndex) ?: return ""
            buildList {
                slide.title?.takeIf { it.isNotBlank() }?.let { add(it) }
                for (el in slide.elements) {
                    when (el) {
                        is SlideElement.TextBlock -> el.paragraphs.forEach { p ->
                            if (p.plainText.isNotBlank()) add(p.plainText)
                        }
                        is SlideElement.Table -> el.rows.forEach { r ->
                            val line = r.filter { it.isNotBlank() }.joinToString(", ")
                            if (line.isNotBlank()) add(line)
                        }
                        is SlideElement.Image -> Unit
                    }
                }
                slide.notes?.takeIf { it.isNotBlank() }?.let { add("Speaker notes: $it") }
            }.joinToString(". ")
        }
        is DocumentContent.Spreadsheet -> {
            val sheet = content.sheets.getOrNull(activeSheetIndex) ?: content.sheets.firstOrNull() ?: return ""
            val previewRows = sheet.rows.take(30).mapNotNull { row ->
                val line = row.cells.filter { it.isNotBlank() }.joinToString(", ")
                if (line.isNotBlank()) "Row ${row.rowNumber}: $line" else null
            }
            if (previewRows.isEmpty()) "" else "Sheet ${sheet.name}. ${previewRows.joinToString(". ")}"
        }
    }
}

@Composable
private fun DocumentInfoDialog(
    item: DocumentItem,
    content: DocumentContent,
    onDismiss: () -> Unit,
) {
    val details = buildList {
        add("File" to item.displayName)
        add("Format" to item.type.label)
        if (item.sizeBytes >= 0) {
            add("Size" to formatBytes(item.sizeBytes))
        }
        when (content) {
            is DocumentContent.Pdf -> add("Pages" to "${content.pageCount}")
            is DocumentContent.Docx -> add("Elements" to "${content.blocks.size} blocks")
            is DocumentContent.Spreadsheet -> {
                val totalRows = content.sheets.sumOf { it.totalRowCount }
                add("Worksheets" to "${content.sheets.size} ($totalRows total rows)")
            }
            is DocumentContent.Pptx -> add("Slides" to "${content.slides.size}")
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Document Details") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                for ((k, v) in details) {
                    Column {
                        Text(
                            text = k,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = v,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun ErrorContent(
    item: DocumentItem,
    message: String,
    onRetry: () -> Unit,
    onOpenExternally: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
    ) {
        Icon(
            imageVector = AppIcons.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(56.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Couldn't open ${item.displayName}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onRetry) {
                Icon(AppIcons.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Retry")
            }
            OutlinedButton(onClick = onOpenExternally) {
                Icon(AppIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Other App")
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.getDefault(), "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.getDefault(), "%.2f MB", mb)
}

private fun openExternally(context: Context, item: DocumentItem) {
    if (item.uriString.startsWith("draft://")) {
        Toast.makeText(context, "Save this new document first before opening in another app.", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        val rawUri = Uri.parse(item.uriString)
        if (!com.example.docviewer.parser.DocumentLoader.isSafeExternalUri(context, rawUri)) {
            Toast.makeText(context, "Cannot share internal application files.", Toast.LENGTH_SHORT).show()
            return
        }
        if (rawUri.scheme.equals("file", ignoreCase = true)) {
            Toast.makeText(context, "Open this file from your device's Files app to share externally.", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(rawUri, item.type.primaryMimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open with"))
    }.onFailure {
        Toast.makeText(context, "No external app found to open this file.", Toast.LENGTH_SHORT).show()
    }
}
