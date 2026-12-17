package com.jucun.core.ui.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jucun.core.database.JucunDao
import com.jucun.core.ui.theme.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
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
internal fun FilesScreen(locate:(String)->Unit,positions: BrowsePositions, initialTab: String="目录",returnAtRoot: Boolean=false, dao: JucunDao,openResult: (String) -> Unit,directoryStack: SnapshotStateList<String>,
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
    var smart by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(initialTab) }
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
    fun reset() { smart = false; localSort = false; tab = "目录"; query = ""; type = ""; category = ""; chosen = emptySet() }
    fun enter(uri: String) {
        if (parent != uri) directoryStack.add(uri)
        reset()
    }
    fun back() {
        when {
            work != null -> work?.cancel()
            chosen.isNotEmpty() -> chosen = emptySet()
            tab==initialTab && initialTab!="目录" && query.isEmpty() && type.isEmpty() && category.isEmpty() -> onBack()
            global -> reset()
            returnAtRoot && directoryStack.size<=1 -> onBack()
            parent != null -> directoryStack.removeAt(directoryStack.lastIndex)
            else -> onBack()
        }
    }
    BackHandler { back() }
    fun mark(keys: Set<String>,add: Boolean) {
        stars = if (add) stars + keys else stars - keys
        val editor=prefs.edit().putStringSet("stars",stars.toSet())
        if (add) rows.filter { it.uri in keys && it.uri.startsWith("content:") }.forEach {
            editor.putString("parent:"+it.uri,it.parentUri)
        }
        editor.apply()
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
            prefs.edit().putString("parent:"+f.uri,f.parentUri).putString("recent",JSONArray(recent).toString()).putLong("opened:"+f.uri,System.currentTimeMillis()).apply()
        } catch (e: Exception) { message = friendly(e) }
    }
    val bookmarks=remember(tab,recent,stars) { when(tab) {
        "最近" -> recent.toSet()
        "收藏" -> stars
        else -> null
    } }
    val dataKey=remember(phone,version,parent,global,bookmarks) { Any() }
    var loaded by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(dataKey) {
        busy = true
        source = emptyList()
        rows = emptyList()
        chosen = emptySet()
        message = ""
        try {
            if (roots.isEmpty() && parent == null && bookmarks==null) return@LaunchedEffect
            val (all,skipped) = withContext(Dispatchers.IO) {
                val progress: suspend (String)->Unit = { text -> withContext(Dispatchers.Main) { message=text } }
                if (bookmarks!=null) markedInventory(ctx,dao,roots,bookmarks,progress)
                else inventory(ctx,dao,roots,parent,global,progress)
            }
            source = all
            message = if (skipped > 0) "跳过 $skipped 项不可访问内容" else ""
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { message = friendly(e) }
        finally { if (isActive) { busy=false; loaded=dataKey } }
    }
    val listKey=browserListKey(if(global) null else parent,tab,query,type,category,order,desc,smart)
    val state=remember(listKey,dataKey) { LazyListState() }
    var restored by remember(listKey,dataKey) { mutableStateOf(false) }
    DisposableEffect(state) {
        onDispose {
            if (restored) positions.save(listKey,state.firstVisibleItemIndex,state.firstVisibleItemScrollOffset)
        }
    }
    var filtering by remember { mutableStateOf(false) }
    val searchStars = if (tab == "收藏") stars else emptySet()
    val searchRecent = if (tab == "最近") recent else emptyList()
    val search = remember(smart,query,source,type,category,order,desc,tab,version,phone,searchStars,searchRecent) {
        if (smart && query.isNotBlank()) SearchSession(parseSearch(query)) else null
    }
    val intent = search?.intent
    val extra = search?.extra.orEmpty()
    var documents by remember(search,intent) { mutableStateOf(emptyList<FileInfo>()) }
    var reasons by remember(search,intent) { mutableStateOf(emptyMap<String,LocalHit>()) }
    LaunchedEffect(loaded,dataKey,source,query,type,category,order,desc,searchStars,searchRecent,tab,search,intent,extra,localSort) {
        if(loaded!=dataKey) return@LaunchedEffect
        filtering=true
        chosen = emptySet()
        if(query.isNotBlank()) delay(180)
        val input = source
        val (result, pool, ranked) = withContext(Dispatchers.Default) {
            val matches = filterLibrary(input,if (intent == null) query else "",type,category,order,desc)
            val selected = when (tab) {
                "收藏" -> matches.filter { it.uri in searchStars }
                "最近" -> {
                    val index = matches.associateBy { it.uri }
                    searchRecent.mapNotNull { index[it] }
                }
                else -> matches
            }
            val hits = mutableMapOf<String,LocalHit>()
            val candidates = mutableListOf<FileInfo>()
            val emptyIntent = intent?.summary.isNullOrEmpty()
            val found = if (intent == null) selected else selected.filter { file ->
                ensureActive()
                if (emptyIntent || !intent.accepts(file)) return@filter false
                val byName = intent.metadata(file)
                if (byName == null && file.searchExt() in searchable) candidates.add(file)
                val hit = byName ?: extra[file.uri] ?: return@filter false
                hits[file.uri] = hit
                true
            }.let { if (localSort || tab == "最近") it else it.sortedByDescending { f -> hits[f.uri]?.score } }
            Triple(found,candidates,hits)
        }
        documents = pool
        reasons = ranked
        rows = result
        filtering=false
        if (!restored) {
            val (index,offset)=positions.read(listKey,result.size)
            state.requestScrollToItem(index,offset)
            restored=true
        }
    }
    val active = work == null && search?.job == null
    val ready=active && !filtering && !busy && loaded==dataKey
    val focus = LocalFocusManager.current
    // 滚动时搜索选项可以移出屏幕，任务仍跟随当前搜索条件。
    DisposableEffect(search) { onDispose { search?.job?.cancel() } }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"返回") }
            Text(if (tab!="目录") tab else if (global) "全部可访问文件" else parent?.let(::location)?.substringAfterLast('/') ?: "我的文件",
                Modifier.weight(1f),maxLines = 2,overflow = TextOverflow.Ellipsis,style = MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            IconButton(enabled = active,onClick = { version++ }) { Icon(Icons.Rounded.Refresh,"刷新") }
            IconButton(enabled = active,onClick = { dialog = "设置" }) { Icon(Icons.Rounded.Settings,"访问设置") }
        }
        if (chosen.isEmpty() && work==null) OutlinedTextField(
            value = query, onValueChange = { query = it; chosen = emptySet() },
            modifier = Modifier.fillMaxWidth(), enabled = active, singleLine = true,
            shape = MaterialTheme.shapes.large,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.5f),
                unfocusedContainerColor=MaterialTheme.colorScheme.surface,
                focusedContainerColor=MaterialTheme.colorScheme.surface,
                unfocusedLeadingIconColor=MaterialTheme.colorScheme.onSurfaceVariant
            ),
            placeholder = {
                Text(if (smart) "例如：上个月的高数 PDF" else "输入文件名",
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    if (active && query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close,"清空搜索") }
                    TextButton(onClick={ smart=!smart; chosen=emptySet() },enabled=active) {
                        Icon(Icons.Rounded.AutoAwesome,null,Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if(smart) "改用文件名" else "一句话找")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
        )
        if (work != null) TextButton(onClick = { work?.cancel() }) { Text("取消批量分类") }
        else if (chosen.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(onClick = { chosen = emptySet() }) { Text("取消 (${chosen.size})") }
                TextButton(enabled=ready,onClick = { chosen = rows.filterNot { it.folder }.map { it.uri }.toSet() }) { Text("全选文件") }
                TextButton(onClick = { dialog = "指定分类" }) { Text("批量分类与整理") }
                val add = chosen.any { it !in stars }
                TextButton(onClick = { mark(chosen,add) }) { Text(if (add) "批量收藏" else "取消收藏") }
            }
        }
        if (busy || filtering || !active) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f), state = state, contentPadding = PaddingValues(vertical = 8.dp)) {
            item {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if(parent!=null && !global && chosen.isEmpty()) Text(location(parent),style=MaterialTheme.typography.bodySmall,
                        color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if (smart && query.isBlank()) Text(
                        "时间按修改日期算。“下载”只查下载文件夹。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (search != null && !busy) SearchTools(search, documents, work == null && chosen.isEmpty(), scope)
                    if(chosen.isEmpty()) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            listOf("目录","最近","收藏").forEach { name ->
                                FilterChip(tab==name,{
                                    focus.clearFocus()
                                    if(name=="目录") reset() else tab=name
                                },{ Text(name) },enabled=active,shape=MaterialTheme.shapes.small,
                                    colors=FilterChipDefaults.filterChipColors(
                                        containerColor=MaterialTheme.colorScheme.surface,
                                        selectedContainerColor=MaterialTheme.colorScheme.primary,
                                        selectedLabelColor=MaterialTheme.colorScheme.onPrimary),
                                    border=null)
                            }
                        }
                        TextButton(onClick={ focus.clearFocus(); dialog="筛选与排序" },enabled=active) {
                            Icon(Icons.Rounded.Tune,null,Modifier.size(18.dp))
                            Text(if(type.isNotEmpty() || category.isNotEmpty() || localSort || order!="名称" || desc) "已筛选" else "筛选")
                        }
                    }
                    if(type.isNotEmpty() || category.isNotEmpty()) Text(
                        listOf(type,category).filter { it.isNotEmpty() }.joinToString(" · "),
                        style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                    if (work == null && chosen.isEmpty() && !global && roots.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilledTonalButton({ classify(parent?.let(Uri::parse)) },Modifier.weight(1f)) { Text(if (parent == null) "全部分类" else "分类此目录") }
                            OutlinedButton({ duplicates(parent?.let(Uri::parse)) },Modifier.weight(1f)) { Text(if (parent == null) "全部查重" else "查重此目录") }
                        }
                    }
                    if (roots.isEmpty()) TextButton(onClick = { dialog = "设置" }) { Text("开启文件访问或添加目录") }
                    if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val summary = when {
                            busy || filtering -> "正在查找文件…"
                            rows.isEmpty() && tab=="收藏" && stars.isEmpty() -> "还没有收藏。长按文件即可收藏。"
                            rows.isEmpty() && tab=="最近" && recent.isEmpty() -> "从矩存打开文件后，会显示在这里。"
                            rows.isEmpty() && search != null && search.intent.terms.isNotEmpty() && documents.size > search.checked ->
                                "暂时没找到，可以搜正文"
                            rows.isEmpty() -> "没有找到文件"
                            global -> "找到 ${rows.size} 项"
                            else -> "${rows.size} 项 · 长按文件可多选"
                        }
                        Text(summary, Modifier.weight(1f).padding(vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (global && (tab == "目录" || category.isNotEmpty() || type.isNotEmpty() || query.isNotEmpty())) TextButton(onClick = { val keepTab=tab; reset(); tab=keepTab }, enabled = active) { Text("清除筛选") }
                    }
                }
            }
            items(rows,key = { it.uri },contentType={ it.kind() }) { f ->
                val checked = f.uri in chosen
                fun toggle() { if (!f.folder) chosen = if (checked) chosen - f.uri else chosen + f.uri }
                Row(Modifier.fillMaxWidth().padding(vertical=3.dp).clip(MaterialTheme.shapes.medium)
                    .background(if(checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                    .combinedClickable(enabled = ready,onLongClick = { focus.clearFocus(); toggle() },
                    onClick = { when {
                        chosen.isNotEmpty() -> toggle()
                        f.folder -> enter(f.uri)
                        else -> launch(f)
                    } }).padding(start=12.dp,top=8.dp,bottom=8.dp),verticalAlignment = Alignment.CenterVertically) {
                    if (chosen.isNotEmpty() && !f.folder) Checkbox(checked,null)
                    else FileBadge(f)
                    FileDescription(f,global,reasons[f.uri]?.why,Modifier.weight(1f))
                    if (!f.folder && f.uri in stars) Icon(Icons.Rounded.Star,"已收藏",Modifier.size(19.dp),tint=Accent.Gold.ink)
                    IconButton(onClick = { detail = f },enabled = ready) { Icon(Icons.Rounded.MoreVert,"更多操作",tint=MaterialTheme.colorScheme.onSurfaceVariant) }
                }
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
                if (f.folder) {
                    TextButton(onClick={ detail=null; classify(Uri.parse(f.uri)) }) { Text("分类此目录") }
                    TextButton(onClick={ detail=null; duplicates(Uri.parse(f.uri)) }) { Text("查重此目录") }
                }
                f.parentUri?.let { dir -> TextButton(onClick = { if(global) locate(dir) else enter(dir); detail = null }) { Text("打开所在目录") } }
            }
        },confirmButton = { TextButton(onClick = { detail = null }) { Text("关闭") } })
    }
    if (dialog.isNotBlank()) AlertDialog(onDismissRequest = { dialog = "" },title = { Text(dialog) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            if(dialog=="筛选与排序") {
                if (tab=="目录") Text("筛选会查找全部可访问文件",style=MaterialTheme.typography.bodySmall)
                val options=listOf("类型" to type.ifBlank { "全部" },"分类" to category.ifBlank { "全部" }) +
                    if(tab=="最近") emptyList() else listOf("排序" to (order+if(desc) " ↓" else " ↑"))
                options.forEach { (label,value) ->
                    TextButton(onClick={dialog=label},modifier=Modifier.fillMaxWidth()) {
                        Text(label)
                        Spacer(Modifier.weight(1f))
                        Text(value)
                        Icon(Icons.Rounded.ChevronRight,null)
                    }
                }
                TextButton(onClick={ type="";category="";order="名称";desc=false;localSort=false;dialog="" }) { Text("恢复默认") }
            } else if (dialog == "设置") {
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

@Composable
private fun FileDescription(f: FileInfo, global: Boolean, why: String?, modifier: Modifier) {
    val ctx=LocalContext.current
    val configuration=LocalConfiguration.current
    val t=MaterialTheme.typography
    val c=MaterialTheme.colorScheme
    Column(modifier.padding(start=12.dp,end=4.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
        Text(f.name,style=t.bodyLarge,fontWeight=FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis)
        if (!f.folder) {
            val sizeText=remember(f.size,configuration) { size(ctx,f) }
            Text("$sizeText · ${f.label}",style=t.bodySmall,color=c.onSurfaceVariant)
        }
        if (why!=null) Text(why,style=t.labelMedium,color=c.primary)
        if (global) Text(remember(f.parentUri) { f.parentUri?.let(::location).orEmpty() },
            style=t.bodySmall,color=c.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
internal fun FileBadge(f: FileInfo) {
    val kind=remember(f.mimeType,f.name) { f.kind() }
    val (icon,tint)=remember(kind,f.name) {
        when(kind) {
            "目录" -> Icons.Rounded.Folder to Accent.Gold
            "图片" -> Icons.Rounded.Image to Accent.Mint
            "视频" -> Icons.Rounded.Movie to Accent.Violet
            "音频" -> Icons.Rounded.MusicNote to Accent.Coral
            "压缩包" -> Icons.Rounded.Inventory2 to Accent.Gold
            else -> when(f.name.substringAfterLast('.',"").lowercase()) {
                "pdf" -> Icons.Rounded.PictureAsPdf to Accent.Coral
                "xls","xlsx","csv" -> Icons.Rounded.TableChart to Accent.Mint
                "ppt","pptx" -> Icons.Rounded.Slideshow to Accent.Gold
                else -> Icons.Rounded.Description to Accent.Blue
            }
        }
    }
    AccentIcon(icon,tint,42.dp)
}
