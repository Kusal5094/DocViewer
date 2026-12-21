package com.example.docviewer.ui.viewers

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.docviewer.data.ReadingTheme
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.DocumentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

private val InvertColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        )
    )
)

@Composable
fun PdfViewer(
    content: DocumentContent.Pdf,
    zoomScale: Float,
    readingTheme: ReadingTheme,
    jumpTarget: JumpTarget?,
    onZoomChange: (Float) -> Unit,
    onPositionChanged: (primaryIndex: Int, secondaryIndex: Int, label: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (content.pageCount <= 0) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(readingTheme.background),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "This PDF has no pages.",
                style = MaterialTheme.typography.bodyLarge,
                color = readingTheme.text,
            )
        }
        return
    }

    val renderMutex = remember(content.cacheFilePath) { Mutex() }
    val isDisposed = remember(content.cacheFilePath) { AtomicBoolean(false) }
    val bitmapCache = remember(content.cacheFilePath) {
        val maxKb = minOf(48 * 1024, (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceAtLeast(16 * 1024))
        object : LruCache<Int, Bitmap>(maxKb) {
            override fun sizeOf(key: Int, value: Bitmap): Int = (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    val holder = remember(content.cacheFilePath) {
        var pfd: ParcelFileDescriptor? = null
        try {
            val file = File(content.cacheFilePath)
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            Pair(pfd, renderer)
        } catch (_: Throwable) {
            runCatching { pfd?.close() }
            null
        }
    }

    if (holder == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(readingTheme.background),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Unable to open PDF renderer.",
                style = MaterialTheme.typography.bodyLarge,
                color = readingTheme.text,
            )
        }
        return
    }

    DisposableEffect(content.cacheFilePath) {
        onDispose {
            isDisposed.set(true)
            bitmapCache.evictAll()
            CoroutineScope(Dispatchers.IO).launch {
                renderMutex.withLock {
                    runCatching { holder.second.close() }
                    runCatching { holder.first.close() }
                }
            }
        }
    }

    val listState = rememberLazyListState()
    val horizontalScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val currentPage by remember {
        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceIn(1, content.pageCount) }
    }
    var showJumpDialog by remember { mutableStateOf(false) }

    LaunchedEffect(currentPage, content.pageCount) {
        onPositionChanged(currentPage - 1, 0, "Page $currentPage of ${content.pageCount}")
    }

    LaunchedEffect(jumpTarget) {
        if (jumpTarget != null) {
            val targetPage = jumpTarget.primaryIndex.coerceIn(0, content.pageCount - 1)
            listState.scrollToItem(targetPage)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(readingTheme.background),
    ) {
        LinearProgressIndicator(
            progress = { currentPage.toFloat() / content.pageCount.toFloat() },
            color = DocumentType.PDF.accentColor,
            modifier = Modifier.fillMaxWidth(),
        )

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pinchToZoom(
                    scale = zoomScale,
                    minScale = 0.75f,
                    maxScale = 3.5f,
                    onZoomEvent = { ev ->
                        onZoomChange(ev.newScale)
                        val deltaX = (horizontalScroll.value + ev.prevCentroid.x) * (ev.zoomRatio - 1f) +
                            (ev.prevCentroid.x - ev.currCentroid.x)
                        val deltaY = (listState.firstVisibleItemScrollOffset + ev.prevCentroid.y) * (ev.zoomRatio - 1f) +
                            (ev.prevCentroid.y - ev.currCentroid.y)
                        scope.launch {
                            withFrameNanos { }
                            horizontalScroll.scrollBy(deltaX)
                            listState.scrollBy(deltaY)
                        }
                    },
                ),
        ) {
            val density = LocalDensity.current
            val baseWidthDp = (maxWidth - 24.dp).coerceAtLeast(240.dp)
            val zoomedWidthDp = baseWidthDp * zoomScale
            val targetRenderWidthPx = remember(baseWidthDp, density) {
                with(density) { (baseWidthDp * 2.0f).roundToPx().coerceIn(800, 1800) }
            }

            val latestZoomScale by androidx.compose.runtime.rememberUpdatedState(zoomScale)
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(vertical = 12.dp, horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { tapOffset ->
                                val currentZoom = latestZoomScale
                                val nextZoom = if (currentZoom > 1.15f) 1.0f else 1.85f
                                val ratio = nextZoom / currentZoom
                                onZoomChange(nextZoom)
                                val deltaX = (horizontalScroll.value + tapOffset.x) * (ratio - 1f)
                                val deltaY = (listState.firstVisibleItemScrollOffset + tapOffset.y) * (ratio - 1f)
                                scope.launch {
                                    withFrameNanos { }
                                    horizontalScroll.scrollBy(deltaX)
                                    listState.scrollBy(deltaY)
                                }
                            },
                        )
                    }
                    .horizontalScroll(horizontalScroll, enabled = zoomScale > 1.01f),
            ) {
                items(count = content.pageCount, key = { it }) { pageIndex ->
                    PdfPageCard(
                        cacheKey = content.cacheFilePath,
                        pageIndex = pageIndex,
                        totalPages = content.pageCount,
                        renderer = holder.second,
                        renderMutex = renderMutex,
                        isDisposed = isDisposed,
                        bitmapCache = bitmapCache,
                        targetWidthPx = targetRenderWidthPx,
                        readingTheme = readingTheme,
                        modifier = Modifier.width(zoomedWidthDp),
                    )
                }
            }

            if (content.pageCount > 2) {
                QuickTopBottomButtons(
                    onGoTop = { scope.launch { listState.animateScrollToItem(0) } },
                    onGoBottom = { scope.launch { listState.animateScrollToItem(content.pageCount - 1) } },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 68.dp),
                )
            }

            // Floating interactive page & zoom pill
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.clickable { showJumpDialog = true },
                ) {
                    Text(
                        text = "Page $currentPage / ${content.pageCount}  •  ${(zoomScale * 100).toInt()}%",
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
                if (abs(zoomScale - 1f) > 0.03f) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.clickable { onZoomChange(1f) },
                    ) {
                        Text(
                            text = "Reset",
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        }
    }

    if (showJumpDialog) {
        JumpToPageDialog(
            currentPage = currentPage,
            pageCount = content.pageCount,
            onDismiss = { showJumpDialog = false },
            onJump = { page ->
                showJumpDialog = false
                scope.launch {
                    listState.scrollToItem((page - 1).coerceIn(0, content.pageCount - 1))
                }
            },
        )
    }
}

