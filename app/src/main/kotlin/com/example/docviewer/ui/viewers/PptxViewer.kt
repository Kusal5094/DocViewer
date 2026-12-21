package com.example.docviewer.ui.viewers

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.docviewer.data.ReadingTheme
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.DocumentType
import com.example.docviewer.model.PptxSlide
import com.example.docviewer.model.SlideElement
import com.example.docviewer.ui.AppIcons
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun PptxViewer(
    content: DocumentContent.Pptx,
    searchQuery: String,
    fontScale: Float,
    readingTheme: ReadingTheme,
    relaxedLineSpacing: Boolean,
    isEditing: Boolean,
    jumpTarget: JumpTarget?,
    onScaleChange: (Float) -> Unit,
    onUpdateSlide: (slideIndex: Int, title: String, bodyLines: List<String>, notes: String) -> Unit,
    onUpdateTableCell: (slideIndex: Int, elementIndex: Int, rowIndex: Int, colIndex: Int, newText: String) -> Unit,
    onAddTableRow: (slideIndex: Int, elementIndex: Int) -> Unit,
    onAddSlide: () -> Int,
    onSaveEdits: () -> Unit,
    onDoneEditing: () -> Unit,
    onActiveSlideIndexChanged: (Int) -> Unit,
    onPositionChanged: (primaryIndex: Int, secondaryIndex: Int, label: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (content.slides.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(readingTheme.background),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "This presentation has no slides.",
                style = MaterialTheme.typography.bodyLarge,
                color = readingTheme.secondaryText,
            )
        }
        return
    }

    val pagerState = rememberPagerState(pageCount = { content.slides.size })
    val scope = rememberCoroutineScope()
    var showSlidePicker by remember { mutableStateOf(false) }
    var isPinching by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage, content.slides.size) {
        val idx = pagerState.currentPage.coerceIn(0, content.slides.lastIndex)
        onActiveSlideIndexChanged(idx)
        val title = content.slides[idx].title?.trim()?.take(32)
        val label = if (!title.isNullOrBlank()) {
            "Slide ${idx + 1} — $title"
        } else {
            "Slide ${idx + 1} of ${content.slides.size}"
        }
        onPositionChanged(idx, 0, label)
    }

    LaunchedEffect(jumpTarget) {
        if (jumpTarget != null) {
            val targetIdx = jumpTarget.primaryIndex.coerceIn(0, content.slides.lastIndex)
            pagerState.scrollToPage(targetIdx)
        }
    }

    val trimmedQuery = searchQuery.trim()
    val matchingSlideIndices = remember(content.slides, trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            emptyList()
        } else {
            content.slides.mapIndexedNotNull { idx, slide ->
                if (slideMatchesQuery(slide, trimmedQuery)) idx else null
            }
        }
    }
    var activeMatchPos by remember(trimmedQuery) { mutableIntStateOf(0) }

    LaunchedEffect(trimmedQuery, matchingSlideIndices) {
        if (matchingSlideIndices.isNotEmpty()) {
            activeMatchPos = 0
            pagerState.animateScrollToPage(matchingSlideIndices[0])
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(readingTheme.background),
    ) {
        LinearProgressIndicator(
            progress = { (pagerState.currentPage + 1f) / content.slides.size.toFloat() },
            color = DocumentType.PPTX.accentColor,
            modifier = Modifier.fillMaxWidth(),
        )

        if (isEditing) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            val newIdx = onAddSlide()
                            if (newIdx >= 0) {
                                scope.launch {
                                    withFrameNanos { }
                                    pagerState.animateScrollToPage(newIdx)
                                }
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" Add Slide", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = onSaveEdits,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Icon(AppIcons.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" Save", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onDoneEditing,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text("Done", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            HorizontalDivider(color = readingTheme.border)
        }

        if (trimmedQuery.isNotEmpty()) {
            Surface(color = readingTheme.headerBg, modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (matchingSlideIndices.isEmpty()) {
                            "No matching slides"
                        } else {
                            "Matching slide ${activeMatchPos + 1} of ${matchingSlideIndices.size}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = readingTheme.text,
                    )
                    if (matchingSlideIndices.size > 1) {
                        Row {
                            IconButton(
                                onClick = {
                                    val prev = if (activeMatchPos > 0) activeMatchPos - 1 else matchingSlideIndices.lastIndex
                                    activeMatchPos = prev
                                    scope.launch { pagerState.animateScrollToPage(matchingSlideIndices[prev]) }
                                },
                            ) {
                                Icon(AppIcons.ArrowUp, contentDescription = "Previous matching slide", tint = readingTheme.text)
                            }
                            IconButton(
                                onClick = {
                                    val next = (activeMatchPos + 1) % matchingSlideIndices.size
                                    activeMatchPos = next
                                    scope.launch { pagerState.animateScrollToPage(matchingSlideIndices[next]) }
                                },
                            ) {
                                Icon(AppIcons.ArrowDown, contentDescription = "Next matching slide", tint = readingTheme.text)
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = readingTheme.border)
        }

            if (content.slides.size > 2) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !isPinching && !isEditing && fontScale <= 1.03f,
                        contentPadding = PaddingValues(12.dp),
                        pageSpacing = 12.dp,
                        modifier = Modifier.fillMaxSize(),
                    ) { pageIdx ->
                        if (isEditing) {
                            InlineSlideEditorView(
                                slide = content.slides[pageIdx],
                                totalSlides = content.slides.size,
                                readingTheme = readingTheme,
                                onUpdate = { title, lines, notes ->
                                    onUpdateSlide(pageIdx, title, lines, notes)
                                },
                                onUpdateTableCell = { elIdx, rowIdx, colIdx, text ->
                                    onUpdateTableCell(pageIdx, elIdx, rowIdx, colIdx, text)
                                },
                                onAddTableRow = { elIdx ->
                                    onAddTableRow(pageIdx, elIdx)
                                },
                            )
                        } else {
                            SlidePageView(
                                slide = content.slides[pageIdx],
                                totalSlides = content.slides.size,
                                searchQuery = searchQuery,
                                zoomScale = fontScale,
                                readingTheme = readingTheme,
                                relaxedLineSpacing = relaxedLineSpacing,
                                onPinchingChange = { isPinching = it },
                                onScaleChange = onScaleChange,
                            )
                        }
                    }
                    QuickTopBottomButtons(
                        onGoTop = { scope.launch { pagerState.animateScrollToPage(0) } },
                        onGoBottom = { scope.launch { pagerState.animateScrollToPage(content.slides.lastIndex) } },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 14.dp),
                    )
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !isPinching && !isEditing && fontScale <= 1.03f,
                    contentPadding = PaddingValues(12.dp),
                    pageSpacing = 12.dp,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) { pageIdx ->
                    if (isEditing) {
                        InlineSlideEditorView(
                            slide = content.slides[pageIdx],
                            totalSlides = content.slides.size,
                            readingTheme = readingTheme,
                            onUpdate = { title, lines, notes ->
                                onUpdateSlide(pageIdx, title, lines, notes)
                            },
                            onUpdateTableCell = { elIdx, rowIdx, colIdx, text ->
                                onUpdateTableCell(pageIdx, elIdx, rowIdx, colIdx, text)
                            },
                            onAddTableRow = { elIdx ->
                                onAddTableRow(pageIdx, elIdx)
                            },
                        )
                    } else {
                        SlidePageView(
                            slide = content.slides[pageIdx],
                            totalSlides = content.slides.size,
                            searchQuery = searchQuery,
                            zoomScale = fontScale,
                            readingTheme = readingTheme,
                            relaxedLineSpacing = relaxedLineSpacing,
                            onPinchingChange = { isPinching = it },
                            onScaleChange = onScaleChange,
                        )
                    }
                }
            }

        Surface(color = readingTheme.surface, tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                FilledTonalIconButton(
                    onClick = {
                        if (pagerState.currentPage > 0) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                        }
                    },
                    enabled = pagerState.currentPage > 0,
                ) {
                    Icon(AppIcons.NavigateBefore, contentDescription = "Previous slide")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = readingTheme.headerBg,
                        modifier = Modifier.clickable { showSlidePicker = true },
                    ) {
                        Text(
                            text = "Slide ${pagerState.currentPage + 1} / ${content.slides.size}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = readingTheme.text,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                    if (abs(fontScale - 1f) > 0.03f) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { onScaleChange(1f) },
                        ) {
                            Text(
                                text = "${(fontScale * 100).toInt()}% • Fit",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                FilledTonalIconButton(
                    onClick = {
                        if (pagerState.currentPage < content.slides.lastIndex) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        }
                    },
                    enabled = pagerState.currentPage < content.slides.lastIndex,
                ) {
                    Icon(AppIcons.NavigateNext, contentDescription = "Next slide")
                }
            }
        }
    }

    if (showSlidePicker) {
        AlertDialog(
            onDismissRequest = { showSlidePicker = false },
            title = { Text("Jump to Slide") },
            text = {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.heightIn(max = 360.dp),
                ) {
                    itemsIndexed(content.slides) { idx, slide ->
                        val isCurrent = idx == pagerState.currentPage
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isCurrent) {
                                DocumentType.PPTX.containerColor
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showSlidePicker = false
                                    scope.launch { pagerState.scrollToPage(idx) }
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = "${slide.index}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = DocumentType.PPTX.accentColor,
                                )
                                Text(
                                    text = slide.title?.takeIf { it.isNotBlank() } ?: "Slide ${slide.index}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSlidePicker = false }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun InlineSlideEditorView(
    slide: PptxSlide,
    totalSlides: Int,
    readingTheme: ReadingTheme,
    onUpdate: (title: String, bodyLines: List<String>, notes: String) -> Unit,
    onUpdateTableCell: (elementIndex: Int, rowIndex: Int, colIndex: Int, newText: String) -> Unit,
    onAddTableRow: (elementIndex: Int) -> Unit,
) {
    var titleText by remember(slide.index) { mutableStateOf(slide.title.orEmpty()) }
    val slideBodyText = slide.elements.filterIsInstance<SlideElement.TextBlock>()
        .flatMap { it.paragraphs }
        .joinToString("\n") { it.plainText }
    var bodyText by remember(slide.index) { mutableStateOf(slideBodyText) }
    var notesText by remember(slide.index) { mutableStateOf(slide.notes.orEmpty()) }

    // Keep text fields synced on external Undo/Redo
    LaunchedEffect(slide.title, slideBodyText, slide.notes) {
        if (slide.title.orEmpty() != titleText.trim()) titleText = slide.title.orEmpty()
        val currentLines = bodyText.lines().map { it.trimEnd() }.filter { it.isNotBlank() }.joinToString("\n")
        if (slideBodyText != currentLines) bodyText = slideBodyText
        if (slide.notes.orEmpty() != notesText.trim()) notesText = slide.notes.orEmpty()
    }

    fun pushUpdate(t: String, b: String, n: String) {
        val lines = b.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
        onUpdate(t.trim(), lines, n.trim())
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = readingTheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Surface(
                color = DocumentType.PPTX.containerColor,
                shape = RoundedCornerShape(6.dp),
            ) {
                Text(
                    text = "EDITING SLIDE ${slide.index} / $totalSlides",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = DocumentType.PPTX.accentColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }

            OutlinedTextField(
                value = titleText,
                onValueChange = {
                    titleText = it
                    pushUpdate(it, bodyText, notesText)
                },
                label = { Text("Slide Title") },
                placeholder = { Text("Type slide title...") },
                colors = readingTextFieldColors(readingTheme),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = bodyText,
                onValueChange = {
                    bodyText = it
                    pushUpdate(titleText, it, notesText)
                },
                label = { Text("Slide Content (one bullet per line)") },
                placeholder = { Text("Type your bullet points here...") },
                colors = readingTextFieldColors(readingTheme),
                minLines = 6,
                maxLines = 14,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = notesText,
                onValueChange = {
                    notesText = it
                    pushUpdate(titleText, bodyText, it)
                },
                label = { Text("Speaker Notes") },
                placeholder = { Text("Optional speaker notes...") },
                colors = readingTextFieldColors(readingTheme),
                minLines = 2,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )

            // Inline editable tables on this slide
            slide.elements.forEachIndexed { elIdx, element ->
                if (element is SlideElement.Table && element.rows.isNotEmpty()) {
                    val colCount = element.rows.maxOfOrNull { it.size } ?: 0
                    if (colCount > 0) {
                        Text(
                            text = "Slide Table (tap any cell to edit)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = readingTheme.text,
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, readingTheme.border, RoundedCornerShape(8.dp)),
                        ) {
                            element.rows.forEachIndexed { rIdx, row ->
                                Row(
                                    modifier = Modifier
                                        .height(IntrinsicSize.Min)
                                        .background(if (rIdx == 0) readingTheme.headerBg else readingTheme.surface),
                                ) {
                                    for (cIdx in 0 until colCount) {
                                        val cellVal = row.getOrElse(cIdx) { "" }
                                        Box(
                                            modifier = Modifier
                                                .width(128.dp)
                                                .fillMaxHeight()
                                                .border(0.5.dp, readingTheme.border)
                                                .padding(horizontal = 8.dp, vertical = 7.dp),
                                        ) {
                                            BasicTextField(
                                                value = cellVal,
                                                onValueChange = { updated ->
                                                    onUpdateTableCell(elIdx, rIdx, cIdx, updated)
                                                },
                                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                                    color = readingTheme.text,
                                                    fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                                ),
                                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { onAddTableRow(elIdx) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Add Table Row", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

private fun slideMatchesQuery(slide: PptxSlide, query: String): Boolean {
    if (slide.title?.contains(query, ignoreCase = true) == true) return true
    if (slide.notes?.contains(query, ignoreCase = true) == true) return true
    return slide.elements.any { el ->
        when (el) {
            is SlideElement.TextBlock -> el.paragraphs.any { it.plainText.contains(query, ignoreCase = true) }
            is SlideElement.Table -> el.rows.any { row -> row.any { it.contains(query, ignoreCase = true) } }
            is SlideElement.Image -> false
        }
    }
}

@Composable
private fun SlidePageView(
    slide: PptxSlide,
    totalSlides: Int,
    searchQuery: String,
    zoomScale: Float,
    readingTheme: ReadingTheme,
    relaxedLineSpacing: Boolean,
    onPinchingChange: (Boolean) -> Unit,
    onScaleChange: (Float) -> Unit,
) {
    val context = LocalContext.current
    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    // Generous line-height multiplier prevents clipping/overlap on Sinhala, Tamil, and large headings
    val lineHeightMult = if (relaxedLineSpacing) 1.85f else 1.55f
    val darkSurface = readingTheme == ReadingTheme.DARK || readingTheme == ReadingTheme.HIGH_CONTRAST
    val highContrast = readingTheme == ReadingTheme.HIGH_CONTRAST
    val openUrl: (String) -> Unit = remember(context) { { url -> openUrlSafely(context, url) } }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pinchToZoom(
                scale = zoomScale,
                minScale = 0.75f,
                maxScale = 3.5f,
                onPinchingChange = onPinchingChange,
                onZoomEvent = { ev ->
                    onScaleChange(ev.newScale)
                    val deltaX = (horizontalScroll.value + ev.prevCentroid.x) * (ev.zoomRatio - 1f) +
                        (ev.prevCentroid.x - ev.currCentroid.x)
                    val deltaY = (verticalScroll.value + ev.prevCentroid.y) * (ev.zoomRatio - 1f) +
                        (ev.prevCentroid.y - ev.currCentroid.y)
                    scope.launch {
                        withFrameNanos { }
                        horizontalScroll.scrollBy(deltaX)
                        verticalScroll.scrollBy(deltaY)
                    }
                },
            )
            .pointerInput(zoomScale) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        val nextZoom = if (zoomScale > 1.15f) 1.0f else 1.85f
                        val ratio = nextZoom / zoomScale
                        onScaleChange(nextZoom)
                        val deltaX = (horizontalScroll.value + tapOffset.x) * (ratio - 1f)
                        val deltaY = (verticalScroll.value + tapOffset.y) * (ratio - 1f)
                        scope.launch {
                            withFrameNanos { }
                            horizontalScroll.scrollBy(deltaX)
                            verticalScroll.scrollBy(deltaY)
                        }
                    },
                )
            },
    ) {
        val baseWidthDp = maxWidth.coerceAtLeast(240.dp)
        // Always fill at least 100% of device width (never shrink to a skinny card on zoom-out!)
        val cardWidthDp = baseWidthDp * zoomScale.coerceAtLeast(1.0f)
        val cardInnerPaddingDp = (16f * zoomScale.coerceIn(0.9f, 1.35f)).dp
        val contentAvailableWidthDp = (cardWidthDp - cardInnerPaddingDp * 2).coerceAtLeast(200.dp)

        val scrollContainerModifier = Modifier
            .fillMaxSize()
            .verticalScroll(verticalScroll)
            .horizontalScroll(horizontalScroll, enabled = zoomScale > 1.03f)

        Box(modifier = scrollContainerModifier) {
            SelectionContainer {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.width(cardWidthDp),
                ) {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                        colors = CardDefaults.cardColors(containerColor = readingTheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (highContrast) Modifier.border(1.dp, readingTheme.border, RoundedCornerShape(14.dp)) else Modifier
                            ),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height((6f * zoomScale.coerceIn(1f, 1.8f)).dp)
                                    .background(DocumentType.PPTX.accentColor),
                            )
                            Column(
                                verticalArrangement = Arrangement.spacedBy(if (relaxedLineSpacing) 16.dp else 13.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(cardInnerPaddingDp),
                            ) {
                                Surface(
                                    color = DocumentType.PPTX.containerColor,
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Text(
                                        text = "SLIDE ${slide.index} / $totalSlides",
                                        fontSize = (11f * zoomScale.coerceIn(0.9f, 1.6f)).sp,
                                        fontWeight = FontWeight.Bold,
                                        color = DocumentType.PPTX.accentColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }

                                if (!slide.title.isNullOrBlank()) {
                                    val titleSp = (21f * zoomScale).coerceIn(15f, 44f)
                                    Text(
                                        text = buildHighlightedPlainText(
                                            text = slide.title,
                                            searchQuery = searchQuery,
                                            darkSurface = darkSurface,
                                            highContrast = highContrast,
                                            onOpenUrl = openUrl,
                                        ),
                                        fontSize = titleSp.sp,
                                        lineHeight = (titleSp * lineHeightMult).sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (highContrast) readingTheme.secondaryText else readingTheme.text,
                                    )
                                    HorizontalDivider(color = readingTheme.border)
                                }

                                if (slide.elements.isEmpty() && slide.title.isNullOrBlank()) {
                                    Text(
                                        text = "(Empty slide)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = readingTheme.secondaryText,
                                    )
                                }

                                slide.elements.forEachIndexed { elemIdx, element ->
                                    when (element) {
                                        is SlideElement.TextBlock -> SlideTextBlock(
                                            block = element,
                                            searchQuery = searchQuery,
                                            fontScale = zoomScale,
                                            lineHeightMult = lineHeightMult,
                                            readingTheme = readingTheme,
                                            onOpenUrl = openUrl,
                                        )
                                        is SlideElement.Table -> SlideTableBlock(
                                            table = element,
                                            availableWidthDp = contentAvailableWidthDp,
                                            searchQuery = searchQuery,
                                            fontScale = zoomScale,
                                            readingTheme = readingTheme,
                                            onOpenUrl = openUrl,
                                        )
                                        is SlideElement.Image -> AsyncDecodedImage(
                                            bytes = element.bytes,
                                            contentDescription = "Slide image",
                                            cacheKey = "pptx_img_${slide.index}_${elemIdx}_${element.bytes.size}",
                                            maxDimensionPx = 2048,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!slide.notes.isNullOrBlank()) {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = readingTheme.headerBg),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Description,
                                        contentDescription = null,
                                        tint = readingTheme.text,
                                    )
                                    Text(
                                        text = "Speaker Notes",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = readingTheme.text,
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                val noteSp = (14f * zoomScale).coerceIn(11f, 32f)
                                Text(
                                    text = buildHighlightedPlainText(
                                        text = slide.notes,
                                        searchQuery = searchQuery,
                                        darkSurface = darkSurface,
                                        highContrast = highContrast,
                                        onOpenUrl = openUrl,
                                    ),
                                    fontSize = noteSp.sp,
                                    lineHeight = (noteSp * lineHeightMult).sp,
                                    color = readingTheme.text,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideTextBlock(
    block: SlideElement.TextBlock,
    searchQuery: String,
    fontScale: Float,
    lineHeightMult: Float,
    readingTheme: ReadingTheme,
    onOpenUrl: (String) -> Unit,
) {
    val baseSize = (15.5f * fontScale).coerceIn(11.5f, 38f)
    val darkSurface = readingTheme == ReadingTheme.DARK || readingTheme == ReadingTheme.HIGH_CONTRAST
    val highContrast = readingTheme == ReadingTheme.HIGH_CONTRAST

    Column(verticalArrangement = Arrangement.spacedBy((10f * fontScale.coerceIn(0.9f, 1.4f)).dp)) {
        for (para in block.paragraphs) {
            val indentDp = (para.level * 14).dp
            // PowerPoint desktop fonts (24-44pt) are normalized by 0.62x for comfortable phone reading
            val styledResult = remember(para.runs, searchQuery, fontScale, readingTheme) {
                buildStyledParagraph(
                    runs = para.runs,
                    searchQuery = searchQuery,
                    baseFontSizeSp = baseSize,
                    fontScale = fontScale,
                    sourceScaleFactor = 0.62f,
                    darkSurface = darkSurface,
                    highContrast = highContrast,
                    onOpenUrl = onOpenUrl,
                )
            }
            val dynamicLineHeight = (styledResult.maxFontSizeSp * lineHeightMult).sp

            if (para.isBullet) {
                Row(modifier = Modifier.padding(start = indentDp)) {
                    Text(
                        text = "•  ",
                        fontSize = styledResult.maxFontSizeSp.sp,
                        lineHeight = dynamicLineHeight,
                        fontWeight = FontWeight.Bold,
                        color = if (highContrast) readingTheme.secondaryText else DocumentType.PPTX.accentColor,
                    )
                    Text(
                        text = styledResult.annotated,
                        lineHeight = dynamicLineHeight,
                        color = readingTheme.text,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Text(
                    text = styledResult.annotated,
                    lineHeight = dynamicLineHeight,
                    color = readingTheme.text,
                    modifier = Modifier.padding(start = indentDp),
                )
            }
        }
    }
}

@Composable
private fun SlideTableBlock(
    table: SlideElement.Table,
    availableWidthDp: Dp,
    searchQuery: String,
    fontScale: Float,
    readingTheme: ReadingTheme,
    onOpenUrl: (String) -> Unit,
) {
    val maxCols = table.rows.maxOfOrNull { it.size } ?: return
    if (maxCols <= 0) return

    val colWidths = remember(table.rows, availableWidthDp, fontScale) {
        computeAlignedTableColumnWidths(table.rows, maxCols, availableWidthDp, fontScale)
    }
    val scrollState = rememberScrollState()
    val borderColor = readingTheme.border
    val darkSurface = readingTheme == ReadingTheme.DARK || readingTheme == ReadingTheme.HIGH_CONTRAST
    val highContrast = readingTheme == ReadingTheme.HIGH_CONTRAST
    val cellFontSp = (13.5f * fontScale).coerceIn(10.5f, 30f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, borderColor, RoundedCornerShape(8.dp)),
    ) {
        table.rows.forEachIndexed { rowIdx, row ->
            val bg = when {
                rowIdx == 0 -> readingTheme.headerBg
                rowIdx % 2 == 1 -> readingTheme.surface
                else -> readingTheme.altRowBg
            }
            Row(
                modifier = Modifier
                    .height(IntrinsicSize.Min)
                    .background(bg),
            ) {
                for (col in 0 until maxCols) {
                    val cellText = row.getOrElse(col) { "" }
                    Box(
                        modifier = Modifier
                            .width(colWidths[col])
                            .fillMaxHeight()
                            .border(0.5.dp, borderColor)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = buildHighlightedPlainText(
                                text = cellText,
                                searchQuery = searchQuery,
                                darkSurface = darkSurface,
                                highContrast = highContrast,
                                onOpenUrl = onOpenUrl,
                            ),
                            fontSize = cellFontSp.sp,
                            lineHeight = (cellFontSp * 1.48f).sp,
                            fontWeight = if (rowIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                            color = readingTheme.text,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Computes consistent column widths across all rows so table borders always align
 * vertically, and automatically fits the screen width when possible.
 */
fun computeAlignedTableColumnWidths(
    rows: List<List<String>>,
    colCount: Int,
    availableWidthDp: Dp,
    fontScale: Float,
): List<Dp> {
    if (colCount <= 0) return emptyList()
    val weights = FloatArray(colCount) { 1f }
    for (col in 0 until colCount) {
        var maxLen = 4
        for (row in rows.take(40)) {
            val longestLine = row.getOrElse(col) { "" }
                .split('\n')
                .maxOfOrNull { it.length } ?: 0
            if (longestLine > maxLen) maxLen = longestLine
        }
        weights[col] = maxLen.coerceIn(5, 28).toFloat()
    }
    val totalWeight = weights.sum().coerceAtLeast(1f)
    val minReadableColDp = (88f * fontScale.coerceIn(0.85f, 1.3f))
    val availFloat = availableWidthDp.value.coerceAtLeast(200f)

    // If all columns fit cleanly on screen, fill 100% of available width proportionally
    if (colCount * minReadableColDp <= availFloat) {
        val raw = weights.map { (it / totalWeight) * availFloat }
        val adjusted = raw.map { it.coerceAtLeast(minReadableColDp) }
        val sumAdjusted = adjusted.sum()
        val normScale = availFloat / sumAdjusted
        return adjusted.map { (it * normScale).dp }
    }

    // Otherwise give each column a readable proportional width and enable horizontal scroll
    return weights.map { w ->
        ((w * 8.2f + 26f) * fontScale.coerceIn(0.85f, 1.4f)).coerceIn(minReadableColDp, 240f * fontScale).dp
    }
}
