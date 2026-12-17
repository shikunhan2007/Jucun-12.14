package com.jucun.core.scanner

internal data class Habit(val id: String, val name: String, val label: Pair<String,String>, val vector: FloatArray? = null) { val tokens by lazy { habitTerms(name) } }
internal data class Suggestion(val label: Pair<String,String>, val count: Int, val phrase: String)

private val words = Regex("[\\p{IsHan}]{2,}|[a-z]{4,}")
private val generic = setOf("新建","文档","文件","副本","资料","报告","附件","扫描","下载","无标题","copy","document","新建文档")

internal fun habitTerms(name: String): Set<String> = buildSet {
    val base = name.substringBeforeLast('.').take(150).lowercase()
    for (match in words.findAll(base)) {
        val word = match.value
        if (word.first() in 'a'..'z') add(word)
        else for (n in 2..minOf(6,word.length)) addAll(word.windowed(n))
    }
    removeAll(generic)
}

internal fun suggestHabit(id: String, name: String, history: List<Habit>, valid: Set<Pair<String,String>>): Suggestion? {
    val unique = history.distinctBy { it.id }
    if (unique.size < 2 || unique.any { it.id == id }) return null
    val terms = habitTerms(name)
    if (terms.isEmpty()) return null
    val votes = mutableMapOf<String,MutableList<Pair<String,String>>>()
    for (entry in unique) {
        if (entry.label !in valid) continue
        for (term in entry.tokens) if (term in terms)
            votes.getOrPut(term) { mutableListOf() }.add(entry.label)
    }
    val matches = votes.mapNotNull { (term,labels) ->
        if (labels.size < 2 || labels.any { it != labels.first() }) null
        else Suggestion(labels.first(),labels.size,term)
    }
    if (matches.map { it.label }.distinct().size != 1) return null
    val best = matches.maxWithOrNull(compareBy<Suggestion> { it.phrase.length }.thenBy { it.count })
    return best?.takeIf { match -> votes.values.all { labels -> labels.all { it == match.label } } }
}