@Composable
private fun JumpToPageDialog(
    currentPage: Int,
    pageCount: Int,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit,
) {
    var input by remember { mutableStateOf(currentPage.toString()) }
    val parsed = input.trim().toIntOrNull()
    val valid = parsed != null && parsed in 1..pageCount

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to Page") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter a page between 1 and $pageCount. Pinch with two fingers or double-tap any page to zoom.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { s -> input = s.filter { it.isDigit() } },
                    label = { Text("Page number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = input.isNotEmpty() && !valid,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onJump(1) }) { Text("First (1)") }
                    TextButton(onClick = { onJump(pageCount) }) { Text("Last ($pageCount)") }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { parsed?.let(onJump) },
            ) {
                Text("Go")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun PdfPageCard(
    cacheKey: String,
    pageIndex: Int,
    totalPages: Int,
    renderer: PdfRenderer,
    renderMutex: Mutex,
    isDisposed: AtomicBoolean,
    bitmapCache: LruCache<Int, Bitmap>,
    targetWidthPx: Int,
    readingTheme: ReadingTheme,
    modifier: Modifier = Modifier,
) {
    val invertColors = readingTheme.invertPdf
    var renderedBitmap by remember(cacheKey, pageIndex) { mutableStateOf(bitmapCache.get(pageIndex)) }
    var aspectRatio by remember(cacheKey, pageIndex) { mutableStateOf(595f / 842f) }
    var renderFailed by remember(cacheKey, pageIndex) { mutableStateOf(false) }
    var retryCounter by remember(cacheKey, pageIndex) { mutableStateOf(0) }

    LaunchedEffect(cacheKey, pageIndex, targetWidthPx, retryCounter) {
        renderFailed = false
        val cached = bitmapCache.get(pageIndex)
        if (cached != null) {
            renderedBitmap = cached
            aspectRatio = cached.width.toFloat() / cached.height.toFloat().coerceAtLeast(1f)
            return@LaunchedEffect
        }
        val bmp = withContext(Dispatchers.IO) {
            renderMutex.withLock {
                if (isDisposed.get()) return@withLock null
                bitmapCache.get(pageIndex)?.let { return@withLock it }
                runCatching {
                    renderer.openPage(pageIndex).use { page ->
                        val ratio = page.width.toFloat() / page.height.toFloat().coerceAtLeast(1f)
                        val width = targetWidthPx
                        val height = (width / ratio).toInt().coerceIn(200, 3200)
                        // PdfRenderer.Page.render() requires ARGB_8888 on Android
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(AndroidColor.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmapCache.put(pageIndex, bitmap)
                        bitmap
                    }
                }.getOrNull()
            }
        }
        if (bmp != null) {
            aspectRatio = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
            renderedBitmap = bmp
        } else if (!isDisposed.get()) {
            renderFailed = true
        }
    }

    Card(
        shape = RoundedCornerShape(8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(containerColor = if (invertColors) Color.Black else Color.White),
        modifier = modifier,
    ) {
        Column {
            val bmp = renderedBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "PDF Page ${pageIndex + 1} of $totalPages",
                    contentScale = ContentScale.FillWidth,
                    colorFilter = if (invertColors) InvertColorFilter else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspectRatio),
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspectRatio)
                        .background(if (invertColors) Color(0xFF1A1A1A) else Color.White),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (renderFailed) {
                            Text(
                                text = "Could not render Page ${pageIndex + 1}",
                                style = MaterialTheme.typography.bodySmall,
                                color = readingTheme.secondaryText,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            TextButton(
                                onClick = { retryCounter++ },
                                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                                    contentColor = readingTheme.accent,
                                ),
                            ) {
                                Text("Retry")
                            }
                        } else {
                            CircularProgressIndicator(color = readingTheme.accent)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Page ${pageIndex + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = readingTheme.secondaryText,
                            )
                        }
                    }
                }
            }
        }
    }
}
