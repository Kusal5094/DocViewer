package com.example.docviewer.ui.viewers

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.docviewer.data.ReadingTheme
import com.example.docviewer.model.AttachedScanImage
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.DocumentType
import com.example.docviewer.model.SheetRow
import com.example.docviewer.model.SpreadsheetSheet
import com.example.docviewer.parser.XlsxParser
import com.example.docviewer.ui.AppIcons
import kotlinx.coroutines.launch
import kotlin.math.abs

private data class SelectedCellInfo(
    val ref: String,
    val rowNumber: Int,
    val colIndex: Int,
    val value: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XlsxViewer(
    documentKey: String,
    content: DocumentContent.Spreadsheet,
    searchQuery: String,
    fontScale: Float,
    readingTheme: ReadingTheme,
    isEditing: Boolean,
    isPro: Boolean,
    jumpTarget: JumpTarget?,
    onScaleChange: (Float) -> Unit,
    onSpeakText: (String) -> Unit,
    onCellValueChanged: (sheetIndex: Int, rowNumber: Int, colIndex: Int, newValue: String) -> Unit,
    onAddRow: (sheetIndex: Int) -> Int,
    onSaveEdits: () -> Unit,
    onDoneEditing: () -> Unit,
    onEnterEditMode: () -> Unit = {},
    onRequestPro: () -> Unit,
    onPositionChanged: (primaryIndex: Int, secondaryIndex: Int, label: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (content.sheets.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(readingTheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "This spreadsheet contains no worksheets.",
                style = MaterialTheme.typography.bodyLarge,
                color = readingTheme.secondaryText,
            )
        }
        return
    }

    val context = LocalContext.current
    val openUrl: (String) -> Unit = remember(context) { { url -> openUrlSafely(context, url) } }
    val darkSurface = readingTheme == ReadingTheme.DARK || readingTheme == ReadingTheme.HIGH_CONTRAST
    val highContrast = readingTheme == ReadingTheme.HIGH_CONTRAST
    var selectedSheetIndex by rememberSaveable(documentKey) { mutableIntStateOf(0) }
    val safeIndex = selectedSheetIndex.coerceIn(0, content.sheets.lastIndex)
    val activeSheet = content.sheets[safeIndex]
    val horizontalScrollState = rememberScrollState()
    val lazyListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val borderColor = readingTheme.border

    var selectedCell by remember(documentKey, safeIndex) { mutableStateOf<SelectedCellInfo?>(null) }
    var inlineFormulaDraft by remember(selectedCell?.ref) { mutableStateOf(selectedCell?.value.orEmpty()) }
    var inlineEditActive by remember(documentKey, safeIndex, isEditing) { mutableStateOf(isEditing) }

    // Keep formula bar synced (or cleared if row deleted) when Undo/Redo modifies the active sheet
    LaunchedEffect(activeSheet) {
        val sel = selectedCell ?: return@LaunchedEffect
        val row = activeSheet.rows.firstOrNull { it.rowNumber == sel.rowNumber }
        if (row == null) {
            selectedCell = null
            inlineFormulaDraft = ""
            return@LaunchedEffect
        }
        val latestVal = row.cells.getOrElse(sel.colIndex) { "" }
        if (latestVal != sel.value) {
            selectedCell = sel.copy(value = latestVal)
            inlineFormulaDraft = latestVal
        }
    }

    fun selectCellAndCommitPrevious(next: SelectedCellInfo) {
        val prev = selectedCell
        if (prev != null && inlineEditActive && inlineFormulaDraft != prev.value) {
            onCellValueChanged(safeIndex, prev.rowNumber, prev.colIndex, inlineFormulaDraft)
        }
        selectedCell = next
        inlineFormulaDraft = next.value
    }

    // Freeze / Lock Row & Column state per active sheet (keyed on stable documentKey so edits never reset panes)
    var frozenRowNumber by rememberSaveable(documentKey, safeIndex) { mutableStateOf<Int?>(null) }
    var frozenColIndex by rememberSaveable(documentKey, safeIndex) { mutableStateOf<Int?>(null) }

    val filteredRows = remember(activeSheet, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            activeSheet.rows
        } else {
            activeSheet.rows.filter { row ->
                row.cells.any { it.contains(q, ignoreCase = true) }
            }
        }
    }

    // Resolve frozen row (from activeSheet so it stays visible even while scrolling or filtering)
    val frozenRow: SheetRow? = remember(activeSheet, frozenRowNumber) {
        val targetRowNum = frozenRowNumber ?: return@remember null
        activeSheet.rows.firstOrNull { it.rowNumber == targetRowNum }
    }
    val effectiveFrozenCol: Int? = frozenColIndex?.takeIf { it in 0 until activeSheet.columnCount }

    val bodyRows = remember(filteredRows, frozenRow) {
        if (frozenRow == null) filteredRows else filteredRows.filterNot { it.rowNumber == frozenRow.rowNumber }
    }

    // Report current sheet + top visible row for Resume Reading & Bookmarks
    val topVisibleBodyIdx by remember { derivedStateOf { lazyListState.firstVisibleItemIndex } }
    LaunchedEffect(safeIndex, topVisibleBodyIdx, bodyRows.size) {
        val visibleRowNum = bodyRows.getOrNull(topVisibleBodyIdx)?.rowNumber ?: (topVisibleBodyIdx + 1)
        onPositionChanged(
            topVisibleBodyIdx,
            safeIndex,
            "${activeSheet.name} • Row $visibleRowNum",
        )
    }

    // Handle Resume / Bookmark jump (switches sheet if needed, then scrolls to row)
    LaunchedEffect(jumpTarget) {
        if (jumpTarget != null) {
            val targetSheet = jumpTarget.secondaryIndex.coerceIn(0, content.sheets.lastIndex)
            if (targetSheet != selectedSheetIndex) {
                selectedSheetIndex = targetSheet
                withFrameNanos { }
            }
            val rowCount = content.sheets[targetSheet].rows.size
            if (rowCount > 0) {
                lazyListState.scrollToItem(jumpTarget.primaryIndex.coerceIn(0, rowCount - 1))
            }
        }
    }

    val columnWidths = remember(activeSheet, fontScale) {
        computeColumnWidths(activeSheet, fontScale)
    }

    val firstRowNumber = activeSheet.rows.firstOrNull()?.rowNumber ?: 1

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(readingTheme.surface)
            .pinchToZoom(
                scale = fontScale,
                minScale = 0.7f,
                maxScale = 2.5f,
                onZoomEvent = { ev ->
                    onScaleChange(ev.newScale)
                    val deltaX = (horizontalScrollState.value + ev.prevCentroid.x) * (ev.zoomRatio - 1f) +
                        (ev.prevCentroid.x - ev.currCentroid.x)
                    val deltaY = (lazyListState.firstVisibleItemScrollOffset + ev.prevCentroid.y) * (ev.zoomRatio - 1f) +
                        (ev.prevCentroid.y - ev.currCentroid.y)
                    scope.launch {
                        withFrameNanos { }
                        horizontalScrollState.scrollBy(deltaX)
                        lazyListState.scrollBy(deltaY)
                    }
                },
            ),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (content.sheets.size > 1) {
                PrimaryScrollableTabRow(
                    selectedTabIndex = safeIndex,
                    containerColor = readingTheme.surface,
                    contentColor = readingTheme.text,
                    edgePadding = 12.dp,
                ) {
                    content.sheets.forEachIndexed { index, sheet ->
                        Tab(
                            selected = index == safeIndex,
                            onClick = {
                                if (index != safeIndex) {
                                    selectedSheetIndex = index
                                    scope.launch {
                                        lazyListState.scrollToItem(0)
                                        horizontalScrollState.scrollTo(0)
                                    }
                                }
                            },
                            text = {
                                Text(
                                    text = sheet.name,
                                    color = if (index == safeIndex) readingTheme.text else readingTheme.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }

            // Info + quick Freeze Row / Freeze Column bar
            Surface(color = readingTheme.altRowBg, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                    ) {
                        val statsText = buildString {
                            append(activeSheet.name)
                            append("  •  ")
                            if (searchQuery.isNotBlank()) {
                                append("${filteredRows.size} matching rows")
                            } else if (activeSheet.isTruncated) {
                                append("First ${activeSheet.rows.size} of ${activeSheet.totalRowCount} rows")
                            } else {
                                append("${activeSheet.rows.size} rows × ${activeSheet.columnCount} cols")
                            }
                        }
                        Text(
                            text = statsText,
                            style = MaterialTheme.typography.labelMedium,
                            color = readingTheme.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${(fontScale * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = readingTheme.secondaryText,
                        )
                    }

                    // Freeze / Lock Row & Column quick chips (explicit readingTheme colors prevent Dark/Light clashes)
                    val readingChipColors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                        containerColor = readingTheme.surface,
                        labelColor = readingTheme.text,
                        iconColor = readingTheme.accent,
                        selectedContainerColor = readingTheme.accent,
                        selectedLabelColor = readingTheme.onAccent,
                        selectedLeadingIconColor = readingTheme.onAccent,
                    )
                    if (activeSheet.columnCount > 0 && activeSheet.rows.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 2.dp),
                        ) {
                            FilterChip(
                                selected = frozenRow != null,
                                onClick = {
                                    frozenRowNumber = if (frozenRow != null) null else firstRowNumber
                                },
                                colors = readingChipColors,
                                leadingIcon = {
                                    Icon(
                                        imageVector = AppIcons.Lock,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                label = {
                                    Text(
                                        text = if (frozenRow != null) {
                                            "Row ${frozenRow.rowNumber} Locked"
                                        } else {
                                            "Lock Row $firstRowNumber"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )

                            FilterChip(
                                selected = effectiveFrozenCol != null,
                                onClick = {
                                    frozenColIndex = if (effectiveFrozenCol != null) null else 0
                                },
                                colors = readingChipColors,
                                leadingIcon = {
                                    Icon(
                                        imageVector = AppIcons.Lock,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                label = {
                                    Text(
                                        text = if (effectiveFrozenCol != null) {
                                            "Col ${XlsxParser.columnNameFromIndex(effectiveFrozenCol)} Locked"
                                        } else {
                                            "Lock Col A"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            var previewAttachedScan by remember { mutableStateOf<AttachedScanImage?>(null) }

            if (content.attachedScans.isNotEmpty()) {
                Surface(color = readingTheme.headerBg, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = AppIcons.AttachFile,
                            contentDescription = null,
                            tint = readingTheme.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Attached (${content.attachedScans.size}):",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = readingTheme.text,
                        )
                        val attachedChipColors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                            containerColor = readingTheme.surface,
                            labelColor = readingTheme.text,
                            selectedContainerColor = readingTheme.accent,
                            selectedLabelColor = readingTheme.onAccent,
                        )
                        content.attachedScans.forEach { scan ->
                            FilterChip(
                                selected = false,
                                onClick = { previewAttachedScan = scan },
                                colors = attachedChipColors,
                                label = { Text(scan.label, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }
                HorizontalDivider(color = readingTheme.border)
            }

            previewAttachedScan?.let { scan ->
                AlertDialog(
                    onDismissRequest = { previewAttachedScan = null },
                    title = { Text(scan.label) },
                    text = {
                        AsyncDecodedImage(
                            bytes = scan.bytes,
                            cacheKey = "${scan.label}_${scan.bytes.size}",
                            contentDescription = scan.label,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { previewAttachedScan = null }) { Text("Close") }
                    },
                )
            }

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
                                val newRowNum = onAddRow(safeIndex)
                                if (newRowNum > 0) {
                                    val newCell = SelectedCellInfo("A$newRowNum", newRowNum, 0, "")
                                    selectCellAndCommitPrevious(newCell)
                                    inlineEditActive = true
                                    scope.launch {
                                        withFrameNanos { }
                                        lazyListState.animateScrollToItem((bodyRows.size).coerceAtLeast(0))
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Add Row", style = MaterialTheme.typography.labelMedium)
                        }
                        Button(
                            onClick = {
                                val cur = selectedCell
                                if (cur != null && inlineEditActive && inlineFormulaDraft != cur.value) {
                                    onCellValueChanged(safeIndex, cur.rowNumber, cur.colIndex, inlineFormulaDraft)
                                    selectedCell = cur.copy(value = inlineFormulaDraft)
                                }
                                onSaveEdits()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Icon(AppIcons.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Save", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = {
                                val cur = selectedCell
                                if (cur != null && inlineEditActive && inlineFormulaDraft != cur.value) {
                                    onCellValueChanged(safeIndex, cur.rowNumber, cur.colIndex, inlineFormulaDraft)
                                    selectedCell = cur.copy(value = inlineFormulaDraft)
                                }
                                inlineEditActive = false
                                onDoneEditing()
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text("Done", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                HorizontalDivider(color = borderColor)
            }

            // Selected cell inspector / inline formula bar
            val cellInfo = selectedCell
            if (cellInfo != null) {
                Surface(
                    color = readingTheme.headerBg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        if (inlineEditActive) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Text(
                                        text = cellInfo.ref,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                                OutlinedTextField(
                                    value = inlineFormulaDraft,
                                    onValueChange = { newText ->
                                        inlineFormulaDraft = newText
                                        onCellValueChanged(safeIndex, cellInfo.rowNumber, cellInfo.colIndex, newText)
                                        selectedCell = cellInfo.copy(value = newText)
                                    },
                                    placeholder = { Text("Type cell value...") },
                                    colors = readingTextFieldColors(readingTheme),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { selectedCell = null },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Close,
                                        contentDescription = "Close cell editor",
                                        tint = readingTheme.text,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Text(
                                        text = cellInfo.ref,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                                Text(
                                    text = cellInfo.value.ifEmpty { "(empty)" },
                                    fontSize = (14f * fontScale.coerceIn(1f, 1.5f)).sp,
                                    color = readingTheme.text,
                                    modifier = Modifier.weight(1f),
                                )
                                if (cellInfo.value.isNotEmpty()) {
                                    IconButton(
                                        onClick = { onSpeakText("Cell ${cellInfo.ref}: ${cellInfo.value}") },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.VolumeUp,
                                            contentDescription = "Read cell aloud",
                                            tint = readingTheme.text,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = { copyToClipboard(context, cellInfo.ref, cellInfo.value) },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.ContentCopy,
                                            contentDescription = "Copy cell value",
                                            tint = readingTheme.text,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { selectedCell = null },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Close,
                                        contentDescription = "Dismiss cell preview",
                                        tint = readingTheme.text,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }

                        // Let user edit inline, open URL, or lock the exact row/column tapped
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            val isRowLocked = frozenRowNumber == cellInfo.rowNumber
                            val colLetter = XlsxParser.columnNameFromIndex(cellInfo.colIndex)
                            val isColLocked = effectiveFrozenCol == cellInfo.colIndex
                            val detectedUrl = remember(cellInfo.value) { extractFirstUrl(cellInfo.value) }
                            val readingTextBtnColors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                                contentColor = readingTheme.accent,
                            )
                            if (!inlineEditActive) {
                                TextButton(
                                    onClick = {
                                        if (isPro) {
                                            onEnterEditMode()
                                            inlineEditActive = true
                                            inlineFormulaDraft = cellInfo.value
                                        } else {
                                            onRequestPro()
                                        }
                                    },
                                    colors = readingTextBtnColors,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = "Edit Cell",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            if (detectedUrl != null) {
                                TextButton(
                                    onClick = { openUrl(detectedUrl) },
                                    colors = readingTextBtnColors,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = "Open Link",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            TextButton(
                                onClick = {
                                    frozenRowNumber = if (isRowLocked) null else cellInfo.rowNumber
                                },
                                colors = readingTextBtnColors,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = if (isRowLocked) "Unlock Row ${cellInfo.rowNumber}" else "Lock Row ${cellInfo.rowNumber}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            TextButton(
                                onClick = {
                                    frozenColIndex = if (isColLocked) null else cellInfo.colIndex
                                },
                                colors = readingTextBtnColors,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = if (isColLocked) "Unlock Col $colLetter" else "Lock Col $colLetter",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = borderColor)

            if (activeSheet.columnCount == 0 || (bodyRows.isEmpty() && frozenRow == null)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (searchQuery.isBlank()) "This worksheet is empty." else "No cells match \"$searchQuery\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = readingTheme.secondaryText,
                    )
                }
            } else {
                val rowNumWidth = (48f * fontScale).coerceIn(38f, 96f).dp
                val cellPadV = (10f * fontScale).coerceIn(6f, 20f).dp
                val cellPadH = (8f * fontScale).coerceIn(5f, 18f).dp
                val headerFontSp = (12.5f * fontScale).coerceIn(9f, 28f).sp
                val cellFontSp = (14f * fontScale).coerceIn(9.5f, 34f).sp
                val freezeDividerColor = readingTheme.accent

                // 1) Sticky Column Letter Header Row (left "#" + frozen col stay fixed!)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
                        .background(readingTheme.headerBg),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .width(rowNumWidth)
                            .fillMaxHeight()
                            .border(0.5.dp, borderColor)
                            .padding(vertical = cellPadV * 0.8f),
                    ) {
                        Text(
                            text = "#",
                            fontSize = headerFontSp,
                            fontWeight = FontWeight.Bold,
                            color = readingTheme.secondaryText,
                        )
                    }
                    if (effectiveFrozenCol != null) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .width(columnWidths[effectiveFrozenCol])
                                .fillMaxHeight()
                                .background(readingTheme.accent.copy(alpha = 0.14f))
                                .border(0.5.dp, borderColor)
                                .padding(vertical = cellPadV * 0.8f, horizontal = cellPadH),
                        ) {
                            Text(
                                text = XlsxParser.columnNameFromIndex(effectiveFrozenCol),
                                fontSize = headerFontSp,
                                fontWeight = FontWeight.Bold,
                                color = readingTheme.accent,
                            )
                        }
                        Spacer(
                            modifier = Modifier
                                .width(2.dp)
                                .background(freezeDividerColor),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(horizontalScrollState),
                    ) {
                        for (col in 0 until activeSheet.columnCount) {
                            if (col == effectiveFrozenCol) continue
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .width(columnWidths[col])
                                    .border(0.5.dp, borderColor)
                                    .padding(vertical = cellPadV * 0.8f, horizontal = cellPadH),
                            ) {
                                Text(
                                    text = XlsxParser.columnNameFromIndex(col),
                                    fontSize = headerFontSp,
                                    fontWeight = FontWeight.Bold,
                                    color = readingTheme.secondaryText,
                                )
                            }
                        }
                    }
                }

                // 2) Optional Frozen Row pinned cleanly at top while scrolling vertically!
                if (frozenRow != null) {
                    SpreadsheetRowItem(
                        row = frozenRow,
                        columnCount = activeSheet.columnCount,
                        columnWidths = columnWidths,
                        frozenColIndex = effectiveFrozenCol,
                        horizontalScrollState = horizontalScrollState,
                        rowBg = readingTheme.headerBg,
                        isEmphasized = true,
                        rowNumWidth = rowNumWidth,
                        cellPadV = cellPadV,
                        cellPadH = cellPadH,
                        headerFontSp = headerFontSp,
                        cellFontSp = cellFontSp,
                        borderColor = borderColor,
                        freezeDividerColor = freezeDividerColor,
                        readingTheme = readingTheme,
                        searchQuery = searchQuery,
                        darkSurface = darkSurface,
                        highContrast = highContrast,
                        onOpenUrl = openUrl,
                        selectedCell = selectedCell,
                        onSelectCell = { selectCellAndCommitPrevious(it) },
                    )
                    HorizontalDivider(thickness = 2.dp, color = freezeDividerColor)
                }

                // 3) Lazy scrolling body rows (left "#" + frozen col stay pinned horizontally!)
                LazyColumn(
                    state = lazyListState,
                    contentPadding = PaddingValues(bottom = 64.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    itemsIndexed(
                        items = bodyRows,
                        key = { idx, row -> "${safeIndex}_${row.rowNumber}_$idx" },
                    ) { idx, row ->
                        val isHeaderRow = row.rowNumber == 1
                        val rowBg = when {
                            isHeaderRow -> readingTheme.headerBg
                            idx % 2 == 0 -> readingTheme.surface
                            else -> readingTheme.altRowBg
                        }
                        SpreadsheetRowItem(
                            row = row,
                            columnCount = activeSheet.columnCount,
                            columnWidths = columnWidths,
                            frozenColIndex = effectiveFrozenCol,
                            horizontalScrollState = horizontalScrollState,
                            rowBg = rowBg,
                            isEmphasized = isHeaderRow,
                            rowNumWidth = rowNumWidth,
                            cellPadV = cellPadV,
                            cellPadH = cellPadH,
                            headerFontSp = headerFontSp,
                            cellFontSp = cellFontSp,
                            borderColor = borderColor,
                            freezeDividerColor = freezeDividerColor,
                            readingTheme = readingTheme,
                            searchQuery = searchQuery,
                            darkSurface = darkSurface,
                            highContrast = highContrast,
                            onOpenUrl = openUrl,
                            selectedCell = selectedCell,
                            onSelectCell = { selectCellAndCommitPrevious(it) },
                        )
                    }
                }
            }
        }

        if (bodyRows.size > 6) {
            QuickTopBottomButtons(
                onGoTop = { scope.launch { lazyListState.animateScrollToItem(0) } },
                onGoBottom = { scope.launch { lazyListState.animateScrollToItem(bodyRows.lastIndex) } },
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
private fun SpreadsheetRowItem(
    row: SheetRow,
    columnCount: Int,
    columnWidths: List<Dp>,
    frozenColIndex: Int?,
    horizontalScrollState: androidx.compose.foundation.ScrollState,
    rowBg: androidx.compose.ui.graphics.Color,
    isEmphasized: Boolean,
    rowNumWidth: Dp,
    cellPadV: Dp,
    cellPadH: Dp,
    headerFontSp: TextUnit,
    cellFontSp: TextUnit,
    borderColor: androidx.compose.ui.graphics.Color,
    freezeDividerColor: androidx.compose.ui.graphics.Color,
    readingTheme: ReadingTheme,
    searchQuery: String,
    darkSurface: Boolean,
    highContrast: Boolean,
    onOpenUrl: (String) -> Unit,
    selectedCell: SelectedCellInfo?,
    onSelectCell: (SelectedCellInfo) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
            .background(rowBg),
    ) {
        // Pinned Row Number
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .width(rowNumWidth)
                .fillMaxHeight()
                .border(0.5.dp, borderColor)
                .background(readingTheme.altRowBg)
                .padding(vertical = cellPadV, horizontal = 4.dp),
        ) {
            Text(
                text = row.rowNumber.toString(),
                fontSize = headerFontSp,
                fontWeight = if (isEmphasized) FontWeight.Bold else FontWeight.Normal,
                color = readingTheme.secondaryText,
                textAlign = TextAlign.Center,
            )
        }

        // Optional Pinned Frozen Column
        if (frozenColIndex != null) {
            val value = row.cells.getOrElse(frozenColIndex) { "" }
            val cellRef = "${XlsxParser.columnNameFromIndex(frozenColIndex)}${row.rowNumber}"
            val isSelected = selectedCell?.ref == cellRef
            Box(
                modifier = Modifier
                    .width(columnWidths[frozenColIndex])
                    .fillMaxHeight()
                    .background(
                        if (isSelected) {
                            readingTheme.accent.copy(alpha = 0.24f)
                        } else {
                            readingTheme.headerBg.copy(alpha = 0.65f)
                        }
                    )
                    .border(
                        width = if (isSelected) 1.5.dp else 0.5.dp,
                        color = if (isSelected) readingTheme.accent else borderColor,
                    )
                    .clickable {
                        onSelectCell(SelectedCellInfo(cellRef, row.rowNumber, frozenColIndex, value))
                    }
                    .padding(vertical = cellPadV, horizontal = cellPadH),
            ) {
                Text(
                    text = buildHighlightedPlainText(value, searchQuery, darkSurface, highContrast, onOpenUrl),
                    fontSize = cellFontSp,
                    lineHeight = (cellFontSp.value * 1.42f).sp,
                    fontWeight = FontWeight.SemiBold,
                    color = readingTheme.text,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(freezeDividerColor),
            )
        }

        // Horizontally scrollable columns
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(horizontalScrollState),
        ) {
            for (col in 0 until columnCount) {
                if (col == frozenColIndex) continue
                val value = row.cells.getOrElse(col) { "" }
                val cellRef = "${XlsxParser.columnNameFromIndex(col)}${row.rowNumber}"
                val isSelected = selectedCell?.ref == cellRef
                Box(
                    modifier = Modifier
                        .width(columnWidths[col])
                        .fillMaxHeight()
                        .then(
                            if (isSelected) {
                                Modifier.background(readingTheme.accent.copy(alpha = 0.2f))
                            } else {
                                Modifier
                            }
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 0.5.dp,
                            color = if (isSelected) readingTheme.accent else borderColor,
                        )
                        .clickable {
                            onSelectCell(SelectedCellInfo(cellRef, row.rowNumber, col, value))
                        }
                        .padding(vertical = cellPadV, horizontal = cellPadH),
                ) {
                    Text(
                        text = buildHighlightedPlainText(value, searchQuery, darkSurface, highContrast, onOpenUrl),
                        fontSize = cellFontSp,
                        lineHeight = (cellFontSp.value * 1.42f).sp,
                        fontWeight = if (isEmphasized) FontWeight.SemiBold else FontWeight.Normal,
                        color = readingTheme.text,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun computeColumnWidths(sheet: SpreadsheetSheet, fontScale: Float): List<Dp> {
    if (sheet.columnCount <= 0) return emptyList()
    val sampleRows = sheet.rows.take(60)
    return List(sheet.columnCount) { col ->
        var maxChars = 4
        for (row in sampleRows) {
            val len = row.cells.getOrElse(col) { "" }.length
            if (len > maxChars) maxChars = len
        }
        val base = (maxChars * 8.5f + 28f).coerceIn(72f, 220f)
        (base * fontScale).coerceIn(48f, 420f).dp
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
}
