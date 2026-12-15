
package com.jucun.core.scanner

import android.content.Context
import android.content.Intent
import android.net.Uri

class FolderPicker(
    private val context: Context
) {

    fun handleResult(uri: Uri?, write: Boolean = true): Uri? {

        if (uri == null) {
            return null
        }

        return try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        (if (write) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
            )

            uri.takeIf { context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && (!write || it.isWritePermission) } }

        } catch (e: Exception) {
            null
        }
    }
}

internal fun libraryRoots(context: Context): List<Uri> =
    context.contentResolver.persistedUriPermissions
        .filter { it.isReadPermission && android.provider.DocumentsContract.isTreeUri(it.uri) }
        .map { it.uri }.distinct().sortedBy { it.toString().length }

internal fun treeOf(document: String): Uri {
    val u = Uri.parse(document)
    if (u.scheme == "file") return u
    return android.provider.DocumentsContract.buildTreeDocumentUri(requireNotNull(u.authority),
        android.provider.DocumentsContract.getTreeDocumentId(u))
}

internal fun writable(context: Context, root: Uri) = if (root.scheme == "file") phoneAccess() else
    context.contentResolver.persistedUriPermissions.any { it.uri == root && it.isReadPermission && it.isWritePermission }
