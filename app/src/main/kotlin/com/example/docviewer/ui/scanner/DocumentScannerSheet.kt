package com.example.docviewer.ui.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.example.docviewer.scanner.DocumentEdgeScanner
import com.example.docviewer.scanner.DocumentQuad
import com.example.docviewer.scanner.NormalizedPoint
import com.example.docviewer.scanner.ScanEnhanceFilter
import com.example.docviewer.scanner.ScanMode
import com.example.docviewer.ui.AppIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.hypot

data class ScanOutputResult(
    val pageJpegBytes: List<ByteArray>,
    val primaryPngBytes: ByteArray,
    val title: String,
    val isTwoSideIdCard: Boolean,
)

private enum class ScannerStage { CAPTURE, CROP, REVIEW }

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
    val scope = rememberCoroutineScope()

    // Session state persisted across rotation and low-RAM Camera Activity recreation via cacheDir JPEGs
    val sessionId = rememberSaveable { UUID.randomUUID().toString().take(8) }
    var scanModeName by rememberSaveable { mutableStateOf(ScanMode.DOCUMENT.name) }
    val scanMode = runCatching { ScanMode.valueOf(scanModeName) }.getOrDefault(ScanMode.DOCUMENT)
    var stageName by rememberSaveable { mutableStateOf(ScannerStage.CAPTURE.name) }
    val stage = runCatching { ScannerStage.valueOf(stageName) }.getOrDefault(ScannerStage.CAPTURE)
    var isProcessing by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    // Raw bitmap currently being cropped (never manually recycled while Compose renders it)
    var pendingRawBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var detectedQuad by remember { mutableStateOf(DocumentQuad.defaultInset()) }
    var selectedFilterName by rememberSaveable { mutableStateOf(ScanEnhanceFilter.MAGIC_ENHANCE.name) }
    val selectedFilter = runCatching { ScanEnhanceFilter.valueOf(selectedFilterName) }
        .getOrDefault(ScanEnhanceFilter.MAGIC_ENHANCE)

    // Disk-backed cropped page file paths (survive low-RAM Camera kill & avoid holding 15x13MB raw bitmaps in RAM)
    var docPagePaths by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var reviewPageIndex by rememberSaveable { mutableIntStateOf(0) }
    var idFrontPath by rememberSaveable { mutableStateOf<String?>(null) }
    var idBackPath by rememberSaveable { mutableStateOf<String?>(null) }
    var composedIdPath by rememberSaveable { mutableStateOf<String?>(null) }
    var capturingIdSide by rememberSaveable { mutableIntStateOf(0) }
    var pendingCameraUriStr by rememberSaveable { mutableStateOf<String?>(null) }

    // If Activity recreated while in CROP without pendingRawBitmap in memory, fall back safely to REVIEW or CAPTURE
    val effectiveStage = if (stage == ScannerStage.CROP && pendingRawBitmap == null) {
        if ((scanMode == ScanMode.DOCUMENT && docPagePaths.isNotEmpty()) ||
            (scanMode == ScanMode.ID_CARD_TWO_SIDES && composedIdPath != null)
        ) {
            ScannerStage.REVIEW
        } else {
            ScannerStage.CAPTURE
        }
    } else {
        stage
    }

    val safeReviewIdx = if (docPagePaths.isEmpty()) 0 else reviewPageIndex.coerceIn(0, docPagePaths.lastIndex)
    val activePreviewPath = if (effectiveStage == ScannerStage.REVIEW) {
        if (scanMode == ScanMode.ID_CARD_TWO_SIDES) composedIdPath else docPagePaths.getOrNull(safeReviewIdx)
    } else {
        null
    }
    val previewBitmap by produceState<Bitmap?>(initialValue = null, key1 = activePreviewPath) {
        value = if (activePreviewPath != null) {
            withContext(Dispatchers.IO) { decodePreviewBitmap(activePreviewPath, maxDim = 1400) }
        } else {
            null
        }
    }

    val hasAnyScannedWork = docPagePaths.isNotEmpty() || idFrontPath != null || idBackPath != null || composedIdPath != null

    fun cleanupAndDismiss() {
        val dir = scannerSessionDir(context, sessionId)
        // Detach from dialog scope so onDismiss() does not cancel cache directory deletion
        CoroutineScope(Dispatchers.IO).launch { runCatching { dir.deleteRecursively() } }
        onDismiss()
    }

    fun requestBackOrClose() {
        if (isProcessing) return
        if (effectiveStage == ScannerStage.CROP) {
            pendingRawBitmap = null
            stageName = if ((scanMode == ScanMode.DOCUMENT && docPagePaths.isNotEmpty()) ||
                (scanMode == ScanMode.ID_CARD_TWO_SIDES && composedIdPath != null)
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

    fun confirmCrop() {
        if (isProcessing) return
        val raw = pendingRawBitmap ?: return
        isProcessing = true
        val isId = scanMode == ScanMode.ID_CARD_TWO_SIDES
        val quad = detectedQuad
        val filter = selectedFilter
        val side = capturingIdSide
        val existingFrontPath = idFrontPath
        val existingBackPath = idBackPath
        scope.launch {
            try {
                val sessionDir = scannerSessionDir(context, sessionId)
                val savedPath = withContext(Dispatchers.Default) {
                    val cropped = DocumentEdgeScanner.warpPerspectiveCrop(raw, quad, isIdCard = isId, filter = filter)
                    try {
                        val fileName = if (isId) {
                            "id_${if (side == 0) "front" else "back"}_${System.currentTimeMillis()}.jpg"
                        } else {
                            "page_${System.currentTimeMillis()}.jpg"
                        }
                        writeBitmapToSessionJpeg(sessionDir, fileName, cropped, quality = 92)
                    } finally {
                        cropped.recycle()
                    }
                }
                pendingRawBitmap = null

                if (isId) {
                    val nextFrontPath = if (side == 0) savedPath else existingFrontPath
                    val nextBackPath = if (side == 1) savedPath else existingBackPath
                    if (side == 0) {
                        idFrontPath = savedPath
                        capturingIdSide = 1
                    } else {
                        idBackPath = savedPath
                    }

                    if (nextFrontPath != null && nextBackPath != null) {
                        val composedPath = withContext(Dispatchers.Default) {
                            val fBmp = BitmapFactory.decodeFile(nextFrontPath)
                            val bBmp = BitmapFactory.decodeFile(nextBackPath)
                            if (fBmp != null && bBmp != null) {
                                try {
                                    val sheet = DocumentEdgeScanner.composeTwoSideIdCardSheet(fBmp, bBmp)
                                    try {
                                        writeBitmapToSessionJpeg(
                                            sessionDir,
                                            "id_sheet_${System.currentTimeMillis()}.jpg",
                                            sheet,
                                            quality = 92,
                                        )
                                    } finally {
                                        sheet.recycle()
                                    }
                                } finally {
                                    fBmp.recycle()
                                    bBmp.recycle()
                                }
                            } else {
                                fBmp?.recycle()
                                bBmp?.recycle()
                                null
                            }
                        }
                        if (composedPath != null) {
                            composedIdPath = composedPath
                            stageName = ScannerStage.REVIEW.name
                        } else {
                            capturingIdSide = 0
                            stageName = ScannerStage.CAPTURE.name
                        }
                    } else {
                        capturingIdSide = if (nextFrontPath == null) 0 else 1
                        stageName = ScannerStage.CAPTURE.name
                    }
                } else {
                    val updated = docPagePaths + savedPath
                    docPagePaths = updated
                    reviewPageIndex = updated.lastIndex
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

    fun buildAndEmitOutput(needPng: Boolean, consumer: (ScanOutputResult) -> Unit) {
        if (isProcessing) return
        isProcessing = true
        val isId = scanMode == ScanMode.ID_CARD_TWO_SIDES
        val selectedDocIdx = reviewPageIndex
        val pagePathsSnap = docPagePaths
        val composedSnap = composedIdPath
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (isId) {
                        val sheetPath = composedSnap ?: return@withContext null
                        val file = File(sheetPath)
                        if (!file.exists()) return@withContext null
                        val jpegBytes = file.readBytes()
                        val pngBytes = if (needPng) {
                            val bmp = BitmapFactory.decodeFile(sheetPath) ?: return@withContext null
                            try {
                                DocumentEdgeScanner.bitmapToPngBytes(bmp)
                            } finally {
                                bmp.recycle()
                            }
                        } else {
                            ByteArray(0)
                        }
                        ScanOutputResult(
                            pageJpegBytes = listOf(jpegBytes),
                            primaryPngBytes = pngBytes,
                            title = "ID_Card_Front_Back",
                            isTwoSideIdCard = true,
                        )
                    } else {
                        val validPaths = pagePathsSnap.filter { File(it).exists() }
                        if (validPaths.isEmpty()) return@withContext null
                        val safeIdx = selectedDocIdx.coerceIn(0, validPaths.lastIndex)
                        val jpegs = if (needPng) {
                            listOf(File(validPaths[safeIdx]).readBytes())
                        } else {
                            validPaths.map { File(it).readBytes() }
                        }
                        val pngBytes = if (needPng) {
                            val bmp = BitmapFactory.decodeFile(validPaths[safeIdx]) ?: return@withContext null
                            try {
                                DocumentEdgeScanner.bitmapToPngBytes(bmp)
                            } finally {
                                bmp.recycle()
                            }
                        } else {
                            ByteArray(0)
                        }
                        val title = if (validPaths.size > 1) "Scanned_Page_${safeIdx + 1}" else "Scanned_Document"
                        ScanOutputResult(
                            pageJpegBytes = jpegs,
                            primaryPngBytes = pngBytes,
                            title = title,
                            isTwoSideIdCard = false,
                        )
                    }
                }
                if (result != null) {
                    val dir = scannerSessionDir(context, sessionId)
                    withContext(Dispatchers.IO) { runCatching { dir.deleteRecursively() } }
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

    Dialog(
        onDismissRequest = { requestBackOrClose() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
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
                                        ScannerStage.CAPTURE -> "Smart Scanner"
                                        ScannerStage.CROP -> "Adjust Corners"
                                        ScannerStage.REVIEW -> "Scan Ready"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (scanMode == ScanMode.ID_CARD_TWO_SIDES) {
                                        "ID Card / Driving License (Front & Back)"
                                    } else {
                                        "Auto Edge Detection & Perspective Crop"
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
                                Button(
                                    enabled = !isProcessing,
                                    onClick = { confirmCrop() },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.padding(end = 8.dp),
                                ) {
                                    Text(
                                        text = if (scanMode == ScanMode.ID_CARD_TWO_SIDES && capturingIdSide == 0 && idBackPath == null) {
                                            "Next: Back"
                                        } else {
                                            "Done"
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
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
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
                                            label = { Text(filter.label) },
                                        )
                                    }
                                    TextButton(
                                        enabled = !isProcessing,
                                        onClick = { detectedQuad = DocumentQuad.defaultInset(0.01f) },
                                    ) {
                                        Text("Full")
                                    }
                                    TextButton(
                                        enabled = !isProcessing,
                                        onClick = {
                                            if (isProcessing) return@TextButton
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
                                        Text("Auto")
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
                                        Text("Retake")
                                    }
                                    Button(
                                        enabled = !isProcessing,
                                        onClick = { confirmCrop() },
                                        modifier = Modifier.weight(1.5f),
                                    ) {
                                        Text(
                                            text = if (scanMode == ScanMode.ID_CARD_TWO_SIDES && capturingIdSide == 0 && idBackPath == null) {
                                                "Crop Front → Back"
                                            } else {
                                                "Crop & Save"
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
                                verticalArrangement = Arrangement.spacedBy(16.dp),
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
                                                    text = if (mode == ScanMode.DOCUMENT) "Document" else "ID Card (2 Sides)",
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
                                                text = "Place your NIC or Driving License flat on a contrasting table. DocViewer automatically detects the 4 corners, flattens perspective, and combines both sides onto one crisp page.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                FilterChip(
                                                    enabled = !isProcessing,
                                                    selected = capturingIdSide == 0,
                                                    onClick = { capturingIdSide = 0 },
                                                    label = { Text(if (idFrontPath != null) "✓ Front Ready" else "1. Front") },
                                                )
                                                FilterChip(
                                                    enabled = !isProcessing,
                                                    selected = capturingIdSide == 1,
                                                    onClick = { capturingIdSide = 1 },
                                                    label = { Text(if (idBackPath != null) "✓ Back Ready" else "2. Back") },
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
                                                text = if (docPagePaths.isEmpty()) {
                                                    "Scan Paper Document"
                                                } else {
                                                    "Add Page ${docPagePaths.size + 1}"
                                                },
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                            Text(
                                                text = "Take a photo or pick from Gallery. Edges are auto-detected and perspective-cropped into a sharp PDF or PNG.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))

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
                                            if (capturingIdSide == 0) "Capture Front Side with Camera" else "Capture Back Side with Camera"
                                        } else {
                                            "Capture with Camera"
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
                                    Text("Choose Photo from Gallery")
                                }

                                if (scanMode == ScanMode.DOCUMENT && docPagePaths.isNotEmpty()) {
                                    TextButton(
                                        enabled = !isProcessing,
                                        onClick = { stageName = ScannerStage.REVIEW.name },
                                    ) {
                                        Text("Back to Review (${docPagePaths.size} page(s))")
                                    }
                                } else if (scanMode == ScanMode.ID_CARD_TWO_SIDES && composedIdPath != null) {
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
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    Text(
                                        text = "Drag any blue corner handle smoothly to fine-tune the crop.",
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
                                        val bmpRatio = (rawBmp.width.toFloat() / rawBmp.height.toFloat().coerceAtLeast(1f))
                                            .coerceIn(0.35f, 2.8f)
                                        val boxRatio = (maxWidth.value / maxHeight.value.coerceAtLeast(1f))
                                        val fittedWidth = if (bmpRatio > boxRatio) maxWidth else maxHeight * bmpRatio
                                        val fittedHeight = if (bmpRatio > boxRatio) maxWidth / bmpRatio else maxHeight

                                        InteractiveQuadCropCanvas(
                                            bitmap = rawBmp,
                                            quad = detectedQuad,
                                            onQuadChange = { detectedQuad = it },
                                            modifier = Modifier
                                                .width(fittedWidth)
                                                .height(fittedHeight),
                                        )
                                    }
                                }
                            }
                        }

                        ScannerStage.REVIEW -> {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(16.dp),
                            ) {
                                val bmp = previewBitmap
                                if (bmp != null) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        shadowElevation = 3.dp,
                                        color = Color.White,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                                    ) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Scanned preview",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(320.dp)
                                                .padding(6.dp),
                                        )
                                    }
                                }

                                if (scanMode == ScanMode.DOCUMENT && docPagePaths.isNotEmpty()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        if (docPagePaths.size > 1) {
                                            TextButton(
                                                enabled = !isProcessing && safeReviewIdx > 0,
                                                onClick = { reviewPageIndex = (safeReviewIdx - 1).coerceAtLeast(0) },
                                            ) { Text("Prev") }
                                        }
                                        Text(
                                            text = "Page ${safeReviewIdx + 1} of ${docPagePaths.size}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Row {
                                            if (docPagePaths.size > 1) {
                                                TextButton(
                                                    enabled = !isProcessing && safeReviewIdx < docPagePaths.lastIndex,
                                                    onClick = { reviewPageIndex = (safeReviewIdx + 1).coerceAtMost(docPagePaths.lastIndex) },
                                                ) { Text("Next") }
                                            }
                                            TextButton(
                                                enabled = !isProcessing,
                                                onClick = {
                                                    val removedPath = docPagePaths[safeReviewIdx]
                                                    val nextList = docPagePaths.toMutableList().apply { removeAt(safeReviewIdx) }
                                                    docPagePaths = nextList
                                                    scope.launch(Dispatchers.IO) { runCatching { File(removedPath).delete() } }
                                                    if (nextList.isEmpty()) {
                                                        reviewPageIndex = 0
                                                        stageName = ScannerStage.CAPTURE.name
                                                    } else {
                                                        reviewPageIndex = safeReviewIdx.coerceAtMost(nextList.lastIndex)
                                                    }
                                                },
                                            ) {
                                                Text(
                                                    text = if (docPagePaths.size == 1) "Retake" else "Remove",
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
                                            "${docPagePaths.size} scanned page(s) ready"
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
                                            Text(" Add Page", style = MaterialTheme.typography.labelMedium)
                                        }
                                    } else {
                                        TextButton(
                                            enabled = !isProcessing,
                                            onClick = {
                                                capturingIdSide = 0
                                                stageName = ScannerStage.CAPTURE.name
                                            },
                                        ) {
                                            Text("Rescan Side")
                                        }
                                    }
                                }

                                HorizontalDivider()

                                // Attach directly to the open PDF / Word / PPTX / Excel document if launched from Viewer
                                if (attachTargetLabel != null && onAttachToDocument != null) {
                                    Button(
                                        enabled = !isProcessing,
                                        onClick = { buildAndEmitOutput(needPng = false, consumer = onAttachToDocument) },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(vertical = 14.dp),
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
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(AppIcons.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text("Save PDF")
                                    }
                                    OutlinedButton(
                                        enabled = !isProcessing,
                                        onClick = { buildAndEmitOutput(needPng = true, consumer = onSaveAsImage) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(AppIcons.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text("Save Image")
                                    }
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    FilledTonalButton(
                                        enabled = !isProcessing,
                                        onClick = { buildAndEmitOutput(needPng = false, consumer = onShareAsPdf) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text("Share PDF")
                                    }
                                    FilledTonalButton(
                                        enabled = !isProcessing,
                                        onClick = { buildAndEmitOutput(needPng = true, consumer = onShareAsImage) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text("Share Image")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Full-dialog blocking overlay covers topBar & bottomBar and consumes all pointer events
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
                            Text("Processing scan...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text("Discard scanned pages?") },
            text = { Text("You have unsaved scanned pages. Closing the scanner will discard them.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardConfirm = false
                        cleanupAndDismiss()
                    },
                ) {
                    Text("Discard")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text("Keep Scanning")
                }
            },
        )
    }
}

@Composable
private fun InteractiveQuadCropCanvas(
    bitmap: Bitmap,
    quad: DocumentQuad,
    onQuadChange: (DocumentQuad) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val hitRadiusPx = with(density) { 48.dp.toPx() }
    var boxSize by remember { mutableStateOf(IntSize(1, 1)) }
    var activeCorner by remember { mutableIntStateOf(-1) } // 0=TL, 1=TR, 2=BR, 3=BL
    val latestQuad by rememberUpdatedState(quad)
    val latestOnQuadChange by rememberUpdatedState(onQuadChange)
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

    Box(
        modifier = modifier
            .onSizeChanged { boxSize = it }
            // Keyed on Unit (NOT quad!) so dragging never cancels/restarts mid-gesture -> 60fps butter smooth!
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { start ->
                        val q = latestQuad
                        val w = boxSize.width.coerceAtLeast(1).toFloat()
                        val h = boxSize.height.coerceAtLeast(1).toFloat()
                        val corners = listOf(
                            Offset(q.topLeft.x * w, q.topLeft.y * h),
                            Offset(q.topRight.x * w, q.topRight.y * h),
                            Offset(q.bottomRight.x * w, q.bottomRight.y * h),
                            Offset(q.bottomLeft.x * w, q.bottomLeft.y * h),
                        )
                        var nearest = -1
                        var minDist = hitRadiusPx
                        corners.forEachIndexed { idx, pt ->
                            val d = hypot(pt.x - start.x, pt.y - start.y)
                            if (d < minDist) {
                                minDist = d
                                nearest = idx
                            }
                        }
                        activeCorner = nearest
                    },
                    onDragEnd = { activeCorner = -1 },
                    onDragCancel = { activeCorner = -1 },
                    onDrag = { change, dragAmount ->
                        val idx = activeCorner
                        if (idx < 0) return@detectDragGestures
                        change.consume()
                        val q = latestQuad
                        val w = boxSize.width.coerceAtLeast(1).toFloat()
                        val h = boxSize.height.coerceAtLeast(1).toFloat()
                        val dx = dragAmount.x / w
                        val dy = dragAmount.y / h
                        val updated = when (idx) {
                            0 -> {
                                val nx = (q.topLeft.x + dx).coerceIn(0.005f, q.topRight.x - 0.08f)
                                val ny = (q.topLeft.y + dy).coerceIn(0.005f, q.bottomLeft.y - 0.08f)
                                q.copy(topLeft = NormalizedPoint(nx, ny))
                            }
                            1 -> {
                                val nx = (q.topRight.x + dx).coerceIn(q.topLeft.x + 0.08f, 0.995f)
                                val ny = (q.topRight.y + dy).coerceIn(0.005f, q.bottomRight.y - 0.08f)
                                q.copy(topRight = NormalizedPoint(nx, ny))
                            }
                            2 -> {
                                val nx = (q.bottomRight.x + dx).coerceIn(q.bottomLeft.x + 0.08f, 0.995f)
                                val ny = (q.bottomRight.y + dy).coerceIn(q.topRight.y + 0.08f, 0.995f)
                                q.copy(bottomRight = NormalizedPoint(nx, ny))
                            }
                            3 -> {
                                val nx = (q.bottomLeft.x + dx).coerceIn(0.005f, q.bottomRight.x - 0.08f)
                                val ny = (q.bottomLeft.y + dy).coerceIn(q.topLeft.y + 0.08f, 0.995f)
                                q.copy(bottomLeft = NormalizedPoint(nx, ny))
                            }
                            else -> q
                        }
                        // Reject concave/bowtie corner positions so perspective warp is never inverted
                        if (updated.isStrictlyConvex()) {
                            latestOnQuadChange(updated)
                        }
                    },
                )
            },
    ) {
        Image(
            bitmap = imageBitmap,
            contentDescription = "Captured photo for edge crop",
            contentScale = ContentScale.FillBounds,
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

            val outerSelectedR = 13.dp.toPx()
            val outerIdleR = 9.5.dp.toPx()
            val innerSelectedR = 9.5.dp.toPx()
            val innerIdleR = 6.5.dp.toPx()
            val crossArm = 5.dp.toPx()
            val crossStroke = 1.6.dp.toPx()

            for ((idx, pt) in listOf(tl, tr, br, bl).withIndex()) {
                val isSelected = idx == activeCorner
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
