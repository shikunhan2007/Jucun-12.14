
package com.jucun.core.scanner

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.text.font.FontWeight

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import androidx.activity.compose.BackHandler
import android.net.Uri

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile

import com.jucun.core.classification.QwenEngine
import com.jucun.core.classification.ScanMode
import androidx.compose.runtime.saveable.rememberSaveable
import com.jucun.core.database.JucunDatabase
import com.jucun.core.database.ScanSession
import com.jucun.core.database.ScannedFile
import com.jucun.core.database.ArchiveRecord
import com.jucun.core.model.FileInfo
import com.jucun.core.classification.ClassificationFeedbackManager
import com.jucun.core.classification.versionFor
import android.provider.DocumentsContract

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun FolderScanPanel(initialFolder: Uri? = null, initialId: String? = null,
    locate: (String) -> Unit = {}, history: () -> Unit = {}, onBack: () -> Unit = {}) {

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val phone = rememberPhoneAccess()
    var folder by remember(phone) { mutableStateOf(initialFolder?.takeIf { (it.scheme == "file") == phone }) }
    var roots by remember(phone) { mutableStateOf(if (phone) volumes(context).map { Uri.fromFile(it) } else libraryRoots(context)) }
    var refreshGrants by remember { mutableIntStateOf(0) }
    LaunchedEffect(refreshGrants,phone) {
        roots = if (phone) volumes(context).map { Uri.fromFile(it) } else libraryRoots(context)
    }

    var files by remember {
        mutableStateOf<List<FileInfo>>(emptyList())
    }

    var archivePreview by remember {
        mutableStateOf<List<ArchivePreviewItem>>(emptyList())
    }

    var showArchiveConfirmDialog by remember {
        mutableStateOf(false)
    }

    var isArchiving by remember {
        mutableStateOf(false)
    }

    var archiveSummary by remember {
        mutableStateOf("")
    }

    var scanJob by remember { mutableStateOf<Job?>(null) }
    var skipped by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }

    var showArchiveLogDialog by remember {
        mutableStateOf(false)
    }

    var archiveRecords by remember {
        mutableStateOf<List<ArchiveRecord>>(emptyList())
    }

    var status by remember {
        mutableStateOf("扫描只生成分类建议，确认移动前不会改动原文件。")
    }

    var isScanning by remember {
        mutableStateOf(false)
    }

    var currentScanId by rememberSaveable { mutableStateOf(initialId) }
    val drafts = remember { context.getSharedPreferences("pending_moves",android.content.Context.MODE_PRIVATE) }
    var lastTarget by remember { mutableStateOf<String?>(null) }
    var resume by remember { mutableStateOf<ScanSession?>(null) }
    var loading by remember { mutableStateOf(currentScanId != null) }
    var cancelling by remember { mutableStateOf(false) }

    BackHandler(enabled = isArchiving || isScanning) {
        if (isScanning && !saving) scanJob?.cancel()
    }

    val scanner = remember(context) {
        FileTreeScanner(context)
    }

    val dao = remember(context) {
        JucunDatabase.getDatabase(context).jucunDao()
    }

    val feedbackManager = remember(dao) {
        ClassificationFeedbackManager(dao)
    }

    var correctingFile by remember {
        mutableStateOf<FileInfo?>(null)
    }

    var rules by remember { mutableStateOf(readRules(context)) }
    val categories = rules.filter { it.parent.isEmpty() }.map { it.name }
    fun labelOf(f: FileInfo) = if (f.subCategory.isBlank() || f.subCategory == "未分类") f.category else "${f.category} / ${f.subCategory}"
    var destination by remember { mutableStateOf<Uri?>(null) }
    var approved by remember { mutableStateOf(emptySet<String>()) }

    LaunchedEffect(phone) {
        if (!phone && files.any { it.uri.startsWith("file:") }) {
            showArchiveConfirmDialog = false
            approved = emptySet()
            archivePreview = emptyList()
            destination = null
            correctingFile = null
            files = emptyList()
            status = "系统访问权限已关闭，可重新开启或扫描已添加目录"
        }
    }

    fun path(value: String) = displayPath(Uri.parse(value))
    fun target() = destination?.let { displayPath(it) }.orEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !isScanning && !isArchiving) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
            }
            Text("智能分类",Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            TextButton(onClick = history,enabled = !isScanning && !isArchiving && !loading) { Text("扫描历史") }
        }
        Spacer(Modifier.height(14.dp))

        val live = remember { mutableStateListOf<FileInfo>() }
        var processed by remember { mutableIntStateOf(0) }
        var started by remember { mutableLongStateOf(0L) }
        var mode by rememberSaveable { mutableStateOf(ScanMode.SMART) }
        LaunchedEffect(Unit) {
            val id = currentScanId ?: return@LaunchedEffect
            try {
                val task = requireNotNull(dao.session(id)) { "找不到该扫描记录" }
                mode = ScanMode.values().firstOrNull { it.name == task.knowledgeVersionsSnapshot } ?: ScanMode.SMART
                if (task.unfinished) resume = task
                val rows = withContext(Dispatchers.IO) { dao.getFilesByScanId(id) }
                val done = rows.count { it.classificationStatus != "PENDING" }
                if (task.unfinished) {
                    status = "上次已处理 $done / ${rows.size} 份。继续时会核对文件变化。" +
                        if (task.classifierVersion != rules.versionFor(mode)) "分类规则已改变，将按新规则重新识别。" else ""
                } else {
                    lastTarget = drafts.getString(id,null)
                    files = rows.filter { it.classificationStatus !in setOf("PENDING","FAILED") }.map { it.info() }
                    status = "已打开历史结果 · ${files.size} 份。移动前会再次核验原文件。"
                }
            } catch (e: Exception) { status = friendly(e) }
            finally { loading = false }
        }
        fun startScan(trees: List<Uri>, mode: ScanMode, prior: ScanSession? = null) {
            if (trees.isNotEmpty() && !isScanning && !isArchiving) {
                destination = null
                approved = emptySet()


                files = emptyList()
                live.clear()
                processed = 0
                started = android.os.SystemClock.elapsedRealtime()
                skipped = 0
                lastTarget = null
                currentScanId = prior?.scanId
                cancelling = false
                resume = prior
                saving = false
                archivePreview = emptyList()
                archiveSummary = ""


                scanJob = scope.launch {

                    isScanning = true

                    status = "正在列出文件…"
                    try {
                        val result = scanner.runTask(dao,trees,rules,mode,prior,stop = { cancelling },
                            started = { task -> withContext(Dispatchers.Main) {
                                currentScanId = task.scanId
                                resume = task
                            } },
                            listed = { list ->
                                val count = list.count { it.classificationStatus != "PENDING" }
                                withContext(Dispatchers.Main) { live.addAll(list); processed = count }
                            }) { index, failed, stage, item ->
                                withContext(Dispatchers.Main) {
                                    skipped = failed
                                    if (item != null) {
                                        live[index] = item
                                        processed = index + 1
                                    }
                                    if (stage.isNotEmpty()) status = stage
                                    if (index == live.size && stage.isEmpty()) saving = true
                                }
                            }
                        files = result
                        resume = null
                        val seconds = (android.os.SystemClock.elapsedRealtime() - started) / 1000.0
                        val counts = result.groupingBy { it.matchedKeyword }.eachCount()
                        val pending = result.count { it.classificationStatus != "CLASSIFIED" }
                        status = "${mode.title}扫描 · 共 ${result.size} 份 · ${"%.1f".format(seconds)} 秒\n" +
                            "缓存 ${counts["CACHE"] ?: 0} · 规则 ${(counts["正文规则"] ?: 0)+(counts["文件名规则"] ?: 0)} · " +
                            "BGE ${counts["BGE"] ?: 0} · Qwen3 ${counts["Qwen3"] ?: 0} · 待确认 $pending"
                        if (skipped > 0) status += "\n有 $skipped 项无法读取，结果不完整，请检查权限或存储设备"
                    } catch (e: CancellationException) {
                        if (cancelling) resume = null
                        status = if (cancelling) "已取消扫描，未移动任何文件" else "已暂停，可继续或从扫描历史恢复"
                        throw e
                    } catch (e: Exception) {
                        status = "扫描或保存失败：" + friendly(e)
                    } finally {
                        live.clear()
                        isScanning = false
                        saving = false
                    }
                }
            }
        }

        val qwenSupported = remember { QwenEngine.supported() }
        val canScan = !isScanning && !isArchiving && !loading
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (canScan) resume?.let { task ->
            val savedMode = ScanMode.values().firstOrNull { it.name == task.knowledgeVersionsSnapshot } ?: ScanMode.SMART
            Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text("待继续 · ${savedMode.title}扫描")
                    Text(displayPath(Uri.parse(task.treeUri)),style = MaterialTheme.typography.bodySmall)
                    Button(onClick = {
                        runCatching { startScan(task.roots(),savedMode,task) }.onFailure { status = friendly(it) }
                    }) { Text("继续上次扫描") }
                }
            }
        }
        RuleEditor(rules,canScan, onAccessChange = { folder = null; files = emptyList(); refreshGrants++; archivePreview = emptyList(); approved = emptySet(); destination = null }) {
            rules = it
            files = emptyList()
            archivePreview = emptyList()

            destination = null
            
            status = "分类已更新，请重新扫描"
        }
        Spacer(Modifier.height(12.dp))
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("识别模式", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScanMode.values().forEach { option ->
                        FilterChip(selected = mode == option, onClick = { mode = option },
                            enabled = canScan && (option != ScanMode.DEEP || qwenSupported),
                            label = { Text(option.title) })
                    }
                }
                Text(mode.description, style = MaterialTheme.typography.bodySmall)
                if (mode != ScanMode.FAST) Text(if (qwenSupported)
                    "首次调用 Qwen3 需额外约 1.36 GB 空间。扫描期间请保持页面打开。"
                    else "当前设备仅使用规则与 BGE，复杂文档需人工确认。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                ScanRange(phone,roots,folder,canScan) {
                    folder = it
                    refreshGrants++
                    files = emptyList()
                    approved = emptySet()
                    destination = null
                    archivePreview = emptyList()
                    archiveSummary = ""
                    status = "范围已更新，请开始扫描"
                }
                val targets = folder?.let { listOf(it) } ?: roots
                if (!isScanning) Button(modifier = Modifier.fillMaxWidth(),enabled = canScan,
                    onClick = {
                        when {
                            targets.isEmpty() -> status = "请先在上方选择文件夹或开启系统访问权限"
                            else -> startScan(targets,mode)
                        }
                    }) { Text(when {
                        targets.isEmpty() -> "检查扫描范围"
                        else -> if (files.isNotEmpty() || resume != null) "新建${mode.title}扫描" else "开始${mode.title}扫描"
                    }) }
                if (isScanning && live.isNotEmpty()) {
                    LinearProgressIndicator(progress = { processed.toFloat() / live.size.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth())
                    Text("已处理 $processed / ${live.size} · 跳过 $skipped")
                } else if (!canScan) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (isScanning && !saving) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { status = "正在保存进度…"; scanJob?.cancel() }) { Text("暂停扫描") }
                    OutlinedButton(onClick = {
                    cancelling = true
                    status = "正在取消，等待当前文件停止读取…"
                    scanJob?.cancel()
                }) { Text("取消扫描") }
                }
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(12.dp))
        if (files.isNotEmpty()) {
            val classified = remember(files) { files.count { it.classificationStatus == "CLASSIFIED" } }
            Text("共 ${files.size} 份   ·   已分类 $classified   ·   待确认 ${files.size - classified}",
                style = MaterialTheme.typography.titleMedium)
        }
        if (isScanning && live.isNotEmpty()) {
            Text("扫描中的文件 · 完成后可整理", style = MaterialTheme.typography.titleMedium)
            LazyColumn(Modifier.fillMaxWidth().height(310.dp)) {
                items(live, key = { it.uri }) { item ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(item.name,Modifier.weight(1f),maxLines = 2)
                        Text(labelOf(item), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        // 查看归档操作日志
        OutlinedButton(
            onClick = {
                scope.launch {
                    try {
                        archiveRecords = withContext(Dispatchers.IO) {
                            dao.getAllArchiveRecords()
                        }
                        showArchiveLogDialog = true
                    } catch (e: Exception) {
                        status = "读取归档日志失败：${e.message ?: "未知错误"}"
                    }
                }
            },
            enabled = !isArchiving && !isScanning
        ) {
            Text("查看归档操作日志")
        }

        // 整理和撤销结果
        if (archiveSummary.isNotBlank()) {
            Text(
                text = archiveSummary,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        if (files.isNotEmpty()) {
            Text("移动到本地文件夹",style = MaterialTheme.typography.titleMedium)
            Text("按一级分类创建文件夹，二级分类用于识别。仅移动勾选并确认的文件。")

            val prepareMove: (Uri) -> Unit = { picked ->
                    archivePreview = emptyList()
                    approved = emptySet()
                    destination = null
                    isArchiving = true
                    scope.launch {
                        try {
                            check(files.any { Uri.parse(it.uri).authority == picked.authority }) { "请在原存储服务中选择目标目录" }
                            val root = requireNotNull(docRoot(context,picked))
                            check(!isBin(root.uri.toString()) && root.name != BIN) { "不能归档到回收站" }
                            check(picked.scheme == "file" || FolderPicker(context).handleResult(picked) != null) { "未获得目标目录读写权限" }
                            refreshGrants++
                            val snapshot = files.filter { Uri.parse(it.uri).authority == picked.authority }
                            archivePreview = withContext(Dispatchers.IO) {
                                val docs = SafDocuments(context)
                                val blocked = docs.journal.tickets().filter { it.trash }.map { identity(it.to) }
                                check(identity(root.uri.toString()) !in blocked) { "不能归档到回收目录" }
                                check(root.isDirectory && root.canWrite()) { "目标目录不可写" }
                                val folders = categories.mapNotNull { name -> root.findFile(name)?.let { name to it } }.toMap()
                                ArchiveManager(categories).createPreviewPlan(snapshot,folders)
                            }
                            destination = picked
                            currentScanId?.let { id ->
                                if (picked.toString() == lastTarget) {
                                    val saved = drafts.getStringSet("checked:$id",emptySet()).orEmpty()
                                    approved = archivePreview.filter { it.needsMove && it.source in saved }.map { it.source }.toSet()
                                }
                                lastTarget = picked.toString()
                                drafts.edit().putString(id,lastTarget).apply()
                            }
                            status = when {
                                archivePreview.isEmpty() -> "请先为文件选择分类"
                                archivePreview.none { it.needsMove } -> "已分类文件均在目标位置"
                                else -> "请在下方勾选要移动的文件，未分类文件将留在原处"
                            }
                        } catch (e: Exception) { status = friendly(e) }
                        finally { isArchiving = false }
                    }
            }
            if (destination == null) lastTarget?.let { value ->
                OutlinedButton(enabled = canScan,onClick = { prepareMove(Uri.parse(value)) }) {
                    Text("继续整理 · ${path(value)}",maxLines = 2)
                }
            }
            if (destination != null && archivePreview.isNotEmpty()) {
                val id = currentScanId
                LaunchedEffect(approved,id,destination) {
                    if (id != null) drafts.edit().putStringSet("checked:$id",approved.toSet()).apply()
                }
            }
            if (files.first().uri.startsWith("file:")) {
                PhoneDirectoryPicker("选择移动目标并预览",canScan && phone,prepareMove)
            } else FolderPickerButton("选择移动目标并授权读写",canScan,prepareMove)
            if (destination != null) Text("目标目录 · ${target()}（仅显示同一存储服务的分类文件）")
            if (archivePreview.any { it.needsMove }) {
                val pending = archivePreview.filter { it.needsMove }.map { it.source }.toSet()
                TextButton(enabled = canScan,onClick = { approved = if (approved == pending) emptySet() else pending }) {
                    Text(if (approved == pending) "全部取消" else "全选待移动文件")
                }
            }
        }

        // 分类整理预览
        if (archivePreview.isNotEmpty()) {

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                "分类整理预览",
                style = MaterialTheme.typography.titleMedium
            )

            categories.forEach { category ->

                val count = archivePreview.count {
                    it.targetCategory == category
                }

                Text("$category：$count 个文件")
            }

            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
            items(archivePreview,key = { it.source }) { item ->

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp)
                    ) {

                        Text("文件名：${item.fileName}")
                        Text("当前分类：${item.originalCategory}")
                        Text("从 · ${item.originalParentUri?.let(::path)}")
                        Text("到 · ${target()}/${item.targetCategory}")
                        if (item.needsMove) Checkbox(checked = item.source in approved,enabled = canScan,
                            onCheckedChange = { approved = if (it) approved + item.source else approved - item.source })

                        Text(
                            if (item.needsMove) {
                                "整理状态：待移动"
                            } else {
                                "整理状态：无需移动"
                            }
                        )
                    }
                }
            }
        }
        }

        if (archivePreview.isNotEmpty() && approved.isNotEmpty()) {
            val missing = remember(approved,refreshGrants,phone) { approved.map(::treeOf).distinct().filterNot { writable(context,it) } }
            missing.forEach { required ->
                if (required.scheme == "file") { Text("请重新开启系统访问权限"); return@forEach }
                Text("移动需要原目录的写权限：${DocumentsContract.getTreeDocumentId(required)}")
                FolderPickerButton("授权此目录用于移动",canScan) { chosen ->
                    status = if (chosen == required && FolderPicker(context).handleResult(chosen) != null)
                        "已取得移动授权" else "所选目录不匹配或未获得写权限"
                    refreshGrants++
                }
            }
            Button(onClick = { showArchiveConfirmDialog = true },enabled = canScan && missing.isEmpty()) {
                Text("复核移动（${approved.size}）")
            }
        }
        // 原有扫描文件详情及分类纠正功能
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {

            var shown by remember(files) { mutableIntStateOf(30) }
            files.take(shown).forEach { file ->

                var expanded by remember(file.uri) { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)
                    .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
                    .padding(16.dp)) {
                    Text(file.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    file.parentUri?.let { parent ->
                        TextButton(onClick = { locate(parent) },enabled = canScan) {
                            Text("打开所在目录 · ${path(parent)}",maxLines = 2)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("${formatFileSize(file.size)}  ·  ${formatTime(file.lastModified)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(labelOf(file), color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge)
                    Row {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "收起详情" else "分类详情")
                        }
                        TextButton(
                            onClick = {
                                correctingFile = file

                            }
                        ) {
                            Text("选择分类")
                        }
    
                    }
                    if (expanded) {
                        HorizontalDivider()
                        Spacer(Modifier.height(10.dp))
                        Text("文件类型：${file.mimeType ?: "未知"}")
                        val channel = file.matchedKeyword
                        Text("分类方式：${if (channel == "CACHE") "已验证缓存" else channel}")
                        if (file.confidence > 0f) {
                            Text("模型评分：${"%.3f".format(Locale.getDefault(),file.confidence)}")
                        }
                        val classificationStatus = when (file.classificationStatus) {
                            "CLASSIFIED" -> "已分类"
                            "NEEDS_REVIEW" -> "待确认"
                            "NO_TEXT" -> "未提取"
                            else -> "未分类"
                        }
                        Text("分类状态：$classificationStatus")
    
                        Text("分类依据：${file.classificationReason ?: "暂无"}")
    
                        if (file.bgeScores.isNotEmpty()) {
    
                            Text("各类别相似度：")
    
                            file.bgeScores.entries
                                .sortedByDescending { it.value }
                                .forEach { entry ->
    
                                    Text(
                                        "${entry.key}：${"%.4f".format(
                                            Locale.getDefault(),
                                            entry.value
                                        )}"
                                    )
                                }
                        }
                    }
                }

            }
            if (files.size > shown) TextButton(onClick = { shown += 30 }) {
                Text("查看更多（还有 ${files.size - shown} 份）")
            }
        }
    }

    // 归档操作日志弹窗
    if (showArchiveLogDialog) {

        AlertDialog(
            onDismissRequest = {
                showArchiveLogDialog = false
            },

            title = {
                Text("归档操作日志")
            },

            text = {
                if (archiveRecords.isEmpty()) {

                    Text("暂时没有归档操作记录")

                } else {

                    LazyColumn(
                        modifier = Modifier.heightIn(max = 400.dp)
                    ) {
                        items(
                            items = archiveRecords,
                            key = { it.id }
                        ) { record ->

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                            ) {
                                Text("文件：${record.fileName}")
                                Text("操作：${record.operationType}")
                                Text("时间：${formatTime(record.operationTime)}")
                                Text("结果：${record.result}")
                            }

                            HorizontalDivider()
                        }
                    }
                }
            },

            confirmButton = {
                TextButton(
                    onClick = {
                        showArchiveLogDialog = false
                    }
                ) {
                    Text("关闭")
                }
            }
        )
    }

    // 分类整理最终确认弹窗
    if (showArchiveConfirmDialog) {

        val moveCount = approved.size

        AlertDialog(
            onDismissRequest = {
                if (!isArchiving) {
                    showArchiveConfirmDialog = false
                }
            },

            title = {
                Text("整理前最终确认")
            },

            text = {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    Text("本次准备移动 $moveCount 个文件。移动后原位置将不再保留文件。")
                    archivePreview.filter { it.source in approved }.forEach {
                        Text("${path(it.source)} → ${target()}/${it.targetCategory}/${it.fileName}")
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        "矩存将把文件移动到对应的分类文件夹。" +
                                "不会主动删除文件。"
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        "如果文件提供方不支持移动，或者目标位置存在同名文件，" +
                                "该文件将跳过并保留原位置。"
                    )

                    if (isArchiving) {
                        Spacer(modifier = Modifier.height(12.dp))
                        CircularProgressIndicator()
                        Text("正在整理文件，请勿关闭应用……")
                    }
                }
            },

            confirmButton = {
                TextButton(
                    enabled = !isArchiving,
                    onClick = {

                        val rootUri = destination

                        if (rootUri == null) {
                            status = "请先选择文件夹"
                            showArchiveConfirmDialog = false
                            return@TextButton
                        }

                        isArchiving = true

                        scope.launch {

                            try {

                                val results = withContext(Dispatchers.IO) {

                                    val root = docRoot(context,rootUri) ?: throw IllegalStateException("无法读取所选文件夹")

                                    // 用户确认后，才真正创建分类文件夹
                                    val selected = files.filter { it.uri in approved }
                                    check(selected.size == approved.size && selected.isNotEmpty()) { "预览已变化，请重新确认" }
                                    val manager = ArchiveManager(selected.map { it.category }.distinct())

                                    val access = SafDocuments(context)
                                    selected.forEach { access.checkWrite(requireNotNull(it.parentUri)) }
                                    access.checkWrite(root.uri.toString())
                                    if (rootUri.scheme == "file") {
                                        val base = checkedFile(context,rootUri)
                                        selected.forEach { f ->
                                            val src = checkedFile(context,Uri.parse(f.uri))
                                            check(android.system.Os.stat(src.path).st_dev == android.system.Os.stat(base.path).st_dev) {
                                                "请选择与文件相同的存储卷"
                                            }
                                            val candidate = java.io.File(base,f.category)
                                            check(candidate.canonicalPath == candidate.absolutePath && volumes(context).any { accessible(it,candidate) }) {
                                                "禁止向受限目录或符号链接移动"
                                            }
                                        }
                                    }
                                    val categoryFolders = manager.createCategoryFolders(root)

                                    // 根据当前文件分类生成移动计划
                                    val plan = manager.createMovePlan(
                                        files = selected,
                                        categoryFolders = categoryFolders
                                    )

                                    // 执行移动
                                    moveLock.withLock {
                                        manager.executeMovePlan(SafDocuments(context), plan)
                                    }
                                }

                                val successCount = results.count { it.success }
                                val failedCount = results.count { !it.success }

                                withContext(Dispatchers.IO) {
                                    results.filter { it.success }.forEach { r ->
                                        dao.relocate(r.originalUri, requireNotNull(r.targetUri), requireNotNull(r.targetParentUri))
                                    }
                                }

                                com.jucun.core.ui.files.followFiles(context,results.filter { it.success }
                                    .associate { it.originalUri to requireNotNull(it.targetUri) })
                                if (failedCount == 0) {
                                    currentScanId?.let { drafts.edit().remove(it).remove("checked:$it").apply() }
                                    lastTarget = null
                                } else {
                                    val failed = results.filterNot { it.success }.map { it.originalUri }.toSet()
                                    currentScanId?.let { drafts.edit().putStringSet("checked:$it",failed).apply() }
                                }
                                destination = null
                                // 保存每个文件的归档操作日志
                                withContext(Dispatchers.IO) {

                                    results.forEach { result ->

                                        val originalFile = files.find {
                                            it.uri == result.originalUri
                                        }

                                        dao.insertArchiveRecord(
                                            ArchiveRecord(
                                                fileName = result.fileName,
                                                originalUri = result.originalUri,
                                                targetUri = result.targetUri,
                                                originalParentUri = originalFile?.parentUri,
                                                targetParentUri = result.targetParentUri,
                                                operationTime = System.currentTimeMillis(),
                                                operationType = if (result.success) {
                                                    "MOVE_SUCCESS"
                                                } else {
                                                    "MOVE_FAILED"
                                                },
                                                result = result.message
                                            )
                                        )
                                    }
                                }

                                // 同步更新界面中的文件位置
                                files = files.map { file ->

                                    val movedResult = results.find {
                                        it.success && it.originalUri == file.uri
                                    }

                                    if (movedResult != null) {
                                        file.copy(
                                            uri = movedResult.targetUri ?: file.uri,
                                            parentUri = movedResult.targetParentUri ?: file.parentUri
                                        )
                                    } else {
                                        file
                                    }
                                }

                                // 原预览已经过期，清空
                                archivePreview = emptyList()
                                approved = emptySet()
                                destination = null
                                

                                archiveSummary =
                                    "整理完成\n" +
                                            "成功移动：${successCount} 个文件\n" +
                                            "移动失败：${failedCount} 个文件"

                                if (failedCount > 0) archiveSummary += "\n" + results.filterNot { it.success }
                                    .take(3).joinToString("\n") { "${it.fileName} · ${it.message}" }
                                status = "分类整理操作完成"
                                showArchiveConfirmDialog = false

                            } catch (e: Exception) {

                                showArchiveConfirmDialog = false
                                archivePreview = emptyList()
                                status = "整理中断，请核对恢复列表：" + friendly(e)

                            } finally {

                                isArchiving = false
                            }
                        }
                    }
                ) {
                    Text("授权并移动")
                }
            },

            dismissButton = {
                TextButton(
                    enabled = !isArchiving,
                    onClick = {
                        showArchiveConfirmDialog = false
                    }
                ) {
                    Text("取消")
                }
            }
        )
    }

    // 分类选择弹窗
    correctingFile?.let { file ->
        AlertDialog(onDismissRequest = { correctingFile = null }, title = { Text("选择分类") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(file.name)
                    val choices = categories.flatMap { main ->
                        listOf(main to "") + rules.filter { it.parent == main }.map { main to it.name }
                    } + ("未分类" to "")
                    choices.forEach { (category,sub) ->
                        val title = if (sub.isBlank()) category else "$category / $sub"
                        TextButton(onClick = {
                            val id = currentScanId ?: return@TextButton
                            correctingFile = null
                            archivePreview = emptyList()
                            approved = emptySet()
                            isArchiving = true
                            scope.launch {
                                try {
                                    destination = null
                                    drafts.edit().remove("checked:$id").apply()
                                    feedbackManager.saveUserCorrection(id,file.uri,file.category,category,file.subCategory,sub)
                                    files = files.map { if (it.uri != file.uri) it else it.copy(category = category,
                                        subCategory = sub,classificationStatus = if (category == "未分类") "NEEDS_REVIEW" else "CLASSIFIED",
                                        confidence = 0f,matchedKeyword = "人工指定",classificationReason = "用户选择") }
                                    status = "已选择 $title，请重新预览移动位置"
                                } catch (e: Exception) { status = friendly(e) }
                                finally { isArchiving = false }
                            }
                        },enabled = !isArchiving) { Text(title) }
                    }
                }
            },confirmButton = { TextButton(onClick = { correctingFile = null }) { Text("关闭") } })
    }
}

private fun formatFileSize(size: Long): String {

    return when {

        size < 1024 -> "$size B"

        size < 1024 * 1024 -> String.format(
            Locale.getDefault(),
            "%.2f KB",
            size / 1024.0
        )

        else -> String.format(
            Locale.getDefault(),
            "%.2f MB",
            size / (1024.0 * 1024.0)
        )
    }
}

private fun formatTime(time: Long): String {

    if (time <= 0L) {
        return "未知"
    }

    val formatter = SimpleDateFormat(
        "yyyy-MM-dd HH:mm:ss",
        Locale.getDefault()
    )

    return formatter.format(Date(time))
}
