package com.example.docviewer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.DocumentType

enum class ExportAction(
    val title: String,
    val subtitle: String,
    val extension: String,
    val mimeType: String,
) {
    DOCX_TO_PDF("Convert to PDF", "Multi-page A4 PDF with headings, tables & images", "pdf", "application/pdf"),
    DOCX_TO_TXT("Export as Plain Text", "Clean UTF-8 .txt copy", "txt", "text/plain"),
    SAVE_DOCX("Save Copy as DOCX", "Save edited Word document (.docx)", "docx", DocumentType.DOCX.primaryMimeType),

    SHEET_TO_PDF("Convert to PDF", "Landscape A4 spreadsheet tables", "pdf", "application/pdf"),
    SHEET_TO_XLSX("Convert / Save as XLSX", "Modern Excel workbook (.xlsx)", "xlsx", DocumentType.XLSX.primaryMimeType),
    SHEET_TO_XLS("Convert / Save as XLS", "Legacy Excel 97–2003 workbook (.xls)", "xls", DocumentType.XLS.primaryMimeType),
    SHEET_TO_CSV("Export Active Sheet to CSV", "Comma-separated values (.csv)", "csv", "text/csv"),

    PPTX_TO_PDF("Convert to PDF", "Widescreen 16:9 PDF (1 slide per page)", "pdf", "application/pdf"),
    PPTX_TO_TXT("Export Slide Outline", "Text outline including speaker notes (.txt)", "txt", "text/plain"),
    SAVE_PPTX("Save Copy as PPTX", "Save edited presentation (.pptx)", "pptx", DocumentType.PPTX.primaryMimeType),

    SAVE_PDF("Save Updated PDF", "Save PDF with attached scans (.pdf)", "pdf", "application/pdf"),
    PDF_ORGANIZE_PAGES("Organize Pages", "Rotate, reorder, or delete pages inside this PDF", "pdf", "application/pdf"),
    PDF_ADD_TEXT("Add Text / Date / Stamp", "Stamp date, text, Approved/PAID badge onto any page", "pdf", "application/pdf"),
    PDF_SIGN_PAGE("Sign PDF Page", "Draw your signature onto any page & save/share signed PDF", "pdf", "application/pdf"),
    PDF_SPLIT_RANGE("Split / Extract Pages to PDF", "Create a new PDF from selected page range", "pdf", "application/pdf"),
    PDF_PAGE_TO_PNG("Export Current Page as PNG", "High-resolution PNG image of this page", "png", "image/png"),
}

