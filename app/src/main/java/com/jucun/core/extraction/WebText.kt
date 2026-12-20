package com.jucun.core.extraction

import android.content.Context
import android.net.Uri
import android.text.Html
import java.io.InputStream

internal object WebText {
    val extensions = setOf("html", "js", "css")
    private val hidden = Regex("""(?is)<(script|style|noscript)\b[^>]*>.*?(?:</\1\s*>|\z)""")
    private val charset = Regex("""(?i)<meta\b[^>]*?\bcharset\s*=\s*["']?([a-z0-9._-]+)""")

    // Read a limited sample as data. Never run scripts or load external resources.
    fun read(context: Context, uri: Uri, ext: String): String? {
        val text = context.contentResolver.openInputStream(uri)?.use { sample(it, ext) } ?: return null
        if (ext != "html") return text
        return Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString().trim().takeIf { it.isNotBlank() }
    }

    internal fun sample(input: InputStream, ext: String): String? {
        if (ext !in extensions) return null
        val stream = input.buffered()
        stream.mark(2048)
        val prefix = ByteArray(1024)
        val n = stream.read(prefix).coerceAtLeast(0)
        stream.reset()
        val head = String(prefix, 0, n, Charsets.ISO_8859_1)
        val encoding = when {
            head.startsWith("\u00ff\u00fe") -> Charsets.UTF_16LE
            head.startsWith("\u00fe\u00ff") -> Charsets.UTF_16BE
            head.startsWith("\u00ef\u00bb\u00bf") -> Charsets.UTF_8
            ext == "html" -> charset.find(head)?.groupValues?.get(1)?.let {
                try { java.nio.charset.Charset.forName(it) } catch (_: IllegalArgumentException) { return null }
            } ?: Charsets.UTF_8
            else -> Charsets.UTF_8
        }
        val reader = stream.reader(encoding)
        val chars = CharArray(16384)
        var length = 0
        while (length < chars.size) {
            val read = reader.read(chars, length, chars.size - length)
            if (read <= 0) break
            length += read
        }
        val text = String(chars, 0, length).removePrefix("\uFEFF").trim()
        if (text.isEmpty() || '\u0000' in text || '\ufffd' in text) return null
        return if (ext == "html") text.replace(hidden, " ") else text
    }
}
