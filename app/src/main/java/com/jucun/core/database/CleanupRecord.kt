
package com.jucun.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "cleanup_record")
data class CleanupRecord(

    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    val fileUri: String,

    val fileName: String,

    val fileSize: Long,

    val operationTime: Long,

    // PREVIEW_CONFIRMED：用户确认了清理清单，但尚未删除
    // DELETE_SUCCESS：实际删除成功
    // DELETE_FAILED：实际删除失败
    val operationType: String,

    val result: String
)
