package com.example.docviewer.parser

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.docviewer.model.DocumentContent
import com.example.docviewer.model.DocumentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

object DocumentLoader {
    const val MAX_PDF_BYTES = 150L * 1024L * 1024L // 150 MB cap for PDF copies

    /**
     * Rejects URIs targeting DocViewer's own private storage or FileProvider so
     * external intents cannot trick DocViewer into reading or re-sharing private caches.
     */
    fun isSafeExternalUri(context: Context, uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "content" && scheme != "file") return false
        val ownAuthority = "${context.packageName}.fileprovider"
        if (scheme == "content") {
            val rawAuthority = uri.authority?.trim()?.takeIf { it.isNotEmpty() } ?: return false
            // Strip multi-user "<userId>@" prefix and optional ":port" before checking provider ownership
            val normalizedAuthority = rawAuthority.substringAfterLast('@').substringBefore(':')
            if (normalizedAuthority.equals(ownAuthority, ignoreCase = true)) {
                return false
            }
            val provider = runCatching {
                context.packageManager.resolveContentProvider(normalizedAuthority, 0)
            }.getOrNull()
            if (provider?.packageName == context.packageName) {
                return false
            }
        }
        if (scheme == "file") {
            val rawPath = uri.path ?: return false
            val canonical = runCatching { File(rawPath).canonicalPath }.getOrNull() ?: return false
            if (canonical.startsWith("/proc/") || canonical == "/proc") return false
            val blockedRoots = buildList {
                runCatching { context.dataDir.canonicalPath }.getOrNull()?.let { add(it) }
                runCatching { context.filesDir.canonicalPath }.getOrNull()?.let { add(it) }
                runCatching { context.cacheDir.canonicalPath }.getOrNull()?.let { add(it) }
                runCatching { context.externalCacheDir?.canonicalPath }.getOrNull()?.let { add(it) }
                runCatching { context.getExternalFilesDir(null)?.canonicalPath }.getOrNull()?.let { add(it) }
                add("/data/data/${context.packageName}")
            }
            if (blockedRoots.any { root -> canonical == root || canonical.startsWith("$root/") || canonical.startsWith("$root\\") }) {
                return false
            }
            if ((canonical.contains("/data/user/") || canonical.contains("/data/user_de/")) &&
                canonical.contains("/${context.packageName}")
            ) {
                return false
            }
        }
        return true
    }

    fun copyStreamWithCap(input: InputStream, output: OutputStream, maxBytes: Long = MAX_PDF_BYTES): Long {
        val buffer = ByteArray(16384)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException(
                    "This PDF file exceeds the ${maxBytes / (1024L * 1024L)} MB safety limit for mobile viewing."
                )
            }
            output.write(buffer, 0, read)
        }
        return total
    }

    fun cleanupStaleCaches(context: Context) {
        val now = System.currentTimeMillis()
        val cacheDirs = listOf(
            File(context.cacheDir, "pdf_preview") to 30 * 60 * 1000L,
            File(context.cacheDir, "shared_exports") to 15 * 60 * 1000L,
            File(context.cacheDir, "scanner_captures") to 10 * 60 * 1000L,
            File(context.cacheDir, "scanner_session") to 60 * 60 * 1000L,
            File(context.cacheDir, "pdf_merge_tmp") to 15 * 60 * 1000L,
        )
        for ((dir, maxAgeMs) in cacheDirs) {
            if (!dir.exists()) continue
            dir.listFiles()?.forEach { f ->
                if (now - f.lastModified() > maxAgeMs) {
                    runCatching { f.deleteRecursively() }
                }
            }
        }
    }

    suspend fun load(
        context: Context,
        uri: Uri,
        type: DocumentType,
    ): DocumentContent = withContext(Dispatchers.IO) {
        if (!isSafeExternalUri(context, uri)) {
            throw SecurityException("Access to internal application storage is not permitted.")
        }
        val effectiveType = if (type == DocumentType.UNKNOWN) {
            sniffDocumentType(context, uri)
        } else {
            type
        }
        when (effectiveType) {
            DocumentType.PDF -> loadPdf(context, uri)
            DocumentType.DOCX -> openStream(context, uri).use { DocxParser.parse(it) }
            DocumentType.XLSX -> openStream(context, uri).use { XlsxParser.parse(it) }
            DocumentType.XLS -> openStream(context, uri).use { XlsParser.parse(it) }
            DocumentType.PPTX -> openStream(context, uri).use { PptxParser.parse(it) }
            DocumentType.UNKNOWN -> {
                throw IllegalArgumentException(
                    "Unsupported file format. DocViewer supports PDF, DOCX, XLSX, XLS, and PPTX files."
                )
            }
        }
    }

    private fun sniffDocumentType(context: Context, uri: Uri): DocumentType {
        val header = ByteArray(16)
        val read = openStream(context, uri).use { it.read(header) }
        if (read >= 4 && header[0] == '%'.code.toByte() && header[1] == 'P'.code.toByte() &&
            header[2] == 'D'.code.toByte() && header[3] == 'F'.code.toByte()
        ) {
            return DocumentType.PDF
        }
        if (read >= 8 && XlsParser.isOle2Header(header)) {
            return DocumentType.XLS
        }
        if (read >= 2 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()) {
            // Inspect ZIP entry names only with bounded compressed stream cap (avoids ZIP-bomb stall & double-unpack)
            return runCatching {
                openStream(context, uri).use { rawStream ->
                    val cappedStream = object : InputStream() {
                        private var remaining = 4L * 1024L * 1024L
                        override fun read(): Int {
                            if (remaining <= 0L) return -1
                            val b = rawStream.read()
                            if (b >= 0) remaining--
                            return b
                        }
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            if (remaining <= 0L) return -1
                            val toRead = minOf(len.toLong(), remaining).toInt()
                            val n = rawStream.read(b, off, toRead)
                            if (n > 0) remaining -= n
                            return n
                        }
                    }
                    java.util.zip.ZipInputStream(cappedStream).use { zis ->
                        var count = 0
                        while (count < 2_000) {
                            val entry = zis.nextEntry ?: break
                            count++
                            val name = OoxmlUtils.normalizePath(entry.name)
                            when {
                                name.startsWith("word/", ignoreCase = true) -> return@use DocumentType.DOCX
                                name.startsWith("xl/", ignoreCase = true) -> return@use DocumentType.XLSX
                                name.startsWith("ppt/", ignoreCase = true) -> return@use DocumentType.PPTX
                            }
                            zis.closeEntry()
                        }
                        DocumentType.UNKNOWN
                    }
                }
            }.getOrDefault(DocumentType.UNKNOWN)
        }
        return DocumentType.UNKNOWN
    }

    private fun loadPdf(context: Context, uri: Uri): DocumentContent.Pdf {
        val pdfCacheDir = File(context.cacheDir, "pdf_preview").apply { mkdirs() }
        pdfCacheDir.listFiles()?.forEach { file ->
            if (System.currentTimeMillis() - file.lastModified() > 30 * 60 * 1000L) {
                file.delete()
            }
        }

        val tempFile = File.createTempFile("doc_", ".pdf", pdfCacheDir)
        try {
            openStream(context, uri).use { input ->
                FileOutputStream(tempFile).use { output ->
                    copyStreamWithCap(input, output, MAX_PDF_BYTES)
                }
            }
        } catch (t: Throwable) {
            runCatching { tempFile.delete() }
            throw t
        }

        val pageCount = try {
            ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    renderer.pageCount
                }
            }
        } catch (e: SecurityException) {
            tempFile.delete()
            throw IllegalArgumentException("This PDF is password-protected and cannot be opened.")
        } catch (e: Exception) {
            tempFile.delete()
            throw IllegalArgumentException("Unable to render PDF file (${e.message ?: "invalid PDF"}). ")
        }
        return DocumentContent.Pdf(
            cacheFilePath = tempFile.absolutePath,
            pageCount = pageCount,
        )
    }

    private fun openStream(context: Context, uri: Uri) =
        context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to read the selected file. Permission may have expired.")
}
