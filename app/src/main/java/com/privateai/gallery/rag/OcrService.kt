package com.privateai.gallery.rag

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device OCR. Wraps Google ML Kit's bundled Latin text-recognition model
 * (Apache 2, ships inside the AAR — no Play Services required, no network).
 *
 * Scope: Latin script only for now (good for English, Tamil/Hindi etc. need
 * separate ML Kit recognizers wired in a follow-up).
 */
@Singleton
class OcrService @Inject constructor() {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /** Recognises text in [bitmap]. Returns the concatenated text (empty if none). */
    suspend fun recognize(bitmap: Bitmap): String = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { result -> cont.resume(result.text) }
            .addOnFailureListener { e -> cont.resumeWithException(e) }
    }
}
