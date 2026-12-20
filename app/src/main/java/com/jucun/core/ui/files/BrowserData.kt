package com.jucun.core.ui.files

import android.content.Context
import android.net.Uri
import com.jucun.core.database.*
import com.jucun.core.model.FileInfo
import com.jucun.core.scanner.*
import com.jucun.core.util.Sha256Utils
import kotlinx.coroutines.*
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Only build the category index on demand. A screen refresh or changed permissions replace the cache.
internal class BrowserIndex(private val dao: JucunDao) {
    private val lock=Mutex()
    private var cached: Map<String,ScannedFile>?=null
    suspend fun get(): Map<String,ScannedFile> = lock.withLock {
        cached ?: dao.latestIndex().associateBy { identity(it.uri) }.also { cached=it }
    }
}

internal suspend fun inventory(ctx: Context, dao: JucunDao, roots: List<Uri>, parent: String?,
                               global: Boolean, cache: BrowserIndex? = null, report: suspend (String) -> Unit): Pair<List<FileInfo>,Int> {
    val job = currentCoroutineContext().job
    val docs = SafDocuments(ctx)
    if (!global && parent == null) return roots.mapNotNull { u ->
        runCatching {
            val root = requireNotNull(docRoot(ctx,u))
            check(root.canRead())
            val name = if (u.scheme == "file" && filePath(u) == android.os.Environment.getExternalStorageDirectory())
                "内部共享存储" else root.name ?: displayPath(u)
            FileInfo(root.uri.toString(),name,root.uri.toString(),null,DIRECTORY,0,0,"")
        }.getOrNull()
    } to 0
    val (list,skipped) = if (global) FileTreeScanner(ctx).enumerate(roots,report)
    else docs.children(Uri.parse(requireNotNull(parent))) { job.ensureActive() }
        .filterNot { it.name.equals(BIN,true) || isBin(it.uri.toString()) }.map {
            val uri = it.uri.toString()
            FileInfo(uri,it.name,uri,parent,it.mime,it.size,it.modified,"未分类")
        } to 0
    if (list.none { !it.folder }) return list to skipped
    val index = cache?.get() ?: dao.latestIndex().associateBy { identity(it.uri) }
    return list.map { f -> job.ensureActive(); f.withIndex(index[identity(f.uri)]) } to skipped
}

// Only inspect marked files. Opaque document providers may require a directory lookup.
internal suspend fun markedInventory(ctx: Context,dao: JucunDao,roots: List<Uri>,keys: Set<String>,
    report: suspend (String)->Unit): Pair<List<FileInfo>,Int> {
    val targets=keys.filterNot { it.startsWith("bin:") }.toSet()
    if (targets.isEmpty()) return emptyList<FileInfo>() to 0
    val job=currentCoroutineContext().job
    val types=android.webkit.MimeTypeMap.getSingleton()
    val volumes=volumes(ctx)
    val marked=mutableListOf<FileInfo>()
    val missing=mutableSetOf<String>()
    val saved=ctx.getSharedPreferences("library_marks",0)
    for (key in targets) {
        job.ensureActive()
        val u=Uri.parse(key)
        if (u.scheme!="file") { missing.add(key); continue }
        try {
            val f=filePath(u)
            if (volumes.none { accessible(it,f) } || f.absolutePath!=f.canonicalPath || !f.isFile ||
                !f.canRead() || isBin(key)) continue
            val parent=Uri.fromFile(requireNotNull(f.parentFile)).toString()
            val mime=types.getMimeTypeFromExtension(f.extension.lowercase())
            marked.add(FileInfo(key,f.name,key,parent,mime,f.length(),f.lastModified(),"未分类"))
        } catch (_: Exception) { continue }
    }
    val index=dao.latestIndex().filter { it.uri in targets }.associateBy { it.uri }
    val docs=SafDocuments(ctx)
    val parents=missing.groupBy { saved.getString("parent:"+it,null) ?: index[it]?.parentUri }
    for ((parent,uris) in parents) {
        if (parent==null) continue
        try {
            if (isBin(parent)) continue
            val wanted=uris.toSet()
            for (child in docs.children(Uri.parse(parent)) { job.ensureActive() }) {
                val key=child.uri.toString()
                if (key !in wanted || child.mime==DIRECTORY || isBin(key)) continue
                marked.add(FileInfo(key,child.name,key,parent,child.mime,child.size,child.modified,"未分类"))
                missing.remove(key)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { continue }
    }
    val rows=marked.map { it.withIndex(index[it.uri]) }.toMutableList()
    if (missing.isNotEmpty() && roots.any { it.scheme=="content" }) {
        val fallback=inventory(ctx,dao,roots,null,true,report=report).first.filter { it.uri in missing }
        val edit=saved.edit()
        fallback.forEach { edit.putString("parent:"+it.uri,it.parentUri) }
        edit.apply()
        rows.addAll(fallback)
    }
    return rows to (targets.size-rows.size)
}

// Batch classification only writes metadata. Reuse the normal preview and confirmation for moves.
internal suspend fun assign(ctx: Context,dao: JucunDao,files: List<FileInfo>,main: String,sub: String,
                            report: suspend (String) -> Unit): String = withContext(Dispatchers.IO) {
    val id = UUID.randomUUID().toString()
    val now = System.currentTimeMillis()
    val job = currentCoroutineContext().job
    val rows = files.mapIndexed { i,f ->
        job.ensureActive()
        require(!f.folder && !isBin(f.uri))
        val uri = Uri.parse(f.uri)
        if (uri.scheme == "file") checkedFile(ctx,uri)
        report("校验 ${i+1}/${files.size} · ${f.name}")
        val hash = checkNotNull(Sha256Utils.calculateSha256(ctx,uri) { job.ensureActive() }) { "无法读取 ${f.name}，未保存分类" }
        f.copy(category = main,subCategory = sub,matchedKeyword = "人工指定",sha256 = hash,
            classificationStatus = if (main == "未分类") "NEEDS_REVIEW" else "CLASSIFIED",
            classificationReason = "用户批量指定").record(id,true)
    }
    job.ensureActive()
    dao.saveScan(ScanSession(id,requireNotNull(files.first().parentUri),now,System.currentTimeMillis(),
        "MANUAL","","","manual"),rows)
    id
}

internal fun followFiles(ctx: Context, changes: Map<String,String>) {
    if (changes.isEmpty()) return
    val prefs = ctx.getSharedPreferences("library_marks",Context.MODE_PRIVATE)
    val stars = prefs.getStringSet("stars",emptySet()).orEmpty().map { changes[it] ?: it }.toSet()
    val recent = runCatching {
        val data = org.json.JSONArray(prefs.getString("recent","[]"))
        List(data.length()) { i -> data.getString(i).let { changes[it] ?: it } }.distinct()
    }.getOrDefault(emptyList())
    val edit=prefs.edit()
    for ((old,new) in changes) {
        if (old!=new) edit.remove("parent:"+old)
        val time=prefs.getLong("opened:"+old,0)
        if (time>0 && old!=new) {
            edit.remove("opened:"+old)
            if (new.isNotBlank()) edit.putLong("opened:"+new,time)
        }
    }
    check(edit.putStringSet("stars",stars - "").putString("recent",org.json.JSONArray(recent.filter { it.isNotEmpty() }).toString()).commit()) { "收藏同步失败" }
}
