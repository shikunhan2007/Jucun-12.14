
package com.jucun.core.classification

data class CategoryEvaluationResult(
    val total: Int,
    val mainCorrect: Int,
    val subCorrect: Int,
    val details: List<CategoryEvaluationDetail>
) {
    val mainAccuracy: Float
        get() = if (total == 0) 0f else mainCorrect.toFloat() / total

    val subAccuracy: Float
        get() = if (total == 0) 0f else subCorrect.toFloat() / total
}

data class CategoryEvaluationDetail(
    val fileName: String,
    val expectedMain: String,
    val expectedSub: String,
    val actualMain: String,
    val actualSub: String,
    val mainCorrect: Boolean,
    val subCorrect: Boolean
)

class CategoryKnowledgeEvaluator(
    private val classifier: SmartFileClassifier
) {

    fun evaluate(): CategoryEvaluationResult {

        var mainCorrect = 0
        var subCorrect = 0

        val details = CategoryKnowledgeTestSet.cases.map { testCase ->

            val result = classifier.diagnose(
                fileName = testCase.fileName
            )

            val isMainCorrect =
                result.finalCategory == testCase.expectedMainCategory

            val isSubCorrect =
                isMainCorrect &&
                        result.finalSubCategory == testCase.expectedSubCategory

            if (isMainCorrect) mainCorrect++
            if (isSubCorrect) subCorrect++

            CategoryEvaluationDetail(
                fileName = testCase.fileName,
                expectedMain = testCase.expectedMainCategory,
                expectedSub = testCase.expectedSubCategory,
                actualMain = result.finalCategory,
                actualSub = result.finalSubCategory,
                mainCorrect = isMainCorrect,
                subCorrect = isSubCorrect
            )
        }

        return CategoryEvaluationResult(
            total = details.size,
            mainCorrect = mainCorrect,
            subCorrect = subCorrect,
            details = details
        )
    }
}
