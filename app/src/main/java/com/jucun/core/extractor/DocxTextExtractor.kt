
package com.jucun.core.extractor

import android.content.Context
import android.net.Uri
import android.text.Html
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

object DocxTextExtractor {

    // 第一版限制 document.xml 最大读取量为 2 MB
    private const val MAX_XML_SIZE = 2 * 1024 * 1024

    private const val PROBE_SIZE = 4096
    private val htmlStart = Regex("""(?is)^\s*(?:<!--.*?-->\s*)*(?:<!doctype\s+html\b|<html(?:\s|>)|<head(?:\s|>)|<body(?:\s|>))""")
    private val charsetDeclaration = Regex("""(?i)<meta\b[^>]*?\bcharset\s*=\s*["']?([a-z0-9._-]+)""")
    private val invisibleHtml = Regex("""(?is)<(head|script|style|noscript)\b[^>]*>.*?</\1\s*>""")
    private val tableCellEnd = Regex("""(?i)</(?:td|th|tr)\s*>""")

    internal data class Result(
        val text: String? = null,
        val issue: String? = null,
        val isPdf: Boolean = false
    )

    fun extract(context: Context, uri: Uri): String? = inspect(context, uri).text

    internal fun inspect(context: Context, uri: Uri, legacyExtension: Boolean = false): Result {
        return try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return Result(issue = "无法打开文档")

            BufferedInputStream(input).use { fileInput ->
                fileInput.mark(PROBE_SIZE)
                val header = readHeader(fileInput)
                fileInput.reset()
                if (!header.startsWith(byteArrayOf(0x50, 0x4b, 0x03, 0x04))) {
                    return inspectAlternateFormat(fileInput, header, legacyExtension)
                }
                ZipInputStream(fileInput).use { zip ->

                    var entry = zip.nextEntry

                    while (entry != null) {

                        if (entry.name == "word/document.xml") {

                            val output = ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            var total = 0

                            while (true) {
                                val count = zip.read(buffer)
                                if (count <= 0) break

                                total += count

                                if (total > MAX_XML_SIZE) {
                                    return Result(issue = "DOCX 正文超过当前提取上限")
                                }

                                output.write(buffer, 0, count)
                            }

                            val text = parseDocumentXml(output.toByteArray())
                            return if (text.isBlank()) {
                                Result(issue = "DOCX 正文没有可读取的文本，图片内文字未提取")
                            } else {
                                Result(text = text)
                            }
                        }

                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            }

            Result(issue = "DOCX 文件包缺少标准正文部分")
        } catch (e: Exception) {
            Result(issue = "无法读取或解析 DOCX 正文")
        }
    }

    private fun readHeader(input: InputStream): ByteArray {
        val header = ByteArray(PROBE_SIZE)
        var length = 0
        while (length < header.size) {
            val count = input.read(header, length, header.size - length)
            if (count <= 0) break
            length += count
        }
        return header.copyOf(length)
    }

    private fun inspectAlternateFormat(input: InputStream, header: ByteArray, legacy: Boolean): Result {
        if (header.isEmpty()) return Result(issue = "空文件，未提取到正文")
        if (LegacyWordTextExtractor.recognizes(header)) {
            val legacyWord = LegacyWordTextExtractor.extract(input)
            return Result(text = legacyWord.text, issue = legacyWord.issue)
        }
        val encoding = when {
            header.startsWith(byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte())) -> Charsets.UTF_8
            header.startsWith(byteArrayOf(0xff.toByte(), 0xfe.toByte())) -> Charsets.UTF_16LE
            header.startsWith(byteArrayOf(0xfe.toByte(), 0xff.toByte())) -> Charsets.UTF_16BE
            else -> null
        }
        val prefix = header.toString(encoding ?: Charsets.ISO_8859_1).removePrefix("\uFEFF")
        return when {
            prefix.startsWith("%PDF-") -> Result(isPdf = true)
            prefix.trimStart().startsWith("{\\rtf", ignoreCase = true) ->
                Result(issue = "文件实际是 RTF，手机当前无法读取 RTF 正文")
            htmlStart.containsMatchIn(prefix) -> {
                val declared = charsetDeclaration.find(prefix)?.groupValues?.get(1)
                val charset = encoding ?: declared?.let {
                    try {
                        Charset.forName(it)
                    } catch (_: IllegalArgumentException) {
                        return Result(issue = "HTML 文档声明了手机不支持的文字编码")
                    }
                } ?: Charsets.UTF_8
                extractHtml(input, charset)
            }
            legacy -> Result(issue = "未识别此 .doc 的内部格式")
            else -> Result(issue = "文件扩展名是 .docx，但内部格式无法识别")
        }
    }

    private fun extractHtml(input: InputStream, charset: Charset): Result {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count <= 0) break
            if (output.size() + count > MAX_XML_SIZE) return Result(issue = "HTML 文档超过当前提取上限")
            output.write(buffer, 0, count)
        }
        val html = try {
            charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(output.toByteArray())).toString().removePrefix("\uFEFF")
        } catch (_: CharacterCodingException) {
            return Result(issue = "HTML 文档的文字编码无法读取")
        }
        val content = html.replace(invisibleHtml, "").replace(tableCellEnd) { it.value + "<br>" }
        // 纯文字转换，不打开网页、不加载链接或远程图片。
        val text = Html.fromHtml(content, Html.FROM_HTML_MODE_LEGACY).toString().trim()
        return if (text.isNotBlank()) Result(text = text) else Result(issue = "HTML 文档没有可提取的正文")
    }

    private fun ByteArray.startsWith(signature: ByteArray): Boolean =
        size >= signature.size && signature.indices.all { this[it] == signature[it] }

    private fun parseDocumentXml(xmlBytes: ByteArray): String {
        val parser = Xml.newPullParser()
        parser.setFeature(
            XmlPullParser.FEATURE_PROCESS_NAMESPACES,
            true
        )
        parser.setInput(
            ByteArrayInputStream(xmlBytes),
            null
        )

        val result = StringBuilder()

        var eventType = parser.eventType

        while (eventType != XmlPullParser.END_DOCUMENT) {

            if (eventType == XmlPullParser.START_TAG) {

                when (parser.name) {
                    "p" -> {
                        if (result.isNotEmpty()) {
                            result.append('\n')
                        }
                    }

                    "t" -> {
                        result.append(parser.nextText())
                    }

                    "tab" -> {
                        result.append('\t')
                    }

                    "br" -> {
                        result.append('\n')
                    }
                }
            }

            eventType = parser.next()
        }

        return result.toString().trim()
    }
}
