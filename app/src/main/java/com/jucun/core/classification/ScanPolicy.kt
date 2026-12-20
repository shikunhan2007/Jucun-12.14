package com.jucun.core.classification

enum class ScanMode(val title: String, val description: String) {
    FAST("快速", "只看文件名，适合快速整理大批文件。"),
    SMART("智能", "先看文件名，分不清时再读正文或图片里的字。"),
    DEEP("深度", "用手机上的千问模型细读难分的文档，耗时更长。");

    val version get() = "cascade-v1-${name}"
}

internal object ScanPolicy {
    fun excerpt(text: String): String {
        if (text.length <= 640) return text
        val anchor = listOf("摘要", "Abstract", "研究目的", "项目简介", "内容提要", "实验目的", "主要内容")
            .map { text.indexOf(it, startIndex = 230, ignoreCase = true) }
            .filter { it >= 0 }.minOrNull() ?: (text.length / 2 - 90)
        fun slice(start: Int, count: Int): String {
            val left = if (text[start].isLowSurrogate()) start+1 else start
            val end = minOf(text.length,start+count)
            return text.substring(left, if (text[end-1].isHighSurrogate()) end-1 else end)
        }
        return listOf(slice(0,300),slice(anchor.coerceIn(300,text.length-330),180),
            slice(text.length-150,150)).joinToString("\n")
    }

    fun conflicts(opening: String, label: String): Boolean {
        val title = opening.take(140).filterNot { it.isWhitespace() }
        val grade = Regex("(成绩报告单|成绩证明|考试成绩单|成绩排名证明)").containsMatchIn(title)
        return grade && label != "学业/成绩证明"
    }

    fun clear(scores: Map<String,Float>, threshold: Float, gap: Float): String? {
        val top = scores.entries.sortedByDescending { it.value }
        val first = top.firstOrNull() ?: return null
        return first.key.takeIf { first.value >= threshold && first.value - (top.getOrNull(1)?.value ?: 0f) >= gap }
    }

    fun shortlist(semantic: Map<String,Float>, rules: Map<String,Float>, name: String?): Set<String> {
        val byMeaning = semantic.entries.sortedByDescending { it.value }.map { it.key }
        val byRule = rules.entries.filter { it.value >= 2f }.sortedByDescending { it.value }.map { it.key }
        return (byMeaning.take(3) + byRule.take(1) + listOfNotNull(name) + byMeaning + byRule)
            .distinct().take(5).toCollection(linkedSetOf())
    }
}
