
package com.jucun.core.extraction

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

object OcrTextExtractor {

    private val recognizer by lazy {
        TextRecognition.getClient(
            ChineseTextRecognizerOptions.Builder().build()
        )
    }

    suspend fun extract(bitmap: Bitmap): String? = recognize(bitmap, 0)?.takeIf { it.isNotBlank() }

    // Empty means a readable image with no text. Null signals a recognition failure.
    internal suspend fun recognize(bitmap: Bitmap, rotation: Int): String? {
        return suspendCancellableCoroutine { continuation ->

            val image = InputImage.fromBitmap(bitmap, rotation)

            recognizer.process(image)
                .addOnSuccessListener { result ->
                    if (continuation.isActive) {
                        continuation.resume(result.text.trim())
                    }
                }
                .addOnFailureListener { exception ->
                    Log.e(
                        "JucunOCR",
                        "图片文字识别失败",
                        exception
                    )

                    if (continuation.isActive) {
                        continuation.resume(null)
                    }
                }
        }
    }
}
