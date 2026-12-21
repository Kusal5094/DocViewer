package com.example.docviewer.ui.viewers

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.docviewer.data.ReadingTheme
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.DocxBlock
import com.example.docviewer.model.TextAlignMode
import com.example.docviewer.ui.AppIcons
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun DocxViewer(
    content: DocumentContent.Docx,
    searchQuery: String,
    fontScale: Float,
    readingTheme: ReadingTheme,
    relaxedLineSpacing: Boolean,
    isEditing: Boolean,
    jumpTarget: JumpTarget?,
    onScaleChange: (Float) -> Unit,
    onUpdateParagraph: (blockIndex: Int, newText: String) -> Unit,
    onAddBlock: (headingLevel: Int, isBullet: Boolean) -> Int,
    onDeleteBlock: (blockIndex: Int) -> Unit,
    onUpdateTableCell: (blockIndex: Int, rowIndex: Int, colIndex: Int, newText: String) -> Unit,
    onAddTableRow: (blockIndex: Int) -> Unit,
    onSaveEdits: () -> Unit,
    onDoneEditing: () -> Unit,
    onPositionChanged: (primaryIndex: Int, secondaryIndex: Int, label: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (content.blocks.isEmpty() && !isEditing) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(readingTheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "This Word document appears to be empty.",
                style = MaterialTheme.typography.bodyLarge,
                color = readingTheme.secondaryText,
            )
        }
        return
    }

    val context = LocalContext.current
    val openUrl: (String) -> Unit = remember(context) { { url -> openUrlSafely(context, url) } }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val trimmedQuery = searchQuery.trim()
    val firstVisibleBlock by remember { derivedStateOf { listState.firstVisibleItemIndex } }

    LaunchedEffect(firstVisibleBlock, content.blocks.size) {
        if (content.blocks.isEmpty()) return@LaunchedEffect
        val idx = firstVisibleBlock.coerceIn(0, content.blocks.lastIndex)
        val snippet = when (val block = content.blocks[idx]) {
            is DocxBlock.Paragraph -> block.plainText.trim().take(36)
            is DocxBlock.Table -> "Table (${block.rows.size} rows)"
            is DocxBlock.Image -> "Image"
        }
        val label = if (snippet.isNotBlank()) "Section ${idx + 1} — $snippet" else "Section ${idx + 1}"
        onPositionChanged(idx, 0, label)
    }

    LaunchedEffect(jumpTarget) {
        if (jumpTarget != null && content.blocks.isNotEmpty()) {
            val targetIdx = jumpTarget.primaryIndex.coerceIn(0, content.blocks.lastIndex)
            listState.scrollToItem(targetIdx)
        }
    }

    val matchingBlockIndices = remember(content.blocks, trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            emptyList()
        } else {
            content.blocks.mapIndexedNotNull { idx, block ->
                val matches = when (block) {
                    is DocxBlock.Paragraph -> block.plainText.contains(trimmedQuery, ignoreCase = true)
                    is DocxBlock.Table -> block.rows.any { row -> row.any { it.contains(trimmedQuery, ignoreCase = true) } }
                    is DocxBlock.Image -> false
                }
                if (matches) idx else null
            }
        }
    }

    var activeMatchPos by remember(trimmedQuery) { mutableIntStateOf(0) }

    LaunchedEffect(trimmedQuery) {
        if (trimmedQuery.isNotEmpty() && matchingBlockIndices.isNotEmpty()) {
            activeMatchPos = 0
            listState.animateScrollToItem(matchingBlockIndices[0])
        }
    }

    val lineHeightMultiplier = if (relaxedLineSpacing) 1.85f else 1.55f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(readingTheme.surface)
            .pinchToZoom(
                scale = fontScale,
                minScale = 0.75f,
                maxScale = 2.5f,
                onZoomEvent = { ev ->
                    onScaleChange(ev.newScale)
                    val deltaY = (listState.firstVisibleItemScrollOffset + ev.prevCentroid.y) * (ev.zoomRatio - 1f) +
                        (ev.prevCentroid.y - ev.currCentroid.y)
                    scope.launch {
                        withFrameNanos { }
                        listState.scrollBy(deltaY)
                    }
                },
            ),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (isEditing) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val idx = onAddBlock(0, false)
                                if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Line", style = MaterialTheme.typography.labelMedium)
                        }
                        FilledTonalButton(
                            onClick = {
                                val idx = onAddBlock(1, false)
                                if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Heading", style = MaterialTheme.typography.labelMedium)
                        }
                        FilledTonalButton(
                            onClick = {
                                val idx = onAddBlock(0, true)
                                if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Bullet", style = MaterialTheme.typography.labelMedium)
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
                            text = if (matchingBlockIndices.isEmpty()) {
                                "No matches found"
                            } else {
                                "Match ${activeMatchPos + 1} of ${matchingBlockIndices.size}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = readingTheme.text,
                        )
                        if (matchingBlockIndices.size > 1) {
                            Row {
                                IconButton(
                                    onClick = {
                                        val prev = if (activeMatchPos > 0) activeMatchPos - 1 else matchingBlockIndices.lastIndex
                                        activeMatchPos = prev
                                        scope.launch { listState.animateScrollToItem(matchingBlockIndices[prev]) }
                                    },
                                ) {
                                    Icon(AppIcons.ArrowUp, contentDescription = "Previous match", tint = readingTheme.text)
                                }
                                IconButton(
                                    onClick = {
                                        val next = (activeMatchPos + 1) % matchingBlockIndices.size
                                        activeMatchPos = next
                                        scope.launch { listState.animateScrollToItem(matchingBlockIndices[next]) }
                                    },
                                ) {
                                    Icon(AppIcons.ArrowDown, contentDescription = "Next match", tint = readingTheme.text)
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = readingTheme.border)
            }

            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val contentWidthDp = (maxWidth - 40.dp).coerceAtLeast(220.dp)
                val listContent: @Composable () -> Unit = {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            top = 18.dp,
                            bottom = 64.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(if (relaxedLineSpacing) 16.dp else 11.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(
                            items = content.blocks,
                            key = { idx, _ -> idx },
                        ) { idx, block ->
                            when (block) {
                                is DocxBlock.Paragraph -> if (isEditing) {
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        OutlinedTextField(
                                            value = block.plainText,
                                            onValueChange = { onUpdateParagraph(idx, it) },
                                            label = {
                                                Text(
                                                    when {
                                                        block.headingLevel > 0 -> "Heading ${block.headingLevel}"
                                                        block.isBullet -> "Bullet"
                                                        else -> "Paragraph ${idx + 1}"
                                                    }
                                                )
                                            },
                                            placeholder = { Text("Type here...") },
                                            colors = readingTextFieldColors(readingTheme),
                                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                                color = readingTheme.text,
                                                fontSize = ((if (block.headingLevel > 0) 18f else 15f) * fontScale).sp,
                                                fontWeight = if (block.headingLevel > 0) FontWeight.Bold else FontWeight.Normal,
                                            ),
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(onClick = { onDeleteBlock(idx) }) {
                                            Icon(
                                                imageVector = AppIcons.Close,
                                                contentDescription = "Delete block",
                                                tint = readingTheme.secondaryText,
                                            )
                                        }
                                    }
                                } else {
                                    DocxParagraphItem(
                                        block = block,
                                        searchQuery = searchQuery,
                                        fontScale = fontScale,
                                        lineHeightMultiplier = lineHeightMultiplier,
                                        readingTheme = readingTheme,
                                        onOpenUrl = openUrl,
                                    )
                                }
                                is DocxBlock.Table -> DocxTableItem(
                                    table = block,
                                    availableWidthDp = contentWidthDp,
                                    searchQuery = searchQuery,
                                    fontScale = fontScale,
                                    readingTheme = readingTheme,
                                    isEditing = isEditing,
                                    onUpdateCell = { rowIdx, colIdx, newVal ->
                                        onUpdateTableCell(idx, rowIdx, colIdx, newVal)
                                    },
                                    onAddRow = { onAddTableRow(idx) },
                                    onOpenUrl = openUrl,
                                )
                                is DocxBlock.Image -> {
                                    val imgScroll = rememberScrollState()
                                    val targetWidth = contentWidthDp * fontScale.coerceAtLeast(1.0f)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 6.dp)
                                            .horizontalScroll(imgScroll, enabled = fontScale > 1.03f),
                                    ) {
                                        AsyncDecodedImage(
                                            bytes = block.bytes,
                                            contentDescription = block.description ?: "Embedded image",
                                            cacheKey = "docx_img_${idx}_${block.bytes.size}",
                                            maxDimensionPx = 2048,
                                            modifier = Modifier.width(targetWidth),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (isEditing) {
                    listContent()
                } else {
                    SelectionContainer(modifier = Modifier.fillMaxSize()) {
                        listContent()
                    }
                }
            }
        }

        if (content.blocks.size > 3) {
            QuickTopBottomButtons(
                onGoTop = { scope.launch { listState.animateScrollToItem(0) } },
                onGoBottom = { scope.launch { listState.animateScrollToItem(content.blocks.lastIndex) } },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = if (abs(fontScale - 1f) > 0.03f) 64.dp else 18.dp),
            )
        }

        if (abs(fontScale - 1f) > 0.03f) {
            Surface(
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.88f),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .clickable { onScaleChange(1f) },
            ) {
                Text(
                    text = "Zoom ${(fontScale * 100).toInt()}%  •  Tap to reset",
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun DocxParagraphItem(
    block: DocxBlock.Paragraph,
    searchQuery: String,
    fontScale: Float,
    lineHeightMultiplier: Float,
    readingTheme: ReadingTheme,
    onOpenUrl: (String) -> Unit,
) {
    val baseSize = (when (block.headingLevel) {
        1 -> 22f
        2 -> 18.5f
        3 -> 16.5f
        4 -> 15.5f
        else -> 15f
    }) * fontScale

    val textAlign = when (block.alignment) {
        TextAlignMode.START -> TextAlign.Start
        TextAlignMode.CENTER -> TextAlign.Center
        TextAlignMode.END -> TextAlign.End
        TextAlignMode.JUSTIFY -> TextAlign.Justify
    }
    val darkSurface = readingTheme == ReadingTheme.DARK || readingTheme == ReadingTheme.HIGH_CONTRAST
    val highContrast = readingTheme == ReadingTheme.HIGH_CONTRAST
    val styledResult = remember(block.runs, searchQuery, block.headingLevel, fontScale, readingTheme) {
        buildStyledParagraph(
            runs = block.runs,
            searchQuery = searchQuery,
            baseFontSizeSp = baseSize,
            fontScale = fontScale,
            sourceScaleFactor = 1.0f,
            defaultBold = block.headingLevel in 1..3,
            darkSurface = darkSurface,
            highContrast = highContrast,
            onOpenUrl = onOpenUrl,
        )
    }
    val dynamicLineHeight = (styledResult.maxFontSizeSp * lineHeightMultiplier).sp

    val topPadding = when (block.headingLevel) {
        1 -> 10.dp
        2, 3 -> 6.dp
        else -> 0.dp
    }

    val textColor = when {
        block.headingLevel == 1 && highContrast -> readingTheme.secondaryText
        block.headingLevel == 1 -> readingTheme.accent
        else -> readingTheme.text
    }

    if (block.isBullet) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, top = topPadding),
        ) {
            Text(
                text = "•  ",
                fontSize = styledResult.maxFontSizeSp.sp,
                lineHeight = dynamicLineHeight,
                fontWeight = FontWeight.Bold,
                color = if (highContrast) readingTheme.secondaryText else readingTheme.accent,
            )
            Text(
                text = styledResult.annotated,
                textAlign = textAlign,
                lineHeight = dynamicLineHeight,
                color = readingTheme.text,
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        Text(
            text = styledResult.annotated,
            textAlign = textAlign,
            lineHeight = dynamicLineHeight,
            color = textColor,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = topPadding),
        )
    }
}

@Composable
private fun DocxTableItem(
    table: DocxBlock.Table,
    availableWidthDp: Dp,
    searchQuery: String,
    fontScale: Float,
    readingTheme: ReadingTheme,
    isEditing: Boolean,
    onUpdateCell: (rowIdx: Int, colIdx: Int, newText: String) -> Unit,
    onAddRow: () -> Unit,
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
    val cellFontSp = (14f * fontScale).coerceIn(10.5f, 30f)

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .clip(RoundedCornerShape(8.dp))
                .border(
                    width = if (isEditing) 1.5.dp else 1.dp,
                    color = if (isEditing) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else borderColor,
                    shape = RoundedCornerShape(8.dp),
                ),
        ) {
            table.rows.forEachIndexed { rowIdx, row ->
                val bgColor = when {
                    rowIdx == 0 -> readingTheme.headerBg
                    rowIdx % 2 == 1 -> readingTheme.surface
                    else -> readingTheme.altRowBg
                }
                Row(
                    modifier = Modifier
                        .height(IntrinsicSize.Min)
                        .background(bgColor),
                ) {
                    for (colIdx in 0 until maxCols) {
                        val cellText = row.getOrElse(colIdx) { "" }
                        Box(
                            modifier = Modifier
                                .width(colWidths[colIdx])
                                .fillMaxHeight()
                                .border(0.5.dp, borderColor)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                        ) {
                            if (isEditing) {
                                BasicTextField(
                                    value = cellText,
                                    onValueChange = { onUpdateCell(rowIdx, colIdx, it) },
                                    textStyle = TextStyle(
                                        color = readingTheme.text,
                                        fontSize = cellFontSp.sp,
                                        lineHeight = (cellFontSp * 1.45f).sp,
                                        fontWeight = if (rowIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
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

        if (isEditing) {
            TextButton(
                onClick = onAddRow,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp),
            ) {
                Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(" Add Table Row", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
