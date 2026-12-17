package com.jucun.core.ui.files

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
    BackHandler(busy) { stop=true }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick=back,enabled=!busy) { Text("返回") }
            Text("回收站",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
            TextButton(onClick=grants,enabled=!busy) { Text("目录权限") }
            TextButton(onClick={ refresh++ },enabled=!busy) { Text("刷新") }
        }
        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(16.dp)) {
                Text("${rows.size} 份 · 已知大小 "+bytes(ctx,knownSize),style=MaterialTheme.typography.titleMedium)
                Text("回收文件仍占用空间，不会自动清空。待核对记录禁止永久删除。",style=MaterialTheme.typography.bodySmall)
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (progress.isNotBlank()) TextButton(onClick={ stop=true }) { Text(progress+if(stop) " · 即将停止" else " · 安全停止") }
        if (result.isNotBlank()) Text(result,Modifier.heightIn(max=84.dp).verticalScroll(rememberScrollState()))
        if (rows.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically) {
            Checkbox(ids.size==rows.size,{ ids=if(it) rows.map { t->t.id }.toSet() else emptySet() },enabled=!busy)
            Text("全选 · 已选 ${ids.size}",Modifier.weight(1f))
            TextButton(onClick={ preview(rows,true) },enabled=!busy && rows.none { it.pending }) { Text("清空回收站",color=MaterialTheme.colorScheme.error) }
        }
        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if (rows.isEmpty() && !busy && result.isEmpty()) item { Text("回收站为空",Modifier.padding(24.dp)) }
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
