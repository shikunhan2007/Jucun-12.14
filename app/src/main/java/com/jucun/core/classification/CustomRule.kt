package com.jucun.core.classification

import java.security.MessageDigest

data class CustomRule(val name: String, val terms: String, val parent: String = "", val origin: String = "") {
    val words = terms.split(Regex("[,，、;；\n]+")).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
    val main get() = parent.ifEmpty { name }
    val sub get() = if (parent.isEmpty()) "" else name
    val label get() = if (parent.isEmpty()) name else "$parent/$name"
    val description get() = "$label：${words.joinToString("、")}"
    fun score(text: String): Float {
        val body = text.lowercase()
        return (words + name.lowercase()).distinct().sumOf { if (it in body) it.length.coerceAtMost(8) else 0 }.toFloat()
    }
    fun valid() = name.isNotBlank() && name.length <= 48 && name == name.trim() &&
        !name.startsWith('.') && !name.endsWith('.') && name !in setOf("未分类","待分析","读取失败","矩存回收站","暂不分类") &&
        name.none { it.isISOControl() || it in "\\/:*?\"<>|" || it in '\u202a'..'\u202e' } &&
        terms.length <= 1024 && terms.none { it == '\u0000' }
}

fun List<CustomRule>.versionFor(mode: ScanMode): String {
    val data = joinToString("") { "${it.origin.length}:${it.origin}${it.label.length}:${it.label}${it.terms.length}:${it.terms}" }
    return "tree2-${mode.version}-" + MessageDigest.getInstance("SHA-256").digest(data.toByteArray())
        .joinToString("") { "%02x".format(it) }
}

internal object StandardRules {
    val knowledge = CategoryKnowledgeBase.knowledge.associateBy { "${it.mainCategory}/${it.subCategory}" }
    private fun terms(k: CategoryKnowledge) = k.keywords.distinct().joinToString("，")
    val defaults = CategoryTree.categories.flatMap { main ->
        listOf(CustomRule(main.name,"",origin = main.name)) + main.subCategories.map { sub ->
            val key = "${main.name}/${sub.name}"
            CustomRule(sub.name,terms(knowledge.getValue(key)),main.name,key)
        }
    }

    // Old releases stored only top-level user rules. Merge once, never on each edit.
    fun migrate(old: List<CustomRule>): List<CustomRule> {
        val result = defaults.toMutableList()
        for (r in old.filter { it.valid() }) {
            val i = result.indexOfFirst { it.label.equals(r.label,true) }
            if (i < 0) result.add(r) else result[i] = result[i].copy(terms = r.terms)
        }
        return result
    }

    fun original(r: CustomRule) = knowledge[r.origin]?.takeIf { terms(it) == r.terms }
        ?.copy(mainCategory = r.main,subCategory = r.sub)

    fun valid(rows: List<CustomRule>): Boolean {
        val roots = rows.filter { it.parent.isEmpty() }.map { it.name }.toSet()
        return roots.isNotEmpty() && rows.all { it.valid() && (it.parent.isEmpty() || it.parent in roots) } &&
            rows.map { it.label.lowercase() }.distinct().size == rows.size
    }

    fun update(rows: List<CustomRule>, index: Int, rule: CustomRule?): List<CustomRule> {
        val old = rows.getOrNull(index) ?: return rows + requireNotNull(rule)
        return rows.mapIndexedNotNull { i,r ->
            when {
                i == index -> rule
                old.parent.isEmpty() && r.parent == old.name -> rule?.let { r.copy(parent = it.name) }
                else -> r
            }
        }
    }
}
