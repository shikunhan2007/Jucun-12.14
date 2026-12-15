
package com.jucun.core.extraction

import android.content.Context
import android.net.Uri
import android.util.Log
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.util.zip.ZipInputStream
import java.io.StringReader

object PptxTextExtractor {

    private const val TAG = "JucunExtraction"

    private const val DRAWING_NS =
        "http://schemas.openxmlformats.org/drawingml/2006/main"

    fun extract(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->

                ZipInputStream(inputStream).use { zipInput ->

                    val slides = mutableListOf<Pair<Int, String>>()

                    while (true) {
                        val entry = zipInput.nextEntry ?: break

                        val match = Regex(
                            """ppt/slides/slide(\d+)\.xml"""
                        ).matchEntire(entry.name)

                        if (match != null) {
                            val slideNumber = match.groupValues[1].toInt()
                            val xmlContent = zipInput.readBytes()
                                .toString(Charsets.UTF_8)

                            slides.add(slideNumber to xmlContent)
                        }

                        zipInput.closeEntry()
                    }

                    val result = StringBuilder()

                    // 按幻灯片页码排序
                    slides.sortedBy { it.first }.forEach { (page, xml) ->

                        val pageText = extractSlideText(xml)

                        if (pageText.isNotBlank()) {
                            result.append("第${page}页：\n")
                            result.append(pageText)
                            result.append("\n\n")
                        }

                        Log.d(
                            TAG,
                            "PPTX第${page}页提取完成，文字长度=${pageText.length}"
                        )
                    }

                    val finalText = result.toString().trim()

                    if (finalText.isBlank()) {
                        Log.w(TAG, "PPTX没有提取到文字")
                        null
                    } else {
                        Log.d(
                            TAG,
                            "PPTX正文提取成功，总文字长度=${finalText.length}"
                        )
                        finalText
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "PPTX正文提取失败：${e.message}", e)
            null
        }
    }

    private fun extractSlideText(xml: String): String {
        val result = StringBuilder()

        try {
            val parser = Xml.newPullParser()
            parser.setInput(StringReader(xml))

            var eventType = parser.eventType

            while (eventType != XmlPullParser.END_DOCUMENT) {

                if (
                    eventType == XmlPullParser.START_TAG &&
                    parser.name == "t" &&
                    parser.namespace == DRAWING_NS
                ) {
                    val text = parser.nextText()

                    if (text.isNotBlank()) {
                        result.append(text)
                        result.append(" ")
                    }
                }

                eventType = parser.next()
            }

        } catch (e: Exception) {
            Log.e(TAG, "幻灯片XML解析失败：${e.message}", e)
        }

        return result.toString().trim()
    }
}
