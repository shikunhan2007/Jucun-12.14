
package com.jucun.core.classification

object CategoryEvaluationReporter {

    fun printReport(result: CategoryEvaluationResult): String {

        val report = buildString {

            appendLine("========== 矩存分类知识库测试报告 ==========")
            appendLine()

            appendLine("测试样本总数：${result.total}")
            appendLine("主类别正确数：${result.mainCorrect}")
            appendLine("子类别正确数：${result.subCorrect}")

            appendLine(
                "主类别准确率：${formatPercent(result.mainAccuracy)}"
            )

            appendLine(
                "子类别准确率：${formatPercent(result.subAccuracy)}"
            )

            appendLine()
            appendLine("============== 详细测试结果 ==============")

            result.details.forEachIndexed { index, item ->

                appendLine()
                appendLine("样本 ${index + 1}：${item.fileName}")

                appendLine(
                    "预期分类：${item.expectedMain}/${item.expectedSub}"
                )

                appendLine(
                    "实际分类：${item.actualMain}/${item.actualSub}"
                )

                appendLine(
                    "主类别结果：${if (item.mainCorrect) "正确" else "错误"}"
                )

                appendLine(
                    "子类别结果：${if (item.subCorrect) "正确" else "错误"}"
                )
            }

            appendLine()
            appendLine("==========================================")
        }

        android.util.Log.i("CategoryEvaluation", report)

        return report
    }

    private fun formatPercent(value: Float): String {
        return "%.2f%%".format(value * 100)
    }
}
