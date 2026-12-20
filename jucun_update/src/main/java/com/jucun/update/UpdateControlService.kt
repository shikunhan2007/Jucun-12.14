package com.jucun.update

import android.app.DownloadManager
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import com.jucun.protocol.*
import java.util.concurrent.Executors

internal fun Context.trustedCore(uid: Int? = null): Boolean = runCatching {
    packageManager.checkSignatures(packageName, ModelSpec.CORE) == PackageManager.SIGNATURE_MATCH &&
        (uid == null || packageManager.getPackagesForUid(uid)?.contains(ModelSpec.CORE) == true)
}.getOrDefault(false)

/** The only persistent input is the ID returned by DownloadManager. */
internal object ModelDownloads {
    val executor = Executors.newSingleThreadExecutor()
    private const val JOB = 16321
    private fun prefs(c: Context) = c.getSharedPreferences("model", Context.MODE_PRIVATE)
    private fun manager(c: Context) = c.getSystemService(DownloadManager::class.java)
    fun id(c: Context) = prefs(c).getLong("id", -1)
    @Volatile var running = -1L
        private set
    @Volatile var progress = ModelState()
        private set

    private fun save(c: Context, id: Long, s: ModelState): ModelState {
        prefs(c).edit().putLong("id",id).putString("step",s.step.name)
            .putString("note",s.note).remove("part").commit()
        return s
    }

