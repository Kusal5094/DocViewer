package com.example.docviewer.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ScanMode(val label: String) {
    DOCUMENT("Document"),
    ID_CARD_TWO_SIDES("ID Card / License (2 Sides)"),
}

enum class ScanEnhanceFilter(val label: String) {
    ORIGINAL("Original"),
    MAGIC_ENHANCE("Magic Color"),
    BLACK_AND_WHITE("B&W Scan"),
}

data class NormalizedPoint(val x: Float, val y: Float)

data class DocumentQuad(
    val topLeft: NormalizedPoint,
    val topRight: NormalizedPoint,
    val bottomRight: NormalizedPoint,
    val bottomLeft: NormalizedPoint,
) {
    companion object {
        fun defaultInset(margin: Float = 0.07f): DocumentQuad = DocumentQuad(
            topLeft = NormalizedPoint(margin, margin),
            topRight = NormalizedPoint(1f - margin, margin),
            bottomRight = NormalizedPoint(1f - margin, 1f - margin),
            bottomLeft = NormalizedPoint(margin, 1f - margin),
        )
    }
}

/**
 * 100% offline document & ID-card scanner engine:
 * - EXIF-aware bitmap loading
 * - Automatic background-contrast + connected-component quadrilateral edge detection
 * - Hardware-accelerated perspective unwarp (Matrix.setPolyToPoly)
 * - Document enhancement filters (Original / Magic Color / B&W Scan)
 * - Two-side ID Card / Driving License A4 sheet composition (ISO ID-1 ratio 1.586:1)
 */
object DocumentEdgeScanner {

