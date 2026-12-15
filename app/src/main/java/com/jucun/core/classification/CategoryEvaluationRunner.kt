
package com.jucun.core.classification

import android.content.Context

object CategoryEvaluationRunner {

    fun run(context: Context): String {

        val classifier = SmartFileClassifier(
            context.applicationContext
        )

        return try {

            // 创建分类评估器
            val evaluator = CategoryKnowledgeEvaluator(classifier)

            // 执行32个样本的分类测试
            val result = evaluator.evaluate()

            // 生成测试报告
            CategoryEvaluationReporter.printReport(result)

        } catch (e: Exception) {

            val errorReport = buildString {
                appendLine("========== 分类测试失败 ==========")
                appendLine("错误类型：${e.javaClass.simpleName}")
                appendLine("错误信息：${e.message}")
            }

            android.util.Log.e(
                "CategoryEvaluation",
                errorReport,
                e
            )

            errorReport

        } finally {
            classifier.close()
        }
    }
}
