package com.jucun.core.update

import com.jucun.protocol.*
import android.content.Intent
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jucun.core.classification.QwenEngine
import com.jucun.core.scanner.SectionHeader
import com.jucun.core.ui.theme.*
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal class ImportState : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var note by mutableStateOf("")
    val percent=MutableStateFlow(-1)
    fun run(label: String, work: suspend ()->String) {
        if (busy) return
        busy=true
        note=label
        percent.value=-1
        viewModelScope.launch {
            try {
                note=withContext(Dispatchers.IO) { work() }
            } catch (e: CancellationException) { throw e }
            catch (_: SecurityException) { note="文件不可访问或数据包校验失败，请检查后重新选择。" }
            catch (e: Exception) { note="未完成 · "+(e.message ?: "请检查文件和可用空间") }
            finally { busy=false; percent.value=-1 }
        }
    }
}

// Only the document selected by the user is opened. No document is sent to the browser.
private fun Context.input(uri: Uri) = requireNotNull(contentResolver.openInputStream(uri)) { "无法读取所选文件" }

private fun bundleDigest(context: Context,uri: Uri): String {
    val hash=MessageDigest.getInstance("SHA-256")
    context.input(uri).use { input ->
        val buf=ByteArray(65536)
        var count=0L
        while(true) {
            val n=input.read(buf)
            if(n<0) break
            count+=n
            require(count<=BundleInstaller.MAX_BUNDLE_BYTES) { "数据包不能超过 100 MB" }
            hash.update(buf,0,n)
        }
    }
    return hash.digest().joinToString("") { "%02x".format(it) }
}

