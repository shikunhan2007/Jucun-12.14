package com.jucun.core.update

import android.content.*
import android.content.pm.PackageManager
import android.os.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.jucun.protocol.*
import kotlinx.coroutines.delay

internal class ModelLink(private val app: Context) : ServiceConnection {
    private val target = Intent().setClassName(ModelSpec.UPDATER,ModelSpec.CONTROL)
    private var messenger: Messenger? = null
    private var bound = false
    var ready by mutableStateOf(false)
        private set
    var state by mutableStateOf(ModelState())
        private set
    var problem by mutableStateOf("")
        private set
    private val replies = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (bound && message.what == ModelSpec.STATUS &&
            app.packageManager.getPackagesForUid(message.sendingUid)?.contains(ModelSpec.UPDATER) == true) {
            val b = message.data
            val phase = Phase.values().firstOrNull { it.name == b.getString("phase") }
            if (phase != null) {
                ready = true
                state = ModelState(phase,b.getInt("percent").coerceIn(0,100),b.getString("note").orEmpty())
                problem = ""
            }
        }
        true
    })

    fun connect() {
        val pm = app.packageManager
        try {
            if (pm.checkSignatures(app.packageName,ModelSpec.UPDATER) != PackageManager.SIGNATURE_MATCH) {
                problem = if (pm.getLaunchIntentForPackage(ModelSpec.UPDATER) == null)
                    "安装配套的「矩存更新」后，可在这里一键下载。"
                    else "两个应用的签名不同，无法自动传输。请使用同一套安装包。"
                return
            }
            bound = app.bindService(target,this,Context.BIND_AUTO_CREATE)
            if (!bound) problem = "请将「矩存更新」升级到配套版本。"
        } catch (_: Exception) { problem = "无法连接更新组件，请检查版本和签名。" }
    }
    fun close() {
        if (bound) runCatching { app.unbindService(this) }
        bound = false
        ready = false
        messenger = null
    }
    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        if (!bound || name != target.component) return
        messenger = Messenger(service)
        send(ModelSpec.QUERY)
    }
    override fun onServiceDisconnected(name: ComponentName) {
        ready = false
        messenger = null
        problem = "更新组件已断开，正在等待重新连接。"
    }
    override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
    override fun onNullBinding(name: ComponentName) = onServiceDisconnected(name)
    fun send(command: Int) {
        val channel = messenger ?: return
        try {
            channel.send(Message.obtain(null,command).apply { replyTo = replies })
            if (command == ModelSpec.START) state = ModelState(Phase.WAIT)
        } catch (_: RemoteException) { onServiceDisconnected(target.component!!) }
    }
}

@Composable
internal fun rememberLink(refresh: Int): ModelLink {
    val app = LocalContext.current.applicationContext
    val link = remember(app,refresh) { ModelLink(app) }
    DisposableEffect(link) {
        link.connect()
        onDispose { link.close() }
    }
    LaunchedEffect(link) {
        while (true) {
            delay(if (link.state.step.active) 1200L else 4500L)
            link.send(ModelSpec.QUERY)
        }
    }
    return link
}
