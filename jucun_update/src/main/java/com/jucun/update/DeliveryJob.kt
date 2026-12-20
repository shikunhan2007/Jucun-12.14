package com.jucun.update

import android.app.DownloadManager
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.*
import android.os.*
import com.jucun.protocol.*
import kotlinx.coroutines.*

/** Runs without either activity. Retry uses the download that was already verified. */
class DeliveryJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var active: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        active = scope.launch {
            var reschedule = false
            try {
                withContext(Dispatchers.IO) {
                    val task = ModelDownloads.claim(this@DeliveryJob)
                    if (task < 0) return@withContext
                    try {
                        val result = try {
                            install(task)
                        } catch (_: TimeoutCancellationException) {
                            ModelState(Phase.RETRY,note="矩存长时间未响应，可重试传输")
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) {
                            ModelState(Phase.RETRY,note="连接中断，请检查主应用后重新传输")
                        }
                        ensureActive()
                        ModelDownloads.finish(this@DeliveryJob,task,result)
                    } finally { ModelDownloads.release(task) }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { reschedule = true }
            if (isActive) jobFinished(params,reschedule)
        }
        return true
    }

    private suspend fun install(task: Long): ModelState {
        if (!trustedCore()) return ModelState(Phase.RETRY,note="请安装配套、同签名的矩存主应用")
        val dm = getSystemService(DownloadManager::class.java)
        val context = currentCoroutineContext()
        var last = -1
        val ok = ParcelFileDescriptor.AutoCloseInputStream(dm.openDownloadedFile(task)).use { stream ->
            ModelSpec.matches(stream) { count ->
                context.ensureActive()
                val pct = (count * 100 / ModelSpec.SIZE).toInt()
                if (pct != last && !ModelDownloads.advance(task,Phase.VERIFY,pct)) throw CancellationException()
                last = pct
            }
        }
        if (!ok) return ModelState(Phase.FAILED,note="模型大小或校验值不符，未替换原模型，请重新下载")
        context.ensureActive()
        if (!ModelDownloads.advance(task,Phase.SEND,0)) throw CancellationException()
        val service = CompletableDeferred<Messenger>()
        val result = CompletableDeferred<ModelState>()
        fun lost() {
            service.completeExceptionally(IllegalStateException())
            result.complete(ModelState(Phase.RETRY,note="与矩存的连接已断开，请重试传输"))
        }
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (name.packageName == ModelSpec.CORE) service.complete(Messenger(binder)) else lost()
            }
            override fun onServiceDisconnected(name: ComponentName) = lost()
            override fun onBindingDied(name: ComponentName) = lost()
            override fun onNullBinding(name: ComponentName) = lost()
        }
        val callback = Messenger(Handler(Looper.getMainLooper()) { msg ->
            if (!context.isActive || !trustedCore(msg.sendingUid)) return@Handler true
            when (msg.what) {
                ModelSpec.PROGRESS -> ModelDownloads.advance(task,Phase.SEND,msg.arg1)
                ModelSpec.RESULT -> if (msg.data.getString("operation") == "model") {
                    result.complete(when(msg.arg1) {
                        0 -> ModelState(Phase.DONE,100)
                        2 -> ModelState(Phase.FAILED,note="主应用校验未通过，请重新下载配套版本")
                        else -> ModelState(Phase.RETRY,note=msg.data.getString("detail") ?: "请重试传输")
                    })
                } else lost()
            }
            true
        })
        val intent = Intent().setClassName(ModelSpec.CORE,ModelSpec.RECEIVER)
        if (!bindService(intent,connection,Context.BIND_AUTO_CREATE)) {
            return ModelState(Phase.RETRY,note="无法连接矩存，请检查两个应用的签名")
        }
        try {
            val core = withTimeout(30_000L) { service.await() }
            dm.openDownloadedFile(task).use { fd ->
                core.send(Message.obtain(null,ModelSpec.MODEL).apply {
                    replyTo = callback
                    data = Bundle().apply { putParcelable("payload_pfd",fd) }
                })
            }
            return withTimeout(360_000L) { result.await() }
        } finally { runCatching { unbindService(connection) } }
    }
    override fun onStopJob(params: JobParameters): Boolean {
        active?.cancel()
        return true
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
