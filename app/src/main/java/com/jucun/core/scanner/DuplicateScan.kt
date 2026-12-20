package com.jucun.core.scanner

import com.jucun.core.model.FileInfo
import com.jucun.core.util.DuplicateFileDetector

internal data class DuplicateResult(val files: List<FileInfo>, val total: Int, val skipped: Int, val groups: Int)

// Input is already deduplicated by physical location during traversal.
internal suspend fun verifyCandidates(entries: List<FileInfo>, report: suspend (String) -> Unit,
                                     digest: (FileInfo) -> String?): DuplicateResult {
    // SAF providers can omit sizes. Compare all files if any size is unknown.
    val sizes = entries.groupingBy { it.size }.eachCount()
    val candidates = if (entries.any { it.size < 0 }) entries
        else entries.filter { sizes.getValue(it.size) > 1 }
    var skipped = 0
    val verified = candidates.mapIndexedNotNull { index, file ->
        if (index % 25 == 0 || file.size > 8_000_000)
            report("已发现 ${entries.size} 份 · 校验内容 ${index + 1}/${candidates.size} · ${file.name}")
        val hash = digest(file)
        if (hash == "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855") {
            if (file.size != 0L) skipped++
            null
        } else if (hash.isNullOrBlank()) { skipped++; null } else file.copy(sha256 = hash)
    }
    val groups = DuplicateFileDetector.findDuplicates(verified) { it }
    return DuplicateResult(groups.flatten(),entries.size,skipped,groups.size)
}

// Calculated from the same verified candidates as the selection list, without another disk pass.
internal fun duplicateSavings(files: List<FileInfo>): Long {
    val seen=hashSetOf<String>()
    var bytes=0L
    for (file in files) {
        val hash=file.sha256
        if (!hash.isNullOrBlank() && !seen.add(hash)) bytes+=file.size.coerceAtLeast(0)
    }
    return bytes
}
