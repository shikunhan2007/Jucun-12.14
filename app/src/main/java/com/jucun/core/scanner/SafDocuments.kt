package com.jucun.core.scanner

import android.content.Context
import android.system.Os
import android.system.OsConstants
import android.net.Uri
import android.provider.DocumentsContract as DC
import android.provider.DocumentsContract.Document as D
import com.jucun.core.util.Sha256Utils
import kotlinx.coroutines.sync.Mutex
import java.io.File

internal val moveLock = Mutex()

internal fun identity(value: String): String {
    val u = Uri.parse(value)
    if (u.isGalleryItem()) return value
    if (u.scheme == "file") return "local:" + filePath(u).absolutePath
    if (u.authority == "com.android.externalstorage.documents") {
        val id = DC.getDocumentId(u)
        val volume = id.substringBefore(':')
        val base = if (volume == "primary") android.os.Environment.getExternalStorageDirectory() else File("/storage",volume)
        return "local:" + File(base,id.substringAfter(':',"")).absolutePath
    }
    return "${u.authority}:${DC.getDocumentId(u)}"
}

internal fun isBin(value: String): Boolean {
    val uri = Uri.parse(value)
    val path = displayPath(uri)
    return (if (uri.scheme == "file") path else path.substringAfter(':'))
        .split('/').any { it.equals(BIN,true) }
}

internal fun friendly(e: Throwable): String = when (e) {
    is SecurityException -> "授权已失效或缺少写权限，请重新授权原文件夹"
    is java.io.FileNotFoundException -> "文件或原目录已移动、删除或不可访问，请重新授权并扫描"
    else -> e.message ?: "读取失败，请检查文件、权限和存储设备"
}

internal class SafDocuments(private val context: Context) : Documents {
    private val resolver = context.contentResolver
    val journal = SafeMoves(File(context.noBackupFilesDir,"safe-moves"), this) { tmp, dest ->
        Os.rename(tmp.path, dest.path)
        val fd = Os.open(dest.parent!!, OsConstants.O_RDONLY, 0)
        try { Os.fsync(fd) } finally { Os.close(fd) }
    }
    override fun key(uri: String) = identity(uri)
    override fun checkWrite(uri: String) {
        val u = Uri.parse(uri)
        if (u.scheme == "file") {
            val f = checkedFile(context,u)
            check(f.isDirectory && f.canWrite()) { "目录无法写入，请检查权限" }
            return
        }
        val tree = DC.getTreeDocumentId(u)
        check(resolver.persistedUriPermissions.any {
            it.isReadPermission && it.isWritePermission && it.uri.authority == u.authority &&
                DC.isTreeUri(it.uri) && DC.getTreeDocumentId(it.uri) == tree
        }) { "缺少长期读写权限，请重新授权原文件夹 $tree" }
    }

