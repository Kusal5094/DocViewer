package com.example.docviewer

import com.example.docviewer.scanner.DocumentEdgeScanner
import com.example.docviewer.scanner.DocumentQuad
import com.example.docviewer.scanner.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentScannerTest {

    @Test
    fun `polygonArea and isReasonableQuad validate proper and degenerate quads`() {
        val valid = DocumentQuad(
            topLeft = NormalizedPoint(0.1f, 0.1f),
            topRight = NormalizedPoint(0.9f, 0.1f),
            bottomRight = NormalizedPoint(0.9f, 0.9f),
            bottomLeft = NormalizedPoint(0.1f, 0.9f),
        )
        assertEquals(0.64f, DocumentEdgeScanner.polygonArea(valid), 0.001f)
        assertTrue(DocumentEdgeScanner.isReasonableQuad(valid))

        val tiny = DocumentQuad(
            topLeft = NormalizedPoint(0.45f, 0.45f),
            topRight = NormalizedPoint(0.55f, 0.45f),
            bottomRight = NormalizedPoint(0.55f, 0.55f),
            bottomLeft = NormalizedPoint(0.45f, 0.55f),
        )
        assertFalse(DocumentEdgeScanner.isReasonableQuad(tiny))

        val inverted = DocumentQuad(
            topLeft = NormalizedPoint(0.8f, 0.1f),
            topRight = NormalizedPoint(0.2f, 0.1f),
            bottomRight = NormalizedPoint(0.9f, 0.9f),
            bottomLeft = NormalizedPoint(0.1f, 0.9f),
        )
        assertFalse(DocumentEdgeScanner.isReasonableQuad(inverted))

        // Concave quad (bottomRight pulled inside TL-TR-BL triangle) must fail convexity
        val concave = DocumentQuad(
            topLeft = NormalizedPoint(0.1f, 0.1f),
            topRight = NormalizedPoint(0.9f, 0.1f),
            bottomRight = NormalizedPoint(0.35f, 0.35f),
            bottomLeft = NormalizedPoint(0.1f, 0.9f),
        )
        assertFalse(concave.isStrictlyConvex())
        assertFalse(DocumentEdgeScanner.isReasonableQuad(concave))
    }

    @Test
    fun `readJpegExifRotationDegrees returns 0 for non-JPEG, missing EXIF, or overflowing ifdOffset`() {
        assertEquals(0, DocumentEdgeScanner.readJpegExifRotationDegrees(byteArrayOf()))
        assertEquals(0, DocumentEdgeScanner.readJpegExifRotationDegrees("PNG".toByteArray()))
        // Minimal valid JPEG SOI + EOI with no EXIF segment
        assertEquals(0, DocumentEdgeScanner.readJpegExifRotationDegrees(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())))

        // Crafted EXIF with ifdOffset = 0xFFFFFFFF (signed -1) must NOT throw ArrayIndexOutOfBoundsException
        val crafted = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), // SOI
            0xFF.toByte(), 0xE1.toByte(), // APP1
            0x00, 0x12, // segLen = 18
            'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0x00, 0x00,
            'I'.code.toByte(), 'I'.code.toByte(), 0x2A, 0x00, // Little-endian TIFF
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), // Malicious ifdOffset = 0xFFFFFFFF
        )
        assertEquals(0, DocumentEdgeScanner.readJpegExifRotationDegrees(crafted))
    }

    @Test
    fun `rotated90CW preserves strict convexity and cycles four corners clockwise`() {
        val q = DocumentQuad(
            topLeft = NormalizedPoint(0.1f, 0.2f),
            topRight = NormalizedPoint(0.8f, 0.2f),
            bottomRight = NormalizedPoint(0.85f, 0.9f),
            bottomLeft = NormalizedPoint(0.15f, 0.85f),
        )
        val r = q.rotated90CW()
        assertTrue(r.isStrictlyConvex())
        assertEquals(1f - 0.85f, r.topLeft.x, 0.001f)
        assertEquals(0.15f, r.topLeft.y, 0.001f)
        val r4 = r.rotated90CW().rotated90CW().rotated90CW()
        assertEquals(q.topLeft.x, r4.topLeft.x, 0.001f)
        assertEquals(q.topLeft.y, r4.topLeft.y, 0.001f)
    }
}
