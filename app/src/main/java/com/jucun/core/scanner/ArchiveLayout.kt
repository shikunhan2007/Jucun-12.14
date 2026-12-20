package com.jucun.core.scanner

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal const val ORGANIZED = "矩存整理"

internal fun autoFolders(category:String, nested:Boolean): List<String> {
    require(validMoveName(category) && category!="未分类") { "分类名无法用作文件夹名，请修改分类" }
    return if (nested) listOf(ORGANIZED,category) else listOf(category)
}

internal fun checkedRoute(parts:List<String>,category:String,fixed:Boolean,home:Boolean):List<String> {
    if (!home) return checkedFolders(parts,category,fixed)
    require(!fixed && parts==autoFolders(category,true)) { "默认整理位置已变化" }
    return parts
}

internal enum class ArchiveLayout(val title: String) {
    CATEGORY("按分类"), MONTH("按年月"), BOTH("分类＋年月");

}

// Create one formatter per preview. Folders are pinned when the user reviews the batch.
internal class ArchivePlanner(private val layout: ArchiveLayout, zone: TimeZone = TimeZone.getDefault()) {
    private val formatter=SimpleDateFormat("yyyy-MM",Locale.ROOT).apply { timeZone=zone }
    fun folders(category: String, modified: Long, fixed: Boolean=false): List<String> {
        if (fixed) return checkedFolders(emptyList(),category,true)
        if (layout == ArchiveLayout.CATEGORY) return checkedFolders(listOf(category),category,false)
        val month=if(modified<=0) "日期未知" else formatter.format(Date(modified))
        val parts=if (layout==ArchiveLayout.BOTH) listOf(category,month) else listOf(month)
        return checkedFolders(parts,category,false)
    }
}
private val monthName=Regex("[0-9]{4,}-(0[1-9]|1[0-2])")

// A retry uses the approved path, even if the device time zone has changed.
internal fun checkedFolders(parts: List<String>, category: String, fixed: Boolean): List<String> {
    require(validMoveName(category) && category!="未分类") { "分类目录名称无效" }
    if (fixed) require(parts.isEmpty()) { "固定目录不能附加路径" }
    else {
        require(parts.size in 1..2 && parts.all(::validMoveName)) { "归档路径无效" }
        require(parts.size == 1 || parts.first()==category) { "分类目录不匹配" }
        val last=parts.last()
        require((parts.size==1 && last==category) || last=="日期未知" ||
            monthName.matches(last)) { "归档月份无效" }
    }
    return parts
}
