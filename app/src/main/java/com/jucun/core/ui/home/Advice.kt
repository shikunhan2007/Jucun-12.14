package com.jucun.core.ui.home

import com.jucun.core.model.FileInfo

internal fun adviceFor(now: FileInfo, old: FileInfo?, time: Long = System.currentTimeMillis()): List<String> = buildList {
    when {
        old == null -> add("新增")
        now.name != old.name || now.size != old.size || now.lastModified != old.lastModified ->
            add("可能有变化")
        old.classificationStatus != "CLASSIFIED" -> add("待确认")
    }
    if (now.size >= 100L * 1024 * 1024) add("大文件")
    if (now.lastModified in 1L..(time - 180L * 86400000)) add("半年未修改")
}

internal data class Review(val name: String, val reasons: List<String>, val key: String,
    val group: String?, val size: Long, val noticeKey: String = key, val parent: String = "", val conflict: String? = null)

internal fun extraBytes(items: List<Review>): Long =
    items.filter { it.group != null }.groupBy { it.group }.values.sumOf { group ->
        val size = group.first().size
        if (size > 0 && group.all { it.size == size }) size * (group.size - 1) else 0L
    }

internal fun reviewKey(file: FileInfo, reasons: List<String>, hash: String?): String {
    val data = listOf(file.uri,file.name,file.size,file.lastModified,reasons,hash).joinToString("\u0000")
    return adviceDigest(data)
}

internal fun adviceDigest(data: String): String = java.security.MessageDigest.getInstance("SHA-256").digest(data.toByteArray())
        .joinToString("") { (256 + (it.toInt() and 255)).toString(16).substring(1) }

internal val adviceTypes = listOf("新增","可能有变化","待确认","长期未使用","重复下载","内容重复","版本冲突","大文件")
internal val intervals = linkedMapOf(1 to "每小时",6 to "每 6 小时",12 to "每 12 小时",24 to "每天",72 to "每 3 天",168 to "每周")

internal fun stale(modified: Long, opened: Long, now: Long): Boolean {
    val last = maxOf(modified,opened)
    return last > 0 && now - last >= 180L * 86400000
}

internal fun downloadPath(key: String): Boolean = key.split('/').any {
    it.equals("Download",true) || it.equals("Downloads",true) || it == "下载"
}

private val suffix = Regex("""(?i)(?:[ _.-]*(?:[（(]\d+[）)]|v\d+(?:\.\d+)*|版本\d+|第\d+版|修订版|最终版|终稿|初稿|副本|final))+$""")
internal fun versionGroup(f: FileInfo): String? {
    val ext=f.name.substringAfterLast('.',"").lowercase()
    if (ext !in setOf("doc","docx","pdf","ppt","pptx","xls","xlsx","txt","md","odt","zip","psd","pages")) return null
    val stem=f.name.substringBeforeLast('.').lowercase().trim()
    val base=stem.replace(suffix,"").trim()
    return if (base.isEmpty()) null else "${f.parentUri}/$base.$ext"
}

internal fun conflicts(files: List<FileInfo>, hashes: Map<String,String>): Map<String,String> {
    val result=mutableMapOf<String,String>()
    files.filter { it.size>0 && versionGroup(it)!=null }.groupBy { versionGroup(it)!! }.forEach { (group,items) ->
        if (items.size<2) return@forEach
        if (items.any { it.size != items.first().size } || items.mapNotNull { hashes[it.uri] }.distinct().size>1)
            items.forEach { result[it.uri]=group }
    }
    return result
}

internal fun suggestions(f: FileInfo, old: FileInfo?, baseline: Boolean, downloaded: Boolean,
    duplicate: Boolean, conflict: Boolean, opened: Long, now: Long, muted: Set<String>): List<String> = buildList {
    if (duplicate) add(if (downloaded) "重复下载" else "内容重复")
    if (conflict) add("版本冲突")
    if (stale(f.lastModified,opened,now)) add("长期未使用")
    addAll(adviceFor(f,old,now).filterNot { it=="半年未修改" || (baseline && it=="新增") })
}.filterNot { it in muted }

internal fun noticeMarker(reviews: List<Review>) =
    adviceDigest(reviews.map { it.key }.sorted().joinToString("|"))
