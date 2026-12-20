package com.jucun.core.classification

import java.security.MessageDigest

data class CustomRule(val name: String, val terms: String, val parent: String = "", val origin: String = "",
    val purpose: String? = null, val examples: String? = null) {
    val words = terms.split(Regex("[,，、;；\n]+")).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
    val main get() = parent.ifEmpty { name }
    val sub get() = if (parent.isEmpty()) "" else name
    val label get() = if (parent.isEmpty()) name else "$parent/$name"
    val usage get() = purpose ?: StandardRules.knowledge[origin]?.definition.orEmpty()
    val titles get() = examples ?: StandardRules.knowledge[origin]?.positiveExamples?.joinToString("\n").orEmpty()
    val description get() = buildString {
        append("$label：${words.joinToString("、")}")
        // Keep the original embedding for rules that have never been customized.
        if (purpose != null && usage.isNotBlank()) append("。用途：" + usage.take(160))
        if (examples != null && titles.isNotBlank()) append("。示例：" + titles.replace('\n','、').take(180))
    }
    fun score(text: String): Float {
        val body = text.lowercase()
        val samples = examples?.lineSequence()?.map { it.trim().lowercase() }?.filter { it.length >= 2 }?.toList().orEmpty()
        return (words + samples + name.lowercase()).distinct().sumOf { if (it in body) it.length.coerceAtMost(8) else 0 }.toFloat()
    }
    fun valid() = name.isNotBlank() && name.length <= 48 && name == name.trim() &&
        !name.startsWith('.') && !name.endsWith('.') && name !in setOf("未分类","待分析","读取失败","矩存回收站","暂不分类") &&
        name.none { it.isISOControl() || it in "\\/:*?\"<>|" || it in '\u202a'..'\u202e' } &&
        purpose.orEmpty().length <= 512 && examples.orEmpty().length <= 1024 && terms.length <= 1024 && terms.none { it == '\u0000' }
}

fun List<CustomRule>.versionFor(mode: ScanMode): String {
    val data = joinToString("") {
        val old = "${it.origin.length}:${it.origin}${it.label.length}:${it.label}${it.terms.length}:${it.terms}"
        if (it.purpose == null && it.examples == null) old else old +
            "|${it.purpose?.length}:${it.purpose.orEmpty()}|${it.examples?.length}:${it.examples.orEmpty()}"
    }
    return "tree2-${mode.version}-" + MessageDigest.getInstance("SHA-256").digest(data.toByteArray())
        .joinToString("") { "%02x".format(it) }
}

internal object StandardRules {
    const val IMAGE_ROOT = "gallery-root"
    const val IMAGE = "gallery-fallback"
    private val legacyImages = mapOf(
        "人物照片" to "自拍，合影，人像，合照",
        "自然风景" to "风景，日落，海景，山水",
        "动物宠物" to "宠物，小猫，小狗，猫咪",
        "美食照片" to "美食，早餐，午餐，晚餐",

        "学习资料" to "课程表，课程名称，实验报告，实验目的，试卷，考试科目，课堂笔记，作业",
        "证件票据" to "发票，身份证，支付成功，交易单号，付款金额，收款方，电子客票",
        "屏幕截图" to "截图，截屏，screenshot，screen shot",
        "其他图片" to ""
    )

    // Keep edited image categories as ordinary, shared categories.
    fun sharedRules(rows: List<CustomRule>): List<CustomRule> {
        val root = rows.firstOrNull { it.origin == IMAGE_ROOT } ?: return rows
        val kept = rows.filterNot {
            val origin = if (it.name == "其他图片") IMAGE else "gallery/" + it.name
            it.parent == root.name && it.origin == origin && legacyImages[it.name] == it.terms
        }
        return if (kept.any { it.parent == root.name } || root.terms.isNotBlank() || root.name !in listOf("图片","图库"))
            kept else kept - root
    }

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
        ?.copy(mainCategory = r.main,subCategory = r.sub,definition = r.usage,
            positiveExamples = r.titles.lines().filter { it.isNotBlank() })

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
