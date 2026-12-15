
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

    suspend fun extract(bitmap: Bitmap): String? {
        return suspendCancellableCoroutine { continuation ->

            val image = InputImage.fromBitmap(bitmap, 0)

            recognizer.process(image)
                .addOnSuccessListener { result ->
                    if (continuation.isActive) {
                        val text = result.text.trim()
                        continuation.resume(
                            text.takeIf { it.isNotBlank() }
                        )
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
