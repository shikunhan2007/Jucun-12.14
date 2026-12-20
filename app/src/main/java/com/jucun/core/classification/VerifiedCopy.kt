package com.jucun.core.classification

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Called under QwenEngine's installation lock. The live model is never opened for writing. */
internal object VerifiedCopy {
    fun install(target: File, source: InputStream, size: Long, sha: String, progress: (Long)->Unit = {},
                atomicReplace: (File, File)->Unit) {
        val tmp = File(target.parentFile, "model.tmp")
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            tmp.outputStream().use { out ->
                val buf = ByteArray(256 * 1024)
                var total = 0L
                while (true) {
                    val n = source.read(buf)
                    if (n < 0) break
                    total += n
                    require(total <= size) { "模型大小不符" }
                    hash.update(buf, 0, n)
                    out.write(buf, 0, n)
                    progress(total)
                }
                out.fd.sync()
            }
            require(tmp.length() == size && hash.digest().joinToString("") { "%02x".format(it) } == sha) {
                "模型不完整或版本不符，请重新下载"
            }
            atomicReplace(tmp,target)
        } finally { tmp.delete() }
    }
}