    @Synchronized fun status(c: Context, command: Int = ModelSpec.QUERY): ModelState {
        val db = prefs(c)
        val prev = runCatching { Phase.valueOf(db.getString("step","IDLE")!!) }.getOrDefault(Phase.IDLE)
        var task = id(c)
        if (task >= 0 && db.getInt("part",0) != 0) {
            // Obsolete split-model downloads cannot be used with this digest.
            runCatching { manager(c).remove(task) }
            save(c,-1,ModelState())
            task = -1
        }
        if (task >= 0 && task == running && progress.step == Phase.SEND) return progress
        if (command == ModelSpec.CANCEL && task >= 0) {
            val cancelled = runCatching { manager(c).remove(task) }.isSuccess
            if (!cancelled) return ModelState(Phase.RETRY, note="未能取消，请稍后重试")
            running = -1
            c.getSystemService(JobScheduler::class.java).cancel(JOB)
            return save(c,-1,ModelState(note="下载已取消"))
        }
        if (command == ModelSpec.START && !c.trustedCore()) {
            return ModelState(Phase.FAILED, note="请安装同一签名的矩存主应用")
        }
        if (task < 0) {
            if (command != ModelSpec.START) return ModelState(prev,note=db.getString("note","").orEmpty())
            return try {
                val request = DownloadManager.Request(Uri.parse(ModelSpec.URL))
                    .setTitle("矩存 · 千问 1.7B").setDescription("下载完成后自动校验并传给矩存")
                    .setAllowedOverRoaming(false)
                val fresh = manager(c).enqueue(request)
                save(c,fresh,ModelState(Phase.WAIT))
            } catch (_: Exception) {
                save(c,-1,ModelState(Phase.FAILED,note="系统下载不可用，请检查下载管理器或使用本地导入"))
            }
        }
        if (task == running) return progress
        if (prev == Phase.RETRY && command != ModelSpec.START)
            return ModelState(prev,note=db.getString("note","").orEmpty())
        return try {
            manager(c).query(DownloadManager.Query().setFilterById(task)).use { row ->
                if (row == null || !row.moveToFirst()) return save(c,-1,ModelState(Phase.FAILED,note="下载记录已失效，请重新下载"))
                val status = row.getInt(row.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val count = row.getLong(row.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val pct = (count * 100 / ModelSpec.SIZE).toInt().coerceIn(0,99)
                when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        val jobs = c.getSystemService(JobScheduler::class.java)
                        if (jobs.getPendingJob(JOB) == null) {
                            val info = JobInfo.Builder(JOB, ComponentName(c,DeliveryJob::class.java))
                                .setOverrideDeadline(0).build()
                            if (jobs.schedule(info) != JobScheduler.RESULT_SUCCESS)
                                return save(c,task,ModelState(Phase.RETRY,note="系统暂未安排安装，请重试传输"))
                        }
                        if (prev != Phase.QUEUED) save(c,task,ModelState(Phase.QUEUED))
                        ModelState(Phase.QUEUED,100)
                    }
                    DownloadManager.STATUS_PAUSED -> ModelState(Phase.PAUSED,pct)
                    DownloadManager.STATUS_RUNNING -> ModelState(Phase.FETCH,pct)
                    DownloadManager.STATUS_PENDING -> ModelState(Phase.WAIT,pct)
                    else -> {
                        val reason = row.getInt(row.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                        runCatching { manager(c).remove(task) }
                        save(c,-1,ModelState(Phase.FAILED,note=when(reason) {
                            DownloadManager.ERROR_INSUFFICIENT_SPACE -> "空间不足，请清理空间后再下载"
                            DownloadManager.ERROR_CANNOT_RESUME -> "网络中断，服务器无法续传，请重试"
                            else -> "下载失败（$reason），请检查网络或使用本地导入"
                        }))
                    }
                }
            }
        } catch (_: Exception) {
            ModelState(Phase.RETRY,note="无法查询系统任务，请稍后重试")
        }
    }

    @Synchronized fun claim(c: Context): Long {
        val task = id(c)
        if (task < 0 || running >= 0 || prefs(c).getString("step","") != Phase.QUEUED.name) return -1
        val ready = manager(c).query(DownloadManager.Query().setFilterById(task)).use { row ->
            row != null && row.moveToFirst() &&
                row.getInt(row.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL
        }
        if (!ready) return -1
        progress = ModelState(Phase.VERIFY)
        running = task
        return task
    }

    @Synchronized fun advance(task: Long, step: Phase, pct: Int): Boolean {
        if (running != task || task < 0) return false
        progress = ModelState(step,pct.coerceIn(0,99))
        return true
    }
    @Synchronized fun release(task: Long) { if (running == task) running = -1 }
    @Synchronized fun finish(c: Context, task: Long, next: ModelState) {
        if (task < 0 || id(c) != task || running != task) return
        if (next.step == Phase.RETRY) save(c,task,next)
        else {
            save(c,-1,next)
            runCatching { manager(c).remove(task) }
        }
        running = -1
    }
}

/** Only the signed core may start, query and cancel the one pinned download. */
class UpdateControlService : Service() {
    private val incoming by lazy {
        Messenger(Handler(Looper.getMainLooper()) { msg ->
            val action = msg.what
            val dest = msg.replyTo
            if (dest != null && trustedCore(msg.sendingUid) &&
                (action == ModelSpec.START || action == ModelSpec.QUERY || action == ModelSpec.CANCEL)) {
                ModelDownloads.executor.execute {
                    val state = runCatching { ModelDownloads.status(applicationContext, action) }
                        .getOrDefault(ModelState(Phase.FAILED,note="任务不可用，请重试"))
                    runCatching {
                        dest.send(Message.obtain(null,ModelSpec.STATUS).apply {
                            data = Bundle().apply {
                                putString("phase",state.step.name)
                                putString("note",state.note)
                                putInt("percent",state.percent)
                            }
                        })
                    }
                }
            }
            true
        })
    }
    override fun onBind(intent: Intent): IBinder = incoming.binder
}

class DownloadFinished : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID,-1)
        val app = context.applicationContext
        if (id < 0 || id != ModelDownloads.id(app)) return
        val token = goAsync()
        ModelDownloads.executor.execute {
            try {
                // A broadcast is only a wakeup. Check the real status and owner before delivery.
                if (id == ModelDownloads.id(app)) ModelDownloads.status(app)
            } finally { token.finish() }
        }
    }
}
