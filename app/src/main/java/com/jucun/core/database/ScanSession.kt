package com.jucun.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "scan_session")
data class ScanSession(

    @PrimaryKey
    val scanId: String,

    val treeUri: String,

    val startedAt: Long,

    val finishedAt: Long?,

    val status: String,

    val selectedDomainsSnapshot: String,

    val knowledgeVersionsSnapshot: String,

    val classifierVersion: String
)