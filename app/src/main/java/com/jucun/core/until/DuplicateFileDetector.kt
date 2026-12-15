package com.jucun.core.util

import com.jucun.core.model.FileInfo

object DuplicateFileDetector {

    /**
     * 根据 SHA-256 找出重复文件
     */
    fun findDuplicates(
        files: List<FileInfo>,
        key: (String) -> String = { com.jucun.core.scanner.identity(it) }
    ): List<List<FileInfo>> {

        return files
            .filter { !it.sha256.isNullOrBlank() }
            .distinctBy { key(it.uri) }
            .groupBy { it.sha256 }
            .values
            .filter { it.size > 1 }
    }
}