package com.jucun.core.scanner

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.jucun.core.database.*
import com.jucun.core.model.FileInfo
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal fun validMoveName(s: String) = s.isNotBlank() && s == s.trim() && !s.endsWith('.') &&
    s.toByteArray().size <= 255 && !s.equals(BIN,true) &&
    s.none { it.isISOControl() || it in "\\/:*?\"<>|" || it in '\u202a'..'\u202e' }

internal fun freeName(name: String, taken: (String) -> Boolean): String {
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    val suffix = name.substring(dot)
    var stem = name.take(dot)
    for (i in 1..10000) {
        val tail = " ($i)$suffix"
        while (stem.isNotEmpty() && (stem + tail).toByteArray().size > 255) stem = stem.dropLast(1)
        check(stem.isNotEmpty()) { "名称过长，请手动改名" }
        if (!taken(stem + tail)) return stem + tail
    }
    error("重名文件过多，请手动改名")
}

internal data class MoveRequest(val file: FileInfo,val root: String,val fixed: Boolean,
    val output: String = file.name, val retryBatch: String = "",
    val folders: List<String> = if (fixed) emptyList() else listOf(file.category),
    val home: Boolean = false) {
    val target get() = displayPath(Uri.parse(root)).trimEnd('/') +
        "/" + (folders + output).joinToString("/")
    fun json() = JSONObject().put("home",home).put("root",root).put("fixed",fixed).put("output",output)
        .put("folders",org.json.JSONArray(folders)).put("category",file.category).put("hash",file.sha256).put("sub",file.subCategory).toString()
}

internal fun ArchiveRecord.request(): MoveRequest? = runCatching {
    val d = JSONObject(requireNotNull(moveDetails))
    val fixed = d.getBoolean("fixed")
    val category = d.getString("category")
    val parts = if(d.has("folders")) d.getJSONArray("folders").let { a -> List(a.length()) { a.getString(it) } }
        else if(fixed) emptyList() else listOf(category)
    MoveRequest(FileInfo(originalUri,fileName,originalUri,originalParentUri,null,0,0,d.getString("category"),
        d.optString("sub"),sha256 = d.optString("hash"),classificationStatus = "CLASSIFIED"),
        d.getString("root"),fixed,d.getString("output"),batchId.orEmpty(),checkedRoute(parts,category,fixed,d.optBoolean("home")),d.optBoolean("home"))
}.getOrNull()

internal data class MoveBatch(val id: String,val records: List<ArchiveRecord>,val tickets: List<Ticket>) {
    val failed = records.filter { it.operationType == "MOVE_FAILED" }
    val success = records.count { it.operationType == "MOVE_SUCCESS" }
    val stopped = records.count { it.operationType == "STOPPED" }
    val time = records.minOfOrNull { it.operationTime } ?: tickets.maxOfOrNull { it.time } ?: 0L
}

internal suspend fun batches(ctx: Context): List<MoveBatch> = withContext(Dispatchers.IO) {
    reconcileStorage(ctx)
    val rows = JucunDatabase.getDatabase(ctx).jucunDao().getAllArchiveRecords()
    val tickets = moveLock.withLock { SafDocuments(ctx).journal.tickets().filterNot { it.trash } }
    val legacy = tickets.associateBy { it.moved }
    val logs = rows.groupBy { it.batchId ?: legacy[it.targetUri]?.batch ?: "旧记录" }
    val undo = tickets.groupBy { it.batch }
    (logs.keys + undo.keys).map { MoveBatch(it,logs[it].orEmpty(),undo[it].orEmpty()) }
        .sortedByDescending { it.time }
}

internal suspend fun <T,R> runItems(items: List<T>, stop: AtomicBoolean, progress: suspend (Int,T) -> Unit,
    action: suspend (T) -> R): List<Result<R>> {
    val results = mutableListOf<Result<R>>()
    for (item in items) {
        currentCoroutineContext().ensureActive()
        if (stop.get()) break
        progress(results.size,item)
        results.add(try { Result.success(action(item)) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) })
    }
    return results
}

internal class MoveService(private val ctx: Context) {
    private val docs = SafDocuments(ctx)
    private val dao = JucunDatabase.getDatabase(ctx).jucunDao()

    private val catalog=FolderCatalog(ctx)
    private fun target(r: MoveRequest): String {
        val u = Uri.parse(r.root)
        val src = Uri.parse(r.file.uri)
        check(src.scheme == u.scheme && src.authority == u.authority) { "仅支持同一存储服务内移动" }
        val root = requireNotNull(docRoot(ctx,u)) { "目标目录已失效" }
        check(!isBin(root.uri.toString()) && root.isDirectory && root.canWrite()) { "目标目录不存在或不可写" }
        docs.checkWrite(root.uri.toString())
        val parts = checkedRoute(r.folders,r.file.category,r.fixed,r.home)
        if (u.scheme == "file") {
            val base = checkedFile(ctx,u)
            val from = checkedFile(ctx,src)
            check(from.isFile) { "原文件已移动或不存在" }
            check(android.system.Os.stat(from.path).st_dev == android.system.Os.stat(base.path).st_dev) { "暂不支持跨存储卷移动" }
            var path = base
            for(name in parts) {
                path=checkedFile(ctx,Uri.fromFile(java.io.File(path,name)))
                // Only a successful exclusive mkdir confers management rights.
                if (!path.exists()) {
                    check(path.mkdir()) { "未能新建「$name」，请检查写权限或重名" }
                    catalog.remember(Uri.fromFile(path).toString(),true)
                }
                check(path.isDirectory && path.canWrite()) { "「$name」不是可写的文件夹" }
            }
            return Uri.fromFile(path).toString().also { catalog.remember(it,false) }
        }
        var dir = root
        for (name in parts) {
            dir = ArchiveManager(listOf(name)).createCategoryFolders(dir) { made ->
                catalog.remember(made.uri.toString(),true)
            }.getValue(name)
        }
        catalog.remember(dir.uri.toString(),false)
        return dir.uri.toString()
    }