fun availableExportActions(content: DocumentContent, docType: DocumentType): List<ExportAction> = when (content) {
    is DocumentContent.Docx -> listOf(
        ExportAction.DOCX_TO_PDF,
        ExportAction.SAVE_DOCX,
        ExportAction.DOCX_TO_TXT,
    )
    is DocumentContent.Spreadsheet -> if (docType == DocumentType.XLS) {
        listOf(
            ExportAction.SHEET_TO_XLSX,
            ExportAction.SHEET_TO_PDF,
            ExportAction.SHEET_TO_CSV,
            ExportAction.SHEET_TO_XLS,
        )
    } else {
        listOf(
            ExportAction.SHEET_TO_PDF,
            ExportAction.SHEET_TO_XLS,
            ExportAction.SHEET_TO_CSV,
            ExportAction.SHEET_TO_XLSX,
        )
    }
    is DocumentContent.Pptx -> listOf(
        ExportAction.PPTX_TO_PDF,
        ExportAction.SAVE_PPTX,
        ExportAction.PPTX_TO_TXT,
    )
    is DocumentContent.Pdf -> listOf(
        ExportAction.SAVE_PDF,
        ExportAction.PDF_ORGANIZE_PAGES,
        ExportAction.PDF_ADD_TEXT,
        ExportAction.PDF_SIGN_PAGE,
        ExportAction.PDF_SPLIT_RANGE,
        ExportAction.PDF_PAGE_TO_PNG,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProToolsBottomSheet(
    content: DocumentContent,
    docType: DocumentType,
    hasUnsavedEdits: Boolean,
    onSelectExport: (ExportAction) -> Unit,
    onShareExport: (ExportAction) -> Unit,
    onOpenScannerToAttach: () -> Unit,
    onPrintDocument: () -> Unit,
    onOpenEditor: () -> Unit,
    onAddNewRowOrSlide: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val exports = remember(content, docType) { availableExportActions(content, docType) }
    val supportsEditing = content !is DocumentContent.Pdf

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = strings.toolsSheetTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = strings.freeBadge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            if (hasUnsavedEdits) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "You have unsaved edits. Use one of the Save/Convert options below to save your updated file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (supportsEditing) {
                Text(
                    text = strings.offlineEditor,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = onOpenEditor,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(AppIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            when (content) {
                                is DocumentContent.Docx -> strings.editDocument
                                is DocumentContent.Spreadsheet -> strings.editSheet
                                is DocumentContent.Pptx -> strings.editSlide
                                is DocumentContent.Pdf -> strings.editDocument
                            }
                        )
                    }
                    if (content is DocumentContent.Pptx || content is DocumentContent.Docx) {
                        OutlinedButton(
                            onClick = onAddNewRowOrSlide,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(if (content is DocumentContent.Pptx) strings.addSlide else strings.addParagraph)
                        }
                    }
                }
                if (content is DocumentContent.Spreadsheet) {
                    Text(
                        text = "Tip: Tap any cell in the sheet and choose \"Edit Cell\" to modify its value directly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
            }

            OutlinedCard(
                onClick = onOpenScannerToAttach,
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
                        imageVector = AppIcons.DocumentScanner,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.scanAttachTitle,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = strings.scanAttachSub,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            OutlinedCard(
                onClick = onPrintDocument,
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
                        imageVector = AppIcons.Print,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.printDocTitle,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = strings.printDocSub,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Text(
                text = strings.convertExportTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            for (action in exports) {
                OutlinedCard(
                    onClick = { onSelectExport(action) },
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
                            imageVector = when {
                                action == ExportAction.PDF_SIGN_PAGE -> AppIcons.Draw
                                action.title.startsWith("Save") -> AppIcons.Save
                                else -> AppIcons.SwapHoriz
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = action.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = action.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = { onShareExport(action) },
                        ) {
                            Icon(
                                imageVector = AppIcons.Share,
                                contentDescription = "Convert and share",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PdfSplitRangeDialog(
    pageCount: Int,
    currentPage: Int,
    isShareFlow: Boolean = false,
    onConfirmRange: (startPage: Int, endPage: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val safeMax = pageCount.coerceAtLeast(1)
    var startStr by remember { mutableStateOf(currentPage.coerceIn(1, safeMax).toString()) }
    var endStr by remember { mutableStateOf(safeMax.toString()) }
    val startVal = startStr.toIntOrNull()
    val endVal = endStr.toIntOrNull()
    val valid = pageCount > 0 && startVal != null && endVal != null && startVal in 1..pageCount && endVal in startVal..pageCount

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Split / Extract PDF Pages") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isShareFlow) {
                        "Choose a page range (1–$pageCount) to share as a standalone PDF."
                    } else {
                        "Choose a page range (1–$pageCount) to save as a new standalone PDF."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = startStr,
                        onValueChange = { startStr = it.filter { c -> c.isDigit() } },
                        label = { Text("From Page") },
                        singleLine = true,
                        isError = !valid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = endStr,
                        onValueChange = { endStr = it.filter { c -> c.isDigit() } },
                        label = { Text("To Page") },
                        singleLine = true,
                        isError = !valid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (!valid) {
                    Text(
                        text = "Enter valid page numbers between 1 and $pageCount (From ≤ To).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = valid,
                onClick = {
                    if (startVal != null && endVal != null) {
                        onConfirmRange(startVal, endVal)
                    }
                    onDismiss()
                },
            ) {
                Text(if (isShareFlow) "Share PDF" else "Choose Save Location")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
