package com.example.docviewer.ui.viewers

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.docviewer.converter.PdfPageEditSpec
import com.example.docviewer.converter.TextAnnotationPayload
import com.example.docviewer.converter.TextAnnotationPosition
import com.example.docviewer.ui.AppIcons
import com.example.docviewer.ui.LocalAppStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PdfPageOrganizerDialog(
    cacheFilePath: String,
    pageCount: Int,
    onConfirmSave: (List<PdfPageEditSpec>) -> Unit,
    onConfirmShare: (List<PdfPageEditSpec>) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val pages = remember(pageCount) {
        mutableStateListOf<PdfPageEditSpec>().apply {
            for (i in 0 until pageCount) {
                add(PdfPageEditSpec(sourcePageIndex0Based = i, rotationDegrees = 0))
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "${strings.organizePdfTitle} (${pages.size})",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.organizePdfDesc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                ) {
                    itemsIndexed(
                        items = pages,
                        key = { _, spec -> "org_${spec.sourcePageIndex0Based}" },
                    ) { index, spec ->
                        PdfOrganizerPageRow(
                            cacheFilePath = cacheFilePath,
                            displayNumber = index + 1,
                            spec = spec,
                            canMoveUp = index > 0,
                            canMoveDown = index < pages.lastIndex,
                            canDelete = pages.size > 1,
                            onMoveUp = {
                                val tmp = pages[index - 1]
                                pages[index - 1] = pages[index]
                                pages[index] = tmp
                            },
                            onMoveDown = {
                                val tmp = pages[index + 1]
                                pages[index + 1] = pages[index]
                                pages[index] = tmp
                            },
                            onRotate = {
                                pages[index] = spec.copy(rotationDegrees = (spec.rotationDegrees + 90) % 360)
                            },
                            onDelete = {
                                if (pages.size > 1) pages.removeAt(index)
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    enabled = pages.isNotEmpty(),
                    onClick = { onConfirmShare(pages.toList()) },
                ) {
                    Text(strings.shareShortBtn)
                }
                Button(
                    enabled = pages.isNotEmpty(),
                    onClick = { onConfirmSave(pages.toList()) },
                ) {
                    Text(strings.savePdfBtn)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancelBtn) }
        },
    )
}

@Composable
private fun PdfOrganizerPageRow(
    cacheFilePath: String,
    displayNumber: Int,
    spec: PdfPageEditSpec,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canDelete: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRotate: () -> Unit,
    onDelete: () -> Unit,
) {
    val thumb by produceState<Bitmap?>(initialValue = null, cacheFilePath, spec.sourcePageIndex0Based) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.open(File(cacheFilePath), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (spec.sourcePageIndex0Based !in 0 until renderer.pageCount) return@use null
                        renderer.openPage(spec.sourcePageIndex0Based).use { page ->
                            val maxSide = 120f
                            val scale = (maxSide / maxOf(page.width, page.height).coerceAtLeast(1)).coerceAtLeast(0.05f)
                            val bw = (page.width * scale).toInt().coerceAtLeast(1)
                            val bh = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(AndroidColor.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bmp
                        }
                    }
                }
            }.getOrNull()
        }
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)),
            ) {
                val b = thumb
                if (b != null) {
                    Image(
                        bitmap = b.asImageBitmap(),
                        contentDescription = "Page ${spec.sourcePageIndex0Based + 1} preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(40.dp)
                            .rotate(spec.rotationDegrees.toFloat()),
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Page $displayNumber",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = buildString {
                        append("Orig #${spec.sourcePageIndex0Based + 1}")
                        if (spec.rotationDegrees != 0) append(" • ${spec.rotationDegrees}°")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(enabled = canMoveUp, onClick = onMoveUp, modifier = Modifier.size(34.dp)) {
                Icon(AppIcons.ArrowUp, contentDescription = "Move page up", modifier = Modifier.size(18.dp))
            }
            IconButton(enabled = canMoveDown, onClick = onMoveDown, modifier = Modifier.size(34.dp)) {
                Icon(AppIcons.ArrowDown, contentDescription = "Move page down", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onRotate, modifier = Modifier.size(34.dp)) {
                Icon(AppIcons.RotateRight, contentDescription = "Rotate page 90 degrees", modifier = Modifier.size(18.dp))
            }
            IconButton(enabled = canDelete, onClick = onDelete, modifier = Modifier.size(34.dp)) {
                Icon(
                    AppIcons.Close,
                    contentDescription = "Delete page",
                    tint = if (canDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfTextAnnotationDialog(
    pageCount: Int,
    currentPage1Based: Int,
    onConfirmSave: (TextAnnotationPayload) -> Unit,
    onConfirmShare: (TextAnnotationPayload) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()) }
    val presets = remember(today) {
        listOf(today, "✓ Approved", "✓ Verified", "PAID", "COPY", "CONFIDENTIAL")
    }
    val colors = remember {
        listOf(
            Triple(Color(0xFF111827), AndroidColor.rgb(17, 24, 39), "Black"),
            Triple(Color(0xFF1D4ED8), AndroidColor.rgb(29, 78, 216), "Blue"),
            Triple(Color(0xFFDC2626), AndroidColor.rgb(220, 38, 38), "Red"),
            Triple(Color(0xFF15803D), AndroidColor.rgb(21, 128, 61), "Green"),
        )
    }
    val sizes = remember { listOf("Small" to 12f, "Medium" to 16f, "Large" to 22f) }

    var text by remember { mutableStateOf(today) }
    var targetPage by remember { mutableIntStateOf(currentPage1Based.coerceIn(1, pageCount.coerceAtLeast(1))) }
    var selectedColorIdx by remember { mutableIntStateOf(1) }
    var selectedSizeIdx by remember { mutableIntStateOf(1) }
    var selectedPos by remember { mutableStateOf(TextAnnotationPosition.BOTTOM_RIGHT) }
    var showBox by remember { mutableStateOf(true) }

    fun buildPayload(): TextAnnotationPayload = TextAnnotationPayload(
        pageIndex0Based = (targetPage - 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0)),
        text = text.trim(),
        textColorArgb = colors[selectedColorIdx].second,
        fontSizePt = sizes[selectedSizeIdx].second,
        position = selectedPos,
        showBox = showBox,
    )

    val isValid = text.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.stampPdfTitle, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(120) },
                    label = { Text(strings.stampTextLabel) },
                    placeholder = { Text("e.g. Approved, Date, Initials...") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = text == preset,
                            onClick = { text = preset },
                            label = { Text(preset, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                // Target page stepper
                if (pageCount > 1) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Target Page", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                enabled = targetPage > 1,
                                onClick = { targetPage-- },
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) { Text("−") }
                            Text("$targetPage / $pageCount", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            TextButton(
                                enabled = targetPage < pageCount,
                                onClick = { targetPage++ },
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) { Text("+") }
                        }
                    }
                }

                // Color & Size
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    colors.forEachIndexed { idx, (composeColor, _, label) ->
                        val selected = idx == selectedColorIdx
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(composeColor)
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.5f),
                                    shape = CircleShape,
                                )
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { selectedColorIdx = idx },
                                )
                                .semantics { contentDescription = "$label stamp color" },
                        )
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sizes.forEachIndexed { idx, (lbl, _) ->
                        FilterChip(
                            selected = selectedSizeIdx == idx,
                            onClick = { selectedSizeIdx = idx },
                            label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                Text(strings.stampPosLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (pos in TextAnnotationPosition.entries) {
                        FilterChip(
                            selected = selectedPos == pos,
                            onClick = { selectedPos = pos },
                            label = { Text(pos.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = showBox, onCheckedChange = { showBox = it })
                    Text(strings.stampBoxToggle, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(enabled = isValid, onClick = { onConfirmShare(buildPayload()) }) {
                    Text(strings.shareShortBtn)
                }
                Button(enabled = isValid, onClick = { onConfirmSave(buildPayload()) }) {
                    Text(strings.savePdfBtn)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancelBtn) }
        },
    )
}
