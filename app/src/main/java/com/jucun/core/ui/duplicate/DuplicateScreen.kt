package com.jucun.core.ui.duplicate

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import com.jucun.core.ui.theme.*
import android.net.Uri
import androidx.compose.foundation.background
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
fun DuplicateScreen(initialFolder: Uri? = null, access: () -> Unit = {}, onBusy: (Boolean) -> Unit = {}, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val phone = rememberPhoneAccess()
    var folder by remember(phone) { mutableStateOf(initialFolder?.takeIf { (it.scheme == "file") == phone }) }
    var roots by remember(phone) { mutableStateOf(if (phone) volumes(context).map { Uri.fromFile(it) } else libraryRoots(context)) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var message by remember(phone) { mutableStateOf("") }
    var files by remember(phone) { mutableStateOf(emptyList<FileInfo>()) }
    LaunchedEffect(busy) { onBusy(busy) }
    DisposableEffect(Unit) { onDispose { onBusy(false) } }
    BackHandler(enabled = busy) { job?.cancel() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("重复文件",onBack,!busy)
        Column(Modifier.fillMaxWidth().background(heroBrush(),MaterialTheme.shapes.extraLarge).padding(18.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)) {
            BlockTitle(Icons.Rounded.ContentCopy,Accent.Violet,"核对文件内容","同名文件不一定重复，每组至少保留一份。",solid=true)
        }
        Card(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.extraLarge,colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScanRange(phone,roots,folder,!busy) {
                    folder = it
                    if (!phone) roots = libraryRoots(context)
                    files = emptyList()
                    message = "范围已更新，请重新查重。"
                }
                val targets = folder?.let { listOf(it) } ?: roots
                if (targets.isEmpty()) {
                    OutlinedButton(onClick=access,modifier=Modifier.fillMaxWidth()) { Text("添加目录或开启手机存储访问") }
                } else if (job == null) Button(modifier = Modifier.fillMaxWidth(),enabled = !busy && targets.isNotEmpty(),onClick = {
                    busy = true
                    files = emptyList()
                    message = "正在列出文件…"
                    job = scope.launch {
                        try {
                            val result = FileTreeScanner(context).duplicates(targets) { stage ->
                                withContext(Dispatchers.Main) { message = stage }
                            }
                            val excess = withContext(Dispatchers.Default) { duplicateSavings(result.files) }
                            files = result.files
                            message = "已核对 ${result.total} 份文件，发现 ${result.groups} 组重复" +
                                if (result.groups > 0) "\n每组保留一份，预计可清理 " +
                                    android.text.format.Formatter.formatFileSize(context,excess) else ""
                            message += if (result.skipped > 0) " · 跳过 ${result.skipped} 项，结果不完整" else ""
                        } catch (e: CancellationException) { message = "查重已取消，未移动文件" }
                        catch (e: Exception) { message = friendly(e) }
                        finally { busy = false; job = null }
                    }
                }) { Icon(Icons.Rounded.Search,null); Spacer(Modifier.width(6.dp)); Text(if (folder == null) "全部查重" else "查重此文件夹") }
                else OutlinedButton(onClick = { job?.cancel() }) { Text("取消查重") }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(message.isNotBlank()) Text(message,style = MaterialTheme.typography.bodyMedium)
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
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var selected by remember(files) { mutableStateOf(emptySet<String>()) }
    var confirm by remember(files) { mutableStateOf(false) }
    val groups = remember(files) { DuplicateFileDetector.findDuplicates(files) }
    fun execute() {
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
                        val recovery = Recovery(context,docs)
                        for (group in groups) {
                            val keep = group.firstOrNull { it.uri !in chosen }
                            for (file in group.filter { it.uri in chosen }) {
                                currentCoroutineContext().ensureActive()
                                try {
                                    withContext(NonCancellable) { recovery.recycle(file,batch,keep) }
                                    removed.add(file.uri)
                                    count++
                                } catch (e: Exception) { errors.add(file.name+" · "+friendly(e)) }
                            }
                        }
                    }
                }
                if (count > 0) onChanged(removed)
                message = "已完成 $count 项" + if (errors.isEmpty()) "" else
                    "，${errors.size} 项需检查\n" + errors.joinToString("\n")
                selected = emptySet()
            } finally {
                setBusy(false)
            }
        }
    }

    if (message.isNotBlank()) Text(message,Modifier.heightIn(max=110.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp))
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
                    Text("第 ${i+1} 组 · ${groups[i].size} 份",Modifier.padding(vertical=8.dp),color=MaterialTheme.colorScheme.primary,style = MaterialTheme.typography.titleSmall)
                }
                Row(Modifier.fillMaxWidth()) {
                    Checkbox(f.uri in selected,enabled = enabled && (f.uri in selected || remaining[i] > 1),
                        onCheckedChange = { selected = if (it) selected + f.uri else selected - f.uri })
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text(f.name)
                        Text(remember(f.parentUri) { f.parentUri?.let(::path).orEmpty() }, style = MaterialTheme.typography.bodySmall)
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
    if (confirm) {
        AlertDialog(onDismissRequest = { confirm = false },
            title = { Text("确认移入回收站？") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text("仍占用空间，可在「空间清理 → 回收站」恢复。")
                    if (confirm) files.filter { it.uri in selected }.forEach { Text(path(it.uri)) }

                }
            },
            confirmButton = { TextButton(enabled = enabled,onClick = {
                confirm = false
                execute()
            }) { Text("确认") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
    }
}
