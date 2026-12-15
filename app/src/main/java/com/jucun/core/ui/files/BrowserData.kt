package com.jucun.core.ui.files

import android.content.Context
import android.net.Uri
import com.jucun.core.database.*
import com.jucun.core.model.FileInfo
import com.jucun.core.scanner.*
import com.jucun.core.util.Sha256Utils
import kotlinx.coroutines.*
import java.util.UUID

internal suspend fun inventory(ctx: Context, dao: JucunDao, roots: List<Uri>, parent: String?,
                               global: Boolean, report: suspend (String) -> Unit): Pair<List<FileInfo>,Int> {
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
    val index = dao.latestIndex().associateBy { identity(it.uri) }
    return list.map { f -> job.ensureActive(); f.withIndex(index[identity(f.uri)]) } to skipped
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
    prefs.edit().putStringSet("stars",stars).putString("recent",org.json.JSONArray(recent).toString()).apply()
}
