package com.example.docviewer.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import com.google.mlkit.common.sdkinternal.MlKitContext
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * 100% on-device offline text recognition (English / Latin script) powered by
 * bundled Google ML Kit Text Recognition v2. No image or text leaves the phone.
 */
object OcrTextExtractor {

    suspend fun extractText(context: Context, bitmap: Bitmap): Result<String> {
        // Guarantee MlKitContext is initialized (even if a custom launcher skipped ContentProvider timing)
        runCatching { MlKitContext.initializeIfNeeded(context.applicationContext) }

        // Ensure bitmap is a readable software ARGB_8888 bitmap (InputImage rejects HARDWARE bitmaps)
        var tempCopy: Bitmap? = null
        val safeBitmap = if (bitmap.config == Bitmap.Config.ARGB_8888 && !bitmap.isRecycled) {
            bitmap
        } else {
            val copied = runCatching { bitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                ?: runCatching {
                    Bitmap.createBitmap(bitmap.width.coerceAtLeast(1), bitmap.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        .also { Canvas(it).drawBitmap(bitmap, 0f, 0f, null) }
                }.getOrNull()
                ?: return Result.failure(IllegalStateException("Could not prepare image for OCR."))
            tempCopy = copied
            copied
        }

        val recognizer = try {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        } catch (t: Throwable) {
            Log.e("DocViewerOCR", "Failed to initialize TextRecognition client", t)
            tempCopy?.recycle()
            return Result.failure(t)
        }

        return try {
            val image = InputImage.fromBitmap(safeBitmap, 0)
            suspendCancellableCoroutine { cont ->
                recognizer.process(image)
                    .addOnSuccessListener { result ->
                        if (cont.isActive) {
                            cont.resume(Result.success(result.text.trim()))
                        }
                    }
                    .addOnFailureListener { err ->
                        Log.e("DocViewerOCR", "OCR processing failed", err)
                        if (cont.isActive) {
                            cont.resume(Result.failure(err))
                        }
                    }
            }
        } catch (t: Throwable) {
            Log.e("DocViewerOCR", "Unexpected OCR failure", t)
            Result.failure(t)
        } finally {
            runCatching { recognizer.close() }
            tempCopy?.recycle()
        }
    }
}
