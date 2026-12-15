package com.jucun.core.classification

import android.content.Context
import com.jucun.core.database.UserProfile
import java.util.Locale

/**
 * 本地知识库分类器（不调用 BGE、不联网）。
 * 分类顺序：正文标题中的明确类型 > 正文关键词证据 > 文件名兜底。
 * 注意：当前阶段是知识库/关键词分类，不冒称为本地大语言模型推理。
 */
data class ClassificationDiagnosis(
    val fileName: String,
    val ruleCategory: String,
    val bgeScores: Map<String, Float>,
    val finalCategory: String,
    val bgeAvailable: Boolean,
    val fileNameScores: Map<String, Float> = emptyMap(),
    val contentScores: Map<String, Float> = emptyMap(),
    val fusedScores: Map<String, Float> = emptyMap(),
    val finalSubCategory: String = "未细分",
    val subCategoryScores: Map<String, Float> = emptyMap(),
    val classificationReason: String = ""
)

class SmartFileClassifier(@Suppress("UNUSED_PARAMETER") context: Context?, private val active: List<CategoryKnowledge> = CategoryKnowledgeBase.knowledge) : AutoCloseable {

    companion object {
        private const val BODY_MIN_SCORE = 2.0f
        private const val MIN_WIN_MARGIN = 0.35f
        private const val TITLE_WINDOW = 1600
    }

    private data class ScoredCategory(
        val knowledge: CategoryKnowledge,
        val score: Float,
        val reason: String
    )

    fun diagnose(
        fileName: String,
        profile: UserProfile? = null,
        extractedText: String? = null
    ): ClassificationDiagnosis {
        @Suppress("UNUSED_VARIABLE")
        val ignoredProfile = profile // 用户画像暂不改变分类结论，避免身份信息造成误判。

        val body = normalize(extractedText.orEmpty())
        val titleArea = body.take(TITLE_WINDOW)
        val normalizedName = normalize(fileName)
        val bodyReadable = body.length >= 20

        val contentRanked = active.map { item ->
            scoreKnowledge(item, body, titleArea, normalizedName, useFileName = false)
        }.sortedByDescending { it.score }

        val nameRanked = active.map { item ->
            scoreKnowledge(item, "", "", normalizedName, useFileName = true)
        }.sortedByDescending { it.score }

        val bestBody = contentRanked.firstOrNull()
        val secondBody = contentRanked.getOrNull(1)
        val bodyIsDecisive = bodyReadable && bestBody != null &&
            bestBody.score >= BODY_MIN_SCORE &&
            (secondBody == null || bestBody.score - secondBody.score >= MIN_WIN_MARGIN)

        // 正文有明确证据时不让文件名覆盖；正文不可读或证据不足才回退文件名。
        val chosen = if (bodyIsDecisive) {
            bestBody
        } else {
            val bestName = nameRanked.firstOrNull()
            val secondName = nameRanked.getOrNull(1)
            val nameIsDecisive = bestName != null && bestName.score >= 2.0f &&
                (secondName == null || bestName.score - secondName.score >= MIN_WIN_MARGIN)
            if (nameIsDecisive) bestName else null
        }

        val finalCategory = chosen?.knowledge?.mainCategory ?: "未分类"
        val finalSubCategory = chosen?.knowledge?.subCategory ?: "未细分"
        val ruleCategory = RuleBasedClassifier.classify(fileName, profile)

        val contentScores = aggregateMainScores(contentRanked)
        val fileNameScores = aggregateMainScores(nameRanked)
        val fusedScores = when {
            bodyIsDecisive -> contentScores
            chosen != null -> fileNameScores
            else -> contentScores
        }
        val reason = when {
            bodyIsDecisive -> "依据正文内容匹配知识库：${chosen?.knowledge?.subCategory}"
            chosen != null -> "正文证据不足，依据文件名匹配知识库：${chosen.knowledge.subCategory}"
            !bodyReadable -> "正文不可用且文件名证据不足，暂不分类"
            else -> "正文与文件名均缺少足够的类别证据，暂不分类"
        }

        val subScores = contentRanked.associate {
            "${it.knowledge.mainCategory}/${it.knowledge.subCategory}" to it.score
        }

        return ClassificationDiagnosis(
            fileName = fileName,
            ruleCategory = ruleCategory,
            bgeScores = fusedScores,
            finalCategory = finalCategory,
            bgeAvailable = false,
            fileNameScores = fileNameScores,
            contentScores = contentScores,
            fusedScores = fusedScores,
            finalSubCategory = finalSubCategory,
            subCategoryScores = subScores,
            classificationReason = reason
        )
    }