@Composable
internal fun UpdateCenter(state: ImportState = viewModel(), back: () -> Unit) {
    val ctx=LocalContext.current
    val app=ctx.applicationContext
    val c=MaterialTheme.colorScheme
    val t=MaterialTheme.typography
    val supported=remember { QwenEngine.supported() }
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val link=rememberLink(refresh)
    val download=link.state
    val locked=state.busy || download.step.active
    val modelRevision by QwenEngine.revision.collectAsState()
    val installed=remember(state.busy,refresh,download.step,modelRevision) { QwenEngine.installed(app) }
    val current=remember(state.busy,refresh) { BundleInstaller.installed(app) }
    var confirm by rememberSaveable { mutableStateOf("") }
    var bundle by rememberSaveable { mutableStateOf<Uri?>(null) }
    var code by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val modelPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) state.run("正在校验并导入千问模型…") {
            val job=currentCoroutineContext().job
            app.input(uri).use { source ->
                QwenEngine.receive(app,source) { bytes ->
                    job.ensureActive()
                    state.percent.value=(bytes*100/QwenEngine.size).toInt().coerceAtMost(99)
                }
            }
            "模型已安装，可以使用深度扫描。"
        }
    }
    val bundlePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) bundle=uri
    }
    val optional=remember(refresh) {
        val id=UpdateTransferService.UPDATER_PACKAGE
        val pm=ctx.packageManager
        if(pm.checkSignatures(ctx.packageName,id)==PackageManager.SIGNATURE_MATCH)
            pm.getLaunchIntentForPackage(id) else null
    }
    BackHandler { if(!state.busy) back() }
    Column(Modifier.fillMaxSize().imePadding()) {
        SectionHeader("模型与更新",back,!state.busy)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=16.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Column(Modifier.fillMaxWidth().background(heroBrush(),MaterialTheme.shapes.large).padding(18.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                BlockTitle(Icons.Rounded.AutoAwesome,Accent.Violet,"千问 1.7B",
                    if(installed) "模型已安装  ·  在本机运行" else "深度扫描  ·  1.36 GB",solid=true)
                Text(when {
                    !supported -> "本机支持快速和智能扫描，深度扫描需要 ARM64 设备。"
                    installed -> "可以使用深度扫描，模型会在手机上阅读文档。"
                    else -> "适合需要仔细阅读的文档。整理日常文件或识别图片文字，无需下载。"
                },style=t.bodyMedium)
                if (supported) {
                    if (download.step.active || download.step==Phase.RETRY || download.step==Phase.FAILED)
                        TransferSteps(download)
                    else if (installed) TransferSteps(ModelState(Phase.DONE,100))
                    if (link.problem.isNotBlank()) Text(link.problem,style=t.bodySmall,color=c.onSurfaceVariant)
                    if (link.ready && !download.step.active && (!installed || download.step==Phase.RETRY)) {
                        Button(onClick={
                            if(download.step==Phase.RETRY) link.send(ModelSpec.START) else confirm="auto"
                            state.note=""
                        },enabled=!locked,modifier=Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.CloudDownload,null)
                            Spacer(Modifier.width(8.dp))
                            Text(if(download.step==Phase.RETRY) "重试传输" else "一键下载并安装")
                        }
                    }
                    if (link.ready && download.step.cancellable) TextButton(onClick={confirm="cancel"}) {
                        Text(if(download.step==Phase.RETRY) "清除下载副本" else "取消下载",color=c.error)
                    }
                    if (download.step.active) Text("可以离开此页，系统会安排后续步骤。",style=t.bodySmall,color=c.onSurfaceVariant)
                    if (!installed && !link.ready && !download.step.active)
                        OutlinedButton(onClick={confirm="browser"},enabled=!locked,modifier=Modifier.fillMaxWidth()) {
                            Text("用浏览器下载模型")
                        }
                }
            }
            if(supported) Surface(shape=MaterialTheme.shapes.large,color=c.surface) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    BlockTitle(Icons.Rounded.FolderOpen,Accent.Gold,"本地模型","已有模型文件可以直接导入，原文件会保留。")
                    OutlinedButton(onClick={
                        runCatching { modelPicker.launch(arrayOf("*/*")) }.onFailure { state.note="无法打开文件选择器" }
                    },enabled=!locked,modifier=Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.FileOpen,null,Modifier.size(19.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if(installed) "重新导入模型" else "导入本地模型")
                    }
                    if(installed) TextButton(enabled=!locked,onClick={confirm="remove"}) { Text("移除增强模型",color=c.error) }
                    else if(link.ready) TextButton(onClick={confirm="browser"},enabled=!locked) { Text("改用浏览器下载") }
                }
            }
            Surface(shape=MaterialTheme.shapes.large,color=c.surface) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    BlockTitle(Icons.Rounded.Inventory2,Accent.Sky,"更新数据包",
                        if(current>0) "当前版本  $current" else "尚未导入数据包")
                    TextButton(enabled=!state.busy,onClick={expanded=!expanded}) {
                        Text(if(expanded) "收起" else "导入 ZIP 更新包")
                    }
                    if(expanded) {
                        Text("仅导入可信来源的数据包。矩存会校验并保存文件，不会执行其中的代码。",style=t.bodySmall)
                        OutlinedButton(enabled=!state.busy,onClick={
                            runCatching { bundlePicker.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream")) }
                                .onFailure { state.note="无法打开文件选择器" }
                        }) { Text(if(bundle==null) "选择 ZIP 文件" else "重新选择") }
                        bundle?.let { Text(it.lastPathSegment?.substringAfterLast('/') ?: "已选择文件",style=t.bodySmall) }
                        OutlinedTextField(code,{code=it.filter(Char::isDigit).take(18)},Modifier.fillMaxWidth(),
                            enabled=!state.busy,label={Text("版本号（大于 $current）")},singleLine=true)
                        OutlinedTextField(name,{name=it.take(80)},Modifier.fillMaxWidth(),
                            enabled=!state.busy,label={Text("版本名称（可选）")},singleLine=true)
                        Button(enabled=!state.busy && bundle!=null && (code.toLongOrNull() ?: 0)>current,
                            onClick={confirm="zip"}) { Text("校验并导入") }
                    }
                }
            }
            if(optional!=null) TextButton(enabled=!locked,onClick={
                runCatching { ctx.startActivity(optional.putExtra("returnToCore",true)) }
                    .onFailure { state.note="无法打开更新组件，可直接导入本地文件" }
            }) { Text("打开已安装的独立更新组件") }
            BlockTitle(Icons.Rounded.VerifiedUser,Accent.Mint,"隐私隔离",
                "主应用不直接联网。更新组件负责下载，文件识别在本机完成。")
            Spacer(Modifier.height(12.dp))
        }
        if(state.note.isNotBlank()) Surface(tonalElevation=3.dp) {
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                val percent by state.percent.collectAsState()
                Text(state.note + if(percent>=0) "  $percent%" else "",style=t.bodyMedium)
                if(state.busy) {
                    if(percent>=0) LinearProgressIndicator({ percent/100f },Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("请保持页面打开",style=t.bodySmall)
                }
            }
        }
    }
    if(confirm.isNotBlank()) AlertDialog(onDismissRequest={confirm=""},
        title={Text(when(confirm) { "auto"->"下载并安装千问模型？"; "cancel"->"清除本次下载？"; "remove"->"移除增强模型？"; "zip"->"导入版本 $code 的数据包？"; else->"前往浏览器下载？" })},
        text={Text(when(confirm) {
            "auto"->"更新组件将从 Ollama 下载 1.36 GB，可能使用移动流量。建议连接 Wi-Fi 并预留 3 GB。校验通过后自动安装，无需新增文件权限。"
            "cancel"->"将清除系统下载的副本，已安装模型和本地文件不受影响。"
            "remove"->"只移除矩存内的模型，原始文件不变。之后可重新导入。"
            "zip"->"确认来源和版本号。原文件会保留。"
            else->"将从 Ollama 下载约 1.36 GB 的文件，建议连接 Wi-Fi。请留出约 3 GB 空间用于下载和导入。"
        })},
        dismissButton={ TextButton(onClick={confirm=""}) { Text("取消") } },
        confirmButton={ TextButton(onClick={
            val action=confirm
            confirm=""
            when(action) {
                "auto"->if (link.ready) link.send(ModelSpec.START) else state.note="更新组件连接已断开"
                "cancel"->link.send(ModelSpec.CANCEL)
                "remove"->state.run("正在移除…") { if(QwenEngine.remove(app)) "模型已移除" else "移除失败，请重试" }
                "browser"->runCatching {
                    val uri=Uri.parse(ModelSpec.URL)
                    ctx.startActivity(Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE))
                    state.note="下载完成后，点「导入本地模型」选择刚才下载的文件。"
                }.onFailure { state.note="无法打开浏览器，请导入已有的本地模型。" }
                "zip"->bundle?.let { uri ->
                    val version=code.toLong()
                    val title=name.trim()
                    state.run("正在检查更新包…") {
                        val digest=bundleDigest(app,uri)
                        val fd=requireNotNull(app.contentResolver.openFileDescriptor(uri,"r")) { "无法读取更新包" }
                        BundleInstaller.receiveBundle(app,fd,version,title,digest).detail
                    }
                }
            }
        }) { Text("确认") } })
}
