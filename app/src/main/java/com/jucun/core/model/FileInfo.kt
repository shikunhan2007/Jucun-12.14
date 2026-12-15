package com.jucun.core.model

data class FileInfo(
    val id: String,
    val name: String,
    val uri: String,
    val parentUri: String? = null,
    val mimeType: String?,
    val size: Long,
    val lastModified: Long,
    val category: String,
    val subCategory: String = "未分类",
    val matchedKeyword: String = "",
    val sha256: String? = null,

    // 文件正文提取结果
    val extractedText: String? = null,

    // 智能分类诊断信息
    val ruleCategory: String = "未分类",
    val confidence: Float = 0f,
    val classificationStatus: String = "UNCLASSIFIED",
    val classificationReason: String? = null,
    val bgeAvailable: Boolean = false,
    val bgeScores: Map<String, Float> = emptyMap()
)