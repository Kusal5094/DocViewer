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
    }

    @Test
    fun `readJpegExifRotationDegrees returns 0 for non-JPEG or missing EXIF`() {
        assertEquals(0, DocumentEdgeScanner.readJpegExifRotationDegrees(byteArrayOf()))
        assertEquals(0, DocumentEdgeScanner.readJpegExifRotationDegrees("PNG".toByteArray()))
        // Minimal valid JPEG SOI + EOI with no EXIF segment
        assertEquals(0, DocumentEdgeScanner.readJpegExifRotationDegrees(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())))
    }
}
