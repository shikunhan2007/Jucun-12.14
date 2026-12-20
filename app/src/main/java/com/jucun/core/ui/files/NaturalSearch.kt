package com.jucun.core.ui.files

import com.jucun.core.model.FileInfo
import java.util.Calendar
import com.jucun.core.scanner.cosine

private val formats = linkedMapOf(
    "HTML" to "html", "JS" to "javascript|js", "CSS" to "css",
    "PDF" to "pdf", "Word" to "word|docx?", "PPT" to "pptx?|演示文稿|幻灯片",
    "Excel" to "excel|xlsx?|电子表格", "TXT" to "txt|纯文本", "图片" to "图片|照片|相片",
    "视频" to "视频", "音频" to "音频|音乐", "压缩包" to "压缩包", "文档" to "文档"
).mapValues { Regex("(?<![a-z])(?:${it.value})(?![a-z])", RegexOption.IGNORE_CASE) }

private val aliases = listOf(
    listOf("高等数学","高数"),listOf("大学英语四级","英语四级","四级","cet4"),
    listOf("计算机程序设计","编程"),listOf("线性代数","线代"),
    listOf("人工智能","ai"),listOf("课程资料","课件","讲义"),
    listOf("电子保单","保单","保险单"),listOf("软件创新大赛","软创"),
    listOf("实验报告","实验记录"),listOf("项目计划书","计划书")
)

private val timeWords = Regex("上个月|这个月|本月|上月|今天|昨天|前天|上周|本周|这周|今年|去年|(?:最近|近)(?:一周|一个月|七天|三天|[0-9]{1,3}天)")
private val filler = Regex("请帮我|帮我|麻烦|请问|给我|我之前|我做过|我做的|帮忙|找一下|找一找|找出来|找出|查找|搜索|搜一下|查询|列出|显示|我想找|我要找|找|所有|全部|之前|有关|关于|相关|参加过|参加|做过|做了|做的|下载目录|下载过|下载|保存过|修改过|修改|保存|文件|的|和|与|[，。！？、,.?!：:]+")
private fun normalizeSearch(s: String) = s.lowercase().replace(spaces,"")
private val spaces = Regex("[\\s._-]+")
internal fun FileInfo.searchExt() = name.substringAfterLast('.', "").substringBefore(" (").lowercase()

internal data class LocalQuery(
    val period: String, val start: Long, val end: Long, val format: String,
    val terms: List<String>, val downloads: Boolean
) {
    val topics = terms.map { word -> aliases.firstOrNull { word in it } ?: listOf(word) }
    val summary = listOfNotNull(period.takeIf { it.isNotBlank() }?.let { "${it}修改" },
        format.ifBlank { null }, if (downloads) "下载目录" else null,
        terms.joinToString(" + ").ifBlank { null }).joinToString(" · ")

    fun accepts(f: FileInfo): Boolean {
        if (f.folder || (period.isNotEmpty() && (f.lastModified <= 0 || f.lastModified !in start until end))) return false
        if (downloads && !downloadPath.containsMatchIn(f.parentUri.orEmpty())) return false
        val ext = f.searchExt()
        return when (format) {
            "" -> true
            "PDF" -> ext == "pdf" || f.mimeType == "application/pdf"
            "Word" -> ext == "doc" || ext == "docx"
            "PPT" -> ext == "ppt" || ext == "pptx"
            "Excel" -> ext == "xls" || ext == "xlsx"
            "TXT" -> ext == "txt"
            else -> f.kind() == format
        }
    }

    fun matches(text: String): Boolean {
        val normalized = normalizeSearch(text)
        return topics.all { variants ->
            variants.any { if (it == "ai") aiToken.containsMatchIn(text) else normalized.contains(it) }
        }
    }

    fun metadata(f: FileInfo): LocalHit? = when {
        topics.isEmpty() -> LocalHit(1.0,"符合筛选条件")
        matches(f.name) -> LocalHit(4.0,"文件名匹配")
        matches(f.label) -> LocalHit(3.0,"分类匹配")
        matches(f.name + " / " + f.label) -> LocalHit(2.5,"文件名与分类匹配")
        else -> null
    }
}

internal data class LocalHit(val score: Double, val why: String)
private val aiToken = Regex("(?<![a-z])ai(?![a-z])", RegexOption.IGNORE_CASE)
private val downloadPath = Regex("(^|/|:|%2f|%3a)(downloads?|下载)(/|%2f|$)",RegexOption.IGNORE_CASE)

internal fun parseSearch(input: String, now: Calendar = Calendar.getInstance()): LocalQuery {
    var text = input.trim().take(200)
    val period = timeWords.find(text)?.value.orEmpty()
    val from = (now.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY,0); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0)
    }
    var unit = Calendar.DATE
    var amount = 1
    when (period) {
        "昨天" -> from.add(unit,-1)
        "前天" -> from.add(unit,-2)
        "上周","本周","这周" -> {
            from.add(unit,-((from.get(Calendar.DAY_OF_WEEK)+5)%7) - if (period=="上周") 7 else 0)
            amount = 7
        }
        "上个月","上月","这个月","本月" -> {
            unit = Calendar.MONTH
            from.set(Calendar.DAY_OF_MONTH,1)
            if (period.startsWith("上")) from.add(unit,-1)
        }
        "今年","去年" -> {
            unit = Calendar.YEAR
            from.set(Calendar.DAY_OF_YEAR,1)
            if (period == "去年") from.add(unit,-1)
        }
        else -> if (period.startsWith("近") || period.startsWith("最近")) {
            amount = when {
                period.endsWith("一个月") -> 30
                period.endsWith("三天") -> 3
                else -> period.filter(Char::isDigit).toIntOrNull()?.coerceAtLeast(1) ?: 7
            }
            from.add(unit,1-amount)
        }
    }
    if (period.isNotEmpty()) text = text.replace(period," ")
    val downloads = "下载" in text
    val format = formats.entries.firstOrNull { it.value.containsMatchIn(text) }?.key.orEmpty()
    formats[format]?.let { text = text.replace(it," ") }
    val words = text.replace(filler," ").replace("文档"," ").trim().split(Regex("\\s+"))
        .flatMap { word ->
            val suffix = listOf("实验报告","课程资料","计划书","考试资料","课件").firstOrNull { word.endsWith(it) && word.length >= it.length + 2 }
            if (suffix == null) listOf(word) else listOf(word.removeSuffix(suffix),suffix)
        }.map(::normalizeSearch).filter { it.isNotBlank() }.distinct()
    val start = from.timeInMillis
    from.add(unit,amount)
    return LocalQuery(period,start,from.timeInMillis,format,words,downloads)
}

internal fun semanticHit(query: FloatArray?, document: FloatArray?): LocalHit? {
    if (query == null || document == null) return null
    val similarity = cosine(query,document) ?: return null
    return if (similarity >= 0.68) LocalHit(1.0 + similarity,"正文意思相近") else null
}

internal fun refineTerms(terms: List<String>, answer: String): List<String>? {
    val original = terms.joinToString("")
    val proposed = answer.trim().split(Regex("\\s+")).map(::normalizeSearch).filter { it.isNotEmpty() }.distinct()
    return proposed.takeIf { it.size in 1..5 && it.all { word -> word.length >= 2 && word in original } && it != terms }
}
