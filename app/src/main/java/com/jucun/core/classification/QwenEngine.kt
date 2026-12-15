package com.jucun.core.classification

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive

/** One CPU session per scan. Native calls are synchronous on the scanner's IO dispatcher. */
internal class QwenEngine(context: Context, private val job: Job) : AutoCloseable {
    private external fun openModel(path: ByteArray): Long
    private external fun generate(handle: Long, prompt: ByteArray, grammar: ByteArray): ByteArray?
    private external fun reset(handle: Long)
    private external fun release(handle: Long)
    fun running() = job.isActive
    private var handle = 0L

    init {
        if (!supported()) throw LocalClassificationException("端侧模型需要 ARM64 手机，请使用快速规则")
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        job.ensureActive()
        synchronized(lock) {
            if (!info.lowMemory && idle != 0L) {
                handle = idle
                idle = 0L
                generation++
            }
        }
        if (handle == 0L && (info.lowMemory || info.availMem < 1_900_000_000L))
            throw LocalClassificationException("可用内存不足，请关闭其他应用或选择快速规则")
        if (handle == 0L) try {
            System.loadLibrary("jucun_qwen")
            val file = install(context)
            job.ensureActive()
            handle = openModel(file.absolutePath.toByteArray())
        } catch (_: LinkageError) {
            throw LocalClassificationException("设备无法加载端侧推理库，请切换快速规则")
        }
        if (handle == 0L) throw LocalClassificationException("Qwen3 加载失败，请释放内存或切换快速规则")
    }

    private fun install(context: Context): File = synchronized(lock) {
        val dir = context.noBackupFilesDir
        val target = File(dir, "qwen3-1.7b-3d0b7905.gguf")
        if (target.length() == size) return@synchronized target
        val tmp = File(dir, "qwen3-1.7b.tmp")
        tmp.delete()
        if (dir.usableSpace < size + 64_000_000L) throw LocalClassificationException("请至少留出 1.5 GB 空间，用于首次安装模型")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            context.assets.open("qwen3-1.7b.gguf").use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1024 * 1024)
                    while (true) {
                        job.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                    out.fd.sync()
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (hash != sha || tmp.length() != size || !tmp.renameTo(target))
                throw LocalClassificationException("模型安装或校验失败，请检查存储空间与安装包")
            target
        } finally {
            tmp.delete()
        }
    }

    fun infer(prompt: String, grammar: String): String? {
        job.ensureActive()
        val bytes = try {
            generate(handle, prompt.toByteArray(), grammar.toByteArray())
        } catch (_: IllegalStateException) {
            throw LocalClassificationException("Qwen3 推理失败，请释放内存后重试或选择快速规则")
        }
        job.ensureActive()
        return bytes?.decodeToString()
    }

    override fun close() {
        val ptr = handle
        if (ptr == 0L) return
        handle = 0L
        if (!job.isActive) { release(ptr); return }
        reset(ptr)
        synchronized(lock) {
            if (idle != 0L) release(idle)
            idle = ptr
            val token = ++generation
            timer.schedule(object : java.util.TimerTask() {
                override fun run() = synchronized(lock) {
                    if (generation == token && idle != 0L) {
                        release(idle)
                        idle = 0L
                    }
                }
            }, 45000L)
        }
    }

    companion object {
        private val lock = Any()
        private val timer = java.util.Timer("QwenIdle",true)
        private var generation = 0L
        private var idle = 0L
        private const val size = 1359279776L
        private const val sha = "3d0b790534fe4b79525fc3692950408dca41171676ed7e21db57af5c65ef6ab6"
        fun supported() = Process.is64Bit() && "arm64-v8a" in Build.SUPPORTED_ABIS
    }
}
