package com.jucun.core.ui.home

import android.app.*
import android.app.job.*
import android.content.*
import android.os.Build
import com.jucun.core.MainActivity
import com.jucun.core.database.JucunDatabase
import com.jucun.core.scanner.*
import kotlinx.coroutines.*

internal const val ID = 41214
internal const val CHANNEL = "assistant_changes"

internal fun clearNotice(ctx: Context) {
    ctx.getSystemService(NotificationManager::class.java)?.cancel(ID)
}

internal fun scheduleCheck(ctx: Context, scope: String?,hours: Int, charging: Boolean): Boolean {
    val scheduler = ctx.getSystemService(JobScheduler::class.java) ?: return false
    val prefs = ctx.getSharedPreferences("assistant",0)
    if (hours !in intervals) return false
    if (scope == null) scheduler.cancel(ID)
    else {
        if (Build.VERSION.SDK_INT >= 26) ctx.getSystemService(NotificationManager::class.java)
            ?.createNotificationChannel(NotificationChannel(CHANNEL,"整理提醒",NotificationManager.IMPORTANCE_DEFAULT))
        val job = JobInfo.Builder(ID, ComponentName(ctx,AssistantJob::class.java))
            .setRequiresCharging(charging).setPeriodic(hours * 3600000L).setPersisted(true).build()
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) return false
    }
    clearNotice(ctx)
    prefs.edit().putString("daily",scope).putInt("hours",hours).putBoolean("charging",charging)
        .remove("lastNotice").remove("jobProblem").remove("jobAt").apply()
    return true
}

class AssistantJob : JobService() {
    private var running: Job? = null
    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return false
    }
    @Suppress("DEPRECATION")
    override fun onStartJob(params: JobParameters): Boolean {
        running = CoroutineScope(Dispatchers.Main).launch {
            try {
                val prefs = getSharedPreferences("assistant",0)
                val scope = prefs.getString("daily",null) ?: return@launch
                val excluded=prefs.getStringSet("excluded",emptySet()).orEmpty().toSet()
                val muted=prefs.getStringSet("muted",emptySet()).orEmpty().toSet()
                val downloads=prefs.getBoolean("downloads",false)
                val hidden=prefs.getStringSet("hidden",emptySet()).orEmpty().toSet()
                fun active() = prefs.getString("daily",null) == scope &&
                    prefs.getLong("later",0L) <= System.currentTimeMillis() &&
                    prefs.getBoolean("downloads",false)==downloads &&
                    prefs.getStringSet("muted",emptySet())==muted &&
                    prefs.getStringSet("hidden",emptySet())==hidden &&
                    prefs.getStringSet("excluded",emptySet())==excluded
                if (!active()) return@launch
                val dao = JucunDatabase.getDatabase(applicationContext).jucunDao()
                val task=if (scope==DOWNLOAD_ONLY) null else checkNotNull(dao.history().firstOrNull {
                    it.session.status=="COMPLETED" && it.session.selectedDomainsSnapshot==scope
                }?.session)
                val result=inspectFiles(applicationContext,dao,task,downloads,excluded,muted)
                if (!active()) return@launch
                val manager = getSystemService(NotificationManager::class.java) ?: return@launch
                val keys=result.reviews
                val marker=noticeMarker(keys)
                val edit=prefs.edit().putLong("jobAt",System.currentTimeMillis())
                    .putString("jobProblem",if(result.skipped>0) "有 ${result.skipped} 项未完成核对" else null)
                if (keys.isEmpty()) {
                    manager.cancel(ID)
                    edit.remove("lastNotice").apply()
                    return@launch
                }
                edit.apply()
                if (!manager.areNotificationsEnabled() || marker == prefs.getString("lastNotice",null)) return@launch
                if (Build.VERSION.SDK_INT>=26 && manager.getNotificationChannel(CHANNEL)?.importance==0) return@launch
                val intent = PendingIntent.getActivity(this@AssistantJob,ID,
                    Intent(this@AssistantJob,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
                val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this@AssistantJob,CHANNEL)
                    else Notification.Builder(this@AssistantJob)
                manager.notify(ID,builder.setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("矩存 · 整理提醒").setContentText("发现 ${keys.size} 份文件有整理建议，打开首页查看")
                    .setContentIntent(intent).setAutoCancel(true).build())
                prefs.edit().putString("lastNotice",marker).apply()
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) {
                  getSharedPreferences("assistant",0).edit().putString("jobProblem","上次检查未完成，请检查目录权限或重新设置范围").apply()
              }
            finally { if (isActive) jobFinished(params,false) }
        }
        return true
    }
}
