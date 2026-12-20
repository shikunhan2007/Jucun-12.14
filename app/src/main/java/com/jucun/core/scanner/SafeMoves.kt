package com.jucun.core.scanner

import com.jucun.core.model.FileInfo
import java.io.File
import java.util.Properties
import java.util.UUID

internal const val BIN = "矩存回收站"

internal interface Documents {
    fun key(uri: String): String
    fun checkWrite(uri: String)
    fun find(parent: String, name: String): String?
    fun hash(uri: String): String
    fun bin(parent: String, id: String): String
    fun move(uri: String, from: String, to: String, targetName: String): String
    fun erase(uri: String,box: String,id: String): Unit = error("此位置不支持永久删除")
    fun staged(uri: String): Boolean = false
    fun rename(uri: String, parent: String, name: String): String = error("该目录不支持重命名")
}

internal data class Ticket(
    val id: String, val batch: String, val trash: Boolean, val name: String,
    val source: String, val from: String, val to: String, val digest: String,
    val time: Long, val moved: String = "", val restoring: Boolean = false,
    val targetName: String = name, val intermediate: String = "",
    val bytes: Long = -1, val category: String = "", val sub: String = "",
    val synced: Boolean = false, val restoreDir: String = "", val purging: Boolean = false,
    val retryBatch: String = "", val eventTime: Long = time
)

