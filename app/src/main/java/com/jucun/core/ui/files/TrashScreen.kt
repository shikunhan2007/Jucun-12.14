package com.jucun.core.ui.files

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import com.jucun.core.ui.theme.*
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jucun.core.scanner.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.text.DateFormat
import java.util.Date

@Composable
internal fun TrashScreen(grants: ()->Unit,back: ()->Unit) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var rows by remember { mutableStateOf(emptyList<Ticket>()) }
    var ids by remember { mutableStateOf(emptySet<String>()) }
    var refresh by remember { mutableIntStateOf(0) }
    var deletedFolders by remember { mutableStateOf(emptyList<CatalogFolder>()) }
    var restoreFolder by remember { mutableStateOf<CatalogFolder?>(null) }
    var busy by remember { mutableStateOf(true) }
    var stop by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf("") }
    var targets by remember { mutableStateOf(emptyList<Ticket>()) }
    var dir by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var second by remember { mutableStateOf(false) }
    var word by remember { mutableStateOf("") }
    val selected=remember(rows,ids) { rows.filter { it.id in ids } }
    val knownSize=remember(rows) { rows.sumOf { it.bytes.coerceAtLeast(0) } }
    val format=remember { DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT) }
    LaunchedEffect(refresh) {
        busy=true
        ids=emptySet()
        try {
            rows=withContext(Dispatchers.IO) {
                moveLock.withLock {
                    val r=Recovery(ctx)
                    r.reconcile()
                    r.docs.journal.tickets().filter { it.trash }
                }
            }
            deletedFolders=FolderCatalog(ctx).list().filter { it.original!=null }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { rows=emptyList(); result="读取记录失败 · "+friendly(e) }
        finally { busy=false }
    }
    fun preview(files: List<Ticket>,erase: Boolean=false,folder: String?=null) {
        targets=files
        dir=folder
        deleting=erase
        second=false
        word=""
    }
    restoreFolder?.let { folder ->
        FolderManager(folder,close={restoreFolder=null}) {
            result="已恢复到 "+it.to.path
            restoreFolder=null
            refresh++
        }
    }
    BackHandler(busy) { stop=true }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        SectionHeader("回收站",back,!busy) {
            IconButton(onClick=grants,enabled=!busy) { Icon(Icons.Rounded.FolderShared,"目录权限") }
            IconButton(onClick={refresh++},enabled=!busy) { Icon(Icons.Rounded.Refresh,"刷新") }
        }
        Column(Modifier.fillMaxWidth().background(heroBrush(),MaterialTheme.shapes.extraLarge).padding(18.dp)) {
            BlockTitle(Icons.Rounded.RestoreFromTrash,Accent.Mint,"${rows.size} 份文件  ·  "+bytes(ctx,knownSize),
                if(deletedFolders.isEmpty()) "按已知大小统计，回收站不会自动清空。" else "另有 ${deletedFolders.size} 个文件夹，单独恢复，不参与清空。",solid=true)
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (progress.isNotBlank()) TextButton(onClick={ stop=true }) { Text(progress+if(stop) " · 即将停止" else " · 安全停止") }
        if (result.isNotBlank()) Text(result,Modifier.heightIn(max=84.dp).verticalScroll(rememberScrollState()))
        if (rows.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically) {
            Checkbox(ids.size==rows.size,{ ids=if(it) rows.map { t->t.id }.toSet() else emptySet() },enabled=!busy)
            Text("全选 · 已选 ${ids.size}",Modifier.weight(1f))
            TextButton(onClick={ preview(rows,true) },enabled=!busy && rows.none { it.pending }) { Text(if(deletedFolders.isEmpty()) "清空回收站" else "仅清空文件",color=MaterialTheme.colorScheme.error) }
        }
        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            items(deletedFolders,key={it.uri}) { item ->
                Surface(onClick={restoreFolder=item},enabled=!busy,shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                        BlockTitle(Icons.Rounded.Folder,Accent.Gold,"文件夹 · "+folderTitle(item.original!!).substringAfterLast('/'),
                            folderTitle(item.original),Modifier.weight(1f))
                        Text("恢复",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (rows.isEmpty() && deletedFolders.isEmpty() && !busy && result.isEmpty()) item { BlockTitle(Icons.Rounded.TaskAlt,Accent.Mint,"回收站为空","移入回收站的文件会在这里显示。",Modifier.padding(20.dp)) }
            items(rows,key={ it.id }) { t ->
                fun toggle() { ids=if(t.id in ids) ids-t.id else ids+t.id }
                Card(onClick=::toggle,enabled=!busy,modifier=Modifier.fillMaxWidth(),
                    colors=CardDefaults.cardColors(containerColor=if(t.id in ids) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.padding(10.dp)) {
                        Checkbox(t.id in ids,null,Modifier.padding(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.name,style=MaterialTheme.typography.titleMedium)
                            Text(bytes(ctx,t.bytes)+" · "+format.format(Date(t.time))+" · "+t.category.ifBlank { "未记录分类" },style=MaterialTheme.typography.bodySmall)
                            Text(remember(t.from) { "原目录 "+displayPath(Uri.parse(t.from)) },style=MaterialTheme.typography.bodySmall)
                            if (t.pending) Text("待核对 · 请检查权限后刷新或继续恢复",color=MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        if (selected.isNotEmpty() && !busy) {
            if (selected.map { Uri.parse(it.to).scheme }.distinct().size > 1)
                Text("要指定恢复目录，请分开选择手机文件和授权目录文件。",style=MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Button(onClick={ preview(selected) },enabled=selected.none { it.purging }) { Text("恢复") }
                if (selected.none { it.pending }) {
                    if (selected.all { Uri.parse(it.to).scheme=="file" })
                        PhoneDirectoryPicker("恢复到…",true) { preview(selected,folder=it.toString()) }
                    else if (selected.all { Uri.parse(it.to).scheme=="content" })
                        FolderPickerButton("恢复到…",true) { uri ->
                            val dest=runCatching { FolderPicker(ctx).handleResult(uri)?.let { docRoot(ctx,it)?.uri } }.getOrNull()
                            if (dest!=null) preview(selected,folder=dest.toString()) else result="未取得目录权限"
                        }
                    TextButton(onClick={ preview(selected,true) }) { Text("永久删除",color=MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    if (targets.isNotEmpty()) AlertDialog(onDismissRequest={ targets=emptyList() },
        title={ Text(if(second) "最后确认" else if (deleting) "永久删除 ${targets.size} 份文件？" else "恢复 ${targets.size} 份文件？") },
        text={
            Column {
                if (deleting) Text("永久删除后无法撤销。",color=MaterialTheme.colorScheme.error)
                else Text("遇到同名文件会跳过，不覆盖。")
                if (second) OutlinedTextField(word,{ word=it },label={ Text("输入“删除”确认") },singleLine=true)
                else LazyColumn(Modifier.heightIn(max=300.dp)) {
                    items(targets) { t ->
                        Text(t.name+"\n"+displayPath(Uri.parse(if(deleting) t.from else dir ?: t.destination)),Modifier.padding(vertical=5.dp))
                    }
                }
            }
        },dismissButton={ TextButton(onClick={ targets=emptyList() }) { Text("取消") } },
        confirmButton={ TextButton(enabled=!second || word=="删除",onClick={
            if (deleting && !second) second=true
            else {
                val jobs=targets
                targets=emptyList()
                busy=true
                stop=false
                result=""
                scope.launch {
                    val errors=mutableListOf<String>()
                    var done=0
                    try {
                        for (t in jobs) {
                            if (stop) break
                            progress="处理中 ${done+errors.size+1}/${jobs.size}"
                            try {
                                withContext(Dispatchers.IO) {
                                    moveLock.withLock {
                                        withContext(NonCancellable) {
                                            val r=Recovery(ctx)
                                            if (deleting) r.purge(t) else r.restore(t,dir)
                                        }
                                    }
                                }
                                done++
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { errors.add(t.name+" · "+friendly(e)) }
                        }
                        result=(if(deleting) "已永久删除" else "已恢复")+" $done 份 · 失败 ${errors.size} · 未执行 ${jobs.size-done-errors.size}"+errors.joinToString("\n",prefix="\n")
                    } finally { progress=""; refresh++ }
                }
            }
        }) { Text(if(second) "永久删除" else if(deleting) "下一步" else "确认恢复") } })
}
