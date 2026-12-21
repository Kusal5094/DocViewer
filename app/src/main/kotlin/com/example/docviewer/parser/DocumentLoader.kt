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

object DocumentLoader {
    suspend fun load(
        context: Context,
        uri: Uri,
        type: DocumentType,
    ): DocumentContent = withContext(Dispatchers.IO) {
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
            val entries = runCatching {
                openStream(context, uri).use { OoxmlUtils.readZipEntries(it) }
            }.getOrNull() ?: return DocumentType.UNKNOWN
            return when {
                entries.keys.any { it.startsWith("word/", ignoreCase = true) } -> DocumentType.DOCX
                entries.keys.any { it.startsWith("xl/", ignoreCase = true) } -> DocumentType.XLSX
                entries.keys.any { it.startsWith("ppt/", ignoreCase = true) } -> DocumentType.PPTX
                else -> DocumentType.UNKNOWN
            }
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
        openStream(context, uri).use { input ->
            FileOutputStream(tempFile).use { output ->
                input.copyTo(output)
            }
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
