package com.jucun.core.extraction

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import android.util.Log
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.rendering.PDFRenderer

object PdfTextExtractor {

    suspend fun extract(context: Context, uri: Uri, sample: Boolean = false): String? {
        return try {
            PDFBoxResourceLoader.init(context)

            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                PDDocument.load(inputStream).use { document ->

                    if (document.isEncrypted) {
                        Log.w("JucunExtraction", "PDF已加密，无法提取")
                        return null
                    }

                    // 第一阶段：尝试直接提取PDF中的文字
                    val normalText = PDFTextStripper().apply { if (sample) endPage = 3 }
                        .getText(document)
                        .trim()

                    if (normalText.isNotBlank()) {
                        Log.d(
                            "JucunExtraction",
                            "PDF文字提取成功，长度=${normalText.length}"
                        )
                        return normalText
                    }

                    // 第二阶段：如果没有文字，说明可能是扫描版PDF，启动OCR
                    Log.d("JucunExtraction", "PDF没有可提取文字，开始逐页OCR")

                    val renderer = PDFRenderer(document)
                    val ocrResult = StringBuilder()

                    val limit = if (sample) minOf(2,document.numberOfPages) else document.numberOfPages
                    for (pageIndex in 0 until limit) {
                        currentCoroutineContext().ensureActive()

                        var bitmap: android.graphics.Bitmap? = null

                        try {
                            // 将当前PDF页面渲染成图片
                            bitmap = renderer.renderImage(pageIndex, 1.5f)

                            // 识别当前页面中的文字
                            val pageText = OcrTextExtractor.extract(bitmap)

                            if (!pageText.isNullOrBlank()) {
                                ocrResult.append(pageText)
                                ocrResult.append("\n")
                            }

                            Log.d(
                                "JucunExtraction",
                                "PDF第${pageIndex + 1}页OCR完成，文字长度=${pageText?.length ?: 0}"
                            )

                        } finally {
                            bitmap?.recycle()
                        }
                    }

                    val finalText = ocrResult.toString().trim()

                    if (finalText.isBlank()) {
                        Log.w("JucunExtraction", "PDF逐页OCR后仍未识别到文字")
                        null
                    } else {
                        Log.d(
                            "JucunExtraction",
                            "PDF OCR完成，总文字长度=${finalText.length}"
                        )
                        finalText
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            Log.e("JucunExtraction", "PDF正文提取失败：${e.message}", e)
            null
        }
    }
}