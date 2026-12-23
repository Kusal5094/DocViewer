package com.example.docviewer.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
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
    /**
     * Verifies strict clockwise convexity in screen coordinates so Matrix.setPolyToPoly
     * never produces an inverted / bowtie projective warp.
     */
    fun isStrictlyConvex(): Boolean {
        val pts = arrayOf(topLeft, topRight, bottomRight, bottomLeft)
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (cross <= 0.0005f) return false
        }
        return true
    }

    /**
     * Rotates the quad 90° clockwise to match a 90° clockwise rotated bitmap.
     */
    fun rotated90CW(): DocumentQuad = DocumentQuad(
        topLeft = NormalizedPoint(1f - bottomLeft.y, bottomLeft.x),
        topRight = NormalizedPoint(1f - topLeft.y, topLeft.x),
        bottomRight = NormalizedPoint(1f - topRight.y, topRight.x),
        bottomLeft = NormalizedPoint(1f - bottomRight.y, bottomRight.x),
    )

    companion object {
        fun defaultInset(margin: Float = 0.07f): DocumentQuad = DocumentQuad(
            topLeft = NormalizedPoint(margin, margin),
            topRight = NormalizedPoint(1f - margin, margin),
            bottomRight = NormalizedPoint(1f - margin, 1f - margin),
            bottomLeft = NormalizedPoint(margin, 1f - margin),
        )
    }
}