    /**
     * Loads a bitmap from a content URI safely downsampled to maxDim, applying JPEG EXIF rotation.
     */
    fun loadOrientedBitmap(context: Context, uri: Uri, maxDim: Int = 2000): Bitmap? {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val baos = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            var total = 0L
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > 30L * 1024L * 1024L) break
                baos.write(buf, 0, read)
            }
            baos.toByteArray()
        } ?: return null
        if (rawBytes.isEmpty()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while ((bounds.outWidth / sample) > maxDim || (bounds.outHeight / sample) > maxDim) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeByteArray(
            rawBytes,
            0,
            rawBytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null

        val rotationDeg = readJpegExifRotationDegrees(rawBytes)
        if (rotationDeg == 0) return decoded

        val matrix = Matrix().apply { postRotate(rotationDeg.toFloat()) }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated != decoded) decoded.recycle()
        return rotated
    }

    /**
     * Automatically detects the 4 corners of a document or ID card placed on a contrasting surface.
     * Falls back cleanly to a neat inset quad if the frame is uniform or already tightly cropped.
     */
    fun detectDocumentQuad(bitmap: Bitmap): DocumentQuad {
        val srcW = bitmap.width
        val srcH = bitmap.height
        if (srcW < 32 || srcH < 32) return DocumentQuad.defaultInset()

        // Downscale for fast analysis (~40ms)
        val scale = min(1f, 300f / max(srcW, srcH).toFloat())
        val w = (srcW * scale).roundToInt().coerceAtLeast(32)
        val h = (srcH * scale).roundToInt().coerceAtLeast(32)
        val small = if (w == srcW && h == srcH) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, w, h, true)
        }

        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== bitmap) small.recycle()

        // 1. Estimate background RGB from the outer 5% border ring
        val borderX = max(2, (w * 0.05f).toInt())
        val borderY = max(2, (h * 0.05f).toInt())
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var borderCount = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (x < borderX || x >= w - borderX || y < borderY || y >= h - borderY) {
                    val c = pixels[y * w + x]
                    sumR += Color.red(c)
                    sumG += Color.green(c)
                    sumB += Color.blue(c)
                    borderCount++
                }
            }
        }
        if (borderCount == 0) return DocumentQuad.defaultInset()
        val bgR = (sumR / borderCount).toInt()
        val bgG = (sumG / borderCount).toInt()
        val bgB = (sumB / borderCount).toInt()

        // 2. Compute per-pixel distance from background & adaptive threshold
        val dists = IntArray(w * h)
        var maxDist = 0
        var sumDist = 0L
        for (i in pixels.indices) {
            val c = pixels[i]
            val dr = Color.red(c) - bgR
            val dg = Color.green(c) - bgG
            val db = Color.blue(c) - bgB
            val d = abs(dr) + abs(dg) + abs(db)
            dists[i] = d
            if (d > maxDist) maxDist = d
            sumDist += d
        }
        if (maxDist < 55) return DocumentQuad.defaultInset()

        val meanDist = (sumDist / pixels.size).toInt()
        val threshold = max(55, ((meanDist * 1.15f).toInt()).coerceAtMost(210))

        val mask = BooleanArray(w * h) { i -> dists[i] >= threshold }

        // 3. Light 3x3 majority smoothing to remove background speckles
        val smooth = BooleanArray(w * h)
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                var count = 0
                for (dy in -1..1) {
                    val r = (y + dy) * w
                    for (dx in -1..1) {
                        if (mask[r + x + dx]) count++
                    }
                }
                smooth[row + x] = count >= 5
            }
        }

        // 4. Find largest connected foreground component via iterative BFS
        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var bestComponent = IntArray(0)
        var bestSize = 0
        val minArea = (w * h * 0.06f).toInt()
        val maxArea = (w * h * 0.94f).toInt()

        for (start in smooth.indices) {
            if (!smooth[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            while (head < tail) {
                val cur = queue[head++]
                val cx = cur % w
                val cy = cur / w
                if (cx > 0) {
                    val n = cur - 1
                    if (smooth[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                }
                if (cx + 1 < w) {
                    val n = cur + 1
                    if (smooth[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                }
                if (cy > 0) {
                    val n = cur - w
                    if (smooth[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                }
                if (cy + 1 < h) {
                    val n = cur + w
                    if (smooth[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                }
            }
            if (tail in minArea..maxArea && tail > bestSize) {
                bestSize = tail
                bestComponent = queue.copyOf(tail)
            }
        }

        if (bestSize < minArea) return DocumentQuad.defaultInset()

        // 5. Extract 4 extremal quadrilateral corners: min(x+y), max(x-y), max(x+y), min(x-y)
        var tlIdx = bestComponent[0]
        var trIdx = bestComponent[0]
        var brIdx = bestComponent[0]
        var blIdx = bestComponent[0]
        var minSum = Int.MAX_VALUE
        var maxSum = Int.MIN_VALUE
        var maxDiff = Int.MIN_VALUE
        var minDiff = Int.MAX_VALUE

        for (idx in bestComponent) {
            val x = idx % w
            val y = idx / w
            val sum = x + y
            val diff = x - y
            if (sum < minSum) { minSum = sum; tlIdx = idx }
            if (sum > maxSum) { maxSum = sum; brIdx = idx }
            if (diff > maxDiff) { maxDiff = diff; trIdx = idx }
            if (diff < minDiff) { minDiff = diff; blIdx = idx }
        }

        val tl = NormalizedPoint((tlIdx % w).toFloat() / w, (tlIdx / w).toFloat() / h)
        val tr = NormalizedPoint((trIdx % w).toFloat() / w, (trIdx / w).toFloat() / h)
        val br = NormalizedPoint((brIdx % w).toFloat() / w, (brIdx / w).toFloat() / h)
        val bl = NormalizedPoint((blIdx % w).toFloat() / w, (blIdx / w).toFloat() / h)

        val candidate = DocumentQuad(tl, tr, br, bl)
        return if (isReasonableQuad(candidate)) candidate else DocumentQuad.defaultInset()
    }

    internal fun isReasonableQuad(q: DocumentQuad): Boolean {
        // Basic sanity: top edge above bottom edge, left edge left of right edge, area >= 8%
        if (q.topLeft.x >= q.topRight.x - 0.12f) return false
        if (q.bottomLeft.x >= q.bottomRight.x - 0.12f) return false
        if (q.topLeft.y >= q.bottomLeft.y - 0.12f) return false
        if (q.topRight.y >= q.bottomRight.y - 0.12f) return false
        val area = polygonArea(q)
        return area in 0.08f..0.98f
    }

    internal fun polygonArea(q: DocumentQuad): Float {
        val pts = listOf(q.topLeft, q.topRight, q.bottomRight, q.bottomLeft)
        var sum = 0f
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            sum += a.x * b.y - b.x * a.y
        }
        return abs(sum) * 0.5f
    }

    /**
     * Performs true perspective rectification (homography) from the 4 selected corners
     * into a straight rectangular bitmap, then applies the chosen scan enhancement filter.
     */
    fun warpPerspectiveCrop(
        source: Bitmap,
        quad: DocumentQuad,
        isIdCard: Boolean,
        filter: ScanEnhanceFilter = ScanEnhanceFilter.MAGIC_ENHANCE,
    ): Bitmap {
        val sw = source.width.toFloat()
        val sh = source.height.toFloat()

        val x0 = quad.topLeft.x * sw
        val y0 = quad.topLeft.y * sh
        val x1 = quad.topRight.x * sw
        val y1 = quad.topRight.y * sh
        val x2 = quad.bottomRight.x * sw
        val y2 = quad.bottomRight.y * sh
        val x3 = quad.bottomLeft.x * sw
        val y3 = quad.bottomLeft.y * sh

        val topW = hypot(x1 - x0, y1 - y0)
        val bottomW = hypot(x2 - x3, y2 - y3)
        val leftH = hypot(x3 - x0, y3 - y0)
        val rightH = hypot(x2 - x1, y2 - y1)

        val estW = max(topW, bottomW).coerceAtLeast(120f)
        val estH = max(leftH, rightH).coerceAtLeast(120f)

        val (outW, outH) = if (isIdCard) {
            // Standard ISO/IEC 7810 ID-1 aspect ratio (Sri Lankan NIC & Driving License = 85.6 x 53.98 mm ≈ 1.586)
            val landscape = estW >= estH
            if (landscape) {
                1400 to (1400f / 1.586f).roundToInt()
            } else {
                (1400f / 1.586f).roundToInt() to 1400
            }
        } else {
            val maxDim = 1800f
            val scale = min(1f, maxDim / max(estW, estH))
            (estW * scale).roundToInt().coerceIn(200, 1800) to (estH * scale).roundToInt().coerceIn(200, 1800)
        }

        val srcPoly = floatArrayOf(x0, y0, x1, y1, x2, y2, x3, y3)
        val dstPoly = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat(),
        )

        val matrix = Matrix()
        val mapped = matrix.setPolyToPoly(srcPoly, 0, dstPoly, 0, 4)

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = filterColorMatrix(filter)
        }

        if (mapped) {
            canvas.drawBitmap(source, matrix, paint)
        } else {
            val minX = min(min(x0, x1), min(x2, x3)).toInt().coerceIn(0, source.width - 1)
            val maxX = max(max(x0, x1), max(x2, x3)).toInt().coerceIn(minX + 1, source.width)
            val minY = min(min(y0, y1), min(y2, y3)).toInt().coerceIn(0, source.height - 1)
            val maxY = max(max(y0, y1), max(y2, y3)).toInt().coerceIn(minY + 1, source.height)
            canvas.drawBitmap(source, Rect(minX, minY, maxX, maxY), Rect(0, 0, outW, outH), paint)
        }
        return out
    }

    /**
     * Composes Front + Back scans of an ID Card / Driving License cleanly onto one print-ready
     * A4 sheet (1240 x 1754 px) with clean labels and crisp card frames.
     */
    fun composeTwoSideIdCardSheet(front: Bitmap, back: Bitmap, heading: String = "ID Card / License Copy"): Bitmap {
        val sheetW = 1240
        val sheetH = 1754
        val out = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 34f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        canvas.drawText(heading, sheetW / 2f, 88f, titlePaint)

        fun drawCard(card: Bitmap, label: String, topY: Float, maxH: Float) {
            canvas.drawText(label, sheetW / 2f, topY, labelPaint)
            val cardTop = topY + 24f
            val maxW = sheetW - 180f
            val scale = min(maxW / card.width.coerceAtLeast(1), maxH / card.height.coerceAtLeast(1))
            val drawW = card.width * scale
            val drawH = card.height * scale
            val left = (sheetW - drawW) / 2f
            val dst = RectF(left, cardTop, left + drawW, cardTop + drawH)
            canvas.drawBitmap(card, null, dst, bmpPaint)
            canvas.drawRect(dst, borderPaint)
        }

        drawCard(front, "FRONT SIDE", 165f, 650f)
        drawCard(back, "BACK SIDE", 945f, 650f)
        return out
    }

    fun bitmapToJpegBytes(bitmap: Bitmap, quality: Int = 92): ByteArray {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        return baos.toByteArray()
    }

    fun bitmapToPngBytes(bitmap: Bitmap): ByteArray {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
        return baos.toByteArray()
    }

    private fun filterColorMatrix(filter: ScanEnhanceFilter): ColorMatrixColorFilter? = when (filter) {
        ScanEnhanceFilter.ORIGINAL -> null
        ScanEnhanceFilter.MAGIC_ENHANCE -> {
            // Boost contrast & gently brighten white paper backgrounds
            val contrast = 1.24f
            val translate = (-0.5f * contrast + 0.5f) * 255f + 16f
            ColorMatrixColorFilter(
                ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
        }
        ScanEnhanceFilter.BLACK_AND_WHITE -> {
            val gray = ColorMatrix().apply { setSaturation(0f) }
            val contrast = 1.65f
            val translate = (-0.5f * contrast + 0.5f) * 255f + 22f
            val boost = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
            gray.postConcat(boost)
            ColorMatrixColorFilter(gray)
        }
    }

    /**
     * Minimal zero-dependency JPEG EXIF Orientation reader (TAG_ORIENTATION = 0x0112).
     */
    internal fun readJpegExifRotationDegrees(jpeg: ByteArray): Int {
        if (jpeg.size < 12 || (jpeg[0].toInt() and 0xFF) != 0xFF || (jpeg[1].toInt() and 0xFF) != 0xD8) {
            return 0
        }
        var offset = 2
        while (offset + 4 < jpeg.size) {
            if ((jpeg[offset].toInt() and 0xFF) != 0xFF) break
            val marker = jpeg[offset + 1].toInt() and 0xFF
            offset += 2
            if (marker == 0xD9 || marker == 0xDA) break
            if (offset + 2 > jpeg.size) break
            val segLen = ((jpeg[offset].toInt() and 0xFF) shl 8) or (jpeg[offset + 1].toInt() and 0xFF)
            if (segLen < 2 || offset + segLen > jpeg.size) break
            if (marker == 0xE1 && segLen >= 16) {
                val tiffStart = offset + 8 // skip length(2) + "Exif\0\0"(6)
                if (jpeg[offset + 2] == 'E'.code.toByte() &&
                    jpeg[offset + 3] == 'x'.code.toByte() &&
                    jpeg[offset + 4] == 'i'.code.toByte() &&
                    jpeg[offset + 5] == 'f'.code.toByte()
                ) {
                    val littleEndian = jpeg[tiffStart] == 'I'.code.toByte() && jpeg[tiffStart + 1] == 'I'.code.toByte()
                    fun readU16(pos: Int): Int {
                        if (pos + 2 > jpeg.size) return 0
                        val b0 = jpeg[pos].toInt() and 0xFF
                        val b1 = jpeg[pos + 1].toInt() and 0xFF
                        return if (littleEndian) (b0 or (b1 shl 8)) else ((b0 shl 8) or b1)
                    }
                    fun readU32(pos: Int): Int {
                        if (pos + 4 > jpeg.size) return 0
                        val b0 = jpeg[pos].toInt() and 0xFF
                        val b1 = jpeg[pos + 1].toInt() and 0xFF
                        val b2 = jpeg[pos + 2].toInt() and 0xFF
                        val b3 = jpeg[pos + 3].toInt() and 0xFF
                        return if (littleEndian) {
                            b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
                        } else {
                            (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
                        }
                    }
                    val ifdOffset = readU32(tiffStart + 4)
                    val ifdStart = tiffStart + ifdOffset
                    if (ifdStart + 2 <= jpeg.size) {
                        val entries = readU16(ifdStart)
                        for (e in 0 until entries) {
                            val entryPos = ifdStart + 2 + e * 12
                            if (entryPos + 12 > jpeg.size) break
                            val tag = readU16(entryPos)
                            if (tag == 0x0112) {
                                val orient = readU16(entryPos + 8)
                                return when (orient) {
                                    3 -> 180
                                    6 -> 90
                                    8 -> 270
                                    else -> 0
                                }
                            }
                        }
                    }
                }
            }
            offset += segLen
        }
        return 0
    }
}
