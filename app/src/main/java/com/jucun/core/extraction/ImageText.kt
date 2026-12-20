package com.jucun.core.extraction

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.*

internal object ImageText {
    val extensions = setOf("jpg", "jpeg", "png", "webp", "heic", "heif")

    fun supports(name: String, mime: String?) =
        name.substringAfterLast('.', "").substringBefore(" (").lowercase() in extensions ||
            mime?.lowercase() in listOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif")

    // Bound the decoded bitmap, including tall screenshots and camera photos.
    fun sample(width: Int, height: Int): Int {
        require(width > 0 && height > 0)
        var factor = 1
        while (maxOf(width, height) / factor > 4096 ||
            width.toLong() * height / factor / factor > 4_000_000L) factor *= 2
        return factor
    }

    suspend fun read(context: Context, uri: Uri): String? = decode(context,uri) { bitmap,rotation ->
        try {
            withContext(NonCancellable) { OcrTextExtractor.recognize(bitmap, rotation)?.take(12000) }
        } finally { bitmap.recycle() }
    }

    suspend fun preview(context: Context, uri: Uri) = decode(context,uri) { bitmap,rotation ->
        if (rotation == 0) bitmap else {
            val matrix = android.graphics.Matrix().apply { postRotate(rotation.toFloat()) }
            android.graphics.Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true)
        }
    }

    private suspend fun <T> decode(context: Context, uri: Uri,
        use: suspend (android.graphics.Bitmap, Int) -> T?): T? = withContext(Dispatchers.IO) {
        try {
            fun open() = requireNotNull(context.contentResolver.openInputStream(uri))
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open().use { BitmapFactory.decodeStream(it, null, options) }
            options.inSampleSize = sample(options.outWidth, options.outHeight)
            options.inJustDecodeBounds = false
            val rotation = if (options.outMimeType == "image/jpeg") {
                val orientation = try {
                    open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
                } catch (_: java.io.IOException) { 1 }
                when (orientation) { 6 -> 90; 3 -> 180; 8 -> 270; else -> 0 }
            } else 0
            ensureActive()
            val bitmap = open().use { BitmapFactory.decodeStream(it, null, options) }
                ?: return@withContext null
            ensureActive()
            use(bitmap,rotation)
        } catch (e: CancellationException) { throw e }
          catch (_: Exception) { null }
          catch (_: OutOfMemoryError) { null }
    }
}
