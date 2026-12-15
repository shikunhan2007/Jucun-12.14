package com.jucun.core.classification

import com.jucun.core.database.ClassificationFeedback
import com.jucun.core.database.JucunDao

class ClassificationFeedbackManager(
    private val dao: JucunDao
) {
    suspend fun saveUserCorrection(
        scanId: String,
        fileUri: String,
        predictedCategory: String,
        finalCategory: String,
        predictedSubCategory: String = "未分类",
        finalSubCategory: String = "未分类"
    ) {
        if (
            predictedCategory == finalCategory &&
            predictedSubCategory == finalSubCategory
        ) return

        dao.updateFileCategory(
            scanId = scanId,
            uri = fileUri,
            category = finalCategory,
            subCategory = finalSubCategory
        )

        dao.insertFeedback(
            ClassificationFeedback(
                scanId = scanId,
                fileUri = fileUri,
                predictedCategory = predictedCategory,
                finalCategory = finalCategory,
                predictedSubCategory = predictedSubCategory,
                finalSubCategory = finalSubCategory,
                feedbackType = "USER_CORRECTION",
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun getFileHistory(
        fileUri: String
    ): List<ClassificationFeedback> =
        dao.getFeedbackByFileUri(fileUri)

    suspend fun getLatestUserCorrection(
        fileUri: String
    ): ClassificationFeedback? =
        dao.getLatestUserCorrection(fileUri)
}