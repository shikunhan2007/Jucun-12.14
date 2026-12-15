package com.jucun.core.scanner

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import java.util.UUID

/** No directory mappings. Issue a read-only token only for the file the user taps. */
class ViewDocumentProvider : ContentProvider() {
    private data class Entry(val uri: Uri, val mime: String, val expires: Long)
    companion object {
        private val tokens = java.util.concurrent.ConcurrentHashMap<String,Entry>()
        fun issue(ctx: Context, source: Uri, mime: String): Uri {
            val f = checkedFile(ctx,source)
            require(f.isFile && f.canRead())
            val now = SystemClock.elapsedRealtime()
            tokens.entries.removeIf { it.value.expires <= now }
            val id = UUID.randomUUID().toString()
            tokens[id] = Entry(source,mime,now + 600000L)
            return Uri.Builder().scheme("content").authority(ctx.packageName+".viewer").appendPath(id).build()
        }
    }
    private fun entry(uri: Uri): Entry {
        val token = tokens[uri.lastPathSegment ?: ""] ?: throw java.io.FileNotFoundException()
        if (token.expires <= SystemClock.elapsedRealtime() || !phoneAccess()) throw java.io.FileNotFoundException()
        return token
    }
    override fun onCreate() = true
    override fun getType(uri: Uri) = entry(uri).mime
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException()
        return ParcelFileDescriptor.open(checkedFile(requireNotNull(context),entry(uri).uri),ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): MatrixCursor {
        val f = checkedFile(requireNotNull(context),entry(uri).uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
        return MatrixCursor(cols).apply {
            val row = newRow()
            for (c in cols) row.add(when(c) {
                OpenableColumns.DISPLAY_NAME -> f.name
                OpenableColumns.SIZE -> f.length()
                else -> null
            })
        }
    }
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = throw SecurityException()
    override fun insert(uri: Uri, values: ContentValues?) = throw SecurityException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = throw SecurityException()
}
