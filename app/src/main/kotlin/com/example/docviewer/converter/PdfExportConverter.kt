package com.example.docviewer.converter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.DocxBlock
import com.example.docviewer.model.SlideElement
import com.example.docviewer.parser.XlsxParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

enum class SignaturePosition(val label: String) {
    BOTTOM_RIGHT("Bottom Right"),
    BOTTOM_CENTER("Bottom Center"),
    BOTTOM_LEFT("Bottom Left"),
    CENTER("Center"),
}

data class SignaturePayload(
    val pageIndex0Based: Int,
    val strokes: List<List<Pair<Float, Float>>>, // normalized 0..1 coordinates inside pad
    val strokeColorArgb: Int,
    val position: SignaturePosition = SignaturePosition.BOTTOM_RIGHT,
)

data class PdfPageEditSpec(
    val sourcePageIndex0Based: Int,
    val rotationDegrees: Int = 0, // normalized 0, 90, 180, 270
)

enum class TextAnnotationPosition(val label: String) {
    TOP_LEFT("Top Left"),
    TOP_RIGHT("Top Right"),
    CENTER("Center"),
    BOTTOM_LEFT("Bottom Left"),
    BOTTOM_CENTER("Bottom Center"),
    BOTTOM_RIGHT("Bottom Right"),
}

data class TextAnnotationPayload(
    val pageIndex0Based: Int,
    val text: String,
    val textColorArgb: Int,
    val fontSizePt: Float = 16f,
    val position: TextAnnotationPosition = TextAnnotationPosition.BOTTOM_RIGHT,
    val showBox: Boolean = false,
)

/**
 * 100% offline Android PDF conversion & PDF page export engine using
 * native android.graphics.pdf.PdfDocument and PdfRenderer.
 */
object PdfExportConverter {
    private const val A4_W = 595
    private const val A4_H = 842
    private const val MARGIN = 40f

