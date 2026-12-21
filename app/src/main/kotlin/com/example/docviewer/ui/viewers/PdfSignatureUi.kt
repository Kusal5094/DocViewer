package com.example.docviewer.ui.viewers

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.docviewer.converter.SignaturePayload
import com.example.docviewer.converter.SignaturePosition
import com.example.docviewer.ui.AppIcons

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfSignatureDialog(
    pageCount: Int,
    currentPage1Based: Int,
    onConfirmSave: (SignaturePayload) -> Unit,
    onConfirmShare: (SignaturePayload) -> Unit,
    onDismiss: () -> Unit,
) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var activeStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var padSize by remember { mutableStateOf(IntSize(1, 1)) }
    var selectedColorIdx by remember { mutableIntStateOf(0) }
    var selectedPosition by remember { mutableStateOf(SignaturePosition.BOTTOM_RIGHT) }
    var targetPage by remember { mutableIntStateOf(currentPage1Based.coerceIn(1, pageCount.coerceAtLeast(1))) }

    val inkColors = remember {
        listOf(
            Triple(Color(0xFF111827), AndroidColor.rgb(17, 24, 39), "Black ink"),
            Triple(Color(0xFF1D4ED8), AndroidColor.rgb(29, 78, 216), "Blue ink"),
            Triple(Color(0xFFDC2626), AndroidColor.rgb(220, 38, 38), "Red ink"),
        )
    }

    fun buildPayload(): SignaturePayload {
        val w = padSize.width.coerceAtLeast(1).toFloat()
        val h = padSize.height.coerceAtLeast(1).toFloat()
        val allStrokes = buildList {
            for (s in strokes) {
                if (s.isNotEmpty()) {
                    add(s.map { pt -> (pt.x / w).coerceIn(0f, 1f) to (pt.y / h).coerceIn(0f, 1f) })
                }
            }
        }
        return SignaturePayload(
            pageIndex0Based = (targetPage - 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0)),
            strokes = allStrokes,
            strokeColorArgb = inkColors[selectedColorIdx].second,
            position = selectedPosition,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(AppIcons.Draw, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Sign PDF Page")
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Page $targetPage of $pageCount",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            enabled = targetPage > 1,
                            onClick = { targetPage-- },
                        ) { Text("Prev") }
                        TextButton(
                            enabled = targetPage < pageCount,
                            onClick = { targetPage++ },
                        ) { Text("Next") }
                    }
                }

                // Drawing canvas
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White)
                        .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                        .onSizeChanged { padSize = it }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { start -> activeStroke = listOf(start) },
                                onDragEnd = {
                                    if (activeStroke.isNotEmpty()) {
                                        strokes.add(activeStroke)
                                        activeStroke = emptyList()
                                    }
                                },
                                onDragCancel = { activeStroke = emptyList() },
                                onDrag = { change, _ ->
                                    change.consume()
                                    activeStroke = activeStroke + change.position
                                },
                            )
                        },
                ) {
                    if (strokes.isEmpty() && activeStroke.isEmpty()) {
                        Text(
                            text = "Draw your signature here",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF5F6368),
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val drawColor = inkColors[selectedColorIdx].first
                        val strokePx = 2.5.dp.toPx()
                        val strokeStyle = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        val drawList = if (activeStroke.isNotEmpty()) strokes + listOf(activeStroke) else strokes
                        for (pts in drawList) {
                            if (pts.size == 1) {
                                drawCircle(color = drawColor, radius = strokePx * 0.5f, center = pts[0])
                            } else if (pts.size > 1) {
                                val p = Path().apply {
                                    moveTo(pts[0].x, pts[0].y)
                                    for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                                }
                                drawPath(path = p, color = drawColor, style = strokeStyle)
                            }
                        }
                    }
                }

                // Ink color + Clear row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text("Ink:", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 4.dp))
                        inkColors.forEachIndexed { idx, (composeColor, _, colorLabel) ->
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .semantics { contentDescription = colorLabel }
                                    .selectable(
                                        selected = selectedColorIdx == idx,
                                        role = Role.RadioButton,
                                        onClick = { selectedColorIdx = idx },
                                    ),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(composeColor)
                                        .border(
                                            width = if (selectedColorIdx == idx) 2.5.dp else 1.dp,
                                            color = if (selectedColorIdx == idx) MaterialTheme.colorScheme.primary else Color.LightGray,
                                            shape = CircleShape,
                                        ),
                                )
                            }
                        }
                    }
                    TextButton(
                        enabled = strokes.isNotEmpty(),
                        onClick = {
                            strokes.clear()
                            activeStroke = emptyList()
                        },
                    ) {
                        Text("Clear")
                    }
                }

                // Placement chips
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (pos in SignaturePosition.entries) {
                        FilterChip(
                            selected = selectedPosition == pos,
                            onClick = { selectedPosition = pos },
                            label = { Text(pos.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    enabled = strokes.isNotEmpty(),
                    onClick = { onConfirmShare(buildPayload()) },
                ) {
                    Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Share")
                }
                Button(
                    enabled = strokes.isNotEmpty(),
                    onClick = { onConfirmSave(buildPayload()) },
                ) {
                    Text("Save PDF")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