    suspend fun suggest(requests: List<MoveRequest>): List<MoveRequest> = withContext(Dispatchers.IO) {
        val reserved = mutableMapOf<String,MutableSet<String>>()
        requests.map { r ->
            currentCoroutineContext().ensureActive()
            runCatching {
                val root = requireNotNull(docRoot(ctx,Uri.parse(r.root)))
                val dest = checkedRoute(r.folders,r.file.category,r.fixed,r.home)
                    .fold<String,androidx.documentfile.provider.DocumentFile?>(root) { dir, part -> dir?.findFile(part) }
                val used = reserved.getOrPut(r.target.substringBeforeLast('/').lowercase()) { mutableSetOf() }
                fun taken(name: String) = name.lowercase() in used ||
                    (dest != null && docs.find(dest.uri.toString(),name) != null) ||
                    (name != r.file.name && docs.staged(r.file.uri) && docs.find(requireNotNull(r.file.parentUri),name) != null)
                val out = if (taken(r.output)) freeName(r.file.name,::taken) else r.output
                used.add(out.lowercase())
                r.copy(output = out)
            }.getOrDefault(r)
        }
    }

    suspend fun execute(requests: List<MoveRequest>,stop: AtomicBoolean,progress: suspend (Int,String)->Unit): MoveBatch =
        withContext(Dispatchers.IO) {
            val batch = UUID.randomUUID().toString()
            val rows = mutableListOf<ArchiveRecord>()
            val moved = mutableListOf<Ticket>()
            val logErrors = mutableListOf<String>()
            suspend fun record(r: MoveRequest,t: Ticket?,kind: String,msg: String) {
                val row = ArchiveRecord(fileName=r.file.name, originalUri=r.file.uri, originalParentUri=r.file.parentUri,
                    targetUri=t?.moved,targetParentUri=t?.to,operationTime=System.currentTimeMillis(),
                    operationType=kind,result=msg,batchId=batch,moveDetails=r.json())
                if (kind == "MOVE_SUCCESS") { rows.add(row); return }
                try {
                    val saved = JucunDatabase.getDatabase(ctx).withTransaction {
                        val retry = r.retryBatch.isNotBlank()
                        if (retry && dao.retryable(r.retryBatch,r.file.uri) == 0)
                            row.copy(operationType="WARNING", result="旧任务已处理，请刷新历史",moveDetails=null)
                        else {
                            if (retry) dao.resolveRetry(r.retryBatch,r.file.uri)
                            row.also { dao.insertArchiveRecord(it) }
                        }
                    }
                    rows.add(saved)
                } catch (e: Exception) { rows.add(row); logErrors.add(r.file.name) }
            }
            moveLock.withLock {
                Recovery(ctx,docs).reconcile()
                val unresolved = docs.journal.tickets().filter { it.pending }.map { it.source }.toSet()
                val finished = runItems(requests,stop,{ i,r -> progress(i,r.file.name) }) { r ->
                    withContext(NonCancellable) {
                        val file = r.file
                        val t = try {
                            if (r.retryBatch.isNotBlank()) check(dao.retryable(r.retryBatch,file.uri) > 0) { "该项已处理，请刷新历史" }
                            check(file.uri !in unresolved) { "存在未核实的操作，请先查看整理历史" }
                            docs.checkWrite(requireNotNull(file.parentUri))
                            docs.journal.send(file,batch,target(r),targetName=r.output,retryBatch=r.retryBatch)
                        } catch (e: Exception) {
                            record(r,null,"MOVE_FAILED",friendly(e))
                            return@withContext
                        }
                        moved.add(t)
                        val note = runCatching {
                            Recovery(ctx,docs).moved(t,r.json())
                        }.exceptionOrNull()
                        record(r,t,"MOVE_SUCCESS",if (note == null) "已校验" else "文件已移动，请刷新索引")
                    }
                }
                finished.forEachIndexed { index,result ->
                    result.exceptionOrNull()?.let { error ->
                        record(requests[index],null,"MOVE_FAILED","结果待核实 · "+friendly(error))
                    }
                }
                for (r in requests.drop(finished.size)) record(r,null,"STOPPED","用户停止，未执行")
            }
            val tickets = runCatching { docs.journal.tickets().filter { it.batch == batch } }.getOrDefault(moved)
            if (logErrors.isNotEmpty()) rows.add(ArchiveRecord(fileName="记录",originalUri="",targetUri=null,
                originalParentUri=null,targetParentUri=null,operationTime=System.currentTimeMillis(),
                operationType="WARNING",result="有 ${logErrors.size} 条历史写入失败，请核对恢复记录",batchId=batch))
            MoveBatch(batch,rows,tickets)
        }

    suspend fun undo(batch: MoveBatch,stop: AtomicBoolean,progress: suspend (Int,String)->Unit): Pair<List<Ticket>,List<String>> =
        withContext(Dispatchers.IO) {
            val done = mutableListOf<Ticket>()
            val errors = mutableListOf<String>()
            moveLock.withLock {
                catalog.reconcile()
                runItems(batch.tickets,stop,{ i,t -> progress(i,t.name) }) { t ->
                    withContext(NonCancellable) {
                        try {
                            check(!t.trash && t.batch == batch.id)
                            Recovery(ctx,docs).restore(t)
                            done.add(t)
                        } catch (e: Exception) { errors.add("${t.name} · ${friendly(e)}") }
                    }
                }
            }
            done to errors
        }
}
