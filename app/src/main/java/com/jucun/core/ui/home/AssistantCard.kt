package com.jucun.core.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.AutoAwesome
import com.jucun.core.ui.theme.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jucun.core.database.JucunDao
import com.jucun.core.database.ScanSession
import com.jucun.core.scanner.*
import kotlinx.coroutines.*

import androidx.compose.foundation.horizontalScroll
import android.app.NotificationManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.DocumentsContract
import android.text.format.Formatter

@Composable
internal fun rememberAssistantCard(dao: JucunDao, scan: (Uri?) -> Unit, duplicates: (Uri?) -> Unit, locate: (String)->Unit): @Composable () -> Unit {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("assistant", 0) }
    var hidden by remember { mutableStateOf(prefs.getStringSet("hidden", emptySet()).orEmpty().toSet()) }
    var session by remember { mutableStateOf<ScanSession?>(null) }
    var reviews by remember { mutableStateOf<List<Review>>(emptyList()) }
    var message by remember { mutableStateOf("正在读取上次扫描记录…") }
    var checking by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(prefs.getString("scope",null)!=null) }
    var request by remember { mutableIntStateOf(0) }
    val phone=rememberPhoneAccess()
    var excluded by remember { mutableStateOf(prefs.getStringSet("excluded",emptySet()).orEmpty().toSet()) }
    var muted by remember { mutableStateOf(prefs.getStringSet("muted",emptySet()).orEmpty().toSet()) }
    var daily by remember { mutableStateOf(prefs.getString("daily",null)) }
    var hours by remember { mutableIntStateOf(prefs.getInt("hours",24)) }
    var charging by remember { mutableStateOf(prefs.getBoolean("charging",true)) }
    var downloads by remember { mutableStateOf(prefs.getBoolean("downloads",false)) }
    var hint by remember { mutableStateOf("") }
    var jobAt by remember { mutableLongStateOf(prefs.getLong("jobAt",0)) }
    var problem by remember { mutableStateOf(prefs.getString("jobProblem",null)) }
    var locations by remember { mutableStateOf("") }
    var run by remember { mutableStateOf<Job?>(null) }
    val target=assistantScope(session,downloads)
    fun reset() {
        clearNotice(context)
        prefs.edit().remove("lastNotice").remove("later").apply()
        reviews=emptyList()
        expanded=false
        request++
    }
    fun updateFolders(next: Set<String>) {
        excluded = next
        prefs.edit().putStringSet("excluded",next).remove("downloadBaseline").apply()
        reset()
    }
    fun changeTypes(next: Set<String>) {
        muted=next
        prefs.edit().putStringSet("muted",next).apply()
        reset()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            updateFolders(excluded + identity(doc.toString()))
        }.onFailure { hint = "无法读取这个文件夹，请重新选择。" }
    }
    fun schedule(enabled: Boolean,period: Int=hours,power: Boolean=charging) {
        val scope=if(enabled) target ?: return else null
        if (runCatching { scheduleCheck(context,scope,period,power) }.getOrDefault(false)) {
            daily=scope
            charging=power
            hours=period
            hint=""
            jobAt=0
            problem=null
            if (enabled) reset() else {
                reviews=emptyList()
                request=0
            }
        } else hint="系统未接受检查计划，请稍后重试"
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hint=if(it) "" else "未开启通知，仍可在首页查看建议。"
    }
    DisposableEffect(context) {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { p,k ->
            if (k=="jobAt") jobAt=p.getLong(k,0)
            if (k=="jobProblem") problem=p.getString(k,null)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var resume by remember { mutableIntStateOf(0) }
    val events=rememberCoroutineScope()
    var resumedOnce by remember { mutableStateOf(false) }
    LifecycleResumeEffect(auto,phone) {
        val resolver=context.contentResolver
        var debounce: Job?=null
        val observer=object: android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                debounce?.cancel()
                debounce=events.launch {
                    delay(5000)
                    if (!checking && !expanded && !showSettings && prefs.getLong("later",0L)<=System.currentTimeMillis()) resume++
                }
            }
        }
        if (resumedOnce && auto && !showSettings && !expanded && !checking) resume++
        resumedOnce=true
        val registered=auto && phone && runCatching {
            resolver.registerContentObserver(android.provider.MediaStore.Files.getContentUri("external"),true,observer)
        }.isSuccess
        onPauseOrDispose {
            debounce?.cancel()
            if (registered) runCatching { resolver.unregisterContentObserver(observer) }
        }
    }
    LaunchedEffect(request,jobAt,resume,daily) {
        run=currentCoroutineContext().job
        checking = true
        try {
            val pinned=daily ?: prefs.getString("scope",null)
            val tasks=dao.history().map { it.session }.filter { it.status=="COMPLETED" && !android.net.Uri.parse(it.treeUri).isGalleryItem() }
            val task=if(pinned==null) tasks.firstOrNull() else tasks.firstOrNull { it.selectedDomainsSnapshot==pinned }
            session=task
            locations=task?.roots().orEmpty().joinToString("、") { displayPath(it) }
            val scope=assistantScope(task,downloads)
            auto=prefs.getString("scope",null)!=null
            if (pinned!=null && pinned!=scope) {
                message="原检查范围已失效，请在提醒设置中关闭自动检查后重新选择。"
                return@LaunchedEffect
            }
            if (scope==null) {
                message="先完成一次分类扫描，或在提醒设置中单独开启下载目录检查。"
                return@LaunchedEffect
            }
            if (request==0 && prefs.getLong("later",0L)>System.currentTimeMillis()) {
                message="已暂停提醒，仍可手动检查。"
                return@LaunchedEffect
            }
            if (request==0 && !auto && (jobAt==0L || prefs.getLong("jobSeen",0L)>=jobAt)) {
                message=if(daily!=null) "已开启定期检查 · ${intervals[hours]}" else "检查新增文件、重复下载和可能冲突的版本。"
                return@LaunchedEffect
            }
            message="正在检查文件变化…"
            reviews=emptyList()
            val result=inspectFiles(context.applicationContext,dao,task,downloads,excluded,muted) { stage ->
                withContext(Dispatchers.Main) { message=stage }
            }
            reviews=result.reviews
            message="检查了 ${result.count} 份文件"+(if(result.skipped>0) " · ${result.skipped} 项或目录未完成检查" else if(reviews.isEmpty()) " · 暂无建议" else "")
            if (daily!=null) {
                prefs.edit().putLong("jobSeen",jobAt).putString("lastNotice",noticeMarker(reviews)).apply()
                clearNotice(context)
            }
        } catch (e: CancellationException) { message="已停止检查"; throw e }
          catch (e: Exception) { message=friendly(e) }
        finally { checking=false; run=null }
    }
    val visible = remember(reviews, hidden) { reviews.filterNot { it.key in hidden || it.noticeKey in hidden } }
    val bytes = remember(visible) { extraBytes(visible) }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("提醒设置", style = MaterialTheme.typography.titleLarge) },
            text = {
                val t = MaterialTheme.typography
                val c = MaterialTheme.colorScheme
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text("检查范围", style=t.titleSmall)
                    Text(locations.ifEmpty { "未绑定分类扫描目录" },style=t.bodySmall)
                    Text("启用自动检查后固定当前范围。若要换成最近一次完整扫描的目录，请先关闭两项自动检查。",style=t.bodySmall)
                    ReminderOption("额外检查下载目录","包含各存储卷的 Download 及其子目录。首次建立基准。",downloads,
                        enabled=(phone || downloads) && !auto && daily==null && !checking) {
                        downloads=it
                        prefs.edit().putBoolean("downloads",it).remove("downloadBaseline").apply()
                        reset()
                    }
                    if (!phone) Text("未开启全盘访问时，可先扫描已授权的下载子目录。",style=t.bodySmall)
                    ReminderOption("首页自动感知","回到首页时检查。全盘访问开启后，首页还会响应系统文件索引变化。只读核验同大小文件。",auto,
                        enabled=auto || target!=null && !checking) { enabled ->
                        auto=enabled
                        prefs.edit().putString("scope",if(enabled) target else null).apply()
                        if (enabled) reset() else { reviews=emptyList(); request=0; resume++ }
                    }
                    ReminderOption("定期检查","按下方周期在后台只读核对文件内容。系统可能延后执行，通知只显示数量。",daily!=null,
                        enabled=daily!=null || target!=null && !checking) { enable ->
                        schedule(enable)
                        if (enable && daily!=null && android.os.Build.VERSION.SDK_INT>=33 &&
                            !context.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
                            permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                    if (daily!=null) {
                        Text("当前周期 · "+intervals[hours],style=t.titleSmall,color=c.primary)
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            intervals.forEach { (h,title) ->
                                FilterChip(hours==h,{ if(h!=hours) schedule(true,h) },{ Text(title) })
                            }
                        }
                        ReminderOption("仅在充电时检查","建议文件较多时开启。",charging) { schedule(true,hours,it) }
                        if(jobAt>0) Text("最近后台检查 "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(jobAt)),style=t.bodySmall)
                        problem?.let { Text(it,color=c.error,style=t.bodySmall) }
                        if (!context.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
                            Text("系统通知已关闭，可在首页查看。",style=t.bodySmall)
                    }
                    if (hint.isNotEmpty()) Text(hint,style=t.bodySmall,color=c.error)
                    HorizontalDivider(Modifier.padding(vertical=10.dp))
                    Text("忽略目录",style=t.titleSmall)
                    Text("助手跳过这些目录及子目录。手动扫描仍可使用。",style=t.bodySmall)
                    excluded.sorted().forEach { path ->
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(path.removePrefix("local:"),Modifier.weight(1f),style=t.bodySmall)
                            TextButton(onClick={ updateFolders(excluded-path) }) { Text("恢复检查") }
                        }
                    }
                    if(phone) PhoneDirectoryPicker("添加忽略目录",true) { updateFolders(excluded+identity(it.toString())) }
                    else TextButton(onClick={ picker.launch(null) }) { Text("添加忽略目录") }
                    HorizontalDivider(Modifier.padding(vertical=10.dp))
                    Text("建议类型",style=t.titleSmall)
                    Text("取消勾选后，首页和后台均不再推荐该类建议。",style=t.bodySmall)
                    adviceTypes.forEach { type ->
                        Row(Modifier.fillMaxWidth().toggleable(type !in muted) {
                            changeTypes(if(it) muted-type else muted+type)
                        },verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(type !in muted,null,Modifier.padding(10.dp))
                            Text(type)
                        }
                    }
                    if (hidden.isNotEmpty()) {
                        HorizontalDivider(Modifier.padding(top = 12.dp))
                        TextButton(enabled = !checking, onClick = {
                            hidden = emptySet()
                            prefs.edit().remove("hidden").remove("silent").apply()
                            showSettings = false
                            request++
                        }) { Text("恢复已忽略的建议") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("完成") } }
        )
    }

    if (expanded && visible.isNotEmpty()) {
        ReviewDialog(
            visible = visible,
            bytes = bytes,
            onDismiss = { expanded = false },
            onMute = { changeTypes(muted+it) },
            locate = { expanded=false; locate(it) },
            onIgnore = { review ->
                hidden = hidden + review.key + review.noticeKey
                clearNotice(context)
                prefs.edit().putString("lastNotice",noticeMarker(visible.filterNot { it.key==review.key }))
                    .putStringSet("hidden", hidden)
                    .putStringSet("silent", prefs.getStringSet("silent", emptySet()).orEmpty() + review.noticeKey).apply()
                if (visible.size == 1) expanded = false
            },
            onLater = {
                clearNotice(context)
                prefs.edit().putLong("later", System.currentTimeMillis() + 86400000L).apply()
                request=0
                reviews = emptyList()
                message = "已暂停提醒 24 小时，仍可手动检查。"
                expanded = false
            },
            scan = { expanded = false; scan(it) },
            duplicates = { expanded = false; duplicates(it) }
        )
    }

    return {
        val c = MaterialTheme.colorScheme
        val t = MaterialTheme.typography
        val hasAdvice = visible.isNotEmpty() && !checking
        Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = c.surface) {
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    AccentIcon(Icons.Rounded.AutoAwesome,Accent.Violet,38.dp,true)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("智能自治助手",style=t.titleMedium,fontWeight=FontWeight.Bold)
                        Text(if (daily!=null) "定期检查 · "+intervals[hours] else if(auto) "首页自动感知已开启" else "仅手动检查",
                            style=t.bodySmall,color=c.primary)
                    }
                    TextButton(onClick = { showSettings = true }) { Text("提醒设置") }
                }
                Spacer(Modifier.height(10.dp))
                if(daily!=null && !checking) problem?.let { Text(it,style=t.bodySmall,color=c.error) }
                if (hasAdvice) {
                    Text("有 ${visible.size} 份文件可整理", style = t.bodyMedium)
                    if (bytes > 0) Text("清理重复文件可腾出约 " + Formatter.formatFileSize(context, bytes),
                        style = t.bodySmall, color = c.onSurfaceVariant)
                }
                if (message.isNotEmpty() || (!checking && !hasAdvice)) {
                    Text(message.ifEmpty { "检查完成，暂时没有需要整理的文件。" },
                        style = if (hasAdvice) t.bodySmall else t.bodyMedium, color = c.onSurfaceVariant)
                }
                Spacer(Modifier.height(8.dp))
                if (checking) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    TextButton(onClick={ run?.cancel() }) { Text("停止检查") }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = {
                            when {
                                hasAdvice -> expanded = true
                                target == null -> scan(null)
                                else -> request++
                            }
                        }, modifier = Modifier.weight(1f),shape=MaterialTheme.shapes.medium,
                            colors=ButtonDefaults.filledTonalButtonColors(containerColor=c.primary.copy(.095f),contentColor=c.primary)) {
                            Text(when {
                                hasAdvice -> "查看建议"
                                target == null -> "去扫描"
                                else -> "立即检查"
                            })
                        }
                        if (hasAdvice) {
                            Spacer(Modifier.width(8.dp))
                            IconButton(onClick = { request++ }) {
                                Icon(Icons.Rounded.Refresh, "重新检查", tint = c.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReminderOption(
    title: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(detail, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = null)
    }
}

private data class ReviewSection(val title: String, val entries: List<Review>)

private fun reviewSections(visible: List<Review>): List<ReviewSection> = buildList {
    val duplicates = visible.filter { it.group != null }.groupBy { it.group }
    duplicates.values.forEachIndexed { index, entries ->
        val title = if (duplicates.size == 1) "重复文件" else "重复文件 · 第 ${index + 1} 组"
        add(ReviewSection(if(entries.any { "重复下载" in it.reasons }) title.replace("重复文件","重复下载") else title, entries))
    }
    visible.filter { it.group==null && it.conflict!=null }.groupBy { it.conflict }.values.forEachIndexed { i,entries ->
        add(ReviewSection("版本冲突 · 第 ${i+1} 组",entries))
    }
    visible.filter { it.group == null && it.conflict==null }.groupBy { it.reasons.first() }.forEach { (reason, entries) ->
        val title = when (reason) {
            "新增" -> "新增文件"
            "待确认" -> "分类待确认"
            else -> reason
        }
        add(ReviewSection(title, entries))
    }
}

@Composable
private fun ReviewDialog(
    visible: List<Review>,
    bytes: Long,
    onDismiss: () -> Unit,
    onIgnore: (Review) -> Unit,
    onMute: (String)->Unit,
    locate: (String)->Unit,
    onLater: () -> Unit,
    scan: (Uri?) -> Unit,
    duplicates: (Uri?) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val context = LocalContext.current
    val sections = remember(visible) { reviewSections(visible) }
    val locations=remember(visible) { visible.map { it.parent }.filter { it.isNotBlank() }.distinct() }
    val copies=remember(visible) { visible.filter { it.group!=null && it.reasons.any { r -> r=="内容重复" || r=="重复下载" } } }
    val copyLocations=remember(copies) { copies.map { it.parent }.filter { it.isNotBlank() }.distinct() }
    var action by remember { mutableStateOf("") }
    fun pick(which:String) {
        val dirs=if(which=="分类") locations else copyLocations
        if(dirs.size!=1) action=which
        else (if(which=="分类") scan else duplicates)(Uri.parse(dirs.single()))
    }
    if(action.isNotEmpty()) {
        val folders=if(action=="分类") locations else copyLocations
        val launch=if(action=="分类") scan else duplicates
        AlertDialog(onDismissRequest={ action="" },title={ Text("选择"+action+"范围") },text={
            LazyColumn(Modifier.heightIn(max=360.dp)) {
                items(folders) { path ->
                    TextButton(onClick={ launch(Uri.parse(path)) },modifier=Modifier.fillMaxWidth()) {
                        Text(displayPath(Uri.parse(path)))
                    }
                }
            }
        },confirmButton={ TextButton(onClick={ launch(null) }) { Text("全部可访问文件") } },
        dismissButton={ TextButton(onClick={ action="" }) { Text("返回") } })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text("整理建议 · ${visible.size} 份", style = t.titleLarge) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                item {
                    Text("仅读取和分析。分类、移动和回收由你确认。",style=t.bodySmall)
                    if (visible.any { "长期未使用" in it.reasons }) Text("长期未使用为估计值，依据 180 天内的修改时间和矩存内打开记录，无法判断其他应用的使用情况。",style=t.bodySmall)
                    if (visible.any { "版本冲突" in it.reasons }) Text("版本冲突表示同目录下名称相近、内容不同。请自行确认要保留的版本。",style=t.bodySmall)
                    Text("不再推荐此类建议",style=t.titleSmall,modifier=Modifier.padding(top=8.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        visible.flatMap { it.reasons }.distinct().forEach { reason ->
                            AssistChip(onClick={ onMute(reason) },label={ Text("关闭 · "+reason) })
                        }
                    }
                }
                if (bytes > 0) item {
                    Text("每组保留一份，清空回收站里的多余副本后，预计能腾出 " +
                        Formatter.formatFileSize(context, bytes) + "。", style = t.bodySmall)
                }
                sections.forEach { section ->
                    item {
                        Text("${section.title}  ${section.entries.size} 份", color = c.primary, style = t.titleSmall,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    }
                    items(section.entries, key = { it.key }) { review ->
                        val details = buildList {
                            if (review.size >= 0) add(Formatter.formatFileSize(context, review.size))
                            if (review.group != null) addAll(review.reasons - "内容重复")
                            else addAll(review.reasons.drop(1))
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                                Text(review.name, style = t.bodyMedium, color = c.onSurface)
                                if(review.parent.isNotBlank()) TextButton(onClick={ locate(review.parent) },contentPadding=PaddingValues(0.dp)) {
                                    Text(displayPath(Uri.parse(review.parent)),style=t.bodySmall)
                                }
                                if (details.isNotEmpty()) {
                                    Text(details.joinToString(" · "), Modifier.padding(top = 3.dp), style = t.bodySmall)
                                }
                            }
                            TextButton(onClick = { onIgnore(review) }) { Text("忽略") }
                        }
                        HorizontalDivider(color = c.outlineVariant.copy(alpha = .55f))
                    }
                }
                item { TextButton(onClick = onLater) { Text("24 小时内不再提醒") } }
            }
        },
        confirmButton = { Button(onClick = { pick("分类") }) { Text("去分类") } },
        dismissButton = {
            if(copies.isNotEmpty()) TextButton(onClick={pick("查重")}) { Text("核对这些副本") }
            else TextButton(onClick=onDismiss) { Text("关闭") }
        }
    )
}
