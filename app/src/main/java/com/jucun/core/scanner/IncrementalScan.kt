package com.jucun.core.scanner
import com.jucun.core.model.FileInfo
// Classification hint only. Duplicate checks and moves must still read the bytes.
internal fun reusableDigest(file: FileInfo, rows: List<com.jucun.core.database.ScannedFile>): String? {
    if (file.size < 0 || file.lastModified <= 0) return null
    val latest = rows.maxByOrNull { it.createdAt } ?: return null
    fun matches(r: com.jucun.core.database.ScannedFile) =
        r.uri == file.uri && r.name == file.name && r.size == file.size &&
            r.lastModified == file.lastModified && r.mimeType == file.mimeType
    if (!matches(latest)) return null
    val hash = latest.sha256 ?: return null
    if (hash.length != 64 || !hash.all { it in "0123456789abcdefABCDEF" }) return null
    if (rows.any { matches(it) && it.sha256 != hash }) return null
    return hash
}