    fun convertDocxToPdf(content: DocumentContent.Docx, outputStream: OutputStream) {
        val pdf = PdfDocument()
        try {
            var pageNum = 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(A4_W, A4_H, pageNum).create())
            var canvas = page.canvas
            var y = MARGIN
            val contentWidth = (A4_W - MARGIN * 2).toInt()

            fun newPage() {
                pdf.finishPage(page)
                pageNum++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(A4_W, A4_H, pageNum).create())
                canvas = page.canvas
                y = MARGIN
            }

            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30, 30, 30)
                textSize = 12f
            }
            val borderPaint = Paint().apply {
                color = Color.rgb(200, 204, 210)
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
            }
            val headerBgPaint = Paint().apply {
                color = Color.rgb(232, 240, 254)
                style = Paint.Style.FILL
            }

            for (block in content.blocks) {
                when (block) {
                    is DocxBlock.Paragraph -> {
                        val paint = TextPaint(bodyPaint).apply {
                            textSize = when (block.headingLevel) {
                                1 -> 18f
                                2 -> 15f
                                3 -> 13.5f
                                else -> 11.5f
                            }
                            typeface = if (block.headingLevel in 1..3 || block.runs.all { it.bold }) {
                                Typeface.DEFAULT_BOLD
                            } else {
                                Typeface.DEFAULT
                            }
                            color = if (block.headingLevel == 1) Color.rgb(21, 101, 192) else Color.rgb(33, 33, 33)
                        }
                        val text = (if (block.isBullet) "•  " else "") + block.plainText
                        val layout = StaticLayout.Builder
                            .obtain(text, 0, text.length, paint, contentWidth)
                            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                            .setLineSpacing(3f, 1.15f)
                            .build()

                        if (y + layout.height > A4_H - MARGIN && y > MARGIN + 10f) {
                            newPage()
                        }
                        canvas.save()
                        canvas.translate(MARGIN, y)
                        layout.draw(canvas)
                        canvas.restore()
                        y += layout.height + if (block.headingLevel > 0) 10f else 7f
                    }
                    is DocxBlock.Table -> {
                        val maxCols = block.rows.maxOfOrNull { it.size } ?: continue
                        if (maxCols <= 0) continue
                        val colW = contentWidth.toFloat() / maxCols
                        val cellPaint = TextPaint(bodyPaint).apply { textSize = 10f }

                        for ((rowIdx, row) in block.rows.withIndex()) {
                            val cellLayouts = (0 until maxCols).map { col ->
                                val txt = row.getOrElse(col) { "" }
                                val p = if (rowIdx == 0) TextPaint(cellPaint).apply { typeface = Typeface.DEFAULT_BOLD } else cellPaint
                                StaticLayout.Builder.obtain(txt, 0, txt.length, p, (colW - 8f).toInt().coerceAtLeast(24)).build()
                            }
                            val rowH = (cellLayouts.maxOfOrNull { it.height } ?: 14) + 10f
                            if (y + rowH > A4_H - MARGIN && y > MARGIN + 10f) {
                                newPage()
                            }
                            if (rowIdx == 0) {
                                canvas.drawRect(MARGIN, y, MARGIN + contentWidth, y + rowH, headerBgPaint)
                            }
                            cellLayouts.forEachIndexed { col, layout ->
                                val x = MARGIN + col * colW
                                canvas.drawRect(x, y, x + colW, y + rowH, borderPaint)
                                canvas.save()
                                canvas.translate(x + 4f, y + 5f)
                                layout.draw(canvas)
                                canvas.restore()
                            }
                            y += rowH
                        }
                        y += 10f
                    }
                    is DocxBlock.Image -> {
                        val bmp = decodeDownsampledBitmap(block.bytes, maxDim = 1600) ?: continue
                        try {
                            val scale = minOf(contentWidth.toFloat() / bmp.width.coerceAtLeast(1), 260f / bmp.height.coerceAtLeast(1), 1f)
                            val drawW = (bmp.width * scale).toInt().coerceAtLeast(1)
                            val drawH = (bmp.height * scale).toInt().coerceAtLeast(1)
                            if (y + drawH > A4_H - MARGIN && y > MARGIN + 10f) {
                                newPage()
                            }
                            val dst = Rect(MARGIN.toInt(), y.toInt(), MARGIN.toInt() + drawW, y.toInt() + drawH)
                            canvas.drawBitmap(bmp, null, dst, null)
                            y += drawH + 10f
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
            }

            pdf.finishPage(page)
            pdf.writeTo(outputStream)
        } finally {
            pdf.close()
        }
    }

    fun convertSpreadsheetToPdf(content: DocumentContent.Spreadsheet, outputStream: OutputStream) {
        // Landscape A4 for wide spreadsheets
        val pageW = A4_H
        val pageH = A4_W
        val margin = 32f
        val availW = pageW - margin * 2

        val pdf = PdfDocument()
        try {
            var pageNum = 0
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(46, 125, 50)
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
            }
            val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(33, 33, 33)
                textSize = 9.5f
                typeface = Typeface.DEFAULT_BOLD
            }
            val cellPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(45, 45, 45)
                textSize = 9.5f
            }
            val borderPaint = Paint().apply {
                color = Color.rgb(200, 204, 210)
                style = Paint.Style.STROKE
                strokeWidth = 0.6f
            }
            val headerBg = Paint().apply { color = Color.rgb(232, 245, 233) }
            val altBg = Paint().apply { color = Color.rgb(248, 250, 248) }

            for (sheet in content.sheets) {
                val cols = sheet.columnCount.coerceIn(1, 16)
                val rowNumW = 28f
                val colW = (availW - rowNumW) / cols

                fun startSheetPage(): Pair<PdfDocument.Page, Float> {
                    pageNum++
                    val p = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                    val c = p.canvas
                    c.drawText(sheet.name, margin, margin + 12f, titlePaint)
                    var yy = margin + 24f

                    // Column headers
                    c.drawRect(margin, yy, margin + availW, yy + 18f, headerBg)
                    c.drawRect(margin, yy, margin + rowNumW, yy + 18f, borderPaint)
                    c.drawText("#", margin + 8f, yy + 13f, headerPaint)
                    for (col in 0 until cols) {
                        val x = margin + rowNumW + col * colW
                        c.drawRect(x, yy, x + colW, yy + 18f, borderPaint)
                        c.drawText(XlsxParser.columnNameFromIndex(col), x + 4f, yy + 13f, headerPaint)
                    }
                    yy += 18f
                    return p to yy
                }

                var (page, y) = startSheetPage()
                var canvas = page.canvas

                for ((rIdx, row) in sheet.rows.take(1500).withIndex()) {
                    val rowH = 18f
                    if (y + rowH > pageH - margin) {
                        pdf.finishPage(page)
                        val next = startSheetPage()
                        page = next.first
                        y = next.second
                        canvas = page.canvas
                    }
                    if (rIdx % 2 == 1) {
                        canvas.drawRect(margin, y, margin + availW, y + rowH, altBg)
                    }
                    canvas.drawRect(margin, y, margin + rowNumW, y + rowH, borderPaint)
                    canvas.drawText(row.rowNumber.toString(), margin + 4f, y + 13f, cellPaint)

                    for (col in 0 until cols) {
                        val x = margin + rowNumW + col * colW
                        canvas.drawRect(x, y, x + colW, y + rowH, borderPaint)
                        val text = row.cells.getOrElse(col) { "" }.replace('\n', ' ')
                        val maxChars = ((colW - 6f) / 5.2f).toInt().coerceAtLeast(3)
                        val clipped = if (text.length > maxChars) text.take(maxChars - 1) + "…" else text
                        canvas.drawText(clipped, x + 3f, y + 13f, if (row.rowNumber == 1) headerPaint else cellPaint)
                    }
                    y += rowH
                }
                pdf.finishPage(page)
            }

            if (pageNum == 0) {
                val emptyPage = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
                emptyPage.canvas.drawText("(Empty Spreadsheet)", margin, margin + 20f, titlePaint)
                pdf.finishPage(emptyPage)
                pageNum = 1
            }

            // Append any scanned documents / ID cards attached to this spreadsheet
            for (scan in content.attachedScans) {
                val bmp = decodeDownsampledBitmap(scan.bytes, maxDim = 1800) ?: continue
                try {
                    val landscape = bmp.width > bmp.height
                    val pW = if (landscape) A4_H else A4_W
                    val pH = if (landscape) A4_W else A4_H
                    val pad = 28f
                    val scale = minOf((pW - pad * 2) / bmp.width.coerceAtLeast(1), (pH - pad * 2) / bmp.height.coerceAtLeast(1))
                    val drawW = (bmp.width * scale).toInt().coerceAtLeast(1)
                    val drawH = (bmp.height * scale).toInt().coerceAtLeast(1)
                    val left = ((pW - drawW) / 2f).toInt()
                    val top = ((pH - drawH) / 2f).toInt()
                    pageNum++
                    val scanPage = pdf.startPage(PdfDocument.PageInfo.Builder(pW, pH, pageNum).create())
                    scanPage.canvas.drawColor(Color.WHITE)
                    scanPage.canvas.drawBitmap(bmp, null, Rect(left, top, left + drawW, top + drawH), null)
                    pdf.finishPage(scanPage)
                } finally {
                    bmp.recycle()
                }
            }
            pdf.writeTo(outputStream)
        } finally {
            pdf.close()
        }
    }

    fun convertPptxToPdf(content: DocumentContent.Pptx, outputStream: OutputStream) {
        val slideW = 960
        val slideH = 540
        val margin = 44f
        val availW = (slideW - margin * 2).toInt()

        val pdf = PdfDocument()
        try {
            val accentPaint = Paint().apply { color = Color.rgb(216, 67, 21) }
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(26, 28, 30)
                textSize = 26f
                typeface = Typeface.DEFAULT_BOLD
            }
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(48, 50, 54)
                textSize = 15f
            }
            val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(120, 125, 130)
                textSize = 11f
            }

            if (content.slides.isEmpty()) {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(slideW, slideH, 1).create())
                page.canvas.drawColor(Color.WHITE)
                page.canvas.drawRect(0f, 0f, slideW.toFloat(), 10f, accentPaint)
                page.canvas.drawText("Empty Presentation", margin, 64f, titlePaint)
                pdf.finishPage(page)
            }

            content.slides.forEachIndexed { idx, slide ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(slideW, slideH, idx + 1).create())
                val canvas = page.canvas
                canvas.drawColor(Color.WHITE)
                canvas.drawRect(0f, 0f, slideW.toFloat(), 10f, accentPaint)

                var y = 38f
                canvas.drawText("SLIDE ${slide.index} / ${content.slides.size}", margin, y, metaPaint)
                y += 18f

                if (!slide.title.isNullOrBlank()) {
                    val layout = StaticLayout.Builder.obtain(slide.title, 0, slide.title.length, titlePaint, availW)
                        .setLineSpacing(4f, 1.15f)
                        .build()
                    canvas.save()
                    canvas.translate(margin, y)
                    layout.draw(canvas)
                    canvas.restore()
                    y += layout.height + 16f
                }

                for (el in slide.elements) {
                    if (y > slideH - 40f) break
                    when (el) {
                        is SlideElement.TextBlock -> {
                            for (para in el.paragraphs) {
                                if (y > slideH - 36f) break
                                val text = (if (para.isBullet) "•  " else "") + para.plainText
                                val indent = para.level * 18f
                                val layout = StaticLayout.Builder.obtain(
                                    text,
                                    0,
                                    text.length,
                                    bodyPaint,
                                    (availW - indent.toInt()).coerceAtLeast(100),
                                ).setLineSpacing(3f, 1.2f).build()
                                canvas.save()
                                canvas.translate(margin + indent, y)
                                layout.draw(canvas)
                                canvas.restore()
                                y += layout.height + 8f
                            }
                        }
                        is SlideElement.Table -> {
                            val maxCols = el.rows.maxOfOrNull { it.size } ?: continue
                            if (maxCols <= 0) continue
                            val colW = availW.toFloat() / maxCols
                            val border = Paint().apply {
                                color = Color.rgb(200, 200, 200)
                                style = Paint.Style.STROKE
                            }
                            for (row in el.rows) {
                                if (y + 22f > slideH - 30f) break
                                for (c in 0 until maxCols) {
                                    val x = margin + c * colW
                                    canvas.drawRect(x, y, x + colW, y + 22f, border)
                                    val txt = row.getOrElse(c) { "" }.replace('\n', ' ').take(30)
                                    canvas.drawText(txt, x + 5f, y + 15f, bodyPaint)
                                }
                                y += 22f
                            }
                            y += 10f
                        }
                        is SlideElement.Image -> {
                            val bmp = decodeDownsampledBitmap(el.bytes, maxDim = 1600) ?: continue
                            try {
                                val remainingH = (slideH - y - 28f).coerceAtLeast(80f)
                                val scale = minOf(availW.toFloat() / bmp.width.coerceAtLeast(1), remainingH / bmp.height.coerceAtLeast(1), 1f)
                                val w = (bmp.width * scale).toInt().coerceAtLeast(1)
                                val h = (bmp.height * scale).toInt().coerceAtLeast(1)
                                canvas.drawBitmap(bmp, null, Rect(margin.toInt(), y.toInt(), margin.toInt() + w, y.toInt() + h), null)
                                y += h + 12f
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }
                pdf.finishPage(page)
            }
            pdf.writeTo(outputStream)
        } finally {
            pdf.close()
        }
    }

    private fun renderMaxDimForPageCount(totalPages: Int): Float = when {
        totalPages <= 15 -> 1800f
        totalPages <= 40 -> 1300f
        else -> 960f
    }

    /**
     * Extracts a page range (1-based inclusive) from an existing PDF into a new standalone PDF.
     */
    fun extractPdfPageRange(
        cacheFilePath: String,
        startPage1Based: Int,
        endPage1Based: Int,
        outputStream: OutputStream,
    ) {
        val outPdf = PdfDocument()
        try {
            ParcelFileDescriptor.open(File(cacheFilePath), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    require(renderer.pageCount > 0) { "This PDF has no pages." }
                    val startIdx = (startPage1Based - 1).coerceIn(0, renderer.pageCount - 1)
                    val endIdx = (endPage1Based - 1).coerceIn(startIdx, renderer.pageCount - 1)
                    val maxDim = renderMaxDimForPageCount(endIdx - startIdx + 1)
                    var outPageNum = 1
                    for (idx in startIdx..endIdx) {
                        renderer.openPage(idx).use { srcPage ->
                            val w = srcPage.width.coerceAtLeast(1)
                            val h = srcPage.height.coerceAtLeast(1)
                            val scale = minOf(2f, maxDim / maxOf(w, h).toFloat()).coerceAtLeast(0.05f)
                            val bmpW = (w * scale).toInt().coerceAtLeast(1)
                            val bmpH = (h * scale).toInt().coerceAtLeast(1)
                            // PdfRenderer.Page.render() requires ARGB_8888 on Android
                            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            try {
                                bmp.eraseColor(Color.WHITE)
                                srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val dstPage = outPdf.startPage(PdfDocument.PageInfo.Builder(w, h, outPageNum++).create())
                                dstPage.canvas.drawBitmap(bmp, null, Rect(0, 0, w, h), null)
                                outPdf.finishPage(dstPage)
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }
            }
            outPdf.writeTo(outputStream)
        } finally {
            outPdf.close()
        }
    }

    /**
     * Renders a single PDF page (0-based) to a high-resolution PNG image.
     */
    fun exportPdfPageToPng(
        cacheFilePath: String,
        pageIndex0Based: Int,
        outputStream: OutputStream,
    ) {
        ParcelFileDescriptor.open(File(cacheFilePath), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                require(renderer.pageCount > 0) { "This PDF has no pages." }
                val safeIdx = pageIndex0Based.coerceIn(0, renderer.pageCount - 1)
                renderer.openPage(safeIdx).use { page ->
                    val w = page.width.coerceAtLeast(1)
                    val h = page.height.coerceAtLeast(1)
                    val scale = minOf(2f, 2200f / maxOf(w, h).toFloat()).coerceAtLeast(0.05f)
                    val bmpW = (w * scale).toInt().coerceAtLeast(1)
                    val bmpH = (h * scale).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    try {
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                        outputStream.flush()
                    } finally {
                        bmp.recycle()
                    }
                }
            }
        }
    }

    private fun decodeDownsampledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null
        var sample = 1
        while ((rawW / sample) > maxDim || (rawH / sample) > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    /**
     * Converts 1 or more picked gallery/file images into a clean multi-page A4 PDF.
     */
    fun convertImagesToPdf(
        context: Context,
        imageUris: List<Uri>,
        outputStream: OutputStream,
    ) {
        require(imageUris.isNotEmpty()) { "Select at least one image." }
        val pdf = PdfDocument()
        try {
            var pageNum = 0
            for (uri in imageUris) {
                val bmp = com.example.docviewer.scanner.DocumentEdgeScanner.loadOrientedBitmap(
                    context = context,
                    uri = uri,
                    maxDim = 1800,
                ) ?: continue
                try {
                    val landscape = bmp.width > bmp.height
                    val pageW = if (landscape) A4_H else A4_W
                    val pageH = if (landscape) A4_W else A4_H
                    val pad = 28f
                    val availW = pageW - pad * 2
                    val availH = pageH - pad * 2
                    val scale = minOf(availW / bmp.width.coerceAtLeast(1), availH / bmp.height.coerceAtLeast(1))
                    val drawW = (bmp.width * scale).toInt().coerceAtLeast(1)
                    val drawH = (bmp.height * scale).toInt().coerceAtLeast(1)
                    val left = ((pageW - drawW) / 2f).toInt()
                    val top = ((pageH - drawH) / 2f).toInt()

                    pageNum++
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                    page.canvas.drawColor(Color.WHITE)
                    page.canvas.drawBitmap(bmp, null, Rect(left, top, left + drawW, top + drawH), null)
                    pdf.finishPage(page)
                } finally {
                    bmp.recycle()
                }
            }
            if (pageNum == 0) {
                throw IllegalArgumentException("Could not decode any of the selected images.")
            }
            pdf.writeTo(outputStream)
        } finally {
            pdf.close()
        }
    }

    /**
     * Merges 2 or more PDFs into a single standalone PDF completely offline.
     */
    fun mergePdfs(
        context: Context,
        pdfUris: List<Uri>,
        outputStream: OutputStream,
    ) {
        require(pdfUris.size >= 2) { "Select at least 2 PDF files to merge." }
        val tempDir = File(context.cacheDir, "pdf_merge_tmp").apply { mkdirs() }
        val staleCutoff = System.currentTimeMillis() - 15 * 60 * 1000L
        tempDir.listFiles()?.forEach { f ->
            if (f.lastModified() < staleCutoff) runCatching { f.delete() }
        }
        val outPdf = PdfDocument()
        var outPageNum = 0
        try {
            for (uri in pdfUris) {
                val tmp = File.createTempFile("merge_", ".pdf", tempDir)
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(tmp).use { output ->
                            com.example.docviewer.parser.DocumentLoader.copyStreamWithCap(input, output)
                        }
                    } ?: continue

                    ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                        PdfRenderer(pfd).use { renderer ->
                            val maxDim = renderMaxDimForPageCount(outPageNum + renderer.pageCount)
                            for (idx in 0 until renderer.pageCount) {
                                renderer.openPage(idx).use { srcPage ->
                                    val w = srcPage.width.coerceAtLeast(1)
                                    val h = srcPage.height.coerceAtLeast(1)
                                    val scale = minOf(2f, maxDim / maxOf(w, h).toFloat()).coerceAtLeast(0.05f)
                                    val bmpW = (w * scale).toInt().coerceAtLeast(1)
                                    val bmpH = (h * scale).toInt().coerceAtLeast(1)
                                    val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                    try {
                                        bmp.eraseColor(Color.WHITE)
                                        srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                        outPageNum++
                                        val dstPage = outPdf.startPage(PdfDocument.PageInfo.Builder(w, h, outPageNum).create())
                                        dstPage.canvas.drawBitmap(bmp, null, Rect(0, 0, w, h), null)
                                        outPdf.finishPage(dstPage)
                                    } finally {
                                        bmp.recycle()
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    runCatching { tmp.delete() }
                }
            }
            if (outPageNum == 0) {
                throw IllegalArgumentException("No readable PDF pages found to merge.")
            }
            outPdf.writeTo(outputStream)
        } finally {
            outPdf.close()
        }
    }

    /**
     * Stamps a hand-drawn signature onto a chosen page of an existing PDF and writes a new signed PDF.
     */
    fun signPdfPage(
        cacheFilePath: String,
        signature: SignaturePayload,
        outputStream: OutputStream,
    ) {
        require(signature.strokes.isNotEmpty()) { "Draw a signature first." }
        val outPdf = PdfDocument()
        try {
            ParcelFileDescriptor.open(File(cacheFilePath), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    require(renderer.pageCount > 0) { "This PDF has no pages." }
                    val targetPage = signature.pageIndex0Based.coerceIn(0, renderer.pageCount - 1)
                    val maxDim = renderMaxDimForPageCount(renderer.pageCount)
                    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = signature.strokeColorArgb
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        strokeWidth = 2.4f
                    }
                    var outPageNum = 1
                    for (idx in 0 until renderer.pageCount) {
                        renderer.openPage(idx).use { srcPage ->
                            val w = srcPage.width.coerceAtLeast(1)
                            val h = srcPage.height.coerceAtLeast(1)
                            val scale = minOf(2f, maxDim / maxOf(w, h).toFloat()).coerceAtLeast(0.05f)
                            val bmpW = (w * scale).toInt().coerceAtLeast(1)
                            val bmpH = (h * scale).toInt().coerceAtLeast(1)
                            // PdfRenderer.Page.render() requires ARGB_8888 on Android
                            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            try {
                                bmp.eraseColor(Color.WHITE)
                                srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val dstPage = outPdf.startPage(PdfDocument.PageInfo.Builder(w, h, outPageNum++).create())
                                val canvas = dstPage.canvas
                                canvas.drawBitmap(bmp, null, Rect(0, 0, w, h), null)

                                if (idx == targetPage) {
                                    val boxW = w * 0.34f
                                    val boxH = boxW * 0.48f
                                    val pad = 34f
                                    val left = when (signature.position) {
                                        SignaturePosition.BOTTOM_RIGHT -> w - boxW - pad
                                        SignaturePosition.BOTTOM_CENTER, SignaturePosition.CENTER -> (w - boxW) / 2f
                                        SignaturePosition.BOTTOM_LEFT -> pad
                                    }
                                    val top = when (signature.position) {
                                        SignaturePosition.CENTER -> (h - boxH) / 2f
                                        else -> h - boxH - pad
                                    }
                                    for (stroke in signature.strokes) {
                                        if (stroke.size == 1) {
                                            val (nx, ny) = stroke[0]
                                            canvas.drawPoint(left + nx * boxW, top + ny * boxH, strokePaint)
                                        } else if (stroke.size > 1) {
                                            val path = Path()
                                            stroke.forEachIndexed { pIdx, (nx, ny) ->
                                                val px = left + nx * boxW
                                                val py = top + ny * boxH
                                                if (pIdx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                                            }
                                            canvas.drawPath(path, strokePaint)
                                        }
                                    }
                                }
                                outPdf.finishPage(dstPage)
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }
            }
            outPdf.writeTo(outputStream)
        } finally {
            outPdf.close()
        }
    }

    /**
     * Converts raw scanned JPEG/PNG byte arrays into a clean multi-page A4 PDF.
     */
    fun convertImageBytesToPdf(
        imageByteList: List<ByteArray>,
        outputStream: OutputStream,
    ) {
        require(imageByteList.isNotEmpty()) { "No scanned pages to save." }
        val pdf = PdfDocument()
        try {
            var pageNum = 0
            for (bytes in imageByteList) {
                val bmp = decodeDownsampledBitmap(bytes, maxDim = 1800) ?: continue
                try {
                    val landscape = bmp.width > bmp.height
                    val pageW = if (landscape) A4_H else A4_W
                    val pageH = if (landscape) A4_W else A4_H
                    val pad = 24f
                    val scale = minOf((pageW - pad * 2) / bmp.width.coerceAtLeast(1), (pageH - pad * 2) / bmp.height.coerceAtLeast(1))
                    val drawW = (bmp.width * scale).toInt().coerceAtLeast(1)
                    val drawH = (bmp.height * scale).toInt().coerceAtLeast(1)
                    val left = ((pageW - drawW) / 2f).toInt()
                    val top = ((pageH - drawH) / 2f).toInt()
                    pageNum++
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                    page.canvas.drawColor(Color.WHITE)
                    page.canvas.drawBitmap(bmp, null, Rect(left, top, left + drawW, top + drawH), null)
                    pdf.finishPage(page)
                } finally {
                    bmp.recycle()
                }
            }
            if (pageNum == 0) {
                throw IllegalArgumentException("Could not decode scanned images.")
            }
            pdf.writeTo(outputStream)
        } finally {
            pdf.close()
        }
    }

    /**
     * Copies every page from an existing PDF and appends 1+ scanned images as new PDF pages.
     * Returns the new total page count.
     */
    fun appendImageBytesToPdf(
        existingPdfPath: String,
        extraImageBytes: List<ByteArray>,
        outputStream: OutputStream,
    ): Int {
        require(extraImageBytes.isNotEmpty()) { "No scanned pages to attach." }
        val outPdf = PdfDocument()
        var outPageNum = 0
        try {
            ParcelFileDescriptor.open(File(existingPdfPath), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val maxDim = renderMaxDimForPageCount(renderer.pageCount + extraImageBytes.size)
                    for (idx in 0 until renderer.pageCount) {
                        renderer.openPage(idx).use { srcPage ->
                            val w = srcPage.width.coerceAtLeast(1)
                            val h = srcPage.height.coerceAtLeast(1)
                            val scale = minOf(2f, maxDim / maxOf(w, h).toFloat()).coerceAtLeast(0.05f)
                            val bmpW = (w * scale).toInt().coerceAtLeast(1)
                            val bmpH = (h * scale).toInt().coerceAtLeast(1)
                            // PdfRenderer.Page.render() requires ARGB_8888 on Android
                            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            try {
                                bmp.eraseColor(Color.WHITE)
                                srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                outPageNum++
                                val dstPage = outPdf.startPage(PdfDocument.PageInfo.Builder(w, h, outPageNum).create())
                                dstPage.canvas.drawBitmap(bmp, null, Rect(0, 0, w, h), null)
                                outPdf.finishPage(dstPage)
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }
            }

            for (bytes in extraImageBytes) {
                val bmp = decodeDownsampledBitmap(bytes, maxDim = 1800) ?: continue
                try {
                    val landscape = bmp.width > bmp.height
                    val pageW = if (landscape) A4_H else A4_W
                    val pageH = if (landscape) A4_W else A4_H
                    val pad = 24f
                    val scale = minOf((pageW - pad * 2) / bmp.width.coerceAtLeast(1), (pageH - pad * 2) / bmp.height.coerceAtLeast(1))
                    val drawW = (bmp.width * scale).toInt().coerceAtLeast(1)
                    val drawH = (bmp.height * scale).toInt().coerceAtLeast(1)
                    val left = ((pageW - drawW) / 2f).toInt()
                    val top = ((pageH - drawH) / 2f).toInt()
                    outPageNum++
                    val dstPage = outPdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, outPageNum).create())
                    dstPage.canvas.drawColor(Color.WHITE)
                    dstPage.canvas.drawBitmap(bmp, null, Rect(left, top, left + drawW, top + drawH), null)
                    outPdf.finishPage(dstPage)
                } finally {
                    bmp.recycle()
                }
            }

            outPdf.writeTo(outputStream)
            return outPageNum
        } finally {
            outPdf.close()
        }
    }

    /**
     * Rebuilds a PDF using an explicit ordered list of source pages and clockwise rotations
     * (supports rotating, reordering, and deleting pages completely offline).
     */
    fun organizePdfPages(
        existingPdfPath: String,
        specs: List<PdfPageEditSpec>,
        outputStream: OutputStream,
    ) {
        require(specs.isNotEmpty()) { "At least one page is required." }
        val outPdf = PdfDocument()
        try {
            ParcelFileDescriptor.open(File(existingPdfPath), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val pageCount = renderer.pageCount
                    if (pageCount <= 0) throw IllegalArgumentException("Source PDF has no pages.")
                    val maxDim = renderMaxDimForPageCount(specs.size)
                    var outNum = 0

                    for (spec in specs) {
                        if (spec.sourcePageIndex0Based !in 0 until pageCount) continue
                        val rot = ((spec.rotationDegrees % 360) + 360) % 360
                        val swap = rot == 90 || rot == 270
                        renderer.openPage(spec.sourcePageIndex0Based).use { srcPage ->
                            val srcW = srcPage.width.coerceAtLeast(1)
                            val srcH = srcPage.height.coerceAtLeast(1)
                            val scale = minOf(2f, maxDim / maxOf(srcW, srcH).toFloat()).coerceAtLeast(0.05f)
                            val bmpW = (srcW * scale).toInt().coerceAtLeast(1)
                            val bmpH = (srcH * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            try {
                                bmp.eraseColor(Color.WHITE)
                                srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val outW = if (swap) srcH else srcW
                                val outH = if (swap) srcW else srcH
                                outNum++
                                val dstPage = outPdf.startPage(PdfDocument.PageInfo.Builder(outW, outH, outNum).create())
                                val canvas = dstPage.canvas
                                canvas.drawColor(Color.WHITE)
                                canvas.save()
                                when (rot) {
                                    90 -> {
                                        canvas.translate(outW.toFloat(), 0f)
                                        canvas.rotate(90f)
                                    }
                                    180 -> {
                                        canvas.translate(outW.toFloat(), outH.toFloat())
                                        canvas.rotate(180f)
                                    }
                                    270 -> {
                                        canvas.translate(0f, outH.toFloat())
                                        canvas.rotate(270f)
                                    }
                                }
                                canvas.drawBitmap(bmp, null, Rect(0, 0, srcW, srcH), null)
                                canvas.restore()
                                outPdf.finishPage(dstPage)
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                    if (outNum == 0) throw IllegalArgumentException("No valid pages selected.")
                }
            }
            outPdf.writeTo(outputStream)
        } finally {
            outPdf.close()
        }
    }

    /**
     * Stamps typed text, date, or verification badges onto a chosen PDF page offline.
     */
    fun annotatePdfWithText(
        existingPdfPath: String,
        annotation: TextAnnotationPayload,
        outputStream: OutputStream,
    ) {
        val cleanText = annotation.text.trim()
        require(cleanText.isNotEmpty()) { "Annotation text cannot be empty." }
        val outPdf = PdfDocument()
        try {
            ParcelFileDescriptor.open(File(existingPdfPath), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val pageCount = renderer.pageCount
                    if (pageCount <= 0) throw IllegalArgumentException("Source PDF has no pages.")
                    val targetIdx = annotation.pageIndex0Based.coerceIn(0, pageCount - 1)
                    val maxDim = renderMaxDimForPageCount(pageCount)

                    for (idx in 0 until pageCount) {
                        renderer.openPage(idx).use { srcPage ->
                            val w = srcPage.width.coerceAtLeast(1)
                            val h = srcPage.height.coerceAtLeast(1)
                            val scale = minOf(2f, maxDim / maxOf(w, h).toFloat()).coerceAtLeast(0.05f)
                            val bmpW = (w * scale).toInt().coerceAtLeast(1)
                            val bmpH = (h * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            try {
                                bmp.eraseColor(Color.WHITE)
                                srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val dstPage = outPdf.startPage(PdfDocument.PageInfo.Builder(w, h, idx + 1).create())
                                val canvas = dstPage.canvas
                                canvas.drawBitmap(bmp, null, Rect(0, 0, w, h), null)
                                if (idx == targetIdx) {
                                    drawTextAnnotation(canvas, w.toFloat(), h.toFloat(), annotation.copy(text = cleanText))
                                }
                                outPdf.finishPage(dstPage)
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }
            }
            outPdf.writeTo(outputStream)
        } finally {
            outPdf.close()
        }
    }

    private fun drawTextAnnotation(
        canvas: Canvas,
        pageW: Float,
        pageH: Float,
        annotation: TextAnnotationPayload,
    ) {
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = annotation.textColorArgb
            textSize = annotation.fontSizePt.coerceIn(10f, 36f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val maxBoxW = (pageW * 0.62f).toInt().coerceAtLeast(120)
        val lines = annotation.text.lines()
        val measuredMaxW = lines.maxOfOrNull { textPaint.measureText(it) } ?: 60f
        val layoutW = measuredMaxW.toInt().coerceIn(40, maxBoxW)
        val layout = StaticLayout.Builder
            .obtain(annotation.text, 0, annotation.text.length, textPaint, layoutW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(2f, 1.1f)
            .build()

        val padH = if (annotation.showBox) 12f else 4f
        val padV = if (annotation.showBox) 8f else 4f
        val boxW = layout.width + padH * 2f
        val boxH = layout.height + padV * 2f
        val edgeMargin = 28f

        val left = when (annotation.position) {
            TextAnnotationPosition.TOP_LEFT, TextAnnotationPosition.BOTTOM_LEFT -> edgeMargin
            TextAnnotationPosition.TOP_RIGHT, TextAnnotationPosition.BOTTOM_RIGHT -> (pageW - boxW - edgeMargin).coerceAtLeast(edgeMargin)
            TextAnnotationPosition.CENTER, TextAnnotationPosition.BOTTOM_CENTER -> ((pageW - boxW) / 2f).coerceAtLeast(edgeMargin)
        }
        val top = when (annotation.position) {
            TextAnnotationPosition.TOP_LEFT, TextAnnotationPosition.TOP_RIGHT -> edgeMargin
            TextAnnotationPosition.CENTER -> ((pageH - boxH) / 2f).coerceAtLeast(edgeMargin)
            TextAnnotationPosition.BOTTOM_LEFT, TextAnnotationPosition.BOTTOM_CENTER, TextAnnotationPosition.BOTTOM_RIGHT ->
                (pageH - boxH - edgeMargin).coerceAtLeast(edgeMargin)
        }

        if (annotation.showBox) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(235, 255, 255, 255)
                style = Paint.Style.FILL
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = annotation.textColorArgb
                style = Paint.Style.STROKE
                strokeWidth = 2.2f
            }
            val rect = android.graphics.RectF(left, top, left + boxW, top + boxH)
            canvas.drawRoundRect(rect, 6f, 6f, bgPaint)
            canvas.drawRoundRect(rect, 6f, 6f, borderPaint)
        }

        canvas.save()
        canvas.translate(left + padH, top + padV)
        layout.draw(canvas)
        canvas.restore()
    }
}
