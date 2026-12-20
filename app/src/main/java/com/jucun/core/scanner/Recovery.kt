package com.jucun.core.scanner

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.jucun.core.database.*
import com.jucun.core.model.FileInfo
import com.jucun.core.ui.files.followFiles
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

internal val Ticket.hiddenKey get() = "bin:$id"
internal val Ticket.destination get() = restoreDir.ifEmpty { from }
internal val Ticket.pending get() = !synced || moved.isEmpty() || restoring || purging

// All calls occur under moveLock. Keep the journal until database and preferences agree.
internal class Recovery(private val ctx: Context, val docs: SafDocuments = SafDocuments(ctx)) {
    private val db = JucunDatabase.getDatabase(ctx)
    private val dao = db.jucunDao()
    private val journal = docs.journal

    private suspend fun log(t: Ticket,uri: String,kind: String,text: String) {
        if (dao.cleanupLogged(uri,t.eventTime,kind) == 0) dao.insertCleanupRecord(CleanupRecord(
            fileUri=uri,fileName=t.name,fileSize=t.bytes.coerceAtLeast(0),operationTime=t.eventTime,
            operationType=kind,result=text))
    }

    suspend fun moved(t: Ticket,detail: String? = null) {
        require(t.moved.isNotBlank())
        val dest = if (t.trash) t.hiddenKey else t.moved
        db.withTransaction {
            dao.relocateNamed(t.source,dest,t.to,t.targetName)
            if (t.trash) log(t,t.moved,"TRASH","移入回收站")
            else {
                if (t.retryBatch.isNotEmpty()) dao.resolveRetry(t.retryBatch,t.source)
                dao.resolveRetry(t.batch,t.source)
                if (dao.logged(t.batch,t.source,"MOVE_SUCCESS") == 0)
                    dao.insertArchiveRecord(ArchiveRecord(fileName=t.name,originalUri=t.source,
                        originalParentUri=t.from,targetUri=t.moved,targetParentUri=t.to,operationTime=t.time,
                        operationType="MOVE_SUCCESS",result="已校验",batchId=t.batch,moveDetails=detail))
            }
        }
        followFiles(ctx,mapOf(t.source to dest))
        journal.markSynced(t)
    }

    suspend fun recycle(file: FileInfo,batch: String,keeper: FileInfo? = null,selectedLarge: Boolean = false) {
        check(!isBin(file.uri))
        val stored = dao.latestAt(file.uri)?.takeIf { it.sha256 == file.sha256 }
        val tagged = file.copy(category=stored?.category ?: "未分类",subCategory=stored?.subCategory.orEmpty())
        val ticket = journal.send(tagged,batch,keeper=keeper,explicitTrash=selectedLarge)
        try { moved(ticket) } catch (e: Exception) { error("已移入回收站，等待同步 · "+friendly(e)) }
    }

    private suspend fun restored(t: Ticket,uri: String) {
        val old = if (t.trash) t.hiddenKey else t.moved
        db.withTransaction {
            if (old.isNotBlank()) dao.relocateNamed(old,uri,t.destination,t.name)
            if (t.trash) log(t,uri,"RESTORE","已恢复")
            else if (dao.logged(t.batch,old,"UNDO_SUCCESS") == 0)
                dao.insertArchiveRecord(ArchiveRecord(fileName=t.name,originalUri=old,targetUri=uri,
                    originalParentUri=t.to,targetParentUri=t.destination,operationTime=System.currentTimeMillis(),
                    operationType="UNDO_SUCCESS",result="已恢复",batchId=t.batch))
        }
        if (old.isNotBlank()) followFiles(ctx,mapOf(old to uri))
        journal.finish(t)
    }

    suspend fun restore(t: Ticket,dir: String? = null): String {
        if(!t.trash) check(!isBin(t.from) && !isBin(t.to)) { "请先在回收站恢复对应文件夹" }
        if (dir != null) check(!isBin(dir) && Uri.parse(dir).scheme == Uri.parse(t.to).scheme &&
            Uri.parse(dir).authority == Uri.parse(t.to).authority) { "请选择同一存储服务下的普通目录" }
        val result = journal.restore(t,retain=true,directory=dir)
        restored(journal.current(t),result)
        return result
    }

    private suspend fun cleared(t: Ticket) {
        db.withTransaction {
            dao.forgetLocation(t.hiddenKey)
            log(t,t.moved,"DELETE_SUCCESS","已从回收站永久删除")
        }
        followFiles(ctx,mapOf(t.hiddenKey to ""))
        journal.finish(t)
    }

    suspend fun purge(t: Ticket) {
        journal.purge(t)
        cleared(journal.current(t))
    }

    // Only repair metadata when the actual file can be identified unambiguously.
    suspend fun reconcile(): Int {
        FolderCatalog(ctx).reconcile()
        var unresolved = 0
        for (t in journal.tickets().filter { it.pending }) {
            currentCoroutineContext().ensureActive()
            try {
                when {
                    t.purging -> {
                        docs.checkWrite(t.to)
                        if (docs.find(t.to,t.targetName) == null) cleared(t)
                        else journal.resetPurge(t)
                    }
                    t.restoring -> {
                        docs.checkWrite(t.to)
                        docs.checkWrite(t.destination)
                        val original = docs.find(t.destination,t.name)
                        if (original != null && docs.find(t.to,t.targetName) == null && docs.hash(original) == t.digest)
                            restored(t,original)
                        else unresolved++
                    }
                    else -> {
                        val actual = journal.inspect(t)
                        if (actual.moved.isNotEmpty()) moved(actual) else unresolved++
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { unresolved++ }
        }
        return unresolved
    }
}

internal suspend fun reconcileStorage(ctx: Context) = withContext(Dispatchers.IO) {
    moveLock.withLock { Recovery(ctx).reconcile() }
}
