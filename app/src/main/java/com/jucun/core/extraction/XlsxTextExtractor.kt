
package com.jucun.core.extraction

import android.content.Context
import android.net.Uri
import android.util.Log
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.util.zip.ZipInputStream

object XlsxTextExtractor {

    private const val TAG = "JucunExtraction"

    fun extract(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->

                ZipInputStream(input).use { zip ->

                    val sharedStrings = mutableListOf<String>()
                    val sheets = mutableListOf<Pair<Int, String>>()

                    while (true) {
                        val entry = zip.nextEntry ?: break

                        when {
                            entry.name == "xl/sharedStrings.xml" -> {
                                val xml = zip.readBytes().toString(Charsets.UTF_8)
                                sharedStrings.addAll(parseSharedStrings(xml))
                            }

                            Regex(
                                """xl/worksheets/sheet(\d+)\.xml"""
                            ).matches(entry.name) -> {
                                val number = Regex(
                                    """sheet(\d+)\.xml"""
                                ).find(entry.name)
                                    ?.groupValues?.get(1)?.toIntOrNull() ?: 0

                                val xml = zip.readBytes().toString(Charsets.UTF_8)
                                sheets.add(number to xml)
                            }
                        }

                        zip.closeEntry()
                    }

                    val result = StringBuilder()

                    sheets.sortedBy { it.first }.forEach { (number, xml) ->

                        val sheetText = parseSheet(xml, sharedStrings)

                        if (sheetText.isNotBlank()) {
                            result.append("工作表${number}：\n")
                            result.append(sheetText)
                            result.append("\n\n")
                        }

                        Log.d(
                            TAG,
                            "Excel工作表${number}提取完成，文字长度=${sheetText.length}"
                        )
                    }

                    val finalText = result.toString().trim()

                    if (finalText.isBlank()) {
                        Log.w(TAG, "Excel没有提取到内容")
                        null
                    } else {
                        Log.d(
                            TAG,
                            "Excel正文提取成功，总文字长度=${finalText.length}"
                        )
                        finalText
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Excel正文提取失败：${e.message}", e)
            null
        }
    }

    private fun parseSharedStrings(xml: String): List<String> {
        val strings = mutableListOf<String>()

        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))

        var inItem = false
        var currentText = StringBuilder()
        var event = parser.eventType

        while (event != XmlPullParser.END_DOCUMENT) {

            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "si" -> {
                            inItem = true
                            currentText = StringBuilder()
                        }

                        "t" -> {
                            if (inItem) {
                                currentText.append(parser.nextText())
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    if (parser.name == "si" && inItem) {
                        strings.add(currentText.toString())
                        inItem = false
                    }
                }
            }

            event = parser.next()
        }

        return strings
    }

    private fun parseSheet(
        xml: String,
        sharedStrings: List<String>
    ): String {
        val result = StringBuilder()

        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))

        var cellReference = ""
        var cellType = ""
        var cellValue = StringBuilder()
        var inCell = false

        var event = parser.eventType

        while (event != XmlPullParser.END_DOCUMENT) {

            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "c" -> {
                            inCell = true
                            cellReference =
                                parser.getAttributeValue(null, "r") ?: ""
                            cellType =
                                parser.getAttributeValue(null, "t") ?: ""
                            cellValue = StringBuilder()
                        }

                        "v", "t" -> {
                            if (inCell) {
                                cellValue.append(parser.nextText())
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    if (parser.name == "c" && inCell) {

                        val rawValue = cellValue.toString()

                        val value = if (cellType == "s") {
                            rawValue.toIntOrNull()
                                ?.let { sharedStrings.getOrNull(it) }
                                ?: rawValue
                        } else {
                            rawValue
                        }

                        if (value.isNotBlank()) {
                            result.append(cellReference)
                            result.append("=")
                            result.append(value)
                            result.append("\n")
                        }

                        inCell = false
                    }
                }
            }

            event = parser.next()
        }

        return result.toString().trim()
    }
}
