package com.jucun.core.scanner

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import com.jucun.core.ui.theme.*
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jucun.core.database.ArchiveRecord
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean
import java.text.DateFormat
import java.util.Date

private fun path(v: String) = runCatching { displayPath(Uri.parse(v)) }.getOrDefault(v)
private fun stamp(v: Long) = DateFormat.getDateTimeInstance(2,2).format(Date(v))

@Composable
internal fun GroupPreview(items: List<ArchivePreviewItem>, approved: Set<String>,enabled: Boolean,
                          target: (String)->String, modifier: Modifier, header: @Composable ()->Unit,
                          select: (Set<String>)->Unit) {
    val groups = remember(items) { items.groupBy { it.targetCategory } }
    val selectable=remember(groups) { groups.mapValues { (_,rows) ->
        rows.filter { it.needsMove }.map { it.source }.toSet()
    } }
    var expanded by remember(items) { mutableStateOf(groups.keys.take(1).toSet()) }
    Card(modifier=modifier,colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(12.dp)) {
            item { Column(verticalArrangement=Arrangement.spacedBy(8.dp)) { header() } }
            groups.forEach { (label,rows) ->
                val possible = selectable.getValue(label)
                val count = possible.count { it in approved }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(count > 0 && count == possible.size,{ select(if (it) approved + possible else approved - possible) },
                            enabled = enabled && possible.isNotEmpty())
                        TextButton(modifier = Modifier.weight(1f),onClick = {
                            expanded = if (label in expanded) expanded - label else expanded + label
                        }) {
                            Text((if(rows.firstOrNull()?.targetParentUri==null && count>0) "新建 · " else "已有 · ")+label,
                                Modifier.weight(1f),fontWeight = FontWeight.Bold)
                            Text("$count / ${possible.size}  " + if (label in expanded) "收起" else "展开")
                        }
                    }
                    HorizontalDivider()
                }
                if (label in expanded) items(rows,key = { it.source }) { r ->
                    Row(Modifier.padding(vertical = 8.dp)) {
                        Checkbox(r.source in approved,{ select(if (it) approved + r.source else approved - r.source) },
                            enabled = enabled && r.needsMove)
                        Column(Modifier.weight(1f)) {
                            Text(r.fileName,style = MaterialTheme.typography.titleSmall)
                            Text(remember(r.source) { "原 · ${path(r.source)}" },style = MaterialTheme.typography.bodySmall)
                            Text(if (r.needsMove) "到 · ${target(label)}/${r.fileName}" else "已在目标位置",
                                style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MoveDialog(initial: List<MoveRequest>, previous: MoveBatch?, close: ()->Unit,
    locate: (String)->Unit,confirmed:Boolean=false, changed: (List<Ticket>,Boolean)->Unit) {
    val ctx = LocalContext.current
    val worker = remember { MoveService(ctx) }
    val scope = rememberCoroutineScope()
    var batch by remember { mutableStateOf(previous) }
    var plan by remember { mutableStateOf(initial) }
    var stage by remember { mutableStateOf(if (previous == null) "预览" else "结果") }
    var info by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var current by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    val stop = remember { AtomicBoolean(false) }
    var edit by remember { mutableIntStateOf(-1) }
    var rename by remember { mutableStateOf("") }
    var details by remember { mutableStateOf(previous != null && previous.failed.isEmpty()) }
    val now = batch
    fun confirm(undo: Boolean) {
        val snapshot = plan
        total = if (undo) requireNotNull(now).tickets.size else snapshot.size
        busy = true
        stopping = false
        stop.set(false)
        progress = 0
        info = ""
        current = ""
        scope.launch {
            val update: suspend (Int,String)->Unit = { i,n -> withContext(Dispatchers.Main) { progress = i; current = n } }
            try {
                if (undo) {
                    val original = requireNotNull(now)
                    val (done,errors) = worker.undo(original,stop,update)
                    changed(done,true)
                    batch = original.copy(tickets = original.tickets - done.toSet())
                    info = "已恢复 ${done.size} 份 · 剩余 ${original.tickets.size-done.size} 份" +
                        errors.joinToString("\n",prefix = if (errors.isEmpty()) "" else "\n")
                } else {
                    val result = worker.execute(snapshot,stop,update)
                    batch = result
                    changed(result.tickets.filter { it.moved.isNotEmpty() },false)
                    details = false
                }
                stage = "结果"
            } catch (e: Exception) {
                info = "操作中断，请在整理历史核对文件。"+friendly(e)
                stage = "中断"
            } finally { busy = false }
        }
    }
    // This instance is created by a click, never from saved state or a history preview.
    LaunchedEffect(Unit) { if (confirmed && previous==null && initial.isNotEmpty()) confirm(false) }
    var suggesting by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = { if (!busy) close() },properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.94f).fillMaxHeight(.86f),shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(20.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(when {
                    busy -> if (stage == "撤销") "正在撤销" else "正在整理"
                    stage == "预览" -> "复核移动 · ${plan.size} 份"
                    stage == "撤销" -> "撤销此批整理？"
                    stage == "中断" -> "需要核对"
                    else -> "整理结果"
                },style = MaterialTheme.typography.headlineSmall,fontWeight = FontWeight.Bold)
                if (info.isNotBlank()) Text(info,Modifier.heightIn(max = 100.dp).verticalScroll(rememberScrollState()))
                when {
                    busy -> {
                        LinearProgressIndicator(progress = { progress.toFloat()/total.coerceAtLeast(1) },modifier = Modifier.fillMaxWidth())
                        Text("已处理 $progress / $total")
                        Text(current,maxLines = 3)
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(onClick = { stop.set(true); stopping = true },enabled = !stopping) {
                            Text(if (stopping) "完成当前文件后停止…" else "安全停止")
                        }
                    }
                    stage == "预览" -> {
                        Text("重名默认跳过。可自动编号或逐项改名，确认后才移动。",style = MaterialTheme.typography.bodySmall)
                        if (plan.any { it.file.uri.startsWith("content:") && it.output != it.file.name })
                            Text("系统授权目录会先在原目录改名，再移入目标位置。若中断，请到整理历史恢复。",style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(enabled = !suggesting,onClick = {
                            suggesting = true
                            scope.launch {
                                try { plan = worker.suggest(plan); info = "已更新预览，请核对目标文件名" }
                                finally { suggesting = false }
                            }
                        }) { Text(if (suggesting) "正在核对…" else "重名自动编号") }
                        LazyColumn(Modifier.weight(1f)) {
                            itemsIndexed(plan) { i,r ->
                                Text(path(r.file.uri),style = MaterialTheme.typography.bodySmall)
                                Text("→ ${r.target}",color = MaterialTheme.colorScheme.primary)
                                Row {
                                    TextButton(enabled = !suggesting,onClick = { edit = i; rename = r.output }) { Text("改名") }
                                    TextButton(enabled = !suggesting && plan.size > 1,onClick = {
                                        plan = plan.filterIndexed { index,_ -> index != i }
                                    }) { Text("移出本次") }
                                }
                                HorizontalDivider()
                            }
                        }
                        Button(onClick = { confirm(false) },modifier = Modifier.fillMaxWidth(),enabled = !suggesting && plan.isNotEmpty()) {
                            Text("确认移动 ${plan.size} 份文件")
                        }
                    }
                    stage == "撤销" && now != null -> {
                        Text("只恢复此批次，原位置有重名或内容已变时跳过。")
                        LazyColumn(Modifier.weight(1f)) {
                            items(now.tickets) { t ->
                                Text("${path(t.to)}/${t.targetName}",style = MaterialTheme.typography.bodySmall)
                                Text("→ ${path(t.from)}/${t.name}")
                                HorizontalDivider()
                            }
                        }
                        Button(onClick = { confirm(true) }) { Text("确认恢复 ${now.tickets.size} 份") }
                    }
                    stage == "结果" && now != null -> {
                        val failures = remember(now) { now.failed.mapNotNull { it.request() } }
                        val pending = remember(now) { now.records.filter { it.operationType == "STOPPED" }.mapNotNull { it.request() } }
                        val dirs = remember(now) { now.tickets.map { it.to }.filterNot(::isBin).distinct() }
                        Surface(shape = MaterialTheme.shapes.large,color = MaterialTheme.colorScheme.primaryContainer) {
                            Text("成功 ${now.success}   ·   失败 ${now.failed.size}   ·   未执行 ${now.stopped}",
                                Modifier.fillMaxWidth().padding(14.dp),style = MaterialTheme.typography.titleMedium)
                        }
                        Text(stamp(now.time),style = MaterialTheme.typography.bodySmall)
                        LazyColumn(Modifier.weight(1f)) {
                            item {
                                if (now.tickets.isNotEmpty()) Button(modifier = Modifier.fillMaxWidth(),onClick = { stage = "撤销"; info = "" }) {
                                    Text("撤销本次整理（${now.tickets.size}）")
                                }
                                if (failures.isNotEmpty()) OutlinedButton(modifier = Modifier.fillMaxWidth(),onClick = {
                                    plan = failures; stage = "预览"; info = ""
                                }) { Text("仅重试失败项（${failures.size}）") }
                                if (pending.isNotEmpty()) OutlinedButton(onClick = { plan = pending; stage = "预览"; info = "" }) { Text("继续未执行项") }
                            }
                            if(now.tickets.any { isBin(it.to) || isBin(it.from) }) item {
                                Text("部分文件夹在回收站，请先恢复文件夹再撤销整理。",color=MaterialTheme.colorScheme.error)
                            }
                            items(dirs) { dir ->
                                FilledTonalButton(modifier=Modifier.fillMaxWidth().padding(vertical=4.dp),onClick = { close(); locate(dir) }) {
                                    Icon(Icons.Rounded.FolderOpen,null)
                                    Spacer(Modifier.width(10.dp))
                                    Text("打开与管理文件夹\n"+readablePlace(path(dir)),Modifier.weight(1f))
                                }
                            }
                            item {
                                if (now.tickets.any { it.moved.isBlank() || it.restoring }) Text("有中断记录，请核对后选择撤销。")
                                TextButton(onClick = { details = !details }) { Text(if (details) "仅看失败明细" else "显示全部明细") }
                            }
                            items(if (details) now.records else now.records.filter { it.operationType in setOf("MOVE_FAILED","WARNING") }) { r ->
                                HorizontalDivider()
                                Text(r.fileName,Modifier.padding(top = 8.dp),fontWeight = FontWeight.SemiBold)
                                Text(r.result,color = if (r.operationType == "MOVE_FAILED") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                if (r.originalUri.isNotBlank()) Text(path(r.originalUri),style = MaterialTheme.typography.bodySmall)
                                if (r.moveDetails == null) r.targetUri?.let { Text("→ "+path(it),style = MaterialTheme.typography.bodySmall) }
                                r.request()?.let { Text("→ ${it.target}",style = MaterialTheme.typography.bodySmall) }
                                if (r.operationType == "MOVE_FAILED" && r.request() != null) TextButton(onClick = {
                                    plan = listOfNotNull(r.request()); stage = "预览"; info = ""
                                }) { Text("重试此项") }
                            }
                        }
                    }
                }
                if (!busy) TextButton(onClick = {
                    if (stage in setOf("撤销","预览") && batch != null) stage = "结果" else close()
                },modifier = Modifier.align(Alignment.End)) { Text(if (stage == "结果") "完成" else "取消") }
            }
        }
    }
    if (edit in plan.indices) AlertDialog(onDismissRequest = { edit = -1 },title = { Text("目标文件名") },
        text = { OutlinedTextField(rename,{ rename = it },singleLine = true,isError = !validMoveName(rename),
            supportingText = { Text("请保留文件扩展名，不可包含路径分隔符。") }) },
        confirmButton = { TextButton(enabled = validMoveName(rename) &&
            rename.substringAfterLast('.',"").equals(plan[edit].file.name.substringAfterLast('.',""),true),onClick = {
            plan = plan.mapIndexed { i,r -> if (i == edit) r.copy(output = rename) else r }
            edit = -1
        }) { Text("更新预览") } },dismissButton = { TextButton(onClick = { edit = -1 }) { Text("取消") } })
}

@Composable
internal fun MoveHistory(locate: (String)->Unit,back: ()->Unit) {
    val ctx = LocalContext.current
    var active by remember { mutableStateOf<MoveBatch?>(null) }
    var data by remember { mutableStateOf(emptyList<MoveBatch>()) }
    var status by remember { mutableStateOf("读取中…") }
    LaunchedEffect(active) {
        if (active == null) try { data = batches(ctx); status = if (data.isEmpty()) "还没有整理记录" else "" }
        catch (e: Exception) { status = friendly(e) }
    }
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(18.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { SectionHeader("整理历史",back) }
        if (status.isNotBlank()) item { BlockTitle(Icons.Rounded.History,Accent.Sky,status) }
        items(data,key = { it.id }) { b ->
            Card(onClick = { active = b },modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BlockTitle(if(b.failed.isEmpty()) Icons.Rounded.FolderOpen else Icons.Rounded.ErrorOutline,
                        if(b.failed.isEmpty()) Accent.Mint else Accent.Coral,
                        if(b.id=="旧记录") b.id else stamp(b.time),
                        "成功 ${b.success}  ·  失败 ${b.failed.size}  ·  未执行 ${b.stopped}")
                    val place = b.tickets.firstOrNull()?.to ?: b.records.firstNotNullOfOrNull { it.targetParentUri }
                    if (place != null) Text(path(place),style = MaterialTheme.typography.bodySmall,maxLines = 2)
                    Text(if (b.tickets.isEmpty()) "查看明细  ›" else "可撤销 ${b.tickets.size} 份  ›",color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
    active?.let { MoveDialog(emptyList(),it,{ active = null },locate) { _,_ -> } }
}
