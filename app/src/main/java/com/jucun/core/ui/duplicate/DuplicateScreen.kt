package com.jucun.core.ui.duplicate

import android.net.Uri
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jucun.core.database.*
import com.jucun.core.model.FileInfo
import com.jucun.core.scanner.*
import com.jucun.core.util.DuplicateFileDetector
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.util.UUID

private fun path(uri: String) = displayPath(Uri.parse(uri))

@Composable
fun DuplicateScreen(initialFolder: Uri? = null, onBusy: (Boolean) -> Unit = {}, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val phone = rememberPhoneAccess()
    var folder by remember(phone) { mutableStateOf(initialFolder?.takeIf { (it.scheme == "file") == phone }) }
    var roots by remember(phone) { mutableStateOf(if (phone) volumes(context).map { Uri.fromFile(it) } else libraryRoots(context)) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var message by remember(phone) { mutableStateOf("直接核验当前文件内容，无需先分类。") }
    var files by remember(phone) { mutableStateOf(emptyList<FileInfo>()) }
    LaunchedEffect(busy) { onBusy(busy) }
    DisposableEffect(Unit) { onDispose { onBusy(false) } }
    BackHandler(enabled = busy) { job?.cancel() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            TextButton(onClick = onBack,enabled = !busy) { Text("返回") }
            Text("重复文件", style = MaterialTheme.typography.headlineSmall)
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScanRange(phone,roots,folder,!busy) {
                    folder = it
                    if (!phone) roots = libraryRoots(context)
                    files = emptyList()
                    message = "范围已更新，请重新查重。"
                }
                val targets = folder?.let { listOf(it) } ?: roots
                if (job == null) Button(modifier = Modifier.fillMaxWidth(),enabled = !busy && targets.isNotEmpty(),onClick = {
                    busy = true
                    files = emptyList()
                    message = "正在列出文件…"
                    job = scope.launch {
                        try {
                            val result = FileTreeScanner(context).duplicates(targets) { stage ->
                                withContext(Dispatchers.Main) { message = stage }
                            }
                            files = result.files
                            message = "共 ${result.total} 份文件 · ${result.groups} 组重复" +
                                if (result.skipped > 0) " · 跳过 ${result.skipped} 项，结果不完整" else ""
                        } catch (e: CancellationException) { message = "查重已取消，未移动文件" }
                        catch (e: Exception) { message = friendly(e) }
                        finally { busy = false; job = null }
                    }
                }) { Text(if (folder == null) "全部查重" else "查重此文件夹") }
                else OutlinedButton(onClick = { job?.cancel() }) { Text("取消查重") }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(message,style = MaterialTheme.typography.bodyMedium)
            }
        }
        SafetyPanel(files,!busy,{ busy = it }) { removed ->
            files = files.filterNot { it.uri in removed }
            message = "文件位置已变化，请重新查重以更新结果。"
        }
    }
}

