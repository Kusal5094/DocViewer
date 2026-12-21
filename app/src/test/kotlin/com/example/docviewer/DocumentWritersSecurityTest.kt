package com.example.docviewer

import com.example.docviewer.converter.DocumentWriters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DocumentWritersSecurityTest {

    @Test
    fun `parseNumericCellIfSafe preserves Sri Lankan phone numbers and NICs as text`() {
        assertEquals(0.0, DocumentWriters.parseNumericCellIfSafe("0")!!, 0.0001)
        assertEquals(0.5, DocumentWriters.parseNumericCellIfSafe("0.5")!!, 0.0001)
        assertEquals(-42.5, DocumentWriters.parseNumericCellIfSafe("-42.5")!!, 0.0001)
        assertEquals(500.0, DocumentWriters.parseNumericCellIfSafe("500")!!, 0.0001)

        assertNull(DocumentWriters.parseNumericCellIfSafe("0728233033"))
        assertNull(DocumentWriters.parseNumericCellIfSafe("+94728233033"))
        assertNull(DocumentWriters.parseNumericCellIfSafe("200010102342"))
        assertNull(DocumentWriters.parseNumericCellIfSafe("079200180031357"))
    }

    @Test
    fun `detectImageFormat identifies JPEG PNG GIF and WebP bytes`() {
        assertEquals("jpg" to "image/jpeg", DocumentWriters.detectImageFormat(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertEquals("png" to "image/png", DocumentWriters.detectImageFormat(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)))
        assertEquals("gif" to "image/gif", DocumentWriters.detectImageFormat("GIF89a".toByteArray()))
        assertEquals("webp" to "image/webp", DocumentWriters.detectImageFormat("RIFF0000WEBP".toByteArray()))
    }
}
