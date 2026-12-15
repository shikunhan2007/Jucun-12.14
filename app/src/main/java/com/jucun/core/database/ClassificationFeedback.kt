
package com.jucun.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "classification_feedback")
data class ClassificationFeedback(

    @PrimaryKey(autoGenerate = true)
    val feedbackId: Long = 0,

    val scanId: String,

    val fileUri: String,

    // 纠错前的主类别
    val predictedCategory: String,

    // 用户确认后的主类别
    val finalCategory: String,

    // 纠错前的子类别
    val predictedSubCategory: String = "未分类",

    // 用户确认后的子类别
    val finalSubCategory: String = "未分类",

    val feedbackType: String,

    val createdAt: Long
)
