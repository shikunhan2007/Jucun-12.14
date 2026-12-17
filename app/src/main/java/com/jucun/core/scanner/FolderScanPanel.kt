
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import com.jucun.core.ui.files.FileBadge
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
    orders: () -> Unit = {}, grants: () -> Unit = {}, locate: (String) -> Unit = {}, history: () -> Unit = {}, onBack: () -> Unit = {}) {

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

    var requests by remember { mutableStateOf(emptyList<MoveRequest>()) }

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
    val categories = remember(rules) { rules.filter { it.parent.isEmpty() }.map { it.name } }
    val store = remember(context) { HabitStore(context) }
    var learning by remember { mutableStateOf(store.enabled) }
    var examples by remember { mutableStateOf(store.read()) }
    var clearHabits by remember { mutableStateOf(false) }
    val labels = remember(rules) { categories.flatMap { main ->
        listOf(main to "") + rules.filter { it.parent == main }.map { main to it.name }
    }.toSet() }
    val frequent = remember(examples, labels, learning) {
        if (learning) frequentLabels(examples,labels) else emptyList()
    }
    val directoryStore = remember(context) { CategoryFolders(context) }
    var bindings by remember { mutableStateOf(directoryStore.read()) }
    var fixedLabel by remember { mutableStateOf<CategoryKey?>(null) }
    fun recommend(f: FileInfo): Suggestion? {
        if (!learning || examples.size < 2 || f.matchedKeyword == "人工指定" ||
            f.classificationReason == "沿用人工纠正" || f.classificationStatus == "FAILED") return null
        return suggestHabit(habitId(f.uri),f.name,examples,labels)?.takeUnless {
            it.label == (f.category to f.subCategory)
        }
    }
    if (clearHabits) AlertDialog(onDismissRequest = { clearHabits = false },
        title = { Text("清除学习记录？") },
        text = { Text("只清除用于推荐的样本，已确认的分类和扫描历史保留。") },
        confirmButton = { TextButton(onClick = {
            examples = emptyList()
            store.save(examples)
            clearHabits = false
        }) { Text("清除") } },
        dismissButton = { TextButton(onClick = { clearHabits = false }) { Text("取消") } })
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
    fun previewPath(main: String) = if (fixedLabel != null) target() else "${target()}/$main"

    var page by rememberSaveable { mutableIntStateOf(if(currentScanId!=null) 1 else 0) }
    var reviewOnly by rememberSaveable { mutableStateOf(false) }
    val resultsState=rememberLazyListState()
    val scanScroll=rememberScrollState()
    val moveScroll=rememberScrollState()
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal=16.dp)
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
                        reviewOnly=false
                        resultsState.requestScrollToItem(0)
                        if (result.isNotEmpty()) page=1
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
        val current=if(files.isEmpty()) 0 else page
        if(files.isNotEmpty()) {
            TabRow(selectedTabIndex=current,containerColor=MaterialTheme.colorScheme.background) {
                listOf("扫描","结果","整理").forEachIndexed { i,label ->
                    Tab(selected=current==i,enabled=canScan,onClick={ page=i },text={ Text(label) })
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if(loading || isArchiving) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (current==0) Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scanScroll)) {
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
        if (!isScanning) {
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("学习我的分类习惯", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(checked = learning, enabled = canScan, onCheckedChange = {
                        learning = it
                        store.enabled = it
                    })
                }
                Text("开启后，在本机保留最近 100 份手动改分类的文件名和分类。两份以上文件有共同词且分类一致时推荐，确认后才更改。关闭后暂停学习和推荐。",
                    style = MaterialTheme.typography.bodySmall)
                if (frequent.isNotEmpty()) Text("常用分类 · " + frequent.joinToString("、") { it.caption() },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                if (examples.isNotEmpty()) TextButton(enabled = canScan, onClick = { clearHabits = true }) {
                    Text("清除学习记录（${examples.size} 份）")
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        }
        }
        if (current==2) Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(moveScroll),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(status,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = orders,enabled = canScan,modifier = Modifier.weight(1f)) { Text("整理历史") }
            OutlinedButton(onClick = grants,enabled = canScan,modifier = Modifier.weight(1f)) { Text("目录权限") }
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
            Text("普通整理按一级分类建文件夹。使用固定目录时直接移入所选位置。仅移动勾选并确认的文件。")

            val prepareTarget: (Uri, CategoryKey?) -> Unit = { picked, fixed ->
                    fixedLabel = null
                    archivePreview = emptyList()
                    approved = emptySet()
                    destination = null
                    isArchiving = true
                    scope.launch {
                        try {
                            check(files.any { Uri.parse(it.uri).authority == picked.authority }) { "请在原存储服务中选择目标目录" }
                            val root = requireNotNull(docRoot(context,picked))
                            check(!isBin(root.uri.toString()) && root.name != BIN) { "不能归档到回收站" }
                            check(writable(context,picked) || FolderPicker(context).handleResult(picked) != null) { "未获得目标目录读写权限" }
                            refreshGrants++
                            val bound = bindings.keys.intersect(labels)
                            val snapshot = files.filter { f ->
                                val src = Uri.parse(f.uri)
                                src.scheme == picked.scheme && src.authority == picked.authority &&
                                    (fixed == null || (f.classificationStatus == "CLASSIFIED" &&
                                        belongsToFolder(f.category to f.subCategory, fixed, bound)))
                            }
                            check(fixed == null || snapshot.isNotEmpty()) { "没有匹配该分类的文件，请检查存储位置" }
                            archivePreview = withContext(Dispatchers.IO) {
                                val docs = SafDocuments(context)
                                val blocked = docs.journal.tickets().filter { it.trash }.map { identity(it.to) }
                                check(identity(root.uri.toString()) !in blocked) { "不能归档到回收目录" }
                                check(root.isDirectory && root.canWrite()) { "目标目录不可写" }
                                val folders = if (fixed != null) mapOf(fixed.first to root)
                                    else categories.mapNotNull { name -> runCatching { root.findFile(name) }.getOrNull()?.let { name to it } }.toMap()
                                ArchiveManager(categories).createPreviewPlan(snapshot,folders)
                            }
                            destination = picked
                            fixedLabel = fixed
                            if (fixed != null) {
                                directoryStore.put(fixed,picked)
                                bindings = bindings + (fixed to picked)
                            } else currentScanId?.let { id ->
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
            val prepareMove: (Uri) -> Unit = { prepareTarget(it,null) }
            CategoryFolderPanel(files,labels,canScan,bindings,unbind = { key ->
                directoryStore.put(key,null)
                bindings = bindings - key
                approved = emptySet()
                destination = null
                fixedLabel = null
                archivePreview = emptyList()
                status = "已解除绑定，原文件保留在当前位置"
            }, preview = { uri,key -> prepareTarget(uri,key) })
            if (destination == null) lastTarget?.let { value ->
                OutlinedButton(enabled = canScan,onClick = { prepareMove(Uri.parse(value)) }) {
                    Text("继续整理 · ${path(value)}",maxLines = 2)
                }
            }
            if (destination != null && fixedLabel == null && archivePreview.isNotEmpty()) {
                val id = currentScanId
                LaunchedEffect(approved,id,destination) {
                    if (id != null) drafts.edit().putStringSet("checked:$id",approved.toSet()).apply()
                }
            }
            if (files.first().uri.startsWith("file:")) {
                PhoneDirectoryPicker("选择移动目标并预览",canScan && phone,prepareMove)
            } else FolderPickerButton("选择移动目标并授权读写",canScan,prepareMove)
            if (destination != null && fixedLabel != null) Text("固定目录 · ${fixedLabel?.caption()} → ${target()}")
            else if (destination != null) Text("目标目录 · ${target()}（仅显示同一存储服务的分类文件）")
            if (archivePreview.any { it.needsMove }) {
                val pending = archivePreview.filter { it.needsMove }.map { it.source }.toSet()
                TextButton(enabled = canScan,onClick = { approved = if (approved == pending) emptySet() else pending }) {
                    Text(if (approved == pending) "全部取消" else "全选待移动文件")
                }
            }
        }

        if (archivePreview.isNotEmpty()) {
            Text("整理预览 · 已选 ${approved.size} 份",style = MaterialTheme.typography.titleMedium)
            GroupPreview(archivePreview,approved,canScan,::previewPath) { approved = it }
        }
        if (archivePreview.isNotEmpty() && approved.isNotEmpty()) {
            val missing = remember(approved,refreshGrants,phone) {
                if (files.firstOrNull()?.uri?.startsWith("file:") == true && phone) emptyList()
                else approved.map(::treeOf).distinct().filterNot { writable(context,it) }
            }
            missing.forEach { required ->
                if (required.scheme == "file") { Text("请重新开启系统访问权限"); return@forEach }
                Text("移动需要原目录的写权限：${DocumentsContract.getTreeDocumentId(required)}")
                FolderPickerButton("授权此目录用于移动",canScan) { chosen ->
                    status = if (chosen == required && FolderPicker(context).handleResult(chosen) != null)
                        "已取得移动授权" else "所选目录不匹配或未获得写权限"
                    refreshGrants++
                }
            }
            if (missing.isNotEmpty()) Text("未获写权限的文件将跳过，其他文件仍可整理。",style = MaterialTheme.typography.bodySmall)
            Button(onClick = {
                val root = destination ?: return@Button
                val fixed = fixedLabel
                val chosen = files.filter { it.uri in approved }
                if (chosen.isEmpty() || chosen.size != approved.size || (fixed != null &&
                    (directoryStore.read()[fixed] != root || chosen.any { !belongsToFolder(it.category to it.subCategory,fixed,bindings.keys.intersect(labels)) }))) {
                    status = "分类或目录已变化，请重新预览"
                } else {
                    requests = chosen.map { MoveRequest(it,root.toString(),fixed != null) }
                    showArchiveConfirmDialog = true
                }
            },modifier = Modifier.fillMaxWidth(),enabled = canScan) {
                Text("复核移动（${approved.size}）")
            }
        }
        Spacer(Modifier.height(16.dp))
        }
        if (current==1) {
            val pending=remember(files) { files.filter { it.classificationStatus!="CLASSIFIED" } }
            val visible=if (reviewOnly) pending else files
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                FilterChip(!reviewOnly,{ reviewOnly=false; resultsState.requestScrollToItem(0) },{Text("全部 ${files.size}")})
                FilterChip(reviewOnly,{ reviewOnly=true; resultsState.requestScrollToItem(0) },{Text("待确认 ${pending.size}")})
                Spacer(Modifier.weight(1f))
                TextButton(onClick={ page=2 },enabled=canScan) { Text("去整理 ›") }
            }
            Text(status,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.fillMaxWidth().weight(1f),state=resultsState,contentPadding=PaddingValues(vertical=8.dp)) {
                if(visible.isEmpty()) item { Text("没有待确认的文件",Modifier.padding(18.dp)) }
                items(visible,key={ it.uri }) { file ->
                var expanded by remember(file.uri) { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)
                    .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
                    .padding(16.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        FileBadge(file)
                        Column(Modifier.weight(1f)) {
                            Text(file.name,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                            Text(labelOf(file),color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelLarge)
                        }
                    }
                    file.parentUri?.let { parent ->
                        TextButton(onClick = { locate(parent) },enabled = canScan) {
                            Text(remember(parent) { "打开所在目录 · ${path(parent)}" },maxLines = 2)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    val presentation=remember(file.size,file.lastModified,Locale.getDefault(),java.util.TimeZone.getDefault().id) {
                        "${formatFileSize(file.size)}  ·  ${formatTime(file.lastModified)}"
                    }
                    Text(presentation,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))

                    remember(file, learning, examples, labels) { recommend(file) }?.let { pick ->
                        val label = listOf(pick.label.first,pick.label.second).filter { it.isNotBlank() }.joinToString(" / ")
                        Text("你曾把 ${pick.count} 份文件名含「${pick.phrase}」的文件归到这里。",
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(enabled = canScan, onClick = { correctingFile = file }) {
                            Text("查看习惯推荐 · $label")
                        }
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "收起详情" else "分类详情")
                        }
                        TextButton(
                            colors=ButtonDefaults.textButtonColors(containerColor=MaterialTheme.colorScheme.primary.copy(.085f)),
                            shape=MaterialTheme.shapes.small,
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
            }
        }
    }

    if (showArchiveConfirmDialog) {
        MoveDialog(requests,null,{ showArchiveConfirmDialog = false },locate) { tickets,undo ->
            val bySource = tickets.associateBy { if (undo) it.moved else it.source }
            files = files.map { f ->
                val t = bySource[f.uri]
                if (t == null) f else if (undo) f.copy(uri=t.source,parentUri=t.from,name=t.name)
                    else f.copy(uri=t.moved,parentUri=t.to,name=t.targetName)
            }
            currentScanId?.let { drafts.edit().remove(it).remove("checked:$it").apply() }
            approved = emptySet()
            archivePreview = emptyList()
            destination = null
            lastTarget = null
            archiveSummary = if (undo) "已恢复 ${tickets.size} 份" else "本次移动 ${tickets.size} 份 · 可在整理历史查看详情"
        }
    }

    // 分类选择弹窗
    correctingFile?.let { file ->
        AlertDialog(onDismissRequest = { correctingFile = null }, title = { Text("选择分类") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(file.name)
                    val pick = recommend(file)?.label
                    var bodyPick by remember(file.uri) { mutableStateOf<CategoryKey?>(null) }
                    val currentKey = remember(file.uri) { habitId(file.uri) }
                    if (learning && file.matchedKeyword != "人工指定" && file.classificationReason != "沿用人工纠正" &&
                        examples.none { it.id == currentKey }) {
                        BodyRecommendation(file,files,examples,labels,save = {
                            examples = it
                            store.save(it)
                        }, choose = { bodyPick = it })
                    }
                    val choices = (listOfNotNull(bodyPick,pick) + frequent + labels).distinct() + listOf("未分类" to "")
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
                                    val key = habitId(file.uri)
                                    val remaining = examples.filterNot { it.id == key }
                                    if ((file.category != category || file.subCategory != sub) && (learning || remaining.size != examples.size)) {
                                        examples = if (learning && category != "未分类" &&
                                            (file.category != category || file.subCategory != sub))
                                            (listOf(Habit(key,file.name,category to sub)) + remaining).take(100)
                                        else remaining
                                        store.save(examples)
                                    }
                                    files = files.map { if (it.uri != file.uri) it else it.copy(category = category,
                                        subCategory = sub,classificationStatus = if (category == "未分类") "NEEDS_REVIEW" else "CLASSIFIED",
                                        confidence = 0f,matchedKeyword = "人工指定",classificationReason = "用户选择") }
                                    status = "已选择 $title，请重新预览移动位置"
                                } catch (e: Exception) { status = friendly(e) }
                                finally { isArchiving = false }
                            }
                        },enabled = !isArchiving) { Text(when (category to sub) {
                            bodyPick -> "正文推荐 · $title"
                            pick -> "习惯推荐 · $title"
                            in frequent -> "常用 · $title"
                            else -> title
                        }) }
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
