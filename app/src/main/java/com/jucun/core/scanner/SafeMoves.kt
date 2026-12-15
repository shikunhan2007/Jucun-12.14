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
    fun move(uri: String, from: String, to: String): String
}

internal data class Ticket(
    val id: String, val batch: String, val trash: Boolean, val name: String,
    val source: String, val from: String, val to: String, val digest: String,
    val time: Long, val moved: String = "", val restoring: Boolean = false
)

/** The intent is durable before the provider is called. Never retry an ambiguous move blindly. */
internal class SafeMoves(private val folder: File, private val docs: Documents,
    private val commit: (File, File) -> Unit) {
    private fun path(t: Ticket) = File(folder, t.id + ".move")

    private fun save(t: Ticket) {
        check(folder.isDirectory || folder.mkdirs()) { "无法创建恢复日志，已停止" }
        val data = Properties().apply {
            setProperty("id", t.id)
            setProperty("batch", t.batch)
            setProperty("trash", t.trash.toString())
            setProperty("name", t.name)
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
            .filter { it.extension == "move" }.map { f ->
                val p = Properties().apply { f.inputStream().use { load(it) } }
                fun field(k: String) = checkNotNull(p.getProperty(k)) { "恢复记录不完整" }
                check(field("id") == f.nameWithoutExtension)
                Ticket(field("id"), field("batch"), field("trash").toBoolean(), field("name"),
                    field("source"), field("from"), field("to"), field("digest"),
                    field("time").toLong(), field("moved"), field("restoring").toBoolean())
            }.sortedByDescending { it.time }
    }

    fun send(file: FileInfo, batch: String, destination: String? = null, keeper: FileInfo? = null): Ticket {
        val parent = requireNotNull(file.parentUri) { "缺少原目录，请重新扫描" }
        val hash = requireNotNull(file.sha256) { "文件未完成校验，请重新扫描" }
        require(hash.matches(Regex("[a-f0-9]{64}"))) { "无效的文件摘要" }
        docs.checkWrite(parent)
        check(docs.find(parent,file.name)?.let(docs::key) == docs.key(file.uri)) { "文件已移动或改名，请重新扫描" }
        if (destination == null) {
            requireNotNull(keeper) { "每组至少保留一份" }
            require(docs.key(keeper.uri) != docs.key(file.uri) && keeper.sha256 == hash &&
                docs.find(requireNotNull(keeper.parentUri),keeper.name)?.let(docs::key) == docs.key(keeper.uri) &&
                docs.hash(keeper.uri) == hash) { "保留副本已变化，未移动文件" }
        }
        val id = UUID.randomUUID().toString()
        val to = destination ?: docs.bin(parent,id)
        docs.checkWrite(to)
        check(docs.key(to) != docs.key(parent) && docs.find(to,file.name) == null) { "目标同名或目录相同，未覆盖" }
        check(docs.hash(file.uri) == hash) { "文件内容已变化，请重新扫描" }
        val t = Ticket(id,batch,destination == null,file.name,file.uri,parent,to,hash,System.currentTimeMillis())
        save(t)
        val moved = try {
            docs.move(file.uri,parent,to)
        } catch (e: Exception) {
            // Remove an unused intent only when both locations can be checked.
            runCatching {
                if (docs.find(parent,file.name) == file.uri && docs.find(to,file.name) == null) path(t).delete()
            }
            throw e
        }
        val done = t.copy(moved = moved)
        save(done)
        check(docs.find(to,t.name)?.let(docs::key) == docs.key(moved) && docs.hash(moved) == hash) {
            "移动结果待核实，请检查原目录和恢复列表"
        }
        return done
    }

    fun restore(t: Ticket): String {
        check(t in tickets()) { "记录已变化，请刷新" }
        docs.checkWrite(t.from)
        docs.checkWrite(t.to)
        val current = docs.find(t.to,t.name)
        val existing = docs.find(t.from,t.name)
        if (current == null && existing != null && (t.restoring || t.moved.isEmpty()) &&
            docs.hash(existing) == t.digest) {
            check(path(t).delete()) { "文件已在原处，恢复记录待清理" }
            return existing
        }
        check(existing == null) { "原目录已有同名文件，未覆盖。请先移开同名文件" }
        checkNotNull(current) { "文件已改名或移走，请检查目标目录" }
        check((t.moved.isEmpty() || docs.key(current) == docs.key(t.moved)) &&
            docs.hash(current) == t.digest) { "目标文件已变化，未移动" }
        save(t.copy(restoring = true))
        val result = docs.move(current,t.to,t.from)
        check(docs.find(t.from,t.name)?.let(docs::key) == docs.key(result) && docs.hash(result) == t.digest) {
            "恢复结果待核实，请检查原目录"
        }
        check(path(t).delete()) { "已恢复，记录待刷新" }
        return result
    }
}
