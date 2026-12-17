package com.jucun.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "archive_record")
data class ArchiveRecord(

    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    val fileName: String,

    val originalUri: String,

    val targetUri: String?,

    val originalParentUri: String?,

    val targetParentUri: String?,

    val operationTime: Long,

    // MOVE_SUCCESS、MOVE_FAILED、UNDO_SUCCESS、UNDO_FAILED
    val operationType: String,

    val result: String,
    val batchId: String? = null,
    val moveDetails: String? = null
)
