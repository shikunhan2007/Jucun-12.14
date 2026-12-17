package com.jucun.core.ui.files

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jucun.core.database.JucunDatabase
import com.jucun.core.model.FileInfo
import com.jucun.core.scanner.*
import com.jucun.core.ui.home.ActionRow
import com.jucun.core.ui.theme.*
import com.jucun.core.util.Sha256Utils
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.util.UUID

internal fun bytes(ctx: Context,n: Long) = if (n < 0) "未知" else Formatter.formatFileSize(ctx,n)
internal fun largeFiles(files: List<FileInfo>, mb: Int) = files.filter { it.size >= mb * 1_000_000L }
    .sortedByDescending { it.size }
internal fun breakdown(files: List<FileInfo>,by: String): List<Pair<String,Long>> {
    val counts = mutableMapOf<String,Long>()
    for (f in files) {
        val k = when (by) {
            "分类" -> f.category.ifBlank { "未分类" }
            "目录" -> f.parentUri.orEmpty()
            else -> f.kind()
        }
        counts[k] = counts.getOrDefault(k,0L) + f.size.coerceAtLeast(0)
    }
    return counts.toList().sortedByDescending { it.second }
}

@Composable
internal fun Capacity(open: ()->Unit) {
    val ctx = LocalContext.current
    val stat = remember { runCatching { StatFs(Environment.getExternalStorageDirectory().path) }.getOrNull() }
    Card(onClick=open,modifier=Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.extraLarge,
        colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().background(heroBrush()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Icon(Icons.Rounded.Storage,null,Modifier.padding(end=8.dp).size(20.dp),tint=MaterialTheme.colorScheme.primary)
                Text("内部存储",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                Text("空间分析  ›",color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelLarge)
            }
            if (stat != null) {
                val used = stat.totalBytes - stat.availableBytes
                Text("可用 "+bytes(ctx,stat.availableBytes),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                LinearProgressIndicator(progress={ used.toFloat()/stat.totalBytes.coerceAtLeast(1) },
                    modifier=Modifier.fillMaxWidth().height(8.dp),trackColor=MaterialTheme.colorScheme.surface)
                Text("已用 ${bytes(ctx,used)}  /  共 ${bytes(ctx,stat.totalBytes)}",style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun OrganizeHub(go: (String)->Unit) {
    @Composable fun Tile(icon: ImageVector,title: String,route: String,modifier: Modifier) {
                Card(onClick={ go(route) },modifier=modifier,shape=MaterialTheme.shapes.large,colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.padding(horizontal=12.dp,vertical=18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        AccentIcon(icon,when(route) {
                            "duplicates" -> Accent.Violet
                            "large" -> Accent.Gold
                            "classify" -> Accent.Blue
                            else -> Accent.Mint
                        },36.dp)
                        Text(title,style=MaterialTheme.typography.titleMedium)
                    }
                }
            }
    LazyColumn(contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item { Text("智能整理",style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold) }
        item { Capacity { go("space") } }
        item { Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Tile(Icons.Rounded.ContentCopy,"重复文件","duplicates",Modifier.weight(1f))
            Tile(Icons.Rounded.Folder,"大文件","large",Modifier.weight(1f))
        } }
        item { Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Tile(Icons.Rounded.AutoAwesome,"智能分类","classify",Modifier.weight(1f))
            Tile(Icons.Rounded.RestoreFromTrash,"回收站","bin",Modifier.weight(1f))
        } }
        item { Text("记录与权限",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold) }
        item { ActionRow(Icons.Rounded.History,"整理历史","按批次撤销、查看失败与继续处理") { go("orders") } }
        item { ActionRow(Icons.Rounded.FolderOpen,"目录权限","管理扫描和整理可访问的目录") { go("grants") } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpaceScreen(startLarge: Boolean,locate: (String)->Unit,go: (String)->Unit,back: ()->Unit) {
    val ctx = LocalContext.current
    val phone = rememberPhoneAccess()
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var large by remember { mutableStateOf(startLarge) }
    var mb by remember { mutableIntStateOf(100) }
    var dimension by remember { mutableStateOf("类型") }
    var all by remember { mutableStateOf(emptyList<FileInfo>()) }
    var bySize by remember { mutableStateOf(emptyList<FileInfo>()) }
    var totals by remember { mutableStateOf(emptyMap<String,List<Pair<String,Long>>>()) }
    var total by remember { mutableLongStateOf(0L) }
    var trash by remember { mutableLongStateOf(0L) }
    var missing by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var stop by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var confirm by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var duplicate by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf<Job?>(null) }
    val list = rememberLazyListState()
    LaunchedEffect(phone,refresh) {
        loading = true
        bySize=emptyList()
        totals=emptyMap()
        total=0L
        trash = 0L
        missing = 0
        all = emptyList()
        selected = emptySet()
        status = "正在统计可访问文件…"
        duplicate = ""
        try {
            val pair = withContext(Dispatchers.IO) {
                val roots = if (phone) volumes(ctx).map { Uri.fromFile(it) } else libraryRoots(ctx)
                val db = JucunDatabase.getDatabase(ctx)
                val bin = moveLock.withLock { SafDocuments(ctx).journal.tickets().filter { it.trash } }
                val rows = inventory(ctx,db.jucunDao(),roots,null,true) { text -> withContext(Dispatchers.Main) { status = text } }
                val summary=listOf("类型","分类","目录").associateWith { dimension ->
                    ensureActive()
                    breakdown(rows.first,dimension)
                }
                Triple(rows to bin.sumOf { it.bytes.coerceAtLeast(0) },summary,largeFiles(rows.first,100))
            }
            all = pair.first.first.first
            missing = pair.first.first.second + all.count { it.size < 0 }
            trash = pair.first.second
            totals=pair.second
            total=totals["类型"].orEmpty().sumOf { it.second }
            bySize=pair.third
            status = ""
        } catch (e: Exception) { status = friendly(e) }
        finally { loading = false }
    }
    val rows=remember(bySize,mb) { bySize.takeWhile { it.size>=mb*1_000_000L } }
    val groups=totals[dimension].orEmpty()
    val chosen = remember(selected,rows) { if(selected.isEmpty()) emptyList() else rows.filter { it.uri in selected } }
    BackHandler(enabled=busy) { stop = true }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick=back,enabled=!busy) { Text("返回") }
            Text(if (large) "大文件管理" else "存储分析",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
            TextButton(enabled=!busy && !loading && checking == null,onClick={ refresh++ }) { Text("刷新") }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("空间分布","大文件").forEachIndexed { i,title ->
                SegmentedButton(selected=large == (i==1),onClick={ large=i==1; selected=emptySet(); scope.launch { list.scrollToItem(0) } },
                    shape=SegmentedButtonDefaults.itemShape(i,2),enabled=!busy && checking==null) { Text(title) }
            }
        }
        if (loading || busy || checking != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (status.isNotBlank()) Text(status,Modifier.padding(vertical=8.dp),maxLines=3)
        if (result.isNotBlank()) Text(result,Modifier.heightIn(max=95.dp).verticalScroll(rememberScrollState()),style=MaterialTheme.typography.bodySmall)
        if (busy) { OutlinedButton(onClick={ stop=true }) { Text(if (stop) "完成当前文件后停止" else "安全停止") } }
        else if (large) {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf(100,500,1000).forEach { limit ->
                    FilterChip(mb==limit,{ mb=limit; selected=emptySet(); scope.launch { list.scrollToItem(0) } },
                        { Text(if (limit==1000) "≥ 1 GB" else "≥ $limit MB") })
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("${chosen.size} / ${rows.size} 份",Modifier.weight(1f))
                TextButton(onClick={ selected=if (chosen.size == rows.size) emptySet() else rows.map { it.uri }.toSet() }) {
                    Text(if (selected.isNotEmpty() && chosen.size == rows.size) "取消全选" else "全选")
                }
                Button(enabled=chosen.isNotEmpty(),onClick={ confirm=true }) { Text("移入回收站") }
            }
        }
        LazyColumn(Modifier.weight(1f),state=list,contentPadding=PaddingValues(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (!phone || status.isNotEmpty() && !loading && !busy) item {
                TextButton(enabled=!busy,onClick={ go("grants") }) { Text("管理目录权限") }
            }
            if (missing>0) item { Text("有 $missing 项不可读或大小未知，统计可能不完整。") }
            if (large) {
                if (rows.isEmpty() && !loading && status.isBlank()) item { Text("当前范围没有达到阈值的文件") }
                items(rows,key={it.uri}) { f ->
                    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)) {
                        Row(Modifier.padding(10.dp)) {
                            Checkbox(f.uri in selected,{ selected=if (it) selected+f.uri else selected-f.uri },enabled=!busy)
                            Column(Modifier.weight(1f)) {
                                Text(f.name,style=MaterialTheme.typography.titleMedium)
                                Text(bytes(ctx,f.size)+" · "+f.kind(),color=MaterialTheme.colorScheme.primary)
                                f.parentUri?.let { dir ->
                                    TextButton(onClick={ locate(dir) },enabled=!busy) { Text(displayPath(Uri.parse(dir)),maxLines=2) }
                                }
                                val tree = treeOf(f.uri)
                                if (tree.scheme=="content" && !writable(ctx,tree)) FolderPickerAction("授权移动",!busy,true) {
                                    if (it==tree && FolderPicker(ctx).handleResult(it)!=null) refresh++ else result="请选回原目录"
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    Text("可访问文件 · ${all.size} 份",style=MaterialTheme.typography.titleMedium)
                    Text(bytes(ctx,total),style=MaterialTheme.typography.headlineMedium)
                    Text("只统计可读文件，排除系统受限目录和回收站。目录按直接包含的文件统计。",style=MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        listOf("类型","分类","目录").forEach { label -> FilterChip(dimension==label,{ dimension=label },{ Text(label) }) }
                    }
                }
                item {
                    ActionRow(Icons.Rounded.RestoreFromTrash,"回收站 · "+bytes(ctx,trash),"按已有记录估算，清空前仍占用空间") { go("bin") }
                    if (checking != null) TextButton(onClick={ checking?.cancel() }) { Text("取消重复空间核验") }
                    else TextButton(enabled=!loading && all.isNotEmpty(),onClick={
                        checking=scope.launch {
                            try {
                                val check = withContext(Dispatchers.IO) {
                                    val job=currentCoroutineContext().job
                                    verifyCandidates(all,{ stage -> withContext(Dispatchers.Main) { duplicate=stage } }) {
                                        Sha256Utils.calculateSha256(ctx,Uri.parse(it.uri)) { job.ensureActive() }
                                    }
                                }
                                val excess=check.files.groupBy { it.sha256 }.values.sumOf { g -> g.drop(1).sumOf { it.size.coerceAtLeast(0) } }
                                duplicate="保留每组一份后，副本约占 ${bytes(ctx,excess)}，已包含在文件总量中。跳过 ${check.skipped} 项。"
                            } catch (_: CancellationException) { duplicate="已取消" }
                            catch (e: Exception) { duplicate=friendly(e) }
                            finally { checking=null }
                        }
                    }) { Text("核验重复文件占用") }
                    if (duplicate.isNotEmpty()) Text(duplicate)
                }
                items(groups) { (key,n) ->
                    Column(Modifier.fillMaxWidth().clickable(enabled=dimension=="目录" && key.isNotEmpty()) { locate(key) }.padding(vertical=6.dp)) {
                        Row {
                            Text(if (dimension=="目录" && key.isNotEmpty()) displayPath(Uri.parse(key)) else key,Modifier.weight(1f))
                            Text(bytes(ctx,n))
                        }
                        LinearProgressIndicator(progress={ n.toFloat()/total.coerceAtLeast(1) },modifier=Modifier.fillMaxWidth().padding(top=6.dp))
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest={confirm=false},title={ Text("移入回收站？") },text={
        Column {
            Text("共 ${chosen.size} 份，${bytes(ctx,chosen.sumOf { it.size })}。移入后仍占用空间，可恢复。")
            LazyColumn(Modifier.heightIn(max=280.dp)) { items(chosen) { Text(displayPath(Uri.parse(it.uri)),Modifier.padding(vertical=5.dp)) } }
        }
    },dismissButton={ TextButton(onClick={confirm=false}) { Text("取消") } },confirmButton={
        TextButton(onClick={
            val targets=chosen
            confirm=false; busy=true; stop=false
            scope.launch {
                val batch=UUID.randomUUID().toString()
                val errors=mutableListOf<String>()
                var done=0
                try {
                    for (f in targets) {
                        if (stop) break
                        status="正在核验 ${done+errors.size+1}/${targets.size} · ${f.name}"
                        try {
                            withContext(Dispatchers.IO) {
                                val docs=SafDocuments(ctx)
                                val uri=Uri.parse(f.uri)
                                val job=currentCoroutineContext().job
                                val hash=checkNotNull(Sha256Utils.calculateSha256(ctx,uri) { job.ensureActive() })
                                moveLock.withLock {
                                    val stat=docs.children(Uri.parse(requireNotNull(f.parentUri))).firstOrNull { it.uri==uri }
                                    check(stat!=null && stat.size==f.size && stat.modified==f.lastModified) { "文件已变化，请刷新" }
                                    withContext(NonCancellable) { Recovery(ctx,docs).recycle(f.copy(sha256=hash),batch,selectedLarge=true) }
                                }
                            }
                            done++
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { errors.add(f.name+" · "+friendly(e)) }
                    }
                    result="已回收 $done 份 · 失败 ${errors.size} · 未执行 ${targets.size-done-errors.size}"+errors.joinToString("\n",prefix="\n")
                } finally { busy=false; refresh++ }
            }
        }) { Text("确认移入") }
    })
}
