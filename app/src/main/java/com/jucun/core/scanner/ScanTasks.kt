package com.jucun.core.scanner

import android.net.Uri
import com.jucun.core.classification.*
import com.jucun.core.database.*
import com.jucun.core.model.FileInfo
import kotlinx.coroutines.*
import org.json.JSONArray
import java.util.UUID

internal fun ScannedFile.info() = FileInfo(uri,name,uri,parentUri,mimeType,size,lastModified,category,
    subCategory,matchedKeyword,sha256,confidence = confidence,classificationStatus = classificationStatus,
    classificationReason = classificationReason)

internal fun FileInfo.record(id: String, manual: Boolean = false) = ScannedFile(id,uri,name,parentUri,mimeType,
    name.substringAfterLast('.',"").ifBlank { null },size,lastModified,category,subCategory,matchedKeyword,
    confidence,classificationStatus,classificationReason,manual,System.currentTimeMillis(),sha256)

internal val ScanSession.unfinished get() = status in setOf("RUNNING","PAUSED","INTERRUPTED")
internal fun ScanSession.roots(): List<Uri> {
    val data = JSONArray(selectedDomainsSnapshot)
    return List(data.length()) { Uri.parse(data.getString(it)) }
}

internal fun resumeQueue(fresh: List<FileInfo>, previous: Map<String,FileInfo>): List<FileInfo> {
    val done = ArrayList<FileInfo>()
    val todo = ArrayList<FileInfo>()
    for (file in fresh) {
        val old = previous[file.uri]
        if (old != null && old.name == file.name && old.parentUri == file.parentUri &&
            old.size >= 0 && old.size == file.size && old.lastModified > 0 && old.lastModified == file.lastModified &&
            !old.sha256.isNullOrEmpty() && old.classificationStatus !in setOf("PENDING","FAILED")) done.add(old)
        else todo.add(file)
    }
    return done + todo
}

internal suspend fun FileTreeScanner.runTask(
    dao: JucunDao, trees: List<Uri>, rules: List<CustomRule>, mode: ScanMode, prior: ScanSession?,
    stop: () -> Boolean, started: suspend (ScanSession) -> Unit,
    listed: suspend (List<FileInfo>) -> Unit,
    progress: suspend (Int,Int,String,FileInfo?) -> Unit
): List<FileInfo> = withContext(Dispatchers.IO) {
    val version = (rules.versionFor(mode) + "-shared-" + QwenEngine.installed(context))
    val task = ScanSession(prior?.scanId ?: UUID.randomUUID().toString(),trees.first().toString(),
        prior?.startedAt ?: System.currentTimeMillis(),null,"RUNNING",
        JSONArray(trees.map { it.toString() }).toString(),mode.name,version)
    val previous = if (prior != null && prior.classifierVersion == version)
        dao.getFilesByScanId(task.scanId).associate { it.uri to it.info() } else emptyMap()
    dao.insertScanSession(prior?.copy(status = "RUNNING") ?: task)
    var inventoried = false
    val buffer = mutableListOf<ScannedFile>()
    suspend fun flush() {
        if (buffer.isNotEmpty()) {
            dao.insertScannedFiles(buffer.toList())
            buffer.clear()
        }
    }
    var skipped = 0
    var state = "INTERRUPTED"
    try {
        started(task)
        val result = scan(trees,rules,mode,previous,listed = { entries ->
            ensureActive()
            // Preserve completed rows until a complete replacement inventory is ready.
            dao.resetQueue(task,entries.map { it.record(task.scanId,it.matchedKeyword == "人工指定") })
            inventoried = true
            listed(entries)
        }) { i,n,stage,file ->
            skipped = n
            if (file != null) {
                buffer.add(file.record(task.scanId))
                if (buffer.size >= 12 || i < 5) flush()
            } else if (stage.startsWith("Qwen")) flush()
            progress(i,n,stage,file)
        }
        ensureActive()
        state = if (skipped > 0) "PARTIAL" else "COMPLETED"
        result
    } catch (e: CancellationException) {
        state = if (stop()) "CANCELLED" else "PAUSED"
        throw e
    } finally {
        withContext(NonCancellable) {
            flush()
            dao.insertScanSession((if (inventoried) task else prior ?: task).copy(status = state,finishedAt =
                if (state == "PAUSED" || state == "INTERRUPTED") null else System.currentTimeMillis()))
        }
    }
}