    private fun scoreKnowledge(
        item: CategoryKnowledge,
        body: String,
        titleArea: String,
        fileName: String,
        useFileName: Boolean
    ): ScoredCategory {
        var score = 0f
        val reasons = mutableListOf<String>()

        if (useFileName) {
            val exampleHits = item.positiveExamples.count { phrase ->
                phrase.isNotBlank() && fileName.contains(normalize(phrase))
            }
            val coreHits = item.coreKeywords.count { phrase ->
                phrase.isNotBlank() && fileName.contains(normalize(phrase))
            }
            val auxHits = item.auxiliaryKeywords.count { phrase ->
                phrase.isNotBlank() && fileName.contains(normalize(phrase))
            }
            score += exampleHits * 2.4f + coreHits * 1.5f + auxHits * 0.45f
            if (exampleHits > 0) reasons += "文件名命中典型类型"
            if (coreHits > 0) reasons += "文件名命中核心关键词"
        } else {
            val titleExampleHits = item.positiveExamples.count { phrase ->
                phrase.isNotBlank() && titleArea.contains(normalize(phrase))
            }
            val bodyExampleHits = item.positiveExamples.count { phrase ->
                phrase.isNotBlank() && body.contains(normalize(phrase))
            }
            val coreTitleHits = item.coreKeywords.count { phrase ->
                phrase.isNotBlank() && titleArea.contains(normalize(phrase))
            }
            val coreBodyHits = item.coreKeywords.count { phrase ->
                phrase.isNotBlank() && body.contains(normalize(phrase))
            }
            val auxiliaryHits = item.auxiliaryKeywords.count { phrase ->
                phrase.isNotBlank() && body.contains(normalize(phrase))
            }

            score += titleExampleHits * 5.0f
            score += (bodyExampleHits - titleExampleHits).coerceAtLeast(0) * 2.5f
            score += coreTitleHits * 2.5f
            score += (coreBodyHits - coreTitleHits).coerceAtLeast(0) * 1.4f
            score += auxiliaryHits * 0.35f
            if (titleExampleHits > 0 || coreTitleHits > 0) reasons += "正文前段命中标题/核心类型"
            if (bodyExampleHits > 0 || coreBodyHits > 0) reasons += "正文命中典型内容/关键词"
        }

        val sourceText = if (useFileName) fileName else body
        val negativeHits = item.negativeExamples.count { phrase ->
            phrase.isNotBlank() && sourceText.contains(normalize(phrase))
        }
        val excludeHits = item.excludeKeywords.count { phrase ->
            phrase.isNotBlank() && sourceText.contains(normalize(phrase))
        }
        score -= negativeHits * 1.1f
        score -= excludeHits * 2.8f
        if (excludeHits > 0) reasons += "命中排除词"

        return ScoredCategory(item, score, reasons.joinToString("、"))
    }

    private fun aggregateMainScores(ranked: List<ScoredCategory>): Map<String, Float> {
        val maxByMain = ranked.groupBy { it.knowledge.mainCategory }.mapValues { (_, entries) ->
            entries.maxOfOrNull { it.score } ?: 0f
        }
        val max = maxByMain.values.maxOrNull()?.coerceAtLeast(0.01f) ?: 0.01f
        return maxByMain.mapValues { (_, value) -> (value / max).coerceIn(0f, 1f) }
    }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("\\s+"), "")
        .replace('：', ':')
        .replace('（', '(')
        .replace('）', ')')

    fun classify(fileName: String, profile: UserProfile? = null): String =
        diagnose(fileName, profile).finalCategory

    /** 为兼容旧调用保留方法名；返回知识库对文件名的匹配分数，不再执行 BGE。 */
    fun getBgeScores(fileName: String): Map<String, Float> =
        aggregateMainScores(CategoryKnowledgeBase.knowledge.map {
            scoreKnowledge(it, "", "", normalize(fileName), useFileName = true)
        })

    override fun close() = Unit
}