internal data class ExifTransform(
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
)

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
     * Loads a bitmap from a content URI via streaming decode (no full-file ByteArray spike),
     * downsampled to maxDim, and applies full JPEG EXIF rotation + mirror transforms.
     */
    fun loadOrientedBitmap(context: Context, uri: Uri, maxDim: Int = 2000): Bitmap? {
        // 1. Read only the initial 64 KB header to inspect JPEG EXIF orientation
        val exifTransform = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val header = ByteArray(65536)
                var offset = 0
                while (offset < header.size) {
                    val read = input.read(header, offset, header.size - offset)
                    if (read <= 0) break
                    offset += read
                }
                if (offset > 0) readJpegExifTransform(header.copyOf(offset)) else ExifTransform()
            }
        }.getOrNull() ?: ExifTransform()

        // 2. Probe image bounds without allocating pixel memory
        // NOTE: decodeStream with inJustDecodeBounds=true ALWAYS returns null; do NOT chain `?: return null` on `.use {}`!
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = context.contentResolver.openInputStream(uri) ?: return null
        boundsStream.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while ((bounds.outWidth / sample) > maxDim || (bounds.outHeight / sample) > maxDim) {
            sample *= 2
        }

        // 3. Stream-decode downsampled bitmap directly
        val decodeStream = context.contentResolver.openInputStream(uri) ?: return null
        val decoded = decodeStream.use { input ->
            BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null

        if (exifTransform.rotationDegrees == 0 && !exifTransform.flipHorizontal) return decoded

        // Apply rotation before horizontal flip so EXIF orientations 5 (Transpose) & 7 (Transverse) orient upright
        val matrix = Matrix().apply {
            if (exifTransform.rotationDegrees != 0) postRotate(exifTransform.rotationDegrees.toFloat())
            if (exifTransform.flipHorizontal) postScale(-1f, 1f)
        }
        return try {
            val transformed = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (transformed != decoded) decoded.recycle()
            transformed
        } catch (_: Throwable) {
            decoded
        }
    }

    /**
     * Automatically detects the 4 corners of a document, book, or ID card even on mixed/cluttered
     * backgrounds (e.g., laptop keyboard + wooden desk):
     * 1) Computes Sobel edge gradients (horizontal & vertical energy) + local contrast
     * 2) Fits the strongest Top, Bottom, Left, and Right boundary lines (weighted linear fit / angle scan)
     * 3) Intersects the 4 lines to recover accurate perspective corners
     * 4) Falls back to multi-border foreground segmentation if edges are faint
     */
    fun detectDocumentQuad(bitmap: Bitmap): DocumentQuad {
        val srcW = bitmap.width
        val srcH = bitmap.height
        if (srcW < 32 || srcH < 32) return DocumentQuad.defaultInset()

        val scale = min(1f, 300f / max(srcW, srcH).toFloat())
        val w = (srcW * scale).roundToInt().coerceAtLeast(32)
        val h = (srcH * scale).roundToInt().coerceAtLeast(32)
        val small = if (w == srcW && h == srcH) bitmap else Bitmap.createScaledBitmap(bitmap, w, h, true)

        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== bitmap) small.recycle()

        // 1. Gaussian 3x3 blur on R, G, B channels to suppress keyboard/wood texture noise in BOTH luma & chroma
        val rawR = IntArray(w * h) { Color.red(pixels[it]) }
        val rawG = IntArray(w * h) { Color.green(pixels[it]) }
        val rawB = IntArray(w * h) { Color.blue(pixels[it]) }
        val blurR = IntArray(w * h)
        val blurG = IntArray(w * h)
        val blurB = IntArray(w * h)
        val gray = IntArray(w * h)
        for (y in 1 until h - 1) {
            val r0 = (y - 1) * w
            val r1 = y * w
            val r2 = (y + 1) * w
            for (x in 1 until w - 1) {
                val idx = r1 + x
                val rr = (
                    rawR[r0 + x - 1] + 2 * rawR[r0 + x] + rawR[r0 + x + 1] +
                        2 * rawR[r1 + x - 1] + 4 * rawR[r1 + x] + 2 * rawR[r1 + x + 1] +
                        rawR[r2 + x - 1] + 2 * rawR[r2 + x] + rawR[r2 + x + 1]
                    ) shr 4
                val gg = (
                    rawG[r0 + x - 1] + 2 * rawG[r0 + x] + rawG[r0 + x + 1] +
                        2 * rawG[r1 + x - 1] + 4 * rawG[r1 + x] + 2 * rawG[r1 + x + 1] +
                        rawG[r2 + x - 1] + 2 * rawG[r2 + x] + rawG[r2 + x + 1]
                    ) shr 4
                val bb = (
                    rawB[r0 + x - 1] + 2 * rawB[r0 + x] + rawB[r0 + x + 1] +
                        2 * rawB[r1 + x - 1] + 4 * rawB[r1 + x] + 2 * rawB[r1 + x + 1] +
                        rawB[r2 + x - 1] + 2 * rawB[r2 + x] + rawB[r2 + x + 1]
                    ) shr 4
                blurR[idx] = rr
                blurG[idx] = gg
                blurB[idx] = bb
                gray[idx] = (rr * 299 + gg * 587 + bb * 114) / 1000
            }
        }

        // 2. Color-channel Sobel (max of blurred Gray & blurred RGB chroma gradients)
        val gxAbs = IntArray(w * h)
        val gyAbs = IntArray(w * h)
        for (y in 1 until h - 1) {
            val r0 = (y - 1) * w
            val r1 = y * w
            val r2 = (y + 1) * w
            for (x in 1 until w - 1) {
                val idx = r1 + x
                val gxG = abs(
                    -gray[r0 + x - 1] + gray[r0 + x + 1] -
                        2 * gray[r1 + x - 1] + 2 * gray[r1 + x + 1] -
                        gray[r2 + x - 1] + gray[r2 + x + 1]
                )
                val gyG = abs(
                    -gray[r0 + x - 1] - 2 * gray[r0 + x] - gray[r0 + x + 1] +
                        gray[r2 + x - 1] + 2 * gray[r2 + x] + gray[r2 + x + 1]
                )
                val chromaX = abs(blurR[r1 + x + 1] - blurR[r1 + x - 1]) +
                    abs(blurG[r1 + x + 1] - blurG[r1 + x - 1]) +
                    abs(blurB[r1 + x + 1] - blurB[r1 + x - 1])
                val chromaY = abs(blurR[r2 + x] - blurR[r0 + x]) +
                    abs(blurG[r2 + x] - blurG[r0 + x]) +
                    abs(blurB[r2 + x] - blurB[r0 + x])

                gxAbs[idx] = max(gxG, chromaX)
                gyAbs[idx] = max(gyG, chromaY)
            }
        }

        // 3. Try directional line-pair edge detection (finds angled Top, Bottom, Left, Right document edges)
        val edgeQuad = detectQuadByBoundaryLines(w, h, gxAbs, gyAbs)
        if (edgeQuad != null && isReasonableQuad(edgeQuad)) {
            return edgeQuad
        }

        // 4. Fallback: per-side background distance segmentation
        return detectQuadByBorderContrast(w, h, pixels) ?: DocumentQuad.defaultInset()
    }

    /**
     * Scans tilted candidate lines for the 4 document edges (Top, Bottom, Left, Right)
     * in their expected regions, then intersects them to produce exact perspective corners.
     */
    private fun detectQuadByBoundaryLines(
        w: Int,
        h: Int,
        gxAbs: IntArray,
        gyAbs: IntArray,
    ): DocumentQuad? {
        // Horizontal line: y = m*x + b (slope m in [-0.22..0.22])
        fun findBestHorizontalLine(yMinFrac: Float, yMaxFrac: Float, xStartFrac: Float, xEndFrac: Float): Pair<Float, Float>? {
            val yStart = (h * yMinFrac).toInt().coerceIn(3, h - 4)
            val yEnd = (h * yMaxFrac).toInt().coerceIn(yStart + 1, h - 3)
            val x0 = (w * xStartFrac).toInt().coerceIn(4, w - 5)
            val x1 = (w * xEndFrac).toInt().coerceIn(x0 + 10, w - 4)
            val span = (x1 - x0).toFloat()

            var bestScore = 0f
            var bestM = 0f
            var bestB = (yStart + yEnd) / 2f

            // Sample slopes from -0.38 to +0.38 (~±21 deg) in 0.02 steps
            for (sIdx in -19..19) {
                val m = sIdx * 0.02f
                val midX = (x0 + x1) * 0.5f
                for (yc in yStart..yEnd step 2) {
                    val b = yc - m * midX
                    var score = 0f
                    var strongCount = 0
                    for (x in x0..x1 step 2) {
                        val y = (m * x + b).roundToInt()
                        if (y in 2 until h - 2) {
                            val idx = y * w + x
                            val e = gyAbs[idx]
                            val penalty = gxAbs[idx] * 0.35f
                            val contrib = (e - penalty).coerceAtLeast(0f).coerceAtMost(240f)
                            score += contrib
                            if (e > 70) strongCount++
                        }
                    }
                    // Require continuous edge support and gently bias toward outer perimeter lines
                    // so bold inner boxes on book covers don't steal the outer document boundary.
                    val coverage = strongCount / (span * 0.5f)
                    val isTopHalf = (yStart + yEnd) < h
                    val distFromCenter = if (isTopHalf) {
                        ((h * 0.5f - yc) / (h * 0.5f)).coerceIn(0f, 1f)
                    } else {
                        ((yc - h * 0.5f) / (h * 0.5f)).coerceIn(0f, 1f)
                    }
                    val outerBias = 1f + 0.30f * distFromCenter
                    val weighted = score * (0.5f + coverage.coerceAtMost(1f)) * outerBias
                    if (weighted > bestScore && coverage > 0.32f) {
                        bestScore = weighted
                        bestM = m
                        bestB = b
                    }
                }
            }
            return if (bestScore > 0f) bestM to bestB else null
        }

        // Vertical line: x = m*y + b (slope m in [-0.22..0.22])
        fun findBestVerticalLine(xMinFrac: Float, xMaxFrac: Float, yStartFrac: Float, yEndFrac: Float): Pair<Float, Float>? {
            val xStart = (w * xMinFrac).toInt().coerceIn(3, w - 4)
            val xEnd = (w * xMaxFrac).toInt().coerceIn(xStart + 1, w - 3)
            val y0 = (h * yStartFrac).toInt().coerceIn(4, h - 5)
            val y1 = (h * yEndFrac).toInt().coerceIn(y0 + 10, h - 4)
            val span = (y1 - y0).toFloat()

            var bestScore = 0f
            var bestM = 0f
            var bestB = (xStart + xEnd) / 2f

            // Sample slopes from -0.38 to +0.38 (~±21 deg) in 0.02 steps
            for (sIdx in -19..19) {
                val m = sIdx * 0.02f
                val midY = (y0 + y1) * 0.5f
                for (xc in xStart..xEnd step 2) {
                    val b = xc - m * midY
                    var score = 0f
                    var strongCount = 0
                    for (y in y0..y1 step 2) {
                        val x = (m * y + b).roundToInt()
                        if (x in 2 until w - 2) {
                            val idx = y * w + x
                            val e = gxAbs[idx]
                            val penalty = gyAbs[idx] * 0.35f
                            val contrib = (e - penalty).coerceAtLeast(0f).coerceAtMost(240f)
                            score += contrib
                            if (e > 70) strongCount++
                        }
                    }
                    val coverage = strongCount / (span * 0.5f)
                    val isLeftHalf = (xStart + xEnd) < w
                    val distFromCenter = if (isLeftHalf) {
                        ((w * 0.5f - xc) / (w * 0.5f)).coerceIn(0f, 1f)
                    } else {
                        ((xc - w * 0.5f) / (w * 0.5f)).coerceIn(0f, 1f)
                    }
                    val outerBias = 1f + 0.28f * distFromCenter
                    val weighted = score * (0.5f + coverage.coerceAtMost(1f)) * outerBias
                    if (weighted > bestScore && coverage > 0.32f) {
                        bestScore = weighted
                        bestM = m
                        bestB = b
                    }
                }
            }
            return if (bestScore > 0f) bestM to bestB else null
        }

        val topLine = findBestHorizontalLine(0.02f, 0.46f, 0.16f, 0.84f) ?: return null
        val bottomLine = findBestHorizontalLine(0.54f, 0.98f, 0.16f, 0.84f) ?: return null

        val topMidY = (topLine.first * (w * 0.5f) + topLine.second) / h
        val botMidY = (bottomLine.first * (w * 0.5f) + bottomLine.second) / h
        val yBandTop = (topMidY + 0.03f).coerceIn(0.06f, 0.46f)
        val yBandBot = (botMidY - 0.03f).coerceIn(yBandTop + 0.14f, 0.94f)

        val leftLine = findBestVerticalLine(0.02f, 0.46f, yBandTop, yBandBot) ?: return null
        val rightLine = findBestVerticalLine(0.54f, 0.98f, yBandTop, yBandBot) ?: return null

        // Intersect horizontal (y = mh*x + bh) with vertical (x = mv*y + bv)
        fun intersect(hLine: Pair<Float, Float>, vLine: Pair<Float, Float>): NormalizedPoint? {
            val (mh, bh) = hLine
            val (mv, bv) = vLine
            val denom = 1f - mh * mv
            if (abs(denom) < 0.1f) return null
            val x = (mv * bh + bv) / denom
            val y = mh * x + bh
            return NormalizedPoint((x / w).coerceIn(0.01f, 0.99f), (y / h).coerceIn(0.01f, 0.99f))
        }

        val tl = intersect(topLine, leftLine) ?: return null
        val tr = intersect(topLine, rightLine) ?: return null
        val br = intersect(bottomLine, rightLine) ?: return null
        val bl = intersect(bottomLine, leftLine) ?: return null
        return DocumentQuad(tl, tr, br, bl)
    }

    private fun detectQuadByBorderContrast(w: Int, h: Int, pixels: IntArray): DocumentQuad? {
        // Sample 4 separate border-strip prototypes (Top, Bottom, Left, Right) so split backgrounds
        // (e.g., black laptop keyboard + brown wooden desk) are both recognized as background.
        val borderX = max(2, (w * 0.05f).toInt())
        val borderY = max(2, (h * 0.05f).toInt())
        fun avgStrip(xRange: IntRange, yRange: IntRange): IntArray {
            var r = 0L; var g = 0L; var b = 0L; var c = 0
            for (y in yRange) {
                for (x in xRange) {
                    val px = pixels[y * w + x]
                    r += Color.red(px); g += Color.green(px); b += Color.blue(px); c++
                }
            }
            return if (c == 0) intArrayOf(0, 0, 0) else intArrayOf((r / c).toInt(), (g / c).toInt(), (b / c).toInt())
        }
        val prototypes = arrayOf(
            avgStrip(0 until w, 0 until borderY),
            avgStrip(0 until w, (h - borderY) until h),
            avgStrip(0 until borderX, 0 until h),
            avgStrip((w - borderX) until w, 0 until h),
        )

        val dists = IntArray(w * h)
        var maxDist = 0
        var sumDist = 0L
        for (i in pixels.indices) {
            val c = pixels[i]
            val pr = Color.red(c)
            val pg = Color.green(c)
            val pb = Color.blue(c)
            var minD = Int.MAX_VALUE
            for (proto in prototypes) {
                val d = abs(pr - proto[0]) + abs(pg - proto[1]) + abs(pb - proto[2])
                if (d < minD) minD = d
            }
            dists[i] = minD
            if (minD > maxDist) maxDist = minD
            sumDist += minD
        }
        if (maxDist < 55) return null
        val threshold = max(55, (((sumDist / pixels.size) * 1.15f).toInt()).coerceAtMost(210))
        val mask = BooleanArray(w * h) { i -> dists[i] >= threshold }

        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var bestComponent = IntArray(0)
        var bestSize = 0
        val minArea = (w * h * 0.08f).toInt()
        val maxArea = (w * h * 0.94f).toInt()

        for (start in mask.indices) {
            if (!mask[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            while (head < tail) {
                val cur = queue[head++]
                val cx = cur % w
                val cy = cur / w
                if (cx > 0 && mask[cur - 1] && !visited[cur - 1]) { visited[cur - 1] = true; queue[tail++] = cur - 1 }
                if (cx + 1 < w && mask[cur + 1] && !visited[cur + 1]) { visited[cur + 1] = true; queue[tail++] = cur + 1 }
                if (cy > 0 && mask[cur - w] && !visited[cur - w]) { visited[cur - w] = true; queue[tail++] = cur - w }
                if (cy + 1 < h && mask[cur + w] && !visited[cur + w]) { visited[cur + w] = true; queue[tail++] = cur + w }
            }
            if (tail in minArea..maxArea && tail > bestSize) {
                bestSize = tail
                bestComponent = queue.copyOf(tail)
            }
        }
        if (bestSize < minArea) return null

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
            if (x + y < minSum) { minSum = x + y; tlIdx = idx }
            if (x + y > maxSum) { maxSum = x + y; brIdx = idx }
            if (x - y > maxDiff) { maxDiff = x - y; trIdx = idx }
            if (x - y < minDiff) { minDiff = x - y; blIdx = idx }
        }
        val candidate = DocumentQuad(
            topLeft = NormalizedPoint((tlIdx % w).toFloat() / w, (tlIdx / w).toFloat() / h),
            topRight = NormalizedPoint((trIdx % w).toFloat() / w, (trIdx / w).toFloat() / h),
            bottomRight = NormalizedPoint((brIdx % w).toFloat() / w, (brIdx / w).toFloat() / h),
            bottomLeft = NormalizedPoint((blIdx % w).toFloat() / w, (blIdx / w).toFloat() / h),
        )
        return candidate.takeIf { isReasonableQuad(it) }
    }

    internal fun isReasonableQuad(q: DocumentQuad): Boolean {
        // Require strict convexity + non-degenerate sides + area >= 8%
        if (!q.isStrictlyConvex()) return false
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

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        if (mapped) {
            canvas.drawBitmap(source, matrix, paint)
        } else {
            val minX = min(min(x0, x1), min(x2, x3)).toInt().coerceIn(0, source.width - 1)
            val maxX = max(max(x0, x1), max(x2, x3)).toInt().coerceIn(minX + 1, source.width)
            val minY = min(min(y0, y1), min(y2, y3)).toInt().coerceIn(0, source.height - 1)
            val maxY = max(max(y0, y1), max(y2, y3)).toInt().coerceIn(minY + 1, source.height)
            canvas.drawBitmap(source, Rect(minX, minY, maxX, maxY), Rect(0, 0, outW, outH), paint)
        }

        // Apply real adaptive shadow-removal & contrast enhancement on the perspective-cropped scan
        applyScanEnhancementInPlace(out, filter)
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
            // Auto-rotate portrait-captured ID cards to landscape so they fill the A4 sheet cleanly
            var rotatedTemp: Bitmap? = null
            val displayCard = if (card.height > card.width) {
                val m = Matrix().apply { postRotate(90f) }
                Bitmap.createBitmap(card, 0, 0, card.width, card.height, m, true).also { rotatedTemp = it }
            } else {
                card
            }
            try {
                canvas.drawText(label, sheetW / 2f, topY, labelPaint)
                val cardTop = topY + 24f
                val maxW = sheetW - 180f
                val scale = min(maxW / displayCard.width.coerceAtLeast(1), maxH / displayCard.height.coerceAtLeast(1))
                val drawW = displayCard.width * scale
                val drawH = displayCard.height * scale
                val left = (sheetW - drawW) / 2f
                val dst = RectF(left, cardTop, left + drawW, cardTop + drawH)
                canvas.drawBitmap(displayCard, null, dst, bmpPaint)
                canvas.drawRect(dst, borderPaint)
            } finally {
                rotatedTemp?.recycle()
            }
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

    /**
     * Returns a new bitmap rotated 90° clockwise (or counter-clockwise) without recycling source.
     */
    fun rotateBitmap90(source: Bitmap, clockwise: Boolean = true): Bitmap {
        val m = Matrix().apply { postRotate(if (clockwise) 90f else -90f) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
    }

    /**
     * Returns a freshly enhanced copy of a base cropped bitmap so filters stay 100% non-destructive.
     */
    fun applyFilterCopy(baseBitmap: Bitmap, filter: ScanEnhanceFilter): Bitmap {
        val copy = baseBitmap.copy(Bitmap.Config.ARGB_8888, true)
            ?: Bitmap.createBitmap(baseBitmap.width, baseBitmap.height, Bitmap.Config.ARGB_8888).also {
                Canvas(it).drawBitmap(baseBitmap, 0f, 0f, null)
            }
        applyScanEnhancementInPlace(copy, filter)
        return copy
    }

    /**
     * Fast 20-element RGBA color matrix for real-time 60fps Compose preview on the Adjust Corners screen.
     */
    fun previewColorMatrixValues(filter: ScanEnhanceFilter): FloatArray? = when (filter) {
        ScanEnhanceFilter.ORIGINAL -> null
        ScanEnhanceFilter.MAGIC_ENHANCE -> {
            // Vivid contrast + slight brightness lift + mild saturation boost for live preview
            val c = 1.32f
            val t = (-0.5f * c + 0.5f) * 255f + 18f
            val sat = 1.25f
            val invSat = 1f - sat
            val rW = 0.299f * invSat
            val gW = 0.587f * invSat
            val bW = 0.114f * invSat
            floatArrayOf(
                (rW + sat) * c, gW * c, bW * c, 0f, t,
                rW * c, (gW + sat) * c, bW * c, 0f, t,
                rW * c, gW * c, (bW + sat) * c, 0f, t,
                0f, 0f, 0f, 1f, 0f,
            )
        }
        ScanEnhanceFilter.BLACK_AND_WHITE -> {
            val c = 2.2f
            val t = (-0.5f * c + 0.5f) * 255f + 28f
            floatArrayOf(
                0.299f * c, 0.587f * c, 0.114f * c, 0f, t,
                0.299f * c, 0.587f * c, 0.114f * c, 0f, t,
                0.299f * c, 0.587f * c, 0.114f * c, 0f, t,
                0f, 0f, 0f, 1f, 0f,
            )
        }
    }

    /**
     * Applies true document-scanner image correction directly to the cropped bitmap:
     * - ORIGINAL: untouched
     * - MAGIC_ENHANCE: local illumination/shadow flattening + contrast + rich color preservation
     * - BLACK_AND_WHITE: O(1) integral-image adaptive threshold for crisp pure-white paper & sharp black ink
     */
    private fun applyScanEnhancementInPlace(bitmap: Bitmap, filter: ScanEnhanceFilter) {
        if (filter == ScanEnhanceFilter.ORIGINAL) return
        val w = bitmap.width
        val h = bitmap.height
        if (w < 8 || h < 8) return
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        when (filter) {
            ScanEnhanceFilter.ORIGINAL -> Unit
            ScanEnhanceFilter.MAGIC_ENHANCE -> applyMagicColorInPlace(pixels, w, h)
            ScanEnhanceFilter.BLACK_AND_WHITE -> applyAdaptiveBwInPlace(pixels, w, h)
        }

        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Flattens uneven phone lighting/shadows using a smooth coarse local-max illumination grid,
     * keeping colorful inks/book covers vivid while brightening dull gray paper toward crisp white.
     */
    private fun applyMagicColorInPlace(pixels: IntArray, w: Int, h: Int) {
        // Build a coarse grid (up to 32x32 cells) capturing the bright background luminance in each tile
        val gridW = min(32, max(8, w / 48))
        val gridH = min(32, max(8, h / 48))
        val tileLum = FloatArray(gridW * gridH)
        val cellW = w.toFloat() / gridW
        val cellH = h.toFloat() / gridH

        for (gy in 0 until gridH) {
            val y0 = (gy * cellH).toInt().coerceIn(0, h - 1)
            val y1 = ((gy + 1) * cellH).toInt().coerceIn(y0 + 1, h)
            for (gx in 0 until gridW) {
                val x0 = (gx * cellW).toInt().coerceIn(0, w - 1)
                val x1 = ((gx + 1) * cellW).toInt().coerceIn(x0 + 1, w)
                // Track 90th-percentile-ish brightness via max of sub-sampled pixels
                var maxLum = 0
                val stepY = max(1, (y1 - y0) / 8)
                val stepX = max(1, (x1 - x0) / 8)
                var y = y0
                while (y < y1) {
                    val row = y * w
                    var x = x0
                    while (x < x1) {
                        val c = pixels[row + x]
                        val lum = (Color.red(c) * 77 + Color.green(c) * 150 + Color.blue(c) * 29) shr 8
                        if (lum > maxLum) maxLum = lum
                        x += stepX
                    }
                    y += stepY
                }
                tileLum[gy * gridW + gx] = maxLum.toFloat().coerceAtLeast(60f)
            }
        }

        // Smooth illumination map with a 3x3 max-average pass so dark ink blocks borrow neighbor paper light
        val smoothLum = FloatArray(gridW * gridH)
        for (gy in 0 until gridH) {
            for (gx in 0 until gridW) {
                var best = tileLum[gy * gridW + gx]
                var sum = 0f
                var cnt = 0
                for (dy in -1..1) {
                    val ny = (gy + dy).coerceIn(0, gridH - 1)
                    for (dx in -1..1) {
                        val nx = (gx + dx).coerceIn(0, gridW - 1)
                        val v = tileLum[ny * gridW + nx]
                        if (v > best) best = v
                        sum += v
                        cnt++
                    }
                }
                smoothLum[gy * gridW + gx] = (best * 0.65f + (sum / cnt) * 0.35f).coerceIn(90f, 255f)
            }
        }

        val invCellW = (gridW - 1).toFloat() / max(1, w - 1)
        val invCellH = (gridH - 1).toFloat() / max(1, h - 1)

        for (y in 0 until h) {
            val fy = y * invCellH
            val gy0 = fy.toInt().coerceIn(0, gridH - 1)
            val gy1 = (gy0 + 1).coerceAtMost(gridH - 1)
            val wy = fy - gy0
            val gRow0 = gy0 * gridW
            val gRow1 = gy1 * gridW
            val pRow = y * w

            for (x in 0 until w) {
                val fx = x * invCellW
                val gx0 = fx.toInt().coerceIn(0, gridW - 1)
                val gx1 = (gx0 + 1).coerceAtMost(gridW - 1)
                val wx = fx - gx0

                val l00 = smoothLum[gRow0 + gx0]
                val l10 = smoothLum[gRow0 + gx1]
                val l01 = smoothLum[gRow1 + gx0]
                val l11 = smoothLum[gRow1 + gx1]
                val bgLum = (l00 * (1f - wx) + l10 * wx) * (1f - wy) +
                    (l01 * (1f - wx) + l11 * wx) * wy

                // Clamp gain so shadows flatten cleanly without blowing out dark covers/photos
                val gain = (248f / bgLum).coerceIn(1.0f, 1.95f)
                val c = pixels[pRow + x]
                var r = Color.red(c) * gain
                var g = Color.green(c) * gain
                var b = Color.blue(c) * gain

                // Crisp S-style contrast lift
                r = (r - 128f) * 1.24f + 132f
                g = (g - 128f) * 1.24f + 132f
                b = (b - 128f) * 1.24f + 132f

                // Preserve & gently boost ink/cover saturation while snapping near-white tint to pure white
                val luma = r * 0.299f + g * 0.587f + b * 0.114f
                val sat = 1.18f
                r = luma + (r - luma) * sat
                g = luma + (g - luma) * sat
                b = luma + (b - luma) * sat

                val ir = r.roundToInt().coerceIn(0, 255)
                val ig = g.roundToInt().coerceIn(0, 255)
                val ib = b.roundToInt().coerceIn(0, 255)
                pixels[pRow + x] = Color.argb(255, ir, ig, ib)
            }
        }
    }

    /**
     * Integral-image adaptive local thresholding (Bradley-Roth style with smooth anti-aliased ink ramp).
     * Produces crisp white paper and razor-sharp dark text even across strong diagonal shadows.
     */
    private fun applyAdaptiveBwInPlace(pixels: IntArray, w: Int, h: Int) {
        val total = w * h
        val gray = IntArray(total)
        for (i in 0 until total) {
            val c = pixels[i]
            gray[i] = (Color.red(c) * 77 + Color.green(c) * 150 + Color.blue(c) * 29) shr 8
        }

        // Prefix sum (integral image) stored in LongArray with (w + 1) x (h + 1) padding
        val iw = w + 1
        val integral = LongArray(iw * (h + 1))
        for (y in 0 until h) {
            var rowSum = 0L
            val gRow = y * w
            val prevIRow = y * iw
            val curIRow = (y + 1) * iw
            for (x in 0 until w) {
                rowSum += gray[gRow + x]
                integral[curIRow + x + 1] = integral[prevIRow + x + 1] + rowSum
            }
        }

        val radius = max(12, min(w, h) / 22)
        for (y in 0 until h) {
            val y0 = (y - radius).coerceAtLeast(0)
            val y1 = (y + radius + 1).coerceAtMost(h)
            val iRow0 = y0 * iw
            val iRow1 = y1 * iw
            val pRow = y * w

            for (x in 0 until w) {
                val x0 = (x - radius).coerceAtLeast(0)
                val x1 = (x + radius + 1).coerceAtMost(w)
                val count = ((x1 - x0) * (y1 - y0)).toLong().coerceAtLeast(1L)
                val sum = integral[iRow1 + x1] - integral[iRow0 + x1] - integral[iRow1 + x0] + integral[iRow0 + x0]
                val localMean = (sum / count).toFloat()

                val v = gray[pRow + x].toFloat()
                // Smooth ramp: pixels < 78% of local mean -> crisp black; > 94% -> pure white
                val low = localMean * 0.78f
                val high = (localMean * 0.94f).coerceAtLeast(low + 14f)
                val outGray = when {
                    v <= low -> 0
                    v >= high -> 255
                    else -> (((v - low) / (high - low)) * 255f).roundToInt().coerceIn(0, 255)
                }
                pixels[pRow + x] = Color.argb(255, outGray, outGray, outGray)
            }
        }
    }

    /**
     * Minimal zero-dependency JPEG EXIF Orientation reader (TAG_ORIENTATION = 0x0112).
     * Uses unsigned Long offset math and strict bounds checks to prevent signed-Int OOB crashes.
     */
    internal fun readJpegExifRotationDegrees(jpeg: ByteArray): Int =
        readJpegExifTransform(jpeg).rotationDegrees

    internal fun readJpegExifTransform(jpeg: ByteArray): ExifTransform {
        if (jpeg.size < 12 || (jpeg[0].toInt() and 0xFF) != 0xFF || (jpeg[1].toInt() and 0xFF) != 0xD8) {
            return ExifTransform()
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
                if (tiffStart + 8 <= jpeg.size &&
                    jpeg[offset + 2] == 'E'.code.toByte() &&
                    jpeg[offset + 3] == 'x'.code.toByte() &&
                    jpeg[offset + 4] == 'i'.code.toByte() &&
                    jpeg[offset + 5] == 'f'.code.toByte()
                ) {
                    val littleEndian = jpeg[tiffStart] == 'I'.code.toByte() && jpeg[tiffStart + 1] == 'I'.code.toByte()
                    fun readU16(pos: Int): Int {
                        if (pos < 0 || pos + 2 > jpeg.size) return 0
                        val b0 = jpeg[pos].toInt() and 0xFF
                        val b1 = jpeg[pos + 1].toInt() and 0xFF
                        return if (littleEndian) (b0 or (b1 shl 8)) else ((b0 shl 8) or b1)
                    }
                    fun readU32(pos: Int): Long {
                        if (pos < 0 || pos + 4 > jpeg.size) return -1L
                        val b0 = (jpeg[pos].toInt() and 0xFF).toLong()
                        val b1 = (jpeg[pos + 1].toInt() and 0xFF).toLong()
                        val b2 = (jpeg[pos + 2].toInt() and 0xFF).toLong()
                        val b3 = (jpeg[pos + 3].toInt() and 0xFF).toLong()
                        return if (littleEndian) {
                            b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
                        } else {
                            (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
                        }
                    }
                    val ifdOffset = readU32(tiffStart + 4)
                    val ifdStartLong = tiffStart.toLong() + ifdOffset
                    if (ifdOffset >= 8L && ifdStartLong in tiffStart.toLong()..(jpeg.size - 2L)) {
                        val ifdStart = ifdStartLong.toInt()
                        val entries = readU16(ifdStart).coerceAtMost(256)
                        for (e in 0 until entries) {
                            val entryPosLong = ifdStart.toLong() + 2L + e.toLong() * 12L
                            if (entryPosLong < 0L || entryPosLong + 12L > jpeg.size.toLong()) break
                            val entryPos = entryPosLong.toInt()
                            val tag = readU16(entryPos)
                            if (tag == 0x0112) {
                                val orient = readU16(entryPos + 8)
                                return when (orient) {
                                    2 -> ExifTransform(rotationDegrees = 0, flipHorizontal = true)
                                    3 -> ExifTransform(rotationDegrees = 180, flipHorizontal = false)
                                    4 -> ExifTransform(rotationDegrees = 180, flipHorizontal = true)
                                    5 -> ExifTransform(rotationDegrees = 90, flipHorizontal = true)
                                    6 -> ExifTransform(rotationDegrees = 90, flipHorizontal = false)
                                    7 -> ExifTransform(rotationDegrees = 270, flipHorizontal = true)
                                    8 -> ExifTransform(rotationDegrees = 270, flipHorizontal = false)
                                    else -> ExifTransform()
                                }
                            }
                        }
                    }
                }
            }
            offset += segLen
        }
        return ExifTransform()
    }
}