/** The intent is durable before the provider is called. Never retry an ambiguous move blindly. */
internal class SafeMoves(private val folder: File, private val docs: Documents,
    private val commit: (File, File) -> Unit) {
    private fun path(t: Ticket) = File(folder, t.id + ".move")

    private fun save(t: Ticket) {
        check(folder.isDirectory || folder.mkdirs()) { "无法创建恢复日志，已停止" }
        val data = Properties().apply {
            setProperty("eventTime",t.eventTime.toString())
            setProperty("bytes",t.bytes.toString())
            setProperty("category",t.category)
            setProperty("sub",t.sub)
            setProperty("synced",t.synced.toString())
            setProperty("restoreDir",t.restoreDir)
            setProperty("purging",t.purging.toString())
            setProperty("retryBatch",t.retryBatch)
            setProperty("id", t.id)
            setProperty("batch", t.batch)
            setProperty("trash", t.trash.toString())
            setProperty("name", t.name)
            setProperty("targetName",t.targetName)
            setProperty("intermediate",t.intermediate)
            setProperty("source", t.source)
            setProperty("from", t.from)
            setProperty("to", t.to)
            setProperty("digest", t.digest)
            setProperty("time", t.time.toString())
            setProperty("moved", t.moved)
            setProperty("restoring", t.restoring.toString())
        }
        val tmp = File(folder, t.id + ".tmp")
        tmp.outputStream().use { data.store(it, null); it.fd.sync() }
        commit(tmp,path(t))
    }

    fun tickets(): List<Ticket> {
        if (!folder.exists()) return emptyList()
        return checkNotNull(folder.listFiles()) { "恢复日志暂不可读" }
            .filter { it.extension == "move" }.map(::readTicket).sortedByDescending { it.time }
    }

    private fun readTicket(f: File): Ticket {
                val p = Properties().apply { f.inputStream().use { load(it) } }
                fun field(k: String) = checkNotNull(p.getProperty(k)) { "恢复记录不完整" }
                check(field("id") == f.nameWithoutExtension)
                return Ticket(field("id"), field("batch"), field("trash").toBoolean(), field("name"),
                    field("source"), field("from"), field("to"), field("digest"),
                    field("time").toLong(), field("moved"), field("restoring").toBoolean(),
                    p.getProperty("targetName",field("name")),p.getProperty("intermediate",""),
                    p.getProperty("bytes","-1").toLong(),p.getProperty("category",""),p.getProperty("sub",""),
                    p.getProperty("synced",(field("moved").isNotEmpty()).toString()).toBoolean(),
                    p.getProperty("restoreDir",""),p.getProperty("purging","false").toBoolean(),p.getProperty("retryBatch",""),
                    p.getProperty("eventTime",field("time")).toLong())
    }

    fun send(file: FileInfo, batch: String, destination: String? = null, keeper: FileInfo? = null, targetName: String = file.name, explicitTrash: Boolean = false, retryBatch: String = ""): Ticket {
        if (targetName != file.name) require(destination != null && validMoveName(targetName)) { "目标名称无效" }
        val parent = requireNotNull(file.parentUri) { "缺少原目录，请重新扫描" }
        val hash = requireNotNull(file.sha256) { "文件未完成校验，请重新扫描" }
        require(hash.matches(Regex("[a-f0-9]{64}"))) { "无效的文件摘要" }
        docs.checkWrite(parent)
        check(docs.find(parent,file.name)?.let(docs::key) == docs.key(file.uri)) { "文件已移动或改名，请重新扫描" }
        if (destination == null && !explicitTrash) {
            requireNotNull(keeper) { "每组至少保留一份" }
            require(docs.key(keeper.uri) != docs.key(file.uri) && keeper.sha256 == hash &&
                docs.find(requireNotNull(keeper.parentUri),keeper.name)?.let(docs::key) == docs.key(keeper.uri) &&
                docs.hash(keeper.uri) == hash) { "保留副本已变化，未移动文件" }
        }
        val id = UUID.randomUUID().toString()
        val to = destination ?: docs.bin(parent,id)
        docs.checkWrite(to)
        check(docs.key(to) != docs.key(parent) && docs.find(to,targetName) == null) { "目标同名或目录相同，未覆盖" }
        check(docs.hash(file.uri) == hash) { "文件内容已变化，请重新扫描" }
        val staging = targetName != file.name && docs.staged(file.uri)
        if (staging) check(docs.find(parent,targetName) == null) { "原目录也有重名文件，请换一个名称" }
        var t = Ticket(id,batch,destination == null,file.name,file.uri,parent,to,hash,System.currentTimeMillis(),
            targetName = targetName,bytes=file.size,category=file.category,sub=file.subCategory,retryBatch=retryBatch)
        save(t)
        val moved = try {
            if (staging) {
                val renamed = docs.rename(file.uri,parent,targetName)
                t = t.copy(intermediate = renamed)
                save(t)
                check(docs.hash(renamed) == hash && docs.find(to,targetName) == null) { "文件或目标已变化" }
            }
            docs.move(if (staging) t.intermediate else file.uri,parent,to,targetName)
        } catch (e: Exception) {
            // Remove an unused intent only when both locations can be checked.
            runCatching {
                if (docs.find(to,targetName) == null) {
                    if (t.intermediate.isNotBlank() && docs.find(parent,file.name) == null &&
                        docs.find(parent,targetName) == t.intermediate && docs.hash(t.intermediate) == hash) {
                        val rollback = docs.rename(t.intermediate,parent,file.name)
                        if (docs.hash(rollback) == hash) path(t).delete()
                    } else if (docs.find(parent,file.name) == file.uri) path(t).delete()
                }
            }
            throw e
        }
        val done = t.copy(moved = moved)
        save(done)
        check(docs.find(to,t.targetName)?.let(docs::key) == docs.key(moved) && docs.hash(moved) == hash) {
            "移动结果待核实，请检查原目录和恢复列表"
        }
        return done
    }

    fun shiftFolder(map:(String)->String) {
        for(t in tickets()) {
            val updated=t.mapLocations(map)
            if(updated!=t) {
                check(t.synced && !t.restoring && !t.purging)
                save(updated)
            }
        }
    }

    fun current(t: Ticket) = readTicket(path(t))

    fun finish(t: Ticket) {
        val saved = readTicket(path(t))
        check(saved.id == t.id && saved.digest == t.digest && (saved.restoring || saved.purging))
        check(path(t).delete()) { "无法清理已完成的操作记录" }
    }

    fun markSynced(t: Ticket) {
        check(readTicket(path(t)) == t)
        save(t.copy(synced = true))
    }

    // Recovery only inspects storage. Never repeat a file operation on startup.
    fun inspect(t: Ticket): Ticket {
        check(readTicket(path(t)) == t)
        if (t.purging || t.restoring || t.synced) return t
        val target = docs.find(t.to,t.targetName)
        if (target == null || docs.find(t.from,t.name) != null ||
            (t.moved.isNotEmpty() && docs.key(target) != docs.key(t.moved)) ||
            docs.hash(target) != t.digest) return t.copy(moved = "")
        return t.copy(moved = target).also { if (it != t) save(it) }
    }

    fun purge(t: Ticket) {
        check(readTicket(path(t)) == t && t.trash && t.synced && !t.restoring && !t.purging && t.moved.isNotBlank()) {
            "仅允许删除已核验的回收站文件"
        }
        docs.checkWrite(t.to)
        val uri = checkNotNull(docs.find(t.to,t.targetName)) { "回收文件已不存在" }
        check(docs.key(uri) == docs.key(t.moved) && docs.hash(uri) == t.digest) { "文件已变化，未删除" }
        save(t.copy(purging = true,eventTime=System.currentTimeMillis()))
        try {
            docs.erase(uri,t.to,t.id)
            check(docs.find(t.to,t.targetName) == null) { "删除未完成" }
        } catch (e: Exception) {
            runCatching { if (docs.find(t.to,t.targetName) == uri) save(t) }
            throw e
        }
    }

    fun resetPurge(t: Ticket) {
        check(readTicket(path(t)) == t && t.purging && t.trash)
        save(t.copy(purging=false))
    }

    fun restore(t: Ticket, retain: Boolean = false, directory: String? = null): String {
        check(!t.purging && (directory == null || t.trash))
        val original = t.restoreDir.ifEmpty { t.from }
        val dir = directory ?: original
        check(!t.restoring || dir == original) { "请先完成原恢复任务" }
        check(docs.key(dir) != docs.key(t.to)) { "不能恢复到回收位置" }
        val intent = t.copy(restoring = true,restoreDir = dir,eventTime=if(t.restoring) t.eventTime else System.currentTimeMillis())
        fun complete(uri: String): String {
            if (retain) save(intent) else check(path(t).delete()) { "已恢复，记录待清理" }
            return uri
        }
        check(path(t).isFile && readTicket(path(t)) == t) { "记录已变化，请刷新" }
        docs.checkWrite(dir)
        docs.checkWrite(t.to)
        val current = docs.find(t.to,t.targetName)
        val existing = docs.find(dir,t.name)
        if (current == null && existing != null && (t.restoring || t.moved.isEmpty()) &&
            docs.hash(existing) == t.digest) {
            return complete(existing)
        }
        check(existing == null) { "原目录已有同名文件，未覆盖。请先移开同名文件" }
        val staged = t.targetName != t.name && docs.staged(t.source)
        if (current == null && staged && (t.restoring || t.moved.isEmpty())) {
            val temp = checkNotNull(docs.find(dir,t.targetName)) { "未找到中断文件，请核对原目录" }
            check((t.intermediate.isEmpty() || docs.key(temp) == docs.key(t.intermediate)) &&
                docs.hash(temp) == t.digest) { "中间文件已变化，未恢复" }
            save(intent)
            val restored = docs.rename(temp,dir,t.name)
            check(docs.hash(restored) == t.digest) { "请核对恢复结果" }
            return complete(restored)
        }
        checkNotNull(current) { "文件已改名或移走，请检查目标目录" }
        check((t.moved.isEmpty() || docs.key(current) == docs.key(t.moved)) &&
            docs.hash(current) == t.digest) { "目标文件已变化，未移动" }
        if (staged) check(docs.find(dir,t.targetName) == null) { "原目录临时名称冲突，未移动" }
        save(intent.copy( intermediate = ""))
        val result = if (staged) {
            val tmp = docs.move(current,t.to,dir,t.targetName)
            save(intent.copy(intermediate = tmp))
            check(docs.hash(tmp) == t.digest && docs.find(dir,t.name) == null) { "原位置已变化" }
            docs.rename(tmp,dir,t.name)
        } else docs.move(current,t.to,dir,t.name)
        check(docs.find(dir,t.name)?.let(docs::key) == docs.key(result) && docs.hash(result) == t.digest) {
            "恢复结果待核实，请检查原目录"
        }
        return complete(result)
    }
}