    data class Child(val uri: Uri, val name: String, val mime: String?, val size: Long, val modified: Long)
    fun children(parent: Uri, checkActive: () -> Unit = {}): List<Child> {
        if (parent.scheme == "file") {
            val dir = checkedFile(context,parent)
            val base = volumes(context).first { accessible(it,dir) }
            val types = android.webkit.MimeTypeMap.getSingleton()
            return checkNotNull(dir.listFiles()) { "目录不可读" }.mapNotNull { child ->
                checkActive()
                if (!accessible(base,child) || android.system.OsConstants.S_ISLNK(
                    try { Os.lstat(child.path).st_mode } catch (_: Exception) { return@mapNotNull null }
                )) return@mapNotNull null
                val type = if (child.isDirectory) D.MIME_TYPE_DIR else if (child.isFile)
                    types.getMimeTypeFromExtension(child.extension.lowercase()) else return@mapNotNull null
                Child(Uri.fromFile(child),child.name,type,child.length(),child.lastModified())
            }
        }
        val query = DC.buildChildDocumentsUriUsingTree(parent,DC.getDocumentId(parent))
        val columns = arrayOf(D.COLUMN_DOCUMENT_ID,D.COLUMN_DISPLAY_NAME,D.COLUMN_MIME_TYPE,D.COLUMN_SIZE,D.COLUMN_LAST_MODIFIED)
        return checkNotNull(resolver.query(query,columns,null,null,null)) { "无法读取目录，请重新授权" }.use { c ->
            val items = ArrayList<Child>()
            while (c.moveToNext()) {
                checkActive()
                val id = checkNotNull(c.getString(0))
                items.add(Child(DC.buildDocumentUriUsingTree(parent,id),checkNotNull(c.getString(1)),
                    c.getString(2),if (c.isNull(3)) -1L else c.getLong(3),c.getLong(4)))
            }
            check(!c.extras.getBoolean(DC.EXTRA_LOADING) && c.extras.getString(DC.EXTRA_ERROR) == null) {
                "目录尚未完整加载，请稍后重试"
            }
            items
        }
    }
    override fun find(parent: String, name: String): String? {
        if (Uri.parse(parent).scheme == "file") {
            val dir = checkedFile(context,Uri.parse(parent))
            val f = File(dir,name)
            require(f.parentFile == dir && name != "." && name != "..")
            if (!f.exists()) return null
            return Uri.fromFile(checkedFile(context,Uri.fromFile(f))).toString()
        }
        val hits = children(Uri.parse(parent)).filter { it.name.equals(name,true) }
        check(hits.size <= 1 && (hits.isEmpty() || hits.first().name == name)) { "存在同名或大小写冲突，已停止" }
        return hits.firstOrNull()?.uri?.toString()
    }
    override fun hash(uri: String) = checkNotNull(Sha256Utils.calculateSha256(context,Uri.parse(uri))) {
        "无法校验文件，请重新授权或扫描"
    }
    override fun bin(parent: String, id: String): String {
        check(!isBin(parent)) { "请勿重复回收" }
        val u = Uri.parse(parent)
        if (u.scheme == "file") {
            val dir = checkedFile(context,u)
            val trash = File(dir,BIN)
            check(trash.isDirectory || trash.mkdir()) { "无法创建回收站" }
            checkedFile(context,Uri.fromFile(trash))
            val box = File(trash,id)
            check(box.mkdir()) { "无法创建回收目录" }
            return Uri.fromFile(box).toString()
        }
        val root = DC.buildDocumentUriUsingTree(u, DC.getTreeDocumentId(u))
        val bin = find(root.toString(), BIN)?.let(Uri::parse)
            ?: checkNotNull(DC.createDocument(resolver,root,D.MIME_TYPE_DIR,BIN)) { "无法创建回收站" }
        check(find(root.toString(),BIN) == bin.toString()) { "回收站目录冲突" }
        return checkNotNull(DC.createDocument(resolver,bin,D.MIME_TYPE_DIR,id)) { "无法创建回收目录" }.toString()
    }
    override fun erase(uri: String,box: String,id: String) {
        val u = Uri.parse(uri)
        val dir = Uri.parse(box)
        check(isBin(box) && displayPath(dir).substringAfterLast('/') == id) { "无法验证回收目录，未删除" }
        if (u.scheme == "file") {
            val f = checkedFile(context,u)
            val folder = checkedFile(context,dir)
            check(folder.parentFile?.name == BIN && f.parentFile == folder && f.isFile) { "回收路径不匹配" }
            check(f.delete()) { "无法删除回收文件" }
        } else {
            check(u.authority == dir.authority && DC.getDocumentId(u).substringBeforeLast('/') == DC.getDocumentId(dir))
            check(DC.deleteDocument(resolver,u)) { "系统不支持删除此文件" }
        }
    }
    override fun staged(uri: String) = Uri.parse(uri).scheme == "content"
    override fun rename(uri: String,parent: String,name: String): String {
        checkWrite(parent)
        check(find(parent,name) == null) { "同名文件已存在" }
        val renamed = checkNotNull(DC.renameDocument(resolver,Uri.parse(uri),name)) { "文件提供方不支持重命名" }
        val actual = checkNotNull(find(parent,name)) { "文件提供方返回了其他名称，请检查原目录" }
        check(DC.getDocumentId(renamed) == DC.getDocumentId(Uri.parse(actual))) { "重命名结果不匹配" }
        return actual
    }
    override fun move(uri: String, from: String, to: String,targetName: String): String {
        val u = Uri.parse(uri)
        if (u.scheme == "file") {
            check(android.os.Build.VERSION.SDK_INT >= 30)
            val src = checkedFile(context,u)
            val folder = checkedFile(context,Uri.parse(to))
            check(src.isFile && src.parentFile == checkedFile(context,Uri.parse(from))) { "来源位置已变化" }
            check(Os.stat(src.path).st_dev == Os.stat(folder.path).st_dev) { "只允许在同一个存储卷内移动" }
            val target = File(folder,targetName)
            check(target.parentFile == folder && target.canonicalPath == target.absolutePath) { "无效目标路径" }
            check(!target.exists()) { "同名文件已存在" }
            java.nio.file.Files.move(src.toPath(),target.toPath())
            runCatching { android.media.MediaScannerConnection.scanFile(context,arrayOf(src.path,target.path),null,null) }
            return Uri.fromFile(target).toString()
        }
        check(find(to,targetName) == null) { "目标出现同名文件" }
        val flags = resolver.query(u,arrayOf(D.COLUMN_FLAGS),null,null,null)?.use {
            if (it.moveToFirst()) it.getInt(0) else 0
        } ?: 0
        check(flags and D.FLAG_SUPPORTS_MOVE != 0) { "存储设备不支持安全移动，未执行" }
        check(u.authority == Uri.parse(to).authority) { "不同存储服务之间不支持安全移动" }
        val moved = checkNotNull(DC.moveDocument(resolver,u,Uri.parse(from),Uri.parse(to))) {
            "存储设备未确认移动，请检查恢复列表"
        }
        return DC.buildDocumentUriUsingTree(Uri.parse(to),DC.getDocumentId(moved)).toString()
    }
}
