package com.example.docviewer.ui

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.widget.Toast
import com.example.docviewer.converter.PdfExportConverter
import com.example.docviewer.model.DocumentContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Zero-dependency Android PrintManager helper for PDFs, Office documents, and scanned pages.
 */
object PrintHelper {

    fun printPdfFile(context: Context, pdfFile: File, jobName: String) {
        if (!pdfFile.exists() || pdfFile.length() <= 0L) {
            Toast.makeText(context, "Could not open PDF for printing.", Toast.LENGTH_SHORT).show()
            return
        }
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (printManager == null) {
            Toast.makeText(context, "Printing is unavailable on this device.", Toast.LENGTH_SHORT).show()
            return
        }
        val safeName = jobName.ifBlank { "DocViewer Document" }
        runCatching {
            printManager.print(
                safeName,
                FilePdfPrintAdapter(pdfFile, safeName),
                PrintAttributes.Builder().build(),
            )
        }.onFailure {
            Toast.makeText(context, "Could not start print job.", Toast.LENGTH_SHORT).show()
        }
    }

    fun printScanPages(
        context: Context,
        scope: CoroutineScope,
        pageJpegBytes: List<ByteArray>,
        jobName: String,
    ) {
        if (pageJpegBytes.isEmpty()) {
            Toast.makeText(context, "Nothing to print yet.", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(context, "Preparing print preview...", Toast.LENGTH_SHORT).show()
        scope.launch {
            val outFile = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = preparePrintDir(context)
                    val file = File(dir, "scan_print_${System.currentTimeMillis()}.pdf")
                    FileOutputStream(file).use { out ->
                        PdfExportConverter.convertImageBytesToPdf(pageJpegBytes, out)
                    }
                    file
                }.getOrNull()
            }
            if (outFile != null) {
                printPdfFile(context, outFile, jobName)
            } else {
                Toast.makeText(context, "Could not prepare scan for printing.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun printDocumentContent(
        context: Context,
        scope: CoroutineScope,
        content: DocumentContent,
        jobName: String,
    ) {
        if (content is DocumentContent.Pdf) {
            printPdfFile(context, File(content.cacheFilePath), jobName)
            return
        }
        Toast.makeText(context, "Preparing document for printing...", Toast.LENGTH_SHORT).show()
        scope.launch {
            val outFile = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = preparePrintDir(context)
                    val file = File(dir, "doc_print_${System.currentTimeMillis()}.pdf")
                    FileOutputStream(file).use { out ->
                        when (content) {
                            is DocumentContent.Docx -> PdfExportConverter.convertDocxToPdf(content, out)
                            is DocumentContent.Spreadsheet -> PdfExportConverter.convertSpreadsheetToPdf(content, out)
                            is DocumentContent.Pptx -> PdfExportConverter.convertPptxToPdf(content, out)
                            is DocumentContent.Pdf -> error("Handled above")
                        }
                    }
                    file
                }.getOrNull()
            }
            if (outFile != null) {
                printPdfFile(context, outFile, jobName)
            } else {
                Toast.makeText(context, "Could not prepare document for printing.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun preparePrintDir(context: Context): File {
        val dir = File(context.cacheDir, "print_temp").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 10 * 60 * 1000L
        dir.listFiles()?.forEach { f ->
            if (f.lastModified() < cutoff) runCatching { f.delete() }
        }
        return dir
    }

    private class FilePdfPrintAdapter(
        private val file: File,
        private val jobName: String,
    ) : PrintDocumentAdapter() {

        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes?,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback?,
            extras: Bundle?,
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback?.onLayoutCancelled()
                return
            }
            val info = PrintDocumentInfo.Builder("$jobName.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                .build()
            callback?.onLayoutFinished(info, true)
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor?,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback?,
        ) {
            if (destination == null) {
                callback?.onWriteFailed("Print destination unavailable.")
                return
            }
            try {
                FileInputStream(file).use { input ->
                    FileOutputStream(destination.fileDescriptor).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            if (cancellationSignal?.isCanceled == true) {
                                callback?.onWriteCancelled()
                                return
                            }
                            val read = input.read(buf)
                            if (read < 0) break
                            output.write(buf, 0, read)
                        }
                        output.flush()
                    }
                }
                callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback?.onWriteFailed(e.message ?: "Failed to write print output.")
            }
        }
    }
}
