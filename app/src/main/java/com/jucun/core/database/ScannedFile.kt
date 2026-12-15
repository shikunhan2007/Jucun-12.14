
package com.jucun.core.database

import androidx.room.Entity
import androidx.room.ColumnInfo


@Entity(
    tableName = "scanned_file",
    primaryKeys = ["scanId", "uri"]
)
data class ScannedFile(
    val scanId: String,
    val uri: String,
    val name: String,
    val parentUri: String?,
    val mimeType: String?,
    val extension: String?,
    val size: Long,
    val lastModified: Long,
    val category: String,

    // 新增：子类别
    @ColumnInfo(defaultValue = "'未分类'")
    val subCategory: String = "未分类",

    @ColumnInfo(defaultValue = "''")
    val matchedKeyword: String = "",
    val confidence: Float,
    val classificationStatus: String,
    val classificationReason: String?,
    val userConfirmed: Boolean,
    val createdAt: Long,
    val sha256: String? = null
)