@Composable
internal fun SafetyPanel(files: List<FileInfo>, enabled: Boolean, setBusy: (Boolean) -> Unit,
                         onChanged: (Set<String>) -> Unit) {
    val context = LocalContext.current
    val docs = remember(context) { SafDocuments(context) }
    val dao = remember { JucunDatabase.getDatabase(context).jucunDao() }
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var tickets by remember { mutableStateOf(emptyList<Ticket>()) }
    var message by remember { mutableStateOf("") }
    var selected by remember(files) { mutableStateOf(emptySet<String>()) }
    var confirm by remember(files) { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(emptyList<Ticket>()) }
    val groups = remember(files) { DuplicateFileDetector.findDuplicates(files) }
    LaunchedEffect(version, files, enabled) {
        if (enabled) try {
            tickets = withContext(Dispatchers.IO) { moveLock.withLock { docs.journal.tickets() } }
        } catch (e: Exception) { message = friendly(e) }
    }
    fun execute(undo: List<Ticket>) {
        val chosen = selected
        val batch = UUID.randomUUID().toString()
        setBusy(true)
        message = "正在核验文件，请保持页面打开…"
        scope.launch {
            val removed = mutableSetOf<String>()
            val errors = mutableListOf<String>()
            var count = 0
            try {
                withContext(Dispatchers.IO) {
                    moveLock.withLock {
                        suspend fun perform(file: FileInfo?, keep: FileInfo?, ticket: Ticket?) {
                            currentCoroutineContext().ensureActive()
                            val name = file?.name ?: ticket!!.name
                            try {
                                val t = ticket ?: docs.journal.send(file!!,batch,keeper = keep)
                                val uri = if (ticket == null) t.moved else docs.journal.restore(t)
                                removed.add(if (ticket == null) t.source else t.moved)
                                count++
                                if (t.trash) {
                                    val type = if (ticket == null) "TRASH" else "RESTORE"
                                    dao.insertCleanupRecord(CleanupRecord(fileUri = uri,fileName = name,
                                        fileSize = file?.size ?: 0,operationTime = System.currentTimeMillis(),
                                        operationType = type,result = if (ticket == null) "移入回收站" else "已恢复"))
                                    if (ticket == null) dao.forgetLocation(t.source)
                                } else {
                                    dao.insertArchiveRecord(ArchiveRecord(fileName = name, originalUri = t.moved,
                                        targetUri = uri,originalParentUri = t.to,targetParentUri = t.from,
                                        operationTime = System.currentTimeMillis(),operationType = "UNDO_SUCCESS",result = "已撤销归档"))
                                    dao.relocate(t.moved,uri,t.from)
                                    com.jucun.core.ui.files.followFiles(context,mapOf(t.moved to uri))
                                }
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { errors.add("$name · ${friendly(e)}") }
                        }
                        if (undo.isNotEmpty()) undo.forEach { perform(null,null,it) }
                        else for (group in groups) {
                            val keep = group.firstOrNull { it.uri !in chosen }
                            group.filter { it.uri in chosen }.forEach { perform(it,keep,null) }
                        }
                    }
                }
                if (count > 0) onChanged(removed)
                message = "已完成 $count 项" + if (errors.isEmpty()) "" else
                    "，${errors.size} 项需检查\n" + errors.take(3).joinToString("\n")
                selected = emptySet()
            } finally {
                version++
                setBusy(false)
            }
        }
    }

    if (message.isNotBlank()) Text(message,Modifier.padding(vertical = 8.dp))
    val trash = tickets.filter { it.trash }
    val archives = tickets.filterNot { it.trash }
    val last = archives.firstOrNull()?.batch
    val latest = archives.filter { it.batch == last }
    var expanded by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { expanded = !expanded }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Text(if (expanded) "收起恢复列表" else "回收站 (${trash.size})  ·  可撤销归档 (${archives.size})")
    }
    if (latest.isNotEmpty()) {
        OutlinedButton(onClick = { restoring = latest }, enabled = enabled) { Text("撤销上次归档（${latest.size} 份）") }
    }
    if (expanded) {
        Text("文件保存在来源目录或授权目录的「矩存回收站」。请勿手动删除。恢复后重新扫描可更新索引。")
        if (tickets.any { it.source.startsWith("content:") }) FolderPickerButton("重新授权原文件夹",enabled) {
            message = if (FolderPicker(context).handleResult(it) != null) "授权已更新，请重试" else "未获得长期读写权限"
            version++
        }
        tickets.forEach { t ->
            Card(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(t.name,style = MaterialTheme.typography.titleMedium)
                    Text("原目录 · ${path(t.from)}",style = MaterialTheme.typography.bodySmall)
                    Text("目标 · ${path(t.to)}",style = MaterialTheme.typography.bodySmall)
                    if (t.moved.isEmpty() || t.restoring) Text("上次操作中断，恢复前将重新核验")
                    TextButton(enabled = enabled,onClick = { restoring = listOf(t) }) {
                        Text(if (t.trash) "恢复到原目录" else "撤销归档")
                    }
                }
            }
        }
    }
    if (groups.isNotEmpty()) {
        Text("重复文件 · 每组至少保留一份",Modifier.padding(vertical = 10.dp),style = MaterialTheme.typography.titleMedium)
        val rows = remember(groups) { groups.flatMapIndexed { i, group ->
            group.map { i to it }
        } }
        val remaining = remember(groups,selected) { groups.map { g -> g.count { it.uri !in selected } } }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
            itemsIndexed(rows,key = { _,row -> row.second.uri }) { index, (i,f) ->
                if (index == 0 || rows[index - 1].first != i) {
                    HorizontalDivider()
                    Text("第 ${i+1} 组 · ${groups[i].size} 份",style = MaterialTheme.typography.titleSmall)
                }
                Row(Modifier.fillMaxWidth()) {
                    Checkbox(f.uri in selected,enabled = enabled && (f.uri in selected || remaining[i] > 1),
                        onCheckedChange = { selected = if (it) selected + f.uri else selected - f.uri })
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text(f.name)
                        Text(f.parentUri?.let(::path).orEmpty(), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        val missing = remember(selected) { selected.map(::treeOf).distinct().filterNot { writable(context,it) } }
        missing.forEach { required ->
            if (required.scheme == "file") Text("请重新开启所有文件访问权限")
            else FolderPickerButton("授权移动 · ${displayPath(required)}",enabled) { picked ->
                message = if (picked == required && FolderPicker(context).handleResult(picked) != null)
                    "已获得授权，请重新勾选" else "请选择原目录并授权"
                selected = emptySet()
            }
        }
        Button(onClick = { confirm = true },enabled = enabled && selected.isNotEmpty() && missing.isEmpty()) {
            Text("移入回收站（${selected.size}）")
        }
    }
    if (confirm || restoring.isNotEmpty()) {
        AlertDialog(onDismissRequest = { confirm = false; restoring = emptyList() },
            title = { Text(if (confirm) "确认移入回收站？" else "确认恢复原位置？") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(if (confirm) "仅移动到「矩存回收站」，仍占用空间。不会永久删除。" else "同名或内容变化时跳过，不会覆盖。")
                    if (confirm) files.filter { it.uri in selected }.forEach { Text(path(it.uri)) }
                    else restoring.forEach { Text("${path(it.from)}/${it.name}") }
                }
            },
            confirmButton = { TextButton(enabled = enabled,onClick = {
                val plan = restoring
                confirm = false
                restoring = emptyList()
                execute(plan)
            }) { Text("确认") } },
            dismissButton = { TextButton(onClick = { confirm = false; restoring = emptyList() }) { Text("取消") } })
    }
}
