package com.example.docviewer.scanner

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 100% on-device offline text recognition (English / Latin script) powered by
 * bundled Google ML Kit Text Recognition v2. No image or text leaves the phone.
 */
object OcrTextExtractor {

    suspend fun extractText(bitmap: Bitmap): String {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { cont ->
                recognizer.process(image)
                    .addOnSuccessListener { result ->
                        if (cont.isActive) {
                            cont.resume(result.text.trim())
                        }
                    }
                    .addOnFailureListener { err ->
                        if (cont.isActive) {
                            cont.resumeWithException(err)
                        }
                    }
            }
        } finally {
            runCatching { recognizer.close() }
        }
    }
}
