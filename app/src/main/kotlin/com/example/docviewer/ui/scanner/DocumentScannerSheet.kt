package com.example.docviewer.ui.scanner

import android.content.Context
import android.graphics.Bitmap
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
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

    var scanModeName by rememberSaveable { mutableStateOf(ScanMode.DOCUMENT.name) }
    val scanMode = runCatching { ScanMode.valueOf(scanModeName) }.getOrDefault(ScanMode.DOCUMENT)
    var stage by remember { mutableStateOf(ScannerStage.CAPTURE) }
    var isProcessing by remember { mutableStateOf(false) }

    // Raw bitmap currently being cropped (never call .recycle() manually on Compose-rendered Bitmaps)
    var pendingRawBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var detectedQuad by remember { mutableStateOf(DocumentQuad.defaultInset()) }
    var selectedFilter by remember { mutableStateOf(ScanEnhanceFilter.MAGIC_ENHANCE) }

    // Captured pages:
    // - DOCUMENT mode: 1..N scanned pages
    // - ID_CARD_TWO_SIDES mode: frontBitmap + backBitmap -> composed into single A4 sheet
    val documentPages = remember { mutableStateListOf<Bitmap>() }
    var reviewPageIndex by remember { mutableIntStateOf(0) }
    var idFrontBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var idBackBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var composedIdBitmap by remember { mutableStateOf<Bitmap?>(null) }
    // Persist across low-RAM Activity recreation when launching the system Camera app
    var capturingIdSide by rememberSaveable { mutableIntStateOf(0) }
    var pendingCameraUriStr by rememberSaveable { mutableStateOf<String?>(null) }

    fun loadCapturedUri(uri: Uri) {
        isProcessing = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { DocumentEdgeScanner.loadOrientedBitmap(context, uri, maxDim = 2000) }.getOrNull()
            }
            if (loaded == null) {
                isProcessing = false
                Toast.makeText(context, "Could not load captured photo.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val quad = withContext(Dispatchers.Default) {
                runCatching { DocumentEdgeScanner.detectDocumentQuad(loaded) }
                    .getOrDefault(DocumentQuad.defaultInset())
            }
            pendingRawBitmap = loaded
            detectedQuad = quad
            isProcessing = false
            stage = ScannerStage.CROP
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success: Boolean ->
        val uriStr = pendingCameraUriStr
        pendingCameraUriStr = null
        if (success && !uriStr.isNullOrBlank()) {
            loadCapturedUri(Uri.parse(uriStr))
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
        runCatching {
            val uri = createTempCaptureUri(context)
            pendingCameraUriStr = uri.toString()
            takePictureLauncher.launch(uri)
        }.onFailure {
            Toast.makeText(context, "Camera unavailable on this device. Try Pick from Gallery.", Toast.LENGTH_SHORT).show()
        }
    }

    fun confirmCrop() {
        val raw = pendingRawBitmap ?: return
        isProcessing = true
        val isId = scanMode == ScanMode.ID_CARD_TWO_SIDES
        val quad = detectedQuad
        val filter = selectedFilter
        scope.launch {
            val cropped = withContext(Dispatchers.Default) {
                DocumentEdgeScanner.warpPerspectiveCrop(raw, quad, isIdCard = isId, filter = filter)
            }
            pendingRawBitmap = null

            if (isId) {
                if (capturingIdSide == 0) {
                    idFrontBitmap = cropped
                    capturingIdSide = 1
                    isProcessing = false
                    stage = if (idBackBitmap != null) {
                        val composed = withContext(Dispatchers.Default) {
                            DocumentEdgeScanner.composeTwoSideIdCardSheet(cropped, idBackBitmap!!)
                        }
                        composedIdBitmap = composed
                        ScannerStage.REVIEW
                    } else {
                        ScannerStage.CAPTURE
                    }
                } else {
                    idBackBitmap = cropped
                    val front = idFrontBitmap
                    if (front != null) {
                        val composed = withContext(Dispatchers.Default) {
                            DocumentEdgeScanner.composeTwoSideIdCardSheet(front, cropped)
                        }
                        composedIdBitmap = composed
                        isProcessing = false
                        stage = ScannerStage.REVIEW
                    } else {
                        capturingIdSide = 0
                        isProcessing = false
                        stage = ScannerStage.CAPTURE
                    }
                }
            } else {
                documentPages.add(cropped)
                reviewPageIndex = documentPages.lastIndex
                isProcessing = false
                stage = ScannerStage.REVIEW
            }
        }
    }

    fun buildAndEmitOutput(consumer: (ScanOutputResult) -> Unit) {
        isProcessing = true
        val isId = scanMode == ScanMode.ID_CARD_TWO_SIDES
        val selectedDocIdx = reviewPageIndex
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                if (isId) {
                    val sheet = composedIdBitmap ?: return@withContext null
                    ScanOutputResult(
                        pageJpegBytes = listOf(DocumentEdgeScanner.bitmapToJpegBytes(sheet, 92)),
                        primaryPngBytes = DocumentEdgeScanner.bitmapToPngBytes(sheet),
                        title = "ID_Card_Front_Back",
                        isTwoSideIdCard = true,
                    )
                } else {
                    if (documentPages.isEmpty()) return@withContext null
                    val safeIdx = selectedDocIdx.coerceIn(0, documentPages.lastIndex)
                    val jpegs = documentPages.map { DocumentEdgeScanner.bitmapToJpegBytes(it, 90) }
                    val png = DocumentEdgeScanner.bitmapToPngBytes(documentPages[safeIdx])
                    val title = if (documentPages.size > 1) "Scanned_Page_${safeIdx + 1}" else "Scanned_Document"
                    ScanOutputResult(
                        pageJpegBytes = jpegs,
                        primaryPngBytes = png,
                        title = title,
                        isTwoSideIdCard = false,
                    )
                }
            }
            isProcessing = false
            if (result != null) {
                consumer(result)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(AppIcons.Close, contentDescription = "Close scanner")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = when (stage) {
                                    ScannerStage.CAPTURE -> "Smart Scanner"
                                    ScannerStage.CROP -> "Adjust Corners"
                                    ScannerStage.REVIEW -> "Scan Ready"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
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
                            )
                        }
                    },
                    actions = {
                        if (stage == ScannerStage.CROP && pendingRawBitmap != null) {
                            Button(
                                onClick = { confirmCrop() },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.padding(end = 8.dp),
                            ) {
                                Text(
                                    text = if (scanMode == ScanMode.ID_CARD_TWO_SIDES && capturingIdSide == 0 && idBackBitmap == null) {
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
                if (stage == ScannerStage.CROP && pendingRawBitmap != null) {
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
                                        selected = selectedFilter == filter,
                                        onClick = { selectedFilter = filter },
                                        label = { Text(filter.label) },
                                    )
                                }
                                TextButton(onClick = { detectedQuad = DocumentQuad.defaultInset(0.01f) }) {
                                    Text("Full")
                                }
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            detectedQuad = withContext(Dispatchers.Default) {
                                                DocumentEdgeScanner.detectDocumentQuad(rawBmp)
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
                                    onClick = {
                                        pendingRawBitmap = null
                                        stage = ScannerStage.CAPTURE
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Retake")
                                }
                                Button(
                                    onClick = { confirmCrop() },
                                    modifier = Modifier.weight(1.5f),
                                ) {
                                    Text(
                                        text = if (scanMode == ScanMode.ID_CARD_TWO_SIDES && capturingIdSide == 0 && idBackBitmap == null) {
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
                when (stage) {
                    ScannerStage.CAPTURE -> {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(20.dp),
                        ) {
                            // Mode selector (only allow switching before finalizing pages)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                for (mode in ScanMode.entries) {
                                    FilterChip(
                                        selected = scanMode == mode,
                                        onClick = {
                                            if (scanMode != mode) {
                                                scanModeName = mode.name
                                                capturingIdSide = 0
                                            }
                                        },
                                        label = {
                                            Text(
                                                text = if (mode == ScanMode.DOCUMENT) "Document" else "ID / License (2 Sides)",
                                                maxLines = 1,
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
                                                selected = capturingIdSide == 0,
                                                onClick = { capturingIdSide = 0 },
                                                label = { Text(if (idFrontBitmap != null) "✓ Front Ready" else "1. Front") },
                                            )
                                            FilterChip(
                                                selected = capturingIdSide == 1,
                                                onClick = { capturingIdSide = 1 },
                                                label = { Text(if (idBackBitmap != null) "✓ Back Ready" else "2. Back") },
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
                                            text = if (documentPages.isEmpty()) {
                                                "Scan Paper Document"
                                            } else {
                                                "Add Page ${documentPages.size + 1}"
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
                                onClick = { pickGalleryLauncher.launch("image/*") },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 14.dp, horizontal = 20.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(AppIcons.Image, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.size(10.dp))
                                Text("Choose Photo from Gallery")
                            }

                            if (scanMode == ScanMode.DOCUMENT && documentPages.isNotEmpty()) {
                                TextButton(onClick = { stage = ScannerStage.REVIEW }) {
                                    Text("Back to Review (${documentPages.size} page(s))")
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
                        val safeReviewIdx = if (documentPages.isEmpty()) 0 else reviewPageIndex.coerceIn(0, documentPages.lastIndex)
                        val previewBitmap = if (scanMode == ScanMode.ID_CARD_TWO_SIDES) {
                            composedIdBitmap
                        } else {
                            documentPages.getOrNull(safeReviewIdx)
                        }

                        Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .navigationBarsPadding()
                                .padding(16.dp),
                        ) {
                            if (previewBitmap != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    shadowElevation = 3.dp,
                                    color = Color.White,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                                ) {
                                    Image(
                                        bitmap = previewBitmap.asImageBitmap(),
                                        contentDescription = "Scanned preview",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(320.dp)
                                            .padding(6.dp),
                                    )
                                }
                            }

                            if (scanMode == ScanMode.DOCUMENT && documentPages.size > 1) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    TextButton(
                                        enabled = safeReviewIdx > 0,
                                        onClick = { reviewPageIndex = (safeReviewIdx - 1).coerceAtLeast(0) },
                                    ) { Text("Prev") }
                                    Text(
                                        text = "Page ${safeReviewIdx + 1} of ${documentPages.size}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Row {
                                        TextButton(
                                            enabled = safeReviewIdx < documentPages.lastIndex,
                                            onClick = { reviewPageIndex = (safeReviewIdx + 1).coerceAtMost(documentPages.lastIndex) },
                                        ) { Text("Next") }
                                        TextButton(
                                            onClick = {
                                                documentPages.removeAt(safeReviewIdx)
                                                if (documentPages.isEmpty()) {
                                                    stage = ScannerStage.CAPTURE
                                                } else {
                                                    reviewPageIndex = safeReviewIdx.coerceAtMost(documentPages.lastIndex)
                                                }
                                            },
                                        ) {
                                            Text("Remove", color = MaterialTheme.colorScheme.error)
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
                                        "${documentPages.size} scanned page(s) ready"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (scanMode == ScanMode.DOCUMENT) {
                                    FilledTonalButton(
                                        onClick = { stage = ScannerStage.CAPTURE },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Text(" Add Page", style = MaterialTheme.typography.labelMedium)
                                    }
                                } else {
                                    TextButton(
                                        onClick = {
                                            capturingIdSide = 0
                                            stage = ScannerStage.CAPTURE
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
                                    onClick = { buildAndEmitOutput(onAttachToDocument) },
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
                                    onClick = { buildAndEmitOutput(onSaveAsPdf) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(AppIcons.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("Save PDF")
                                }
                                OutlinedButton(
                                    onClick = { buildAndEmitOutput(onSaveAsImage) },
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
                                    onClick = { buildAndEmitOutput(onShareAsPdf) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("Share PDF")
                                }
                                FilledTonalButton(
                                    onClick = { buildAndEmitOutput(onShareAsImage) },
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

                if (isProcessing) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f)),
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
    }
}

@Composable
private fun InteractiveQuadCropCanvas(
    bitmap: Bitmap,
    quad: DocumentQuad,
    onQuadChange: (DocumentQuad) -> Unit,
    modifier: Modifier = Modifier,
) {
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
                        var minDist = 150f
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
                        latestOnQuadChange(updated)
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
            drawPath(path = quadPath, color = Color(0xFF0EA5E9), style = Stroke(width = 4.5f))

            for ((idx, pt) in listOf(tl, tr, br, bl).withIndex()) {
                val isSelected = idx == activeCorner
                drawCircle(
                    color = Color.White,
                    radius = if (isSelected) 28f else 20f,
                    center = pt,
                )
                drawCircle(
                    color = if (isSelected) Color(0xFFF59E0B) else Color(0xFF0284C7),
                    radius = if (isSelected) 20f else 14f,
                    center = pt,
                )
                if (isSelected) {
                    // Subtle crosshair inside active corner for pinpoint alignment
                    drawLine(Color.White, Offset(pt.x - 10f, pt.y), Offset(pt.x + 10f, pt.y), strokeWidth = 2.5f)
                    drawLine(Color.White, Offset(pt.x, pt.y - 10f), Offset(pt.x, pt.y + 10f), strokeWidth = 2.5f)
                }
            }
        }
    }
}

private fun createTempCaptureUri(context: Context): Uri {
    val dir = File(context.cacheDir, "scanner_captures").apply { mkdirs() }
    val cutoff = System.currentTimeMillis() - 30 * 60 * 1000L
    dir.listFiles()?.forEach { f ->
        if (f.lastModified() < cutoff) runCatching { f.delete() }
    }
    val file = File.createTempFile("scan_", ".jpg", dir)
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}
