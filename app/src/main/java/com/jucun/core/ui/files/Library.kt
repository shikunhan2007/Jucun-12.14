package com.jucun.core.ui.files

import com.jucun.core.model.FileInfo
import com.jucun.core.database.ScannedFile

internal const val DIRECTORY = "vnd.android.document/directory"
internal val FileInfo.folder get() = mimeType == DIRECTORY
internal val FileInfo.label get() = if (subCategory.isBlank() || subCategory == "未分类") category else "$category/$subCategory"

internal fun FileInfo.withIndex(row: ScannedFile?): FileInfo {
    if (row == null || row.lastModified != lastModified || row.size != size || row.name != name)
        return copy(category = "未分类",subCategory = "")
    return copy(category = row.category,subCategory = row.subCategory)
}

internal fun FileInfo.kind(): String {
    val type = mimeType.orEmpty()
    val ext = name.substringAfterLast('.',"").lowercase()
    return when {
        folder -> "目录"
        searchExt() in com.jucun.core.extraction.WebText.extensions -> searchExt().uppercase()
        type.startsWith("image/") || ext in listOf("jpg","jpeg","png","heic","webp","gif","bmp") -> "图片"
        type.startsWith("video/") || ext in listOf("mp4","mkv","mov","avi") -> "视频"
        type.startsWith("audio/") || ext in listOf("mp3","wav","m4a","flac") -> "音频"
        ext in listOf("zip","rar","7z","tar","gz") -> "压缩包"
        type.startsWith("text/") || ext in listOf("pdf","doc","docx","odt","xls","xlsx","ppt","pptx","txt","md","csv") -> "文档"
        else -> "其他"
    }
}

internal fun filterLibrary(files: List<FileInfo>, query: String, type: String, category: String,
                           order: String, descending: Boolean): List<FileInfo> {
    val comparator = when (order) {
        "大小" -> compareBy<FileInfo> { it.size }
        "日期" -> compareBy { it.lastModified }
        else -> compareBy { it.name.lowercase() }
    }
    return files.filter {
        it.name.contains(query.trim(),true) && (type.isBlank() || it.kind() == type) &&
            (category.isBlank() || it.category == category || it.label == category)
    }.sortedWith(compareBy<FileInfo> { !it.folder }
        .then(if (descending) comparator.reversed() else comparator).thenBy { it.name }.thenBy { it.uri })
}

internal fun browserListKey(parent: String?,tab: String,query: String,type: String,category: String,
    order: String,desc: Boolean,smart: Boolean): String =
    listOf(parent.orEmpty(),tab,query.trim(),type,category,order,desc,smart).joinToString("\u0000")

internal class BrowsePositions {
    private val saved=linkedMapOf<String,Pair<Int,Int>>()
    fun save(key: String,index: Int,offset: Int) {
        saved.remove(key)
        saved[key]=index to offset
        if(saved.size>40) saved.remove(saved.keys.first())
    }
    fun read(key: String,count: Int): Pair<Int,Int> {
        val (index,offset)=saved[key] ?: return 0 to 0
        return if (index<=count) index to offset else count to 0
    }
}
