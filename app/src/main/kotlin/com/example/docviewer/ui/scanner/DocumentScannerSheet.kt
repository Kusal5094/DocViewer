package com.example.docviewer.ui.scanner

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.docviewer.scanner.DocumentEdgeScanner
import com.example.docviewer.scanner.DocumentQuad
import com.example.docviewer.scanner.NormalizedPoint
import com.example.docviewer.scanner.OcrTextExtractor
import com.example.docviewer.scanner.ScanEnhanceFilter
import com.example.docviewer.scanner.ScanMode
import com.example.docviewer.ui.AppIcons
import com.example.docviewer.ui.LocalAppStrings
import com.example.docviewer.ui.PrintHelper
import com.example.docviewer.ui.viewers.DocumentSpeaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.roundToInt

data class ScanOutputResult(
    val pageJpegBytes: List<ByteArray>,
    val primaryPngBytes: ByteArray,
    val title: String,
    val isTwoSideIdCard: Boolean,
)

private enum class ScannerStage { CAPTURE, CROP, REVIEW }

private const val MAX_BATCH_IMPORT_PAGES = 12

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentScannerDialog(
    attachTargetLabel: String? = null,
    onSaveAsPdf: (ScanOutputResult) -> Unit,
    onSaveAsImage: (ScanOutputResult) -> Unit,
    onShareAsPdf: (ScanOutputResult) -> Unit,
    onShareAsImage: (ScanOutputResult) -> Unit,
    onAttachToDocument: ((ScanOutputResult) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val scope = rememberCoroutineScope()

    // Session state persisted across rotation and low-RAM Camera Activity recreation via cacheDir JPEGs
    val sessionId = rememberSaveable { UUID.randomUUID().toString().take(8) }
    var scanModeName by rememberSaveable { mutableStateOf(ScanMode.DOCUMENT.name) }
    val scanMode = runCatching { ScanMode.valueOf(scanModeName) }.getOrDefault(ScanMode.DOCUMENT)
    var stageName by rememberSaveable { mutableStateOf(ScannerStage.CAPTURE.name) }
    val stage = runCatching { ScannerStage.valueOf(stageName) }.getOrDefault(ScannerStage.CAPTURE)
    var isProcessing by remember { mutableStateOf(false) }
    var processingLabel by remember { mutableStateOf("Processing scan...") }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var extractedOcrText by remember { mutableStateOf<String?>(null) }
    var ocrErrorMessage by remember { mutableStateOf<String?>(null) }

    val ocrSpeaker = remember(context) { DocumentSpeaker(context) }
    val isOcrSpeaking by ocrSpeaker.isSpeaking.collectAsStateWithLifecycle()
    DisposableEffect(ocrSpeaker) {
        onDispose { ocrSpeaker.shutdown() }
    }

    val saveOcrTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { outUri: Uri? ->
        val txt = extractedOcrText
        if (outUri != null && txt != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    val stream = runCatching { context.contentResolver.openOutputStream(outUri, "wt") }.getOrNull()
                        ?: context.contentResolver.openOutputStream(outUri)
                    stream?.use { it.write(txt.toByteArray(Charsets.UTF_8)) } != null
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        if (ok) "Text file saved!" else "Could not save text file.",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    // Raw bitmap currently being cropped (never manually recycled while Compose renders it)
    var pendingRawBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var detectedQuad by remember { mutableStateOf(DocumentQuad.defaultInset()) }
    var selectedFilterName by rememberSaveable { mutableStateOf(ScanEnhanceFilter.MAGIC_ENHANCE.name) }
    val selectedFilter = runCatching { ScanEnhanceFilter.valueOf(selectedFilterName) }
        .getOrDefault(ScanEnhanceFilter.MAGIC_ENHANCE)

    // Non-destructive disk-backed base (unfiltered warped) JPEGs + per-page filter names
    // so users can switch Original / Magic Color / B&W Scan losslessly on Scan Ready!
    var docBasePagePaths by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var docPageFilters by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var reviewPageIndex by rememberSaveable { mutableIntStateOf(0) }
    var idFrontBasePath by rememberSaveable { mutableStateOf<String?>(null) }
    var idBackBasePath by rememberSaveable { mutableStateOf<String?>(null) }
    var idFilterName by rememberSaveable { mutableStateOf(ScanEnhanceFilter.MAGIC_ENHANCE.name) }
    var capturingIdSide by rememberSaveable { mutableIntStateOf(0) }
    var pendingCameraUriStr by rememberSaveable { mutableStateOf<String?>(null) }

    val hasIdPairReady = idFrontBasePath != null && idBackBasePath != null

    // If Activity recreated while in CROP without pendingRawBitmap in memory, fall back safely
    val effectiveStage = if (stage == ScannerStage.CROP && pendingRawBitmap == null) {
        if ((scanMode == ScanMode.DOCUMENT && docBasePagePaths.isNotEmpty()) ||
            (scanMode == ScanMode.ID_CARD_TWO_SIDES && hasIdPairReady)
        ) {
            ScannerStage.REVIEW
        } else {
            ScannerStage.CAPTURE
        }
    } else {
        stage
    }

    val safeReviewIdx = if (docBasePagePaths.isEmpty()) 0 else reviewPageIndex.coerceIn(0, docBasePagePaths.lastIndex)
    val activeDocBasePath = if (effectiveStage == ScannerStage.REVIEW && scanMode == ScanMode.DOCUMENT) {
        docBasePagePaths.getOrNull(safeReviewIdx)
    } else {
        null
    }
    val activeDocFilter = runCatching {
        ScanEnhanceFilter.valueOf(docPageFilters.getOrNull(safeReviewIdx) ?: selectedFilterName)
    }.getOrDefault(ScanEnhanceFilter.MAGIC_ENHANCE)
    val activeIdFilter = runCatching { ScanEnhanceFilter.valueOf(idFilterName) }
        .getOrDefault(ScanEnhanceFilter.MAGIC_ENHANCE)
    val activeReviewFilter = if (scanMode == ScanMode.ID_CARD_TWO_SIDES) activeIdFilter else activeDocFilter

    // Live non-destructive preview on Scan Ready (re-renders smoothly whenever filter/page/rotation changes)
    val previewBitmap by produceState<Bitmap?>(
        initialValue = null,
        effectiveStage,
        scanModeName,
        activeDocBasePath,
        activeDocFilter,
        idFrontBasePath,
        idBackBasePath,
        activeIdFilter,
    ) {
        if (effectiveStage != ScannerStage.REVIEW) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            if (scanMode == ScanMode.ID_CARD_TWO_SIDES) {
                val fPath = idFrontBasePath
                val bPath = idBackBasePath
                if (fPath == null || bPath == null) return@withContext null
                val fBase = decodePreviewBitmap(fPath, maxDim = 1100)
                val bBase = decodePreviewBitmap(bPath, maxDim = 1100)
                if (fBase != null && bBase != null) {
                    var fEnh: Bitmap? = null
                    var bEnh: Bitmap? = null
                    try {
                        fEnh = if (activeIdFilter == ScanEnhanceFilter.ORIGINAL) fBase else DocumentEdgeScanner.applyFilterCopy(fBase, activeIdFilter)
                        bEnh = if (activeIdFilter == ScanEnhanceFilter.ORIGINAL) bBase else DocumentEdgeScanner.applyFilterCopy(bBase, activeIdFilter)
                        DocumentEdgeScanner.composeTwoSideIdCardSheet(fEnh, bEnh)
                    } finally {
                        if (fEnh != null && fEnh !== fBase) fEnh.recycle()
                        if (bEnh != null && bEnh !== bBase) bEnh.recycle()
                        fBase.recycle()
                        bBase.recycle()
                    }
                } else {
                    fBase?.recycle()
                    bBase?.recycle()
                    null
                }
            } else {
                val path = activeDocBasePath ?: return@withContext null
                val base = decodePreviewBitmap(path, maxDim = 1400) ?: return@withContext null
                if (activeDocFilter == ScanEnhanceFilter.ORIGINAL) {
                    base
                } else {
                    try {
                        DocumentEdgeScanner.applyFilterCopy(base, activeDocFilter)
                    } finally {
                        base.recycle()
                    }
                }
            }
        }
    }

    val hasAnyScannedWork = docBasePagePaths.isNotEmpty() || idFrontBasePath != null || idBackBasePath != null

    fun cleanupAndDismiss() {
        val dir = scannerSessionDir(context, sessionId)
        CoroutineScope(Dispatchers.IO).launch { runCatching { dir.deleteRecursively() } }
        onDismiss()
    }

    fun requestBackOrClose() {
        if (isProcessing) return
        if (effectiveStage == ScannerStage.CROP) {
            pendingRawBitmap = null
            stageName = if ((scanMode == ScanMode.DOCUMENT && docBasePagePaths.isNotEmpty()) ||
                (scanMode == ScanMode.ID_CARD_TWO_SIDES && hasIdPairReady)
            ) {
                ScannerStage.REVIEW.name
            } else {
                ScannerStage.CAPTURE.name
            }
        } else if (hasAnyScannedWork) {
            showDiscardConfirm = true
        } else {
            cleanupAndDismiss()
        }
    }

    fun loadCapturedUri(uri: Uri, deleteTempFileAfterDecode: Boolean = false) {
        if (isProcessing) return
        processingLabel = "Detecting document edges..."
        isProcessing = true
        scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    try {
                        runCatching { DocumentEdgeScanner.loadOrientedBitmap(context, uri, maxDim = 2000) }.getOrNull()
                    } finally {
                        if (deleteTempFileAfterDecode) {
                            deleteTempCaptureUri(context, uri)
                        }
                    }
                }
                if (loaded == null) {
                    Toast.makeText(context, "Could not load captured photo.", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val quad = withContext(Dispatchers.Default) {
                    runCatching { DocumentEdgeScanner.detectDocumentQuad(loaded) }
                        .getOrDefault(DocumentQuad.defaultInset())
                }
                pendingRawBitmap = loaded
                detectedQuad = quad
                stageName = ScannerStage.CROP.name
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                Toast.makeText(context, "Could not process photo. Please try again.", Toast.LENGTH_SHORT).show()
            } finally {
                isProcessing = false
            }
        }
    }

    fun batchImportUris(uris: List<Uri>) {
        if (isProcessing || uris.isEmpty()) return
        val limited = uris.take(MAX_BATCH_IMPORT_PAGES)
        processingLabel = "Auto-scanning ${limited.size} photo(s)..."
        isProcessing = true
        val filterName = selectedFilterName
        scope.launch {
            try {
                val sessionDir = scannerSessionDir(context, sessionId)
                val addedPaths = withContext(Dispatchers.Default) {
                    val paths = mutableListOf<String>()
                    for ((i, uri) in limited.withIndex()) {
                        val raw = runCatching {
                            DocumentEdgeScanner.loadOrientedBitmap(context, uri, maxDim = 1800)
                        }.getOrNull() ?: continue
                        try {
                            val quad = runCatching { DocumentEdgeScanner.detectDocumentQuad(raw) }
                                .getOrDefault(DocumentQuad.defaultInset())
                            val croppedBase = DocumentEdgeScanner.warpPerspectiveCrop(
                                source = raw,
                                quad = quad,
                                isIdCard = false,
                                filter = ScanEnhanceFilter.ORIGINAL,
                            )
                            try {
                                val path = writeBitmapToSessionJpeg(
                                    sessionDir,
                                    "base_${System.currentTimeMillis()}_$i.jpg",
                                    croppedBase,
                                    quality = 93,
                                )
                                paths.add(path)
                            } finally {
                                croppedBase.recycle()
                            }
                        } finally {
                            raw.recycle()
                        }
                    }
                    paths
                }
                if (addedPaths.isEmpty()) {
                    Toast.makeText(context, "Could not import selected photos.", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val startIdx = docBasePagePaths.size
                docBasePagePaths = docBasePagePaths + addedPaths
                docPageFilters = docPageFilters + List(addedPaths.size) { filterName }
                reviewPageIndex = startIdx
                stageName = ScannerStage.REVIEW.name
                if (uris.size > MAX_BATCH_IMPORT_PAGES) {
                    Toast.makeText(
                        context,
                        "Imported first $MAX_BATCH_IMPORT_PAGES photos.",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                Toast.makeText(context, "Batch import failed. Please try again.", Toast.LENGTH_SHORT).show()
            } finally {
                isProcessing = false
            }
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success: Boolean ->
        val uriStr = pendingCameraUriStr
        pendingCameraUriStr = null
        if (!uriStr.isNullOrBlank()) {
            val parsed = Uri.parse(uriStr)
            if (success) {
                loadCapturedUri(parsed, deleteTempFileAfterDecode = true)
            } else {
                deleteTempCaptureUri(context, parsed)
            }
        }
    }

    val pickGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri != null) {
            loadCapturedUri(uri)
        }
    }

    val pickMultipleGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents(),
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            if (uris.size == 1) {
                loadCapturedUri(uris.first())
            } else {
                batchImportUris(uris)
            }
        }
    }

    fun launchCamera() {
        if (isProcessing) return
        runCatching {
            val uri = createTempCaptureUri(context)
            pendingCameraUriStr = uri.toString()
            takePictureLauncher.launch(uri)
        }.onFailure {
            Toast.makeText(context, "Camera unavailable on this device. Try Pick from Gallery.", Toast.LENGTH_SHORT).show()
        }
    }

    fun rotateCurrentCropBitmap() {
        val raw = pendingRawBitmap ?: return
        if (isProcessing) return
        processingLabel = "Rotating..."
        isProcessing = true
        val prevQuad = detectedQuad
        scope.launch {
            try {
                val rotated = withContext(Dispatchers.Default) {
                    DocumentEdgeScanner.rotateBitmap90(raw, clockwise = true)
                }
                pendingRawBitmap = rotated
                detectedQuad = prevQuad.rotated90CW()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                Toast.makeText(context, "Could not rotate image.", Toast.LENGTH_SHORT).show()
            } finally {
                isProcessing = false
            }
        }
    }

    fun rotateCurrentReviewPage() {
        if (isProcessing || scanMode != ScanMode.DOCUMENT) return
        val path = docBasePagePaths.getOrNull(safeReviewIdx) ?: return
        processingLabel = "Rotating page..."
        isProcessing = true
        val idx = safeReviewIdx
        scope.launch {
            try {
                val sessionDir = scannerSessionDir(context, sessionId)
                val newPath = withContext(Dispatchers.Default) {
                    val bmp = BitmapFactory.decodeFile(path) ?: return@withContext null
                    val rotated = try {
                        DocumentEdgeScanner.rotateBitmap90(bmp, clockwise = true)
                    } finally {
                        bmp.recycle()
                    }
                    try {
                        writeBitmapToSessionJpeg(
                            sessionDir,
                            "base_${System.currentTimeMillis()}_r.jpg",
                            rotated,
                            quality = 93,
                        )
                    } finally {
                        rotated.recycle()
                    }
                }
                if (newPath != null) {
                    val updated = docBasePagePaths.toMutableList()
                    if (idx in updated.indices) {
                        updated[idx] = newPath
                        docBasePagePaths = updated
                        scope.launch(Dispatchers.IO) { runCatching { File(path).delete() } }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                Toast.makeText(context, "Could not rotate page.", Toast.LENGTH_SHORT).show()
            } finally {
                isProcessing = false
            }
        }
    }

    fun moveCurrentReviewPage(delta: Int) {
        if (isProcessing || scanMode != ScanMode.DOCUMENT) return
        val from = safeReviewIdx
        val to = from + delta
        if (from !in docBasePagePaths.indices || to !in docBasePagePaths.indices) return
        val nextPaths = docBasePagePaths.toMutableList()
        val nextFilters = docPageFilters.toMutableList()
        while (nextFilters.size < nextPaths.size) nextFilters.add(selectedFilterName)
        val tmpP = nextPaths[from]
        nextPaths[from] = nextPaths[to]
        nextPaths[to] = tmpP
        val tmpF = nextFilters[from]
        nextFilters[from] = nextFilters[to]
        nextFilters[to] = tmpF
        docBasePagePaths = nextPaths
        docPageFilters = nextFilters
        reviewPageIndex = to
    }

    fun confirmCrop() {
        if (isProcessing) return
        val raw = pendingRawBitmap ?: return
        processingLabel = "Cropping & enhancing..."
        isProcessing = true
        val isId = scanMode == ScanMode.ID_CARD_TWO_SIDES
        val quad = detectedQuad
        val filterName = selectedFilterName
        val side = capturingIdSide
        val existingFrontPath = idFrontBasePath
        val existingBackPath = idBackBasePath
        scope.launch {
            try {
                val sessionDir = scannerSessionDir(context, sessionId)
                // Always persist the unenhanced warped base image so filters remain 100% reversible
                val savedBasePath = withContext(Dispatchers.Default) {
                    val croppedBase = DocumentEdgeScanner.warpPerspectiveCrop(
                        source = raw,
                        quad = quad,
                        isIdCard = isId,
                        filter = ScanEnhanceFilter.ORIGINAL,
                    )
                    try {
                        val fileName = if (isId) {
                            "id_base_${if (side == 0) "front" else "back"}_${System.currentTimeMillis()}.jpg"
                        } else {
                            "base_${System.currentTimeMillis()}.jpg"
                        }
                        writeBitmapToSessionJpeg(sessionDir, fileName, croppedBase, quality = 93)
                    } finally {
                        croppedBase.recycle()
                    }
                }
                pendingRawBitmap = null

                if (isId) {
                    idFilterName = filterName
                    val nextFront = if (side == 0) savedBasePath else existingFrontPath
                    val nextBack = if (side == 1) savedBasePath else existingBackPath
                    if (side == 0) {
                        idFrontBasePath = savedBasePath
                        capturingIdSide = 1
                    } else {
                        idBackBasePath = savedBasePath
                    }
                    if (nextFront != null && nextBack != null) {
                        stageName = ScannerStage.REVIEW.name
                    } else {
                        capturingIdSide = if (nextFront == null) 0 else 1
                        stageName = ScannerStage.CAPTURE.name
                    }
                } else {
                    val updatedPaths = docBasePagePaths + savedBasePath
                    val updatedFilters = docPageFilters + filterName
                    docBasePagePaths = updatedPaths
                    docPageFilters = updatedFilters
                    reviewPageIndex = updatedPaths.lastIndex
                    stageName = ScannerStage.REVIEW.name
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                Toast.makeText(context, "Could not crop scan. Please try again.", Toast.LENGTH_SHORT).show()
            } finally {
                isProcessing = false
            }
        }
    }

    fun buildAndEmitOutput(
        needPng: Boolean,
        clearSessionAfter: Boolean = true,
        consumer: (ScanOutputResult) -> Unit,
    ) {
        if (isProcessing) return
        processingLabel = "Applying enhancement..."
        isProcessing = true
        val isId = scanMode == ScanMode.ID_CARD_TWO_SIDES
        val selectedDocIdx = reviewPageIndex
        val basePathsSnap = docBasePagePaths
        val filtersSnap = docPageFilters
        val frontSnap = idFrontBasePath
        val backSnap = idBackBasePath
        val idFilterSnap = activeIdFilter
        val fallbackFilterName = selectedFilterName

        scope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    if (isId) {
                        val fPath = frontSnap ?: return@withContext null
                        val bPath = backSnap ?: return@withContext null
                        val fBase = BitmapFactory.decodeFile(fPath) ?: return@withContext null
                        val bBase = BitmapFactory.decodeFile(bPath) ?: run {
                            fBase.recycle()
                            return@withContext null
                        }
                        var fEnh: Bitmap? = null
                        var bEnh: Bitmap? = null
                        var sheet: Bitmap? = null
                        try {
                            fEnh = if (idFilterSnap == ScanEnhanceFilter.ORIGINAL) fBase else DocumentEdgeScanner.applyFilterCopy(fBase, idFilterSnap)
                            bEnh = if (idFilterSnap == ScanEnhanceFilter.ORIGINAL) bBase else DocumentEdgeScanner.applyFilterCopy(bBase, idFilterSnap)
                            sheet = DocumentEdgeScanner.composeTwoSideIdCardSheet(fEnh, bEnh)
                            val jpegBytes = DocumentEdgeScanner.bitmapToJpegBytes(sheet, quality = 92)
                            val pngBytes = if (needPng) DocumentEdgeScanner.bitmapToPngBytes(sheet) else ByteArray(0)
                            ScanOutputResult(
                                pageJpegBytes = listOf(jpegBytes),
                                primaryPngBytes = pngBytes,
                                title = "ID_Card_Front_Back",
                                isTwoSideIdCard = true,
                            )
                        } finally {
                            sheet?.recycle()
                            if (fEnh != null && fEnh !== fBase) fEnh.recycle()
                            if (bEnh != null && bEnh !== bBase) bEnh.recycle()
                            fBase.recycle()
                            bBase.recycle()
                        }
                    } else {
                        val validPairs = basePathsSnap.mapIndexedNotNull { idx, p ->
                            if (File(p).exists()) {
                                val fn = filtersSnap.getOrNull(idx) ?: fallbackFilterName
                                p to runCatching { ScanEnhanceFilter.valueOf(fn) }.getOrDefault(ScanEnhanceFilter.MAGIC_ENHANCE)
                            } else {
                                null
                            }
                        }
                        if (validPairs.isEmpty()) return@withContext null
                        val safeIdx = selectedDocIdx.coerceIn(0, validPairs.lastIndex)
                        val targetPairs = if (needPng) listOf(validPairs[safeIdx]) else validPairs
                        val jpegs = mutableListOf<ByteArray>()
                        var pngBytes = ByteArray(0)
                        for ((p, flt) in targetPairs) {
                            val base = BitmapFactory.decodeFile(p) ?: continue
                            var enh: Bitmap? = null
                            try {
                                enh = if (flt == ScanEnhanceFilter.ORIGINAL) base else DocumentEdgeScanner.applyFilterCopy(base, flt)
                                jpegs.add(DocumentEdgeScanner.bitmapToJpegBytes(enh, quality = 92))
                                if (needPng && pngBytes.isEmpty()) {
                                    pngBytes = DocumentEdgeScanner.bitmapToPngBytes(enh)
                                }
                            } finally {
                                if (enh != null && enh !== base) enh.recycle()
                                base.recycle()
                            }
                        }
                        if (jpegs.isEmpty()) return@withContext null
                        val title = if (validPairs.size > 1) "Scanned_Page_${safeIdx + 1}" else "Scanned_Document"
                        ScanOutputResult(
                            pageJpegBytes = jpegs,
                            primaryPngBytes = pngBytes,
                            title = title,
                            isTwoSideIdCard = false,
                        )
                    }
                }
                if (result != null) {
                    if (clearSessionAfter) {
                        val dir = scannerSessionDir(context, sessionId)
                        withContext(Dispatchers.IO) { runCatching { dir.deleteRecursively() } }
                    }
                    consumer(result)
                } else {
                    Toast.makeText(context, "Scanned image is no longer available. Please rescan.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                Toast.makeText(context, "Could not prepare scanned file. Please try again.", Toast.LENGTH_SHORT).show()
            } finally {
                isProcessing = false
            }
        }
    }

    // Render directly inside the Activity window so Android 15 edge-to-edge insets always deliver accurately.
    BackHandler { requestBackOrClose() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(100f)
            .background(MaterialTheme.colorScheme.background)
            // Swallow stray taps on empty scanner space without stealing child drag gestures
            .pointerInput(Unit) {
                detectTapGestures { }
            },
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(
                            enabled = !isProcessing,
                            onClick = { requestBackOrClose() },
                        ) {
                            Icon(AppIcons.Close, contentDescription = "Close scanner")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = when (effectiveStage) {
                                    ScannerStage.CAPTURE -> strings.scannerTitle
                                    ScannerStage.CROP -> strings.scannerAdjustTitle
                                    ScannerStage.REVIEW -> strings.scannerReadyTitle
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (scanMode == ScanMode.ID_CARD_TWO_SIDES) {
                                    strings.scannerSubtitleId
                                } else {
                                    strings.scannerSubtitleDoc
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    actions = {
                        if (effectiveStage == ScannerStage.CROP && pendingRawBitmap != null) {
                            IconButton(
                                enabled = !isProcessing,
                                onClick = { rotateCurrentCropBitmap() },
                            ) {
                                Icon(AppIcons.RotateRight, contentDescription = "Rotate 90 degrees")
                            }
                            Button(
                                enabled = !isProcessing,
                                onClick = { confirmCrop() },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.padding(end = 8.dp),
                            ) {
                                Text(
                                    text = if (scanMode == ScanMode.ID_CARD_TWO_SIDES && capturingIdSide == 0 && idBackBasePath == null) {
                                        strings.nextBackBtn
                                    } else {
                                        strings.doneBtn
                                    },
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    },
                )
            },
            bottomBar = {
                if (effectiveStage == ScannerStage.CROP && pendingRawBitmap != null) {
                    val rawBmp = pendingRawBitmap!!
                    Surface(
                        tonalElevation = 4.dp,
                        shadowElevation = 6.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .windowInsetsPadding(
                                    WindowInsets.navigationBars
                                        .union(WindowInsets.displayCutout)
                                        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                                )
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                            ) {
                                for (filter in ScanEnhanceFilter.entries) {
                                    FilterChip(
                                        enabled = !isProcessing,
                                        selected = selectedFilter == filter,
                                        onClick = { selectedFilterName = filter.name },
                                        label = { Text(strings.filterLabel(filter)) },
                                    )
                                }
                                TextButton(
                                    enabled = !isProcessing,
                                    onClick = { detectedQuad = DocumentQuad.defaultInset(0.01f) },
                                ) {
                                    Text(strings.fullBtn)
                                }
                                TextButton(
                                    enabled = !isProcessing,
                                    onClick = {
                                        if (isProcessing) return@TextButton
                                        processingLabel = "Detecting edges..."
                                        isProcessing = true
                                        scope.launch {
                                            try {
                                                detectedQuad = withContext(Dispatchers.Default) {
                                                    runCatching { DocumentEdgeScanner.detectDocumentQuad(rawBmp) }
                                                        .getOrDefault(DocumentQuad.defaultInset())
                                                }
                                            } finally {
                                                isProcessing = false
                                            }
                                        }
                                    },
                                ) {
                                    Text(strings.autoBtn)
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                OutlinedButton(
                                    enabled = !isProcessing,
                                    onClick = {
                                        pendingRawBitmap = null
                                        stageName = ScannerStage.CAPTURE.name
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(strings.retakeBtn)
                                }
                                Button(
                                    enabled = !isProcessing,
                                    onClick = { confirmCrop() },
                                    modifier = Modifier.weight(1.5f),
                                ) {
                                    Text(
                                        text = if (scanMode == ScanMode.ID_CARD_TWO_SIDES && capturingIdSide == 0 && idBackBasePath == null) {
                                            strings.cropFrontBackBtn
                                        } else {
                                            strings.cropSaveBtn
                                        },
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                when (effectiveStage) {
                    ScannerStage.CAPTURE -> {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(20.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                for (mode in ScanMode.entries) {
                                    FilterChip(
                                        enabled = !isProcessing,
                                        selected = scanMode == mode,
                                        onClick = {
                                            if (scanMode != mode) {
                                                scanModeName = mode.name
                                                capturingIdSide = 0
                                            }
                                        },
                                        label = {
                                            Text(
                                                text = if (mode == ScanMode.DOCUMENT) strings.modeDocument else strings.modeIdTwoSides,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }

                            if (scanMode == ScanMode.ID_CARD_TWO_SIDES) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(16.dp),
                                    ) {
                                        Text(
                                            text = if (capturingIdSide == 0) {
                                                "Step 1 of 2 — Scan FRONT Side"
                                            } else {
                                                "Step 2 of 2 — Scan BACK Side"
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        Text(
                                            text = "Place your NIC or Driving License flat on a contrasting table. DocViewer detects the 4 corners, flattens perspective, and combines both sides onto one print-ready A4 sheet.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FilterChip(
                                                enabled = !isProcessing,
                                                selected = capturingIdSide == 0,
                                                onClick = { capturingIdSide = 0 },
                                                label = { Text(if (idFrontBasePath != null) "✓ Front Ready" else "1. Front") },
                                            )
                                            FilterChip(
                                                enabled = !isProcessing,
                                                selected = capturingIdSide == 1,
                                                onClick = { capturingIdSide = 1 },
                                                label = { Text(if (idBackBasePath != null) "✓ Back Ready" else "2. Back") },
                                            )
                                        }
                                    }
                                }
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(16.dp),
                                    ) {
                                        Text(
                                            text = if (docBasePagePaths.isEmpty()) {
                                                "Scan Paper Document"
                                            } else {
                                                "Add Page ${docBasePagePaths.size + 1}"
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        Text(
                                            text = "Capture with camera, pick a photo to adjust edges manually, or batch-import up to $MAX_BATCH_IMPORT_PAGES photos into one PDF.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            Button(
                                enabled = !isProcessing,
                                onClick = { launchCamera() },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 16.dp, horizontal = 20.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(AppIcons.Camera, contentDescription = null, modifier = Modifier.size(22.dp))
                                Spacer(modifier = Modifier.size(10.dp))
                                Text(
                                    text = if (scanMode == ScanMode.ID_CARD_TWO_SIDES) {
                                        if (capturingIdSide == 0) strings.captureFrontCamera else strings.captureBackCamera
                                    } else {
                                        strings.captureCamera
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            OutlinedButton(
                                enabled = !isProcessing,
                                onClick = { if (!isProcessing) pickGalleryLauncher.launch("image/*") },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 14.dp, horizontal = 20.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(AppIcons.Image, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.size(10.dp))
                                Text(strings.pickGallery)
                            }

                            if (scanMode == ScanMode.DOCUMENT) {
                                FilledTonalButton(
                                    enabled = !isProcessing,
                                    onClick = { if (!isProcessing) pickMultipleGalleryLauncher.launch("image/*") },
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(vertical = 14.dp, horizontal = 20.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.size(10.dp))
                                    Text(strings.batchImportBtn)
                                }
                            }

                            if (scanMode == ScanMode.DOCUMENT && docBasePagePaths.isNotEmpty()) {
                                TextButton(
                                    enabled = !isProcessing,
                                    onClick = { stageName = ScannerStage.REVIEW.name },
                                ) {
                                    Text("Back to Review (${docBasePagePaths.size} page(s))")
                                }
                            } else if (scanMode == ScanMode.ID_CARD_TWO_SIDES && hasIdPairReady) {
                                TextButton(
                                    enabled = !isProcessing,
                                    onClick = { stageName = ScannerStage.REVIEW.name },
                                ) {
                                    Text("Back to Review (Front & Back Ready)")
                                }
                            }
                        }
                    }

                    ScannerStage.CROP -> {
                        val rawBmp = pendingRawBitmap
                        if (rawBmp != null) {
                            val cropImageBitmap = remember(rawBmp) { rawBmp.asImageBitmap() }
                            val liveColorFilter = remember(selectedFilter) {
                                DocumentEdgeScanner.previewColorMatrixValues(selectedFilter)
                                    ?.let { ColorFilter.colorMatrix(ColorMatrix(it)) }
                            }
                            var activeHandle by remember { mutableIntStateOf(-1) }
                            var loupeOnRight by remember { mutableStateOf(true) }
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = "Drag any corner or edge bar to fine-tune • ${strings.filterLabel(selectedFilter)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                BoxWithConstraints(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFF0F172A)),
                                ) {
                                    val density = LocalDensity.current
                                    val bmpRatio = (rawBmp.width.toFloat() / rawBmp.height.toFloat().coerceAtLeast(1f))
                                        .coerceIn(0.35f, 2.8f)
                                    val boxRatio = (maxWidth.value / maxHeight.value.coerceAtLeast(1f))
                                    val fittedWidth = if (bmpRatio > boxRatio) maxWidth else maxHeight * bmpRatio
                                    val fittedHeight = if (bmpRatio > boxRatio) maxWidth / bmpRatio else maxHeight
                                    val fittedWidthPx = with(density) { fittedWidth.toPx() }
                                    val fittedHeightPx = with(density) { fittedHeight.toPx() }

                                    InteractiveQuadCropCanvas(
                                        imageBitmap = cropImageBitmap,
                                        previewColorFilter = liveColorFilter,
                                        quad = detectedQuad,
                                        activeHandle = activeHandle,
                                        onActiveHandleChange = { idx, startXNormalized ->
                                            if (idx >= 0 && activeHandle < 0) {
                                                loupeOnRight = startXNormalized < 0.5f
                                            }
                                            activeHandle = idx
                                        },
                                        onQuadChange = { detectedQuad = it },
                                        modifier = Modifier
                                            .width(fittedWidth)
                                            .height(fittedHeight),
                                    )

                                    if (activeHandle in 0..7) {
                                        CornerMagnifierLoupe(
                                            imageBitmap = cropImageBitmap,
                                            quad = detectedQuad,
                                            activeHandle = activeHandle,
                                            fittedWidthPx = fittedWidthPx,
                                            fittedHeightPx = fittedHeightPx,
                                            modifier = Modifier
                                                .align(if (loupeOnRight) Alignment.TopEnd else Alignment.TopStart)
                                                .padding(12.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    ScannerStage.REVIEW -> {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                        ) {
                            val bmp = previewBitmap
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                shadowElevation = 3.dp,
                                color = Color.White,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(290.dp)
                                        .padding(6.dp),
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Scanned preview",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        CircularProgressIndicator(modifier = Modifier.size(32.dp))
                                    }
                                    if (scanMode == ScanMode.DOCUMENT && docBasePagePaths.isNotEmpty()) {
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = Color(0xFF0F172A).copy(alpha = 0.80f),
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp),
                                        ) {
                                            Text(
                                                text = "${safeReviewIdx + 1} / ${docBasePagePaths.size}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            // Non-destructive filter switcher + Rotate 90° directly on Scan Ready!
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                            ) {
                                for (filter in ScanEnhanceFilter.entries) {
                                    FilterChip(
                                        enabled = !isProcessing,
                                        selected = activeReviewFilter == filter,
                                        onClick = {
                                            if (scanMode == ScanMode.ID_CARD_TWO_SIDES) {
                                                idFilterName = filter.name
                                            } else if (safeReviewIdx in docBasePagePaths.indices) {
                                                val updated = docPageFilters.toMutableList()
                                                while (updated.size < docBasePagePaths.size) updated.add(selectedFilterName)
                                                updated[safeReviewIdx] = filter.name
                                                docPageFilters = updated
                                            }
                                            selectedFilterName = filter.name
                                        },
                                        label = { Text(strings.filterLabel(filter)) },
                                    )
                                }
                                if (scanMode == ScanMode.DOCUMENT) {
                                    FilledTonalButton(
                                        enabled = !isProcessing,
                                        onClick = { rotateCurrentReviewPage() },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Icon(AppIcons.RotateRight, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Text(" 90°", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }

                            // Multi-page switcher + Reorder (Move Left/Right) + Remove
                            if (scanMode == ScanMode.DOCUMENT && docBasePagePaths.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    if (docBasePagePaths.size > 1) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            TextButton(
                                                enabled = !isProcessing && safeReviewIdx > 0,
                                                onClick = { reviewPageIndex = (safeReviewIdx - 1).coerceAtLeast(0) },
                                                contentPadding = PaddingValues(horizontal = 8.dp),
                                            ) { Text("Prev") }
                                            TextButton(
                                                enabled = !isProcessing && safeReviewIdx < docBasePagePaths.lastIndex,
                                                onClick = { reviewPageIndex = (safeReviewIdx + 1).coerceAtMost(docBasePagePaths.lastIndex) },
                                                contentPadding = PaddingValues(horizontal = 8.dp),
                                            ) { Text("Next") }
                                        }
                                    }
                                    Text(
                                        text = "Page ${safeReviewIdx + 1} / ${docBasePagePaths.size}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (docBasePagePaths.size > 1) {
                                            TextButton(
                                                enabled = !isProcessing && safeReviewIdx > 0,
                                                onClick = { moveCurrentReviewPage(-1) },
                                                contentPadding = PaddingValues(horizontal = 6.dp),
                                            ) { Text("← Move") }
                                            TextButton(
                                                enabled = !isProcessing && safeReviewIdx < docBasePagePaths.lastIndex,
                                                onClick = { moveCurrentReviewPage(1) },
                                                contentPadding = PaddingValues(horizontal = 6.dp),
                                            ) { Text("Move →") }
                                        }
                                        TextButton(
                                            enabled = !isProcessing,
                                            onClick = {
                                                val removedPath = docBasePagePaths[safeReviewIdx]
                                                val nextPaths = docBasePagePaths.toMutableList().apply { removeAt(safeReviewIdx) }
                                                val nextFilters = docPageFilters.toMutableList().apply {
                                                    if (safeReviewIdx in indices) removeAt(safeReviewIdx)
                                                }
                                                docBasePagePaths = nextPaths
                                                docPageFilters = nextFilters
                                                scope.launch(Dispatchers.IO) { runCatching { File(removedPath).delete() } }
                                                if (nextPaths.isEmpty()) {
                                                    reviewPageIndex = 0
                                                    stageName = ScannerStage.CAPTURE.name
                                                } else {
                                                    reviewPageIndex = safeReviewIdx.coerceAtMost(nextPaths.lastIndex)
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp),
                                        ) {
                                            Text(
                                                text = if (docBasePagePaths.size == 1) "Retake" else "Remove",
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = if (scanMode == ScanMode.ID_CARD_TWO_SIDES) {
                                        "Front & Back combined on 1 A4 sheet"
                                    } else {
                                        "${docBasePagePaths.size} scanned page(s) ready"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                )
                                if (scanMode == ScanMode.DOCUMENT) {
                                    FilledTonalButton(
                                        enabled = !isProcessing,
                                        onClick = { stageName = ScannerStage.CAPTURE.name },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Text(" ${strings.addPageBtn}", style = MaterialTheme.typography.labelMedium)
                                    }
                                } else {
                                    TextButton(
                                        enabled = !isProcessing,
                                        onClick = {
                                            capturingIdSide = 0
                                            stageName = ScannerStage.CAPTURE.name
                                        },
                                    ) {
                                        Text(strings.rescanSideBtn)
                                    }
                                }
                            }

                            HorizontalDivider()

                            fun runOfflineOcr() {
                                if (isProcessing) return
                                processingLabel = "Reading text (offline OCR)..."
                                isProcessing = true
                                ocrErrorMessage = null
                                val modeSnap = scanMode
                                val docPathSnap = activeDocBasePath
                                val docFilterSnap = activeDocFilter
                                val idFrontSnap = idFrontBasePath
                                val idBackSnap = idBackBasePath
                                val idFilterSnap = activeIdFilter

                                scope.launch {
                                    var targetBmp: Bitmap? = null
                                    try {
                                        targetBmp = withContext(Dispatchers.Default) {
                                            if (modeSnap == ScanMode.ID_CARD_TWO_SIDES) {
                                                if (idFrontSnap == null || idBackSnap == null) return@withContext null
                                                val fb = decodePreviewBitmap(idFrontSnap, maxDim = 1500)
                                                val bb = decodePreviewBitmap(idBackSnap, maxDim = 1500)
                                                if (fb != null && bb != null) {
                                                    var fe: Bitmap? = null
                                                    var be: Bitmap? = null
                                                    try {
                                                        fe = if (idFilterSnap == ScanEnhanceFilter.ORIGINAL) fb else DocumentEdgeScanner.applyFilterCopy(fb, idFilterSnap)
                                                        be = if (idFilterSnap == ScanEnhanceFilter.ORIGINAL) bb else DocumentEdgeScanner.applyFilterCopy(bb, idFilterSnap)
                                                        DocumentEdgeScanner.composeTwoSideIdCardSheet(fe, be)
                                                    } finally {
                                                        if (fe != null && fe !== fb) fe.recycle()
                                                        if (be != null && be !== bb) be.recycle()
                                                        fb.recycle()
                                                        bb.recycle()
                                                    }
                                                } else {
                                                    fb?.recycle()
                                                    bb?.recycle()
                                                    null
                                                }
                                            } else {
                                                val p = docPathSnap ?: return@withContext null
                                                val base = decodePreviewBitmap(p, maxDim = 1800) ?: return@withContext null
                                                if (docFilterSnap == ScanEnhanceFilter.ORIGINAL) {
                                                    base
                                                } else {
                                                    try {
                                                        DocumentEdgeScanner.applyFilterCopy(base, docFilterSnap)
                                                    } finally {
                                                        base.recycle()
                                                    }
                                                }
                                            }
                                        }
                                        if (targetBmp == null) {
                                            ocrErrorMessage = "No scanned image available to read."
                                            extractedOcrText = ""
                                            return@launch
                                        }
                                        val res = OcrTextExtractor.extractText(context, targetBmp)
                                        res.onSuccess { text ->
                                            ocrErrorMessage = null
                                            extractedOcrText = text
                                        }.onFailure { err ->
                                            ocrErrorMessage = err.localizedMessage?.takeIf { it.isNotBlank() }
                                                ?: err.javaClass.simpleName
                                            extractedOcrText = ""
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (t: Throwable) {
                                        ocrErrorMessage = t.localizedMessage?.takeIf { it.isNotBlank() }
                                            ?: t.javaClass.simpleName
                                        extractedOcrText = ""
                                    } finally {
                                        targetBmp?.recycle()
                                        isProcessing = false
                                    }
                                }
                            }

                            // Card 1: Smart Actions (OCR + Print side-by-side)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(12.dp),
                                ) {
                                    Text(
                                        text = strings.smartToolsTitle,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        FilledTonalButton(
                                            enabled = !isProcessing,
                                            onClick = { runOfflineOcr() },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(AppIcons.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.size(6.dp))
                                            Text(strings.extractTextBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        OutlinedButton(
                                            enabled = !isProcessing,
                                            onClick = {
                                                buildAndEmitOutput(
                                                    needPng = false,
                                                    clearSessionAfter = false,
                                                ) { result ->
                                                    PrintHelper.printScanPages(context, scope, result.pageJpegBytes, result.title)
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(AppIcons.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.size(6.dp))
                                            Text("Print (A4)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }

                            // Card 2: Save & Share
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(12.dp),
                                ) {
                                    Text(
                                        text = strings.exportShareTitle,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (attachTargetLabel != null && onAttachToDocument != null) {
                                        Button(
                                            enabled = !isProcessing,
                                            onClick = { buildAndEmitOutput(needPng = false, consumer = onAttachToDocument) },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(vertical = 12.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Icon(AppIcons.AttachFile, contentDescription = null, modifier = Modifier.size(20.dp))
                                            Spacer(modifier = Modifier.size(8.dp))
                                            Text(
                                                text = attachTargetLabel,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Button(
                                            enabled = !isProcessing,
                                            onClick = { buildAndEmitOutput(needPng = false, consumer = onSaveAsPdf) },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(AppIcons.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.size(6.dp))
                                            Text(strings.savePdfBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        OutlinedButton(
                                            enabled = !isProcessing,
                                            onClick = { buildAndEmitOutput(needPng = true, consumer = onSaveAsImage) },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(AppIcons.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.size(6.dp))
                                            Text(strings.saveImageBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        FilledTonalButton(
                                            enabled = !isProcessing,
                                            onClick = { buildAndEmitOutput(needPng = false, consumer = onShareAsPdf) },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.size(6.dp))
                                            Text(strings.sharePdfBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        FilledTonalButton(
                                            enabled = !isProcessing,
                                            onClick = { buildAndEmitOutput(needPng = true, consumer = onShareAsImage) },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.size(6.dp))
                                            Text(strings.shareImageBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Full-overlay processing indicator
        if (isProcessing) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        }
                    },
            ) {
                Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 4.dp) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(processingLabel, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }

    val ocrResult = extractedOcrText
    if (ocrResult != null) {
        val wordCount = remember(ocrResult) {
            if (ocrResult.isBlank()) 0 else ocrResult.trim().split(Regex("\\s+")).size
        }
        AlertDialog(
            onDismissRequest = {
                ocrSpeaker.stop()
                extractedOcrText = null
                ocrErrorMessage = null
            },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(strings.ocrTitle, fontWeight = FontWeight.Bold)
                    if (ocrResult.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = "$wordCount words • ${ocrResult.length} chars",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val err = ocrErrorMessage
                    if (!err.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(10.dp),
                            ) {
                                Text(
                                    text = "OCR Error: $err",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = strings.ocrNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    OutlinedTextField(
                        value = ocrResult,
                        onValueChange = { extractedOcrText = it },
                        placeholder = { Text(strings.ocrNoText) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 160.dp, max = 300.dp),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        FilledTonalButton(
                            enabled = ocrResult.isNotBlank(),
                            onClick = {
                                if (isOcrSpeaking) ocrSpeaker.stop() else ocrSpeaker.speak(ocrResult)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = if (isOcrSpeaking) AppIcons.StopCircle else AppIcons.VolumeUp,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.size(4.dp))
                            Text(
                                text = if (isOcrSpeaking) strings.stopReadingBtn else strings.readAloudBtn,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        }
                        OutlinedButton(
                            enabled = ocrResult.isNotBlank(),
                            onClick = { saveOcrTxtLauncher.launch("Extracted_Text.txt") },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(strings.saveTxtBtn, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        FilledTonalButton(
                            enabled = ocrResult.isNotBlank(),
                            onClick = {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, ocrResult)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(sendIntent, strings.shareTextBtn))
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(strings.shareTextBtn, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = ocrResult.isNotBlank(),
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Extracted text", ocrResult))
                        Toast.makeText(context, "Text copied!", Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Icon(AppIcons.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(strings.copyTextBtn)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        ocrSpeaker.stop()
                        extractedOcrText = null
                        ocrErrorMessage = null
                    },
                ) {
                    Text(strings.closeBtn)
                }
            },
        )
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text(strings.discardScanTitle) },
            text = { Text(strings.discardScanBody) },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardConfirm = false
                        cleanupAndDismiss()
                    },
                ) {
                    Text(strings.discardBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text(strings.keepScanningBtn)
                }
            },
        )
    }
}

private fun midpoint(a: NormalizedPoint, b: NormalizedPoint): NormalizedPoint =
    NormalizedPoint((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)

private fun handlePoints(q: DocumentQuad): List<NormalizedPoint> = listOf(
    q.topLeft,                               // 0: TL corner
    q.topRight,                              // 1: TR corner
    q.bottomRight,                           // 2: BR corner
    q.bottomLeft,                            // 3: BL corner
    midpoint(q.topLeft, q.topRight),         // 4: TOP edge midpoint
    midpoint(q.topRight, q.bottomRight),     // 5: RIGHT edge midpoint
    midpoint(q.bottomRight, q.bottomLeft),   // 6: BOTTOM edge midpoint
    midpoint(q.bottomLeft, q.topLeft),       // 7: LEFT edge midpoint
)

@Composable
private fun InteractiveQuadCropCanvas(
    imageBitmap: ImageBitmap,
    previewColorFilter: ColorFilter?,
    quad: DocumentQuad,
    activeHandle: Int,
    onActiveHandleChange: (index: Int, startXNormalized: Float) -> Unit,
    onQuadChange: (DocumentQuad) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val hitRadiusPx = with(density) { 52.dp.toPx() }
    var boxSize by remember { mutableStateOf(IntSize(1, 1)) }
    val latestQuad by rememberUpdatedState(quad)
    val latestOnActiveHandleChange by rememberUpdatedState(onActiveHandleChange)
    val latestOnQuadChange by rememberUpdatedState(onQuadChange)

    Box(
        modifier = modifier
            .onSizeChanged { boxSize = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = boxSize.width.coerceAtLeast(1).toFloat()
                    val h = boxSize.height.coerceAtLeast(1).toFloat()
                    val q0 = latestQuad
                    val normHandles = handlePoints(q0)
                    val pxHandles = normHandles.map { Offset(it.x * w, it.y * h) }

                    var nearest = -1
                    var minDist = hitRadiusPx
                    pxHandles.forEachIndexed { idx, pt ->
                        val d = hypot(pt.x - down.position.x, pt.y - down.position.y)
                        if (d < minDist) {
                            minDist = d
                            nearest = idx
                        }
                    }
                    if (nearest < 0) return@awaitEachGesture

                    val pointerId = down.id
                    val grabOffset = down.position - pxHandles[nearest]
                    down.consume()
                    latestOnActiveHandleChange(nearest, normHandles[nearest].x)

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            if (change.positionChange() != Offset.Zero) {
                                change.consume()
                                val targetPx = change.position - grabOffset
                                val tx = (targetPx.x / w).coerceIn(0.005f, 0.995f)
                                val ty = (targetPx.y / h).coerceIn(0.005f, 0.995f)
                                val cur = latestQuad

                                val next: DocumentQuad = if (nearest in 0..3) {
                                    fun withCorner(nx: Float, ny: Float): DocumentQuad = when (nearest) {
                                        0 -> cur.copy(
                                            topLeft = NormalizedPoint(
                                                nx.coerceIn(0.005f, cur.topRight.x - 0.08f),
                                                ny.coerceIn(0.005f, cur.bottomLeft.y - 0.08f),
                                            )
                                        )
                                        1 -> cur.copy(
                                            topRight = NormalizedPoint(
                                                nx.coerceIn(cur.topLeft.x + 0.08f, 0.995f),
                                                ny.coerceIn(0.005f, cur.bottomRight.y - 0.08f),
                                            )
                                        )
                                        2 -> cur.copy(
                                            bottomRight = NormalizedPoint(
                                                nx.coerceIn(cur.bottomLeft.x + 0.08f, 0.995f),
                                                ny.coerceIn(cur.topRight.y + 0.08f, 0.995f),
                                            )
                                        )
                                        else -> cur.copy(
                                            bottomLeft = NormalizedPoint(
                                                nx.coerceIn(0.005f, cur.bottomRight.x - 0.08f),
                                                ny.coerceIn(cur.topLeft.y + 0.08f, 0.995f),
                                            )
                                        )
                                    }
                                    val curPt = when (nearest) {
                                        0 -> cur.topLeft
                                        1 -> cur.topRight
                                        2 -> cur.bottomRight
                                        else -> cur.bottomLeft
                                    }
                                    val fullTry = withCorner(tx, ty)
                                    when {
                                        fullTry.isStrictlyConvex() -> fullTry
                                        withCorner(tx, curPt.y).isStrictlyConvex() -> withCorner(tx, curPt.y)
                                        withCorner(curPt.x, ty).isStrictlyConvex() -> withCorner(curPt.x, ty)
                                        else -> cur
                                    }
                                } else {
                                    // Edge-midpoint handles slide both endpoints together perpendicular to the edge
                                    val curMid = normHandles[nearest]
                                    val dy = ty - curMid.y
                                    val dx = tx - curMid.x
                                    val candidate = when (nearest) {
                                        4 -> { // TOP edge
                                            val maxDy = minOf(cur.bottomLeft.y - cur.topLeft.y, cur.bottomRight.y - cur.topRight.y) - 0.08f
                                            val minDy = maxOf(0.005f - cur.topLeft.y, 0.005f - cur.topRight.y)
                                            val clampedDy = dy.coerceIn(minDy, maxDy.coerceAtLeast(minDy))
                                            cur.copy(
                                                topLeft = NormalizedPoint(cur.topLeft.x, (cur.topLeft.y + clampedDy).coerceIn(0.005f, 0.995f)),
                                                topRight = NormalizedPoint(cur.topRight.x, (cur.topRight.y + clampedDy).coerceIn(0.005f, 0.995f)),
                                            )
                                        }
                                        5 -> { // RIGHT edge
                                            val minDx = maxOf(cur.topLeft.x - cur.topRight.x, cur.bottomLeft.x - cur.bottomRight.x) + 0.08f
                                            val maxDx = minOf(0.995f - cur.topRight.x, 0.995f - cur.bottomRight.x)
                                            val clampedDx = dx.coerceIn(minDx.coerceAtMost(maxDx), maxDx)
                                            cur.copy(
                                                topRight = NormalizedPoint((cur.topRight.x + clampedDx).coerceIn(0.005f, 0.995f), cur.topRight.y),
                                                bottomRight = NormalizedPoint((cur.bottomRight.x + clampedDx).coerceIn(0.005f, 0.995f), cur.bottomRight.y),
                                            )
                                        }
                                        6 -> { // BOTTOM edge
                                            val minDy = maxOf(cur.topLeft.y - cur.bottomLeft.y, cur.topRight.y - cur.bottomRight.y) + 0.08f
                                            val maxDy = minOf(0.995f - cur.bottomLeft.y, 0.995f - cur.bottomRight.y)
                                            val clampedDy = dy.coerceIn(minDy.coerceAtMost(maxDy), maxDy)
                                            cur.copy(
                                                bottomLeft = NormalizedPoint(cur.bottomLeft.x, (cur.bottomLeft.y + clampedDy).coerceIn(0.005f, 0.995f)),
                                                bottomRight = NormalizedPoint(cur.bottomRight.x, (cur.bottomRight.y + clampedDy).coerceIn(0.005f, 0.995f)),
                                            )
                                        }
                                        else -> { // LEFT edge (7)
                                            val maxDx = minOf(cur.topRight.x - cur.topLeft.x, cur.bottomRight.x - cur.bottomLeft.x) - 0.08f
                                            val minDx = maxOf(0.005f - cur.topLeft.x, 0.005f - cur.bottomLeft.x)
                                            val clampedDx = dx.coerceIn(minDx, maxDx.coerceAtLeast(minDx))
                                            cur.copy(
                                                topLeft = NormalizedPoint((cur.topLeft.x + clampedDx).coerceIn(0.005f, 0.995f), cur.topLeft.y),
                                                bottomLeft = NormalizedPoint((cur.bottomLeft.x + clampedDx).coerceIn(0.005f, 0.995f), cur.bottomLeft.y),
                                            )
                                        }
                                    }
                                    if (candidate.isStrictlyConvex()) candidate else cur
                                }
                                if (next != cur) {
                                    latestOnQuadChange(next)
                                }
                            }
                        }
                    } finally {
                        latestOnActiveHandleChange(-1, 0.5f)
                    }
                }
            },
    ) {
        Image(
            bitmap = imageBitmap,
            contentDescription = "Captured photo for edge crop",
            contentScale = ContentScale.FillBounds,
            colorFilter = previewColorFilter,
            modifier = Modifier.fillMaxSize(),
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val tl = Offset(quad.topLeft.x * w, quad.topLeft.y * h)
            val tr = Offset(quad.topRight.x * w, quad.topRight.y * h)
            val br = Offset(quad.bottomRight.x * w, quad.bottomRight.y * h)
            val bl = Offset(quad.bottomLeft.x * w, quad.bottomLeft.y * h)

            val quadPath = Path().apply {
                moveTo(tl.x, tl.y)
                lineTo(tr.x, tr.y)
                lineTo(br.x, br.y)
                lineTo(bl.x, bl.y)
                close()
            }
            drawPath(path = quadPath, color = Color(0xFF38BDF8).copy(alpha = 0.14f))
            drawPath(path = quadPath, color = Color(0xFF0EA5E9), style = Stroke(width = 2.2.dp.toPx()))

            // Edge midpoint pill bars (indices 4=TOP, 5=RIGHT, 6=BOTTOM, 7=LEFT)
            val barHalfLen = 14.dp.toPx()
            val edgePairs = listOf(tl to tr, tr to br, br to bl, bl to tl)
            edgePairs.forEachIndexed { eIdx, (a, b) ->
                val handleIdx = 4 + eIdx
                val selected = handleIdx == activeHandle
                val mid = Offset((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
                val edgeLen = hypot(b.x - a.x, b.y - a.y).coerceAtLeast(1f)
                val ux = (b.x - a.x) / edgeLen
                val uy = (b.y - a.y) / edgeLen
                val p1 = Offset(mid.x - ux * barHalfLen, mid.y - uy * barHalfLen)
                val p2 = Offset(mid.x + ux * barHalfLen, mid.y + uy * barHalfLen)
                drawLine(Color.White, p1, p2, strokeWidth = (if (selected) 9.dp else 7.dp).toPx(), cap = StrokeCap.Round)
                drawLine(
                    if (selected) Color(0xFFF59E0B) else Color(0xFF0284C7),
                    p1,
                    p2,
                    strokeWidth = (if (selected) 5.5.dp else 4.dp).toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // Corner circles (indices 0=TL, 1=TR, 2=BR, 3=BL)
            val outerSelectedR = 13.dp.toPx()
            val outerIdleR = 9.5.dp.toPx()
            val innerSelectedR = 9.5.dp.toPx()
            val innerIdleR = 6.5.dp.toPx()
            val crossArm = 5.dp.toPx()
            val crossStroke = 1.6.dp.toPx()

            for ((idx, pt) in listOf(tl, tr, br, bl).withIndex()) {
                val isSelected = idx == activeHandle
                drawCircle(
                    color = Color.White,
                    radius = if (isSelected) outerSelectedR else outerIdleR,
                    center = pt,
                )
                drawCircle(
                    color = if (isSelected) Color(0xFFF59E0B) else Color(0xFF0284C7),
                    radius = if (isSelected) innerSelectedR else innerIdleR,
                    center = pt,
                )
                if (isSelected) {
                    drawLine(Color.White, Offset(pt.x - crossArm, pt.y), Offset(pt.x + crossArm, pt.y), strokeWidth = crossStroke)
                    drawLine(Color.White, Offset(pt.x, pt.y - crossArm), Offset(pt.x, pt.y + crossArm), strokeWidth = crossStroke)
                }
            }
        }
    }
}

@Composable
private fun CornerMagnifierLoupe(
    imageBitmap: ImageBitmap,
    quad: DocumentQuad,
    activeHandle: Int,
    fittedWidthPx: Float,
    fittedHeightPx: Float,
    modifier: Modifier = Modifier,
) {
    val zoomFactor = 2.8f
    val labels = listOf("TL", "TR", "BR", "BL", "TOP", "RIGHT", "BOT", "LEFT")
    val handles = handlePoints(quad)
    val corners = listOf(quad.topLeft, quad.topRight, quad.bottomRight, quad.bottomLeft)
    val pt = handles[activeHandle]
    val label = labels[activeHandle]

    val neighborLines: List<NormalizedPoint> = if (activeHandle in 0..3) {
        listOf(corners[(activeHandle + 3) % 4], corners[(activeHandle + 1) % 4])
    } else {
        val eIdx = activeHandle - 4
        listOf(corners[eIdx], corners[(eIdx + 1) % 4])
    }

    Box(
        modifier = modifier
            .size(124.dp)
            .shadow(elevation = 10.dp, shape = CircleShape)
            .clip(CircleShape)
            .background(Color(0xFF0F172A))
            .border(width = 3.dp, color = Color.White, shape = CircleShape)
            .padding(3.dp)
            .clip(CircleShape)
            .border(width = 1.5.dp, color = Color(0xFFF59E0B), shape = CircleShape),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val d = size.minDimension
            val r = d / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val bmpW = imageBitmap.width.toFloat().coerceAtLeast(1f)
            val bmpH = imageBitmap.height.toFloat().coerceAtLeast(1f)
            val screenW = fittedWidthPx.coerceAtLeast(1f)
            val screenH = fittedHeightPx.coerceAtLeast(1f)

            val bmpPxPerScreenPxX = bmpW / screenW
            val bmpPxPerScreenPxY = bmpH / screenH
            val halfSrcSpanX = (r / zoomFactor) * bmpPxPerScreenPxX
            val halfSrcSpanY = (r / zoomFactor) * bmpPxPerScreenPxY

            val cx = pt.x * bmpW
            val cy = pt.y * bmpH
            val idealLeft = cx - halfSrcSpanX
            val idealTop = cy - halfSrcSpanY
            val idealRight = cx + halfSrcSpanX
            val idealBottom = cy + halfSrcSpanY

            val srcLeft = idealLeft.coerceIn(0f, bmpW)
            val srcTop = idealTop.coerceIn(0f, bmpH)
            val srcRight = idealRight.coerceIn(0f, bmpW)
            val srcBottom = idealBottom.coerceIn(0f, bmpH)

            val scaleToLoupeX = size.width / (2f * halfSrcSpanX)
            val scaleToLoupeY = size.height / (2f * halfSrcSpanY)

            val circlePath = Path().apply {
                addOval(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
            }
            clipPath(circlePath) {
                drawRect(color = Color(0xFF0F172A))
                if (srcRight > srcLeft && srcBottom > srcTop) {
                    val dstLeft = (srcLeft - idealLeft) * scaleToLoupeX
                    val dstTop = (srcTop - idealTop) * scaleToLoupeY
                    val dstW = (srcRight - srcLeft) * scaleToLoupeX
                    val dstH = (srcBottom - srcTop) * scaleToLoupeY
                    drawImage(
                        image = imageBitmap,
                        srcOffset = IntOffset(srcLeft.roundToInt(), srcTop.roundToInt()),
                        srcSize = IntSize(
                            (srcRight - srcLeft).roundToInt().coerceAtLeast(1),
                            (srcBottom - srcTop).roundToInt().coerceAtLeast(1),
                        ),
                        dstOffset = IntOffset(dstLeft.roundToInt(), dstTop.roundToInt()),
                        dstSize = IntSize(
                            dstW.roundToInt().coerceAtLeast(1),
                            dstH.roundToInt().coerceAtLeast(1),
                        ),
                        filterQuality = FilterQuality.Medium,
                    )
                }

                fun toLoupe(np: NormalizedPoint): Offset = Offset(
                    x = center.x + (np.x * bmpW - cx) * scaleToLoupeX,
                    y = center.y + (np.y * bmpH - cy) * scaleToLoupeY,
                )
                val edgeStroke = 2.2.dp.toPx()
                for (nPt in neighborLines) {
                    drawLine(Color(0xFF0F172A).copy(alpha = 0.55f), center, toLoupe(nPt), strokeWidth = edgeStroke + 2.dp.toPx())
                    drawLine(Color(0xFF38BDF8), center, toLoupe(nPt), strokeWidth = edgeStroke)
                }

                val arm = 12.dp.toPx()
                val gap = 4.dp.toPx()
                val outlineStroke = 3.2.dp.toPx()
                val innerStroke = 1.6.dp.toPx()
                val shadowColor = Color.Black.copy(alpha = 0.7f)
                drawLine(shadowColor, Offset(center.x - arm, center.y), Offset(center.x - gap, center.y), strokeWidth = outlineStroke)
                drawLine(shadowColor, Offset(center.x + gap, center.y), Offset(center.x + arm, center.y), strokeWidth = outlineStroke)
                drawLine(shadowColor, Offset(center.x, center.y - arm), Offset(center.x, center.y - gap), strokeWidth = outlineStroke)
                drawLine(shadowColor, Offset(center.x, center.y + gap), Offset(center.x, center.y + arm), strokeWidth = outlineStroke)

                drawLine(Color.White, Offset(center.x - arm, center.y), Offset(center.x - gap, center.y), strokeWidth = innerStroke)
                drawLine(Color.White, Offset(center.x + gap, center.y), Offset(center.x + arm, center.y), strokeWidth = innerStroke)
                drawLine(Color.White, Offset(center.x, center.y - arm), Offset(center.x, center.y - gap), strokeWidth = innerStroke)
                drawLine(Color.White, Offset(center.x, center.y + gap), Offset(center.x, center.y + arm), strokeWidth = innerStroke)

                drawCircle(color = Color(0xFFF59E0B), radius = 3.2.dp.toPx(), center = center)
                drawCircle(color = Color.White, radius = 1.4.dp.toPx(), center = center)
            }
        }

        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color(0xFF0F172A).copy(alpha = 0.85f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp),
        ) {
            Text(
                text = "$label • 2.8×",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

private fun scannerSessionDir(context: Context, sessionId: String): File =
    File(File(context.cacheDir, "scanner_session"), sessionId).apply { mkdirs() }

private fun writeBitmapToSessionJpeg(dir: File, fileName: String, bitmap: Bitmap, quality: Int = 92): String {
    dir.mkdirs()
    val outFile = File(dir, fileName)
    FileOutputStream(outFile).use { fos ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, fos)
        fos.flush()
    }
    return outFile.absolutePath
}

private fun decodePreviewBitmap(path: String, maxDim: Int = 1400): Bitmap? {
    val file = File(path)
    if (!file.exists()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while ((bounds.outWidth / sample) > maxDim || (bounds.outHeight / sample) > maxDim) {
        sample *= 2
    }
    return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
}

private fun createTempCaptureUri(context: Context): Uri {
    val dir = File(context.cacheDir, "scanner_captures").apply { mkdirs() }
    val cutoff = System.currentTimeMillis() - 10 * 60 * 1000L
    dir.listFiles()?.forEach { f ->
        if (f.lastModified() < cutoff) runCatching { f.delete() }
    }
    val file = File.createTempFile("scan_", ".jpg", dir)
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

private fun deleteTempCaptureUri(context: Context, uri: Uri) {
    val name = uri.lastPathSegment?.substringAfterLast('/') ?: return
    if (!name.startsWith("scan_") || !name.endsWith(".jpg")) return
    val file = File(File(context.cacheDir, "scanner_captures"), name)
    runCatching { file.delete() }
}
