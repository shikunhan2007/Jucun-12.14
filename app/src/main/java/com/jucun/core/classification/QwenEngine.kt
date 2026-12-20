package com.jucun.core.classification

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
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
        if (!installed(context)) throw LocalClassificationException("请先安装增强模型")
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
            val file = model(context)
            job.ensureActive()
            handle = openModel(file.absolutePath.toByteArray())
        } catch (_: LinkageError) {
            throw LocalClassificationException("设备无法加载端侧推理库，请切换快速规则")
        }
        if (handle == 0L) throw LocalClassificationException("Qwen3 加载失败，请释放内存或切换快速规则")
    }

    fun infer(prompt: String, grammar: String): String? {
        job.ensureActive()
        val bytes = try {
            generate(handle, prompt.toByteArray(), grammar.toByteArray() )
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
        internal const val size = com.jucun.protocol.ModelSpec.SIZE
        internal const val sha = com.jucun.protocol.ModelSpec.SHA
        private fun model(c: Context) = File(c.noBackupFilesDir,"qwen3-1.7b-3d0b7905.gguf")
        fun installed(c: Context) = model(c).length() == size
        private val changes = kotlinx.coroutines.flow.MutableStateFlow(0L)
        val revision: kotlinx.coroutines.flow.StateFlow<Long> get() = changes
        @Synchronized fun remove(c: Context) = synchronized(lock) {
            model(c).delete().also { if (it) changes.value++ }
        }

        @Synchronized
        fun receive(context: Context, input: java.io.InputStream, progress: (Long)->Unit = {}) {
            val target = model(context)
            // A killed process may have left a partial model; only reclaim our private scratch file.
            File(context.noBackupFilesDir,"model.tmp").delete()
            check(context.noBackupFilesDir.usableSpace >= size + 64_000_000L) { "手机空间不足" }
            VerifiedCopy.install(target, input, size, sha, progress) { tmp, dest ->
                try {
                    android.system.Os.rename(tmp.absolutePath, dest.absolutePath)
                } catch (error: android.system.ErrnoException) {
                    throw IllegalStateException("无法替换模型，请检查存储空间",error)
                }
            }
            changes.value++
        }

        fun supported() = Process.is64Bit() && "arm64-v8a" in Build.SUPPORTED_ABIS
    }
}
