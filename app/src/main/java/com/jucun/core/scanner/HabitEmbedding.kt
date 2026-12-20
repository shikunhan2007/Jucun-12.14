package com.jucun.core.scanner

import android.content.Context
import android.net.Uri
import com.jucun.core.classification.BgeEnglishOnnxRunner
import com.jucun.core.classification.BgeOnnxRunner
import com.jucun.core.classification.ScanPolicy
import com.jucun.core.extraction.PdfTextExtractor
import com.jucun.core.extraction.PptxTextExtractor
import com.jucun.core.extraction.XlsxTextExtractor
import com.jucun.core.extractor.DocxTextExtractor
import com.jucun.core.model.FileInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.zip.ZipInputStream

/** One sequential batch owns its lazy ONNX sessions. No document text is persisted here. */
internal class HabitEmbeddings(context: Context) : AutoCloseable {
    private val app = context.applicationContext
    private val chinese = lazy { BgeOnnxRunner(app) }
    private val english = lazy { BgeEnglishOnnxRunner(app) }

    suspend fun embed(file: FileInfo): FloatArray? = withContext(Dispatchers.IO) {
        try {
            ensureActive()
            val raw = file.extractedText?.takeIf { it.isNotBlank() } ?: readSample(file)
                ?: return@withContext null
            ensureActive()
            val sample = ScanPolicy.excerpt(raw.trim())
            val han = sample.count { it in '\u3400'..'\u9fff' || it in '\uf900'..'\ufaff' }
            val latin = sample.count { it in 'A'..'Z' || it in 'a'..'z' }
            if (han + latin < 12) return@withContext null

            // Both sides of this comparison are documents. Never mix the two vector spaces.
            val useEnglish = latin > han
            val vector = if (useEnglish) english.value.getEmbedding(sample, false)
                else chinese.value.getEmbedding(sample, false)
            ensureActive()
            val dimension = if (useEnglish) 384 else 512
            vector.takeIf { it.size == dimension && it.all(Float::isFinite) && it.any { v -> v != 0f } }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    fun queryEmbedding(text: String): FloatArray? = try {
        val chineseQuery = text.any { it in '\u3400'..'\u9fff' }
        if (chineseQuery) chinese.value.getEmbedding(text,true) else english.value.getEmbedding(text,true)
    } catch (_: Exception) { null } catch (_: LinkageError) { null }

    internal suspend fun readSample(file: FileInfo): String? {
        val uri = Uri.parse(file.uri)
        val ext = file.name.substringAfterLast('.', "").substringBefore(" (").lowercase()
        if (ext in com.jucun.core.extraction.WebText.extensions) return com.jucun.core.extraction.WebText.read(app, uri, ext)
        if (ext == "txt" || ext == "md" || ext == "markdown") {
            return app.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                val chars = CharArray(4096)
                var n = 0
                while (n < chars.size) {
                    val count = it.read(chars, n, chars.size - n)
                    if (count <= 0) break
                    n += count
                }
                String(chars, 0, n).takeUnless { text -> '\u0000' in text || '\ufffd' in text }
            }
        }
        if (com.jucun.core.extraction.ImageText.supports(file.name, file.mimeType)) return com.jucun.core.extraction.ImageText.read(app, uri)
        if (file.size !in 1L..(24L * 1024 * 1024)) return null
        return when (ext) {
            "doc", "docx" -> DocxTextExtractor.inspect(app, uri, legacyExtension = ext == "doc").let {
                if (it.isPdf) PdfTextExtractor.extract(app, uri, sample = true) else it.text
            }
            "pdf" -> PdfTextExtractor.extract(app, uri, sample = true)
            "pptx", "xlsx" -> {
                if (!boundedOfficeXml(uri)) return null
                if (ext == "pptx") PptxTextExtractor.extract(app, uri)
                else XlsxTextExtractor.extract(app, uri)
            }
            else -> null
        }
    }

    // Existing slide and workbook extractors read whole XML entries into memory.
    private suspend fun boundedOfficeXml(uri: Uri): Boolean {
        val input = app.contentResolver.openInputStream(uri) ?: return false
        val scope = currentCoroutineContext()
        ZipInputStream(input.buffered()).use { zip ->
            val buffer = ByteArray(16 * 1024)
            var remaining = 48 * 1024 * 1024
            var xmlRemaining = 4 * 1024 * 1024
            repeat(4096) {
                val entry = zip.nextEntry ?: return true
                val xml = entry.name.endsWith(".xml", ignoreCase = true)
                while (true) {
                    scope.ensureActive()
                    val n = zip.read(buffer)
                    if (n <= 0) break
                    remaining -= n
                    if (xml) xmlRemaining -= n
                    if (remaining < 0 || xmlRemaining < 0) return false
                }
            }
            return false
        }
    }

    override fun close() {
        try {
            if (chinese.isInitialized()) chinese.value.close()
        } finally {
            if (english.isInitialized()) english.value.close()
        }
    }
}

internal suspend fun habitEmbedding(context: Context, file: FileInfo): FloatArray? =
    withContext(Dispatchers.IO) { HabitEmbeddings(context).use { it.embed(file) } }
