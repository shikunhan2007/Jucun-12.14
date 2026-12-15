package com.jucun.core.ui.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jucun.core.database.JucunDao
import com.jucun.core.model.FileInfo
import com.jucun.core.scanner.*
import kotlinx.coroutines.*
import org.json.JSONArray
import java.text.DateFormat
import java.util.Date

private fun date(value: Long) = if (value > 0) DateFormat.getDateTimeInstance(2,3).format(Date(value)) else "时间未知"
private fun size(ctx: Context,f: FileInfo) = if (f.size < 0) "大小未知" else Formatter.formatFileSize(ctx,f.size)
private fun location(value: String) = displayPath(Uri.parse(value))

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FilesScreen(dao: JucunDao,openResult: (String) -> Unit,directoryStack: SnapshotStateList<String>,
                classify: (Uri?) -> Unit,duplicates: (Uri?) -> Unit,onBack: () -> Unit) {
    val ctx = LocalContext.current
    val phone = rememberPhoneAccess()
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("library_marks",Context.MODE_PRIVATE) }
    var stars by remember { mutableStateOf(prefs.getStringSet("stars",emptySet()).orEmpty().toSet()) }
    var recent by remember { mutableStateOf(runCatching {
        val data = JSONArray(prefs.getString("recent","[]"))
        List(data.length()) { data.getString(it) }
    }.getOrDefault(emptyList())) }
    var version by remember { mutableIntStateOf(0) }
    val roots = remember(version,phone) { if (phone) volumes(ctx).map { Uri.fromFile(it) } else libraryRoots(ctx) }
    val parent = directoryStack.lastOrNull()
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf("目录") }
    var type by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf("名称") }
    var localSort by rememberSaveable { mutableStateOf(false) }
    var desc by rememberSaveable { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf<FileInfo?>(null) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var busy by remember { mutableStateOf(false) }
    var work by remember { mutableStateOf<Job?>(null) }
    var message by remember { mutableStateOf("") }
    var source by remember { mutableStateOf(emptyList<FileInfo>()) }
    var rows by remember { mutableStateOf(emptyList<FileInfo>()) }
    val global = tab != "目录" || query.isNotBlank() || type.isNotEmpty() || category.isNotEmpty() || (parent == null && localSort)
    val rules = remember { readRules(ctx) }
    val labels = remember(rules) { rules.filter { it.parent.isEmpty() }.flatMap { root ->
        listOf(root.name) + rules.filter { it.parent == root.name }.map { it.label }
    } + "未分类" }
    fun reset() { localSort = false; tab = "目录"; query = ""; type = ""; category = ""; chosen = emptySet() }
    fun enter(uri: String) {
        if (parent != uri) directoryStack.add(uri)
        reset()
    }
    fun back() {
        when {
            work != null -> work?.cancel()
            chosen.isNotEmpty() -> chosen = emptySet()
            global -> reset()
            parent != null -> directoryStack.removeAt(directoryStack.lastIndex)
            else -> onBack()
        }
    }
    BackHandler { back() }
    fun mark(keys: Set<String>,add: Boolean) {
        stars = if (add) stars + keys else stars - keys
        prefs.edit().putStringSet("stars",stars.toSet()).apply()
        chosen = emptySet()
        message = if (add) "已收藏 ${keys.size} 份" else "已取消收藏 ${keys.size} 份"
    }
    fun launch(f: FileInfo) {
        try {
            val uri = Uri.parse(f.uri)
            val target = if (uri.scheme == "file") ViewDocumentProvider.issue(ctx,uri,f.mimeType ?: "*/*") else uri
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(target,f.mimeType ?: "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(intent,"打开文件"))
            recent = (listOf(f.uri) + recent.filterNot { it == f.uri }).take(100)
            prefs.edit().putString("recent",JSONArray(recent).toString()).apply()
        } catch (e: Exception) { message = friendly(e) }
    }
    LaunchedEffect(phone,version,parent,global) {
        busy = true
        source = emptyList()
        rows = emptyList()
        chosen = emptySet()
        message = ""
        try {
            if (roots.isEmpty() && parent == null) return@LaunchedEffect
            val (all,skipped) = withContext(Dispatchers.IO) {
                inventory(ctx,dao,roots,parent,global) { text -> withContext(Dispatchers.Main) { message = text } }
            }
            source = all
            message = if (skipped > 0) "跳过 $skipped 项不可访问内容" else ""
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { message = friendly(e) }
        finally { busy = false }
    }
    val state = rememberLazyListState()
    LaunchedEffect(source,query,type,category,order,desc,stars,recent,tab) {
        chosen = emptySet()
        val input = source
        val result = withContext(Dispatchers.Default) {
            val matches = filterLibrary(input,query,type,category,order,desc)
            when (tab) {
                "收藏" -> matches.filter { it.uri in stars }
                "最近" -> {
                    val index = matches.associateBy { it.uri }
                    recent.mapNotNull { index[it] }
                }
                else -> matches
            }
        }
        rows = result
        state.scrollToItem(0)
    }
    val active = work == null
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"返回") }
            Text(if (global) "全部可访问文件" else parent?.let(::location) ?: "我的文件",
                Modifier.weight(1f),maxLines = 2,overflow = TextOverflow.Ellipsis,style = MaterialTheme.typography.titleMedium)
            IconButton(enabled = active,onClick = { version++ }) { Icon(Icons.Rounded.Refresh,"刷新") }
            IconButton(enabled = active,onClick = { dialog = "设置" }) { Icon(Icons.Rounded.Settings,"访问设置") }
        }
        OutlinedTextField(query,{ query = it; chosen = emptySet() },Modifier.fillMaxWidth(),enabled = active,
            placeholder = { Text("全局搜索文件名") },singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search,null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close,"清空") } })
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("目录","最近","收藏").forEach { name ->
                FilterChip(tab == name && (name != "目录" || !global),{
                    if (name == "目录") reset() else tab = name
                },{ Text(name) },enabled = active)
            }
            FilterChip(type.isNotEmpty(),{ dialog = "类型" },{ Text(type.ifBlank { "类型" }) },enabled = active)
            FilterChip(category.isNotEmpty(),{ dialog = "分类" },{ Text(category.ifBlank { "分类" }) },enabled = active)
            if (tab != "最近") FilterChip(false,{ dialog = "排序" },{ Text(order + if (desc) " ↓" else " ↑") },enabled = active)
        }
        if (work != null) TextButton(onClick = { work?.cancel() }) { Text("取消批量分类") }
        else if (chosen.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(onClick = { chosen = emptySet() }) { Text("取消 (${chosen.size})") }
                TextButton(onClick = { chosen = rows.filterNot { it.folder }.map { it.uri }.toSet() }) { Text("全选文件") }
                TextButton(onClick = { dialog = "指定分类" }) { Text("批量分类与整理") }
                val add = chosen.any { it !in stars }
                TextButton(onClick = { mark(chosen,add) }) { Text(if (add) "批量收藏" else "取消收藏") }
            }
        } else if (!global && roots.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton({ classify(parent?.let(Uri::parse)) },Modifier.weight(1f)) { Text(if (parent == null) "全部分类" else "分类此目录") }
                OutlinedButton({ duplicates(parent?.let(Uri::parse)) },Modifier.weight(1f)) { Text(if (parent == null) "全部查重" else "查重此目录") }
            }
        }
        if (global && tab == "目录") TextButton(onClick = { reset() },enabled = active) { Text("清除全局筛选，返回目录") }
        if (roots.isEmpty()) TextButton(onClick = { dialog = "设置" }) { Text("开启文件访问或添加目录") }
        if (busy || !active) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotBlank()) Text(message,style = MaterialTheme.typography.bodySmall,maxLines = 3)
        if (!busy) Text(if (rows.isEmpty()) "暂无匹配项" else "${rows.size} 项 · 长按文件可多选",
            style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.weight(1f),state = state) {
            items(rows,key = { it.uri }) { f ->
                val checked = f.uri in chosen
                fun toggle() { if (!f.folder) chosen = if (checked) chosen - f.uri else chosen + f.uri }
                Row(Modifier.fillMaxWidth().combinedClickable(enabled = active,onLongClick = { toggle() },
                    onClick = { when {
                        chosen.isNotEmpty() -> toggle()
                        f.folder -> enter(f.uri)
                        else -> launch(f)
                    } }).padding(vertical = 10.dp),verticalAlignment = Alignment.CenterVertically) {
                    if (chosen.isNotEmpty() && !f.folder) Checkbox(checked,null)
                    else Icon(if (f.folder) Icons.Rounded.Folder else Icons.Rounded.Description,null,tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(f.name,maxLines = 2,overflow = TextOverflow.Ellipsis)
                        if (!f.folder) Text("${size(ctx,f)} · ${f.label}",style = MaterialTheme.typography.bodySmall)
                        if (global) Text(f.parentUri?.let(::location).orEmpty(),style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,overflow = TextOverflow.Ellipsis)
                    }
                    if (!f.folder && f.uri in stars) Icon(Icons.Rounded.Star,"已收藏",tint = MaterialTheme.colorScheme.primary)
                    IconButton(onClick = { detail = f },enabled = active) { Icon(Icons.Rounded.Info,"属性") }
                }
                HorizontalDivider()
            }
        }
    }
    detail?.let { f ->
        AlertDialog(onDismissRequest = { detail = null },title = { Text(f.name) },text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(f.kind() + " · " + date(f.lastModified))
                if (!f.folder) Text("${size(ctx,f)} · ${f.mimeType ?: "类型未知"} · ${f.label}")
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(if (f.uri.startsWith("file:")) location(f.uri) else "文档位置 · ${location(f.uri)} · ${f.uri}")
                }
                if (!f.folder) TextButton(onClick = { mark(setOf(f.uri),f.uri !in stars); detail = null }) {
                    Text(if (f.uri in stars) "取消收藏" else "收藏文件")
                }
                f.parentUri?.let { dir -> TextButton(onClick = { enter(dir); detail = null }) { Text("打开所在目录") } }
            }
        },confirmButton = { TextButton(onClick = { detail = null }) { Text("关闭") } })
    }
    if (dialog.isNotBlank()) AlertDialog(onDismissRequest = { dialog = "" },title = { Text(dialog) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            if (dialog == "设置") {
                AccessSettings(phone)
                if (!phone) FolderPickerButton("添加目录") {
                    if (FolderPicker(ctx).handleResult(it,false) != null) { reset(); directoryStack.clear(); version++ }
                    else message = "未取得读取权限"
                    dialog = ""
                }
            } else {
                val options = when (dialog) {
                    "类型" -> listOf("","文档","图片","视频","音频","压缩包","其他")
                    "排序" -> listOf("名称 ↑","名称 ↓","日期 ↓","日期 ↑","大小 ↓","大小 ↑")
                    "分类" -> listOf("") + labels
                    else -> labels
                }
                if (dialog == "指定分类") Text("为 ${chosen.size} 份文件保存分类。后续移动需另行确认。")
                options.forEach { option ->
                    TextButton(onClick = {
                        when (dialog) {
                            "类型" -> type = option
                            "排序" -> { localSort = parent == null; order = option.substringBefore(' '); desc = option.endsWith("↓") }
                            "分类" -> category = option
                            else -> {
                                val snapshot = rows.filter { it.uri in chosen }
                                work = scope.launch {
                                    try {
                                        val id = assign(ctx,dao,snapshot,option.substringBefore('/'),option.substringAfter('/',"")) {
                                            withContext(Dispatchers.Main) { message = it }
                                        }
                                        chosen = emptySet()
                                        version++
                                        openResult(id)
                                    } catch (e: CancellationException) { message = "已停止批量分类" }
                                    catch (e: Exception) { message = friendly(e) }
                                    finally { work = null }
                                }
                            }
                        }
                        dialog = ""
                    },modifier = Modifier.fillMaxWidth()) { Text(option.ifEmpty { "全部" }) }
                }
            }
        } },confirmButton = { TextButton(onClick = { dialog = "" }) { Text("关闭") } })
}
