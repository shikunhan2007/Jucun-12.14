package com.jucun.protocol

import java.io.InputStream
import java.security.MessageDigest

/** Both APKs pin the same artifact. IPC never accepts a URL, file path or hash from the caller. */
internal object ModelSpec {
    const val SIZE = 1359279776L
    const val SHA = "3d0b790534fe4b79525fc3692950408dca41171676ed7e21db57af5c65ef6ab6"
    const val URL = "https://registry.ollama.ai/v2/library/qwen3/blobs/sha256:" + SHA
    const val CORE = "com.jucun.core"
    const val UPDATER = "com.jucun.update"
    const val CONTROL = "com.jucun.update.UpdateControlService"
    const val RECEIVER = "com.jucun.core.update.UpdateTransferService"
    const val QUERY = 20
    const val START = 21
    const val CANCEL = 22
    const val STATUS = 23
    const val MODEL = 3
    const val RESULT = 100
    const val PROGRESS = 101

    fun matches(input: InputStream, size: Long = SIZE, expected: String = SHA,
                progress: (Long)->Unit = {}): Boolean {
        val sha = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(256 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > size) return false
            sha.update(buf, 0, n)
            progress(total)
        }
        return total == size && sha.digest().joinToString("") { "%02x".format(it) } == expected
    }
}

internal enum class Phase(val label: String) {
    IDLE("尚未开始"), WAIT("等待下载"), FETCH("正在下载"), PAUSED("网络或系统暂停，稍后自动继续"),
    QUEUED("下载完成，等待校验"), VERIFY("校验下载文件"), SEND("正在传输并安装"),
    RETRY("等待重新传输"), FAILED("下载未完成"), DONE("已安装");
    val active get() = this == WAIT || this == FETCH || this == PAUSED || this == QUEUED || this == VERIFY || this == SEND
    val cancellable get() = (active && this != SEND) || this == RETRY
}

internal data class ModelState(val step: Phase = Phase.IDLE, val percent: Int = 0, val note: String = "") {
    val text get() = note.ifBlank { step.label }
    val progress get() = (percent / 100f).coerceIn(0f,1f)
}
