@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.jucun.core.scanner

import androidx.compose.material.icons.rounded.*
import com.jucun.core.ui.theme.*

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.text.font.FontWeight

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import android.net.Uri

import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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

import com.jucun.core.classification.StandardRules
import com.jucun.core.extraction.ImageText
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

    var moveNote by remember { mutableStateOf("") }
    var archiveSummary by remember {
        mutableStateOf("")
    }

    var scanJob by remember { mutableStateOf<Job?>(null) }
    var skipped by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }

    var directStart by remember { mutableStateOf(false) }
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

    var preview by remember { mutableStateOf<Pair<List<FileInfo>,Int>?>(null) }
    var correctingFile by remember {
        mutableStateOf<FileInfo?>(null)
    }

    var rules by remember { mutableStateOf(readRules(context)) }
    var tool by rememberSaveable { mutableStateOf("") }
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
    var layout by rememberSaveable { mutableStateOf(ArchiveLayout.CATEGORY) }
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
    val galleryResult=remember(files) { files.firstOrNull()?.let { Uri.parse(it.uri).isGalleryItem() } == true }
    var completed by remember { mutableStateOf(emptySet<String>()) }
    val review=remember(files,categories,galleryResult,completed) {
        reviewPlan(files,categories.toSet(),galleryResult,completed)
    }
    val activeBindings=remember(bindings,labels) { bindings.filterKeys { it in labels } }
    var excluded by remember(currentScanId) { mutableStateOf(drafts.getStringSet("skip:$currentScanId",emptySet()).orEmpty().toSet()) }
    val current=when {
        files.isEmpty() -> 0
        page==2 && review.next!=NextAction.PICK_TARGET -> 1
        else -> page
    }
    fun adjustTarget() {
        moveNote=""
        destination=null
        fixedLabel=null
        approved=emptySet()
        archivePreview=emptyList()
        page=2
        scope.launch { moveScroll.scrollTo(0) }
    }
    var showStats by remember { mutableStateOf(false) }
    var requestedTree by rememberSaveable { mutableStateOf<Uri?>(null) }
    var grantError by remember { mutableStateOf("") }
    val grantPicker = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { picked ->
        val expected = requestedTree
        requestedTree = null
        if (expected != null && picked != null) {
            when {
                picked != expected -> grantError = "请选择原文件夹：\n" + readablePlace(displayPath(expected))
                FolderPicker(context).handleResult(picked, write = true) == null ->
                    grantError = "没有取得写入权限，请在系统窗口选择“使用此文件夹”并允许访问。"
                else -> refreshGrants++
            }
        }
    }
    fun requestWrite(tree: Uri) {
        if (requestedTree != null) return
        requestedTree = tree
        val initial = runCatching {
            android.provider.DocumentsContract.buildDocumentUri(requireNotNull(tree.authority),
                android.provider.DocumentsContract.getTreeDocumentId(tree))
        }.getOrNull()
        try { grantPicker.launch(initial) }
        catch (_: Exception) {
            requestedTree = null
            grantError = "无法打开系统文件夹选择器，请检查系统文件管理器是否可用。"
        }
    }
    if (grantError.isNotEmpty()) AlertDialog(
        onDismissRequest = { grantError = "" },
        title = { Text("未取得写入权限") },
        text = { Text(grantError) },
        confirmButton = { TextButton(onClick = { grantError = "" }) { Text("知道了") } }
    )
    fun leaveStep() {
        when {
            current==2 && destination!=null -> {
                destination=null
                approved=emptySet()
                archivePreview=emptyList()
                fixedLabel=null
                moveNote=""
            }
            current==2 -> page=1
            current==1 && initialId==null -> page=0
            else -> onBack()
        }
    }
    BackHandler(enabled=current>0 && !isScanning && !isArchiving && tool.isEmpty() && !showArchiveConfirmDialog) { leaveStep() }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal=16.dp)
    ) {

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::leaveStep, enabled = !isScanning && !isArchiving) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
            }
            Text(when(current) { 1 -> "分类结果"; 2 -> if(destination==null) "调整去向" else "自定义预览"; else -> "扫描并整理" },Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (current==2) IconButton(onClick=orders,enabled=!isArchiving) { Icon(Icons.Rounded.History,"整理历史") }
            else TextButton(onClick = history,enabled = !isScanning && !isArchiving && !loading) { Text("扫描历史") }
        }
        Spacer(Modifier.height(4.dp))

        val live = remember { mutableStateListOf<FileInfo>() }
        var processed by remember { mutableIntStateOf(0) }
        var started by remember { mutableLongStateOf(0L) }
        var mode by rememberSaveable { mutableStateOf(ScanMode.SMART) }
        var photos by rememberSaveable { mutableStateOf(arrayListOf<Uri>()) }
        val pickPhotos = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { selected ->
            if (selected.isNotEmpty()) {
                files=emptyList()
                destination=null
                approved=emptySet()
                archivePreview=emptyList()
                currentScanId=null
                page=0
                photos = ArrayList(selected.distinct().take(50))
                if (mode == ScanMode.FAST) mode = ScanMode.SMART
                status = if (selected.size > 50) "一次最多扫描 50 张，已选前 50 张。"
                    else "只识别选中的图片，不会移动或删除原图。"
            }
        }
        LaunchedEffect(Unit) {
            val id = currentScanId ?: return@LaunchedEffect
            try {
                val task = requireNotNull(dao.session(id)) { "找不到该扫描记录" }
                mode = ScanMode.values().firstOrNull { it.name == task.knowledgeVersionsSnapshot } ?: ScanMode.SMART
                if (Uri.parse(task.treeUri).isGalleryItem() && photos.isEmpty()) photos = ArrayList(task.roots())
                if (task.unfinished) resume = task
                val rows = withContext(Dispatchers.IO) { dao.getFilesByScanId(id) }
                val done = rows.count { it.classificationStatus != "PENDING" }
                if (task.unfinished) {
                    status = "上次已处理 $done / ${rows.size} 份。继续时会核对文件变化。" +
                        if (task.classifierVersion != (rules.versionFor(mode) + "-shared-" + QwenEngine.installed(context))) "分类规则已改变，将按新规则重新识别。" else ""
                } else {
                    lastTarget = drafts.getString(id,null)
                    layout = ArchiveLayout.values().firstOrNull { it.name==drafts.getString("layout:$id",null) }
                        ?: ArchiveLayout.CATEGORY
                    val (finished,settled)=withContext(Dispatchers.IO) {
                        val result=rows.filter { it.classificationStatus !in setOf("PENDING","FAILED") }.map { it.info() }
                        val moved=try {
                            val tickets=moveLock.withLock { SafDocuments(context).journal.tickets() }
                            movedSinceScan(result,tickets,task.startedAt)
                        } catch(e:CancellationException) { throw e }
                        catch(_:Exception) { emptySet<String>() }
                        result to moved
                    }
                    files=finished
                    completed=settled
                    skipped=rows.count { it.classificationStatus=="FAILED" }
                    status = if (Uri.parse(task.treeUri).isGalleryItem()) "图库 · ${files.size} 张，原图仍保留在图库。"
                        else "已打开历史结果 · ${files.size} 份。移动前会再次核验原文件。"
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
                fixedLabel = null
                moveNote = ""
                completed=emptySet()
                currentScanId = prior?.scanId
                cancelling = false
                resume = prior
                saving = false
                archivePreview = emptyList()
                archiveSummary = ""


                scanJob = scope.launch {

                    isScanning = true
                    page=0
                    showStats=false
                    val changes=ArrayList<Pair<Int,FileInfo>>()
                    var lastFrame=0L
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
                                // Persist every result as before. Batch only the visible updates.
                                if(item!=null) changes.add(index to item)
                                val now=android.os.SystemClock.elapsedRealtime()
                                val finished=item==null && stage.isEmpty() && index>=0
                                if(finished || now-lastFrame>=90L || changes.size>=64) {
                                    lastFrame=now
                                    withContext(Dispatchers.Main) {
                                        skipped=failed
                                        changes.forEach { (position,row) -> live[position]=row }
                                        changes.lastOrNull()?.let { processed=it.first+1 }
                                        changes.clear()
                                        if(stage.isNotEmpty()) status=stage
                                        if(finished && index==live.size) saving=true
                                    }
                                }
                            }
                        val (counts,pending)=withContext(Dispatchers.Default) {
                            result.groupingBy { it.matchedKeyword }.eachCount() to result.count { it.classificationStatus!="CLASSIFIED" }
                        }
                        files = result
                        reviewOnly=false
                        resultsState.requestScrollToItem(0)
                        if (result.isNotEmpty()) page=1
                        resume = null
                        val seconds = (android.os.SystemClock.elapsedRealtime() - started) / 1000.0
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
        var ready by remember { mutableStateOf(QwenEngine.installed(context)) }
        LaunchedEffect(context) {
            QwenEngine.revision.collect { ready=QwenEngine.installed(context) }
        }
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
            ready = QwenEngine.installed(context)
        }
        var skipSmartReminder by rememberSaveable(ready) { mutableStateOf(false) }
        var modelPrompt by remember { mutableStateOf<ScanMode?>(null) }
        var continueWithoutModel by remember { mutableStateOf<(() -> Unit)?>(null) }
        fun dismissPrompt() {
            modelPrompt = null
            continueWithoutModel = null
        }
        fun requestScan(selected: ScanMode, run: (() -> Unit)? = null) {
            if (selected == ScanMode.DEEP && !qwenSupported) {
                mode = ScanMode.SMART
                status = "此设备不支持深度扫描，请使用智能扫描"
                return
            }
            if (selected != ScanMode.FAST && qwenSupported && !ready &&
                (selected == ScanMode.DEEP || run == null || !skipSmartReminder)) {
                modelPrompt = selected
                continueWithoutModel = run
            } else run?.invoke()
        }
        modelPrompt?.let { selected ->
            val deep = selected == ScanMode.DEEP
            val starting = continueWithoutModel != null
            AlertDialog(
                onDismissRequest = ::dismissPrompt,
                icon = { Icon(Icons.Rounded.CloudDownload, null) },
                title = { Text(if (deep) "深度扫描需要千问" else "要下载千问辅助分类吗？") },
                text = {
                    Text((if (deep) "千问会在手机上细读文档，帮助判断复杂内容。"
                        else "千问能帮你判断难分类的文件。不下载也能智能扫描，拿不准的文件会留给你确认。") +
                        "\n\n模型约 1.36 GB，建议连接 Wi-Fi，预留 3 GB 空间。文件不会上传。")
                },
                confirmButton = { Button(onClick = {
                    dismissPrompt()
                    tool = "updates"
                }) { Text("去下载") } },
                dismissButton = { TextButton(onClick = {
                    val proceed = continueWithoutModel
                    dismissPrompt()
                    skipSmartReminder = true
                    mode = ScanMode.SMART
                    if (!deep) proceed?.invoke()
                }) { Text(when {
                    deep -> "改用智能扫描"
                    starting -> "不下载，继续扫描"
                    else -> "暂不下载"
                }) } }
            )
        }
        if(tool.isNotEmpty()) {
            fun exitTool() {
                if (tool=="rules") {
                    val latest=readRules(context)
                    if(latest!=rules) {
                        rules=latest
                        files=emptyList()
                        archivePreview=emptyList()
                        approved=emptySet()
                        destination=null
                        page=0
                        status="分类已更新，请重新扫描"
                    }
                } else {
                    ready=QwenEngine.installed(context)
                    if(!ready && mode==ScanMode.DEEP) mode=ScanMode.SMART
                }
                tool=""
            }
            androidx.compose.ui.window.Dialog(onDismissRequest=::exitTool,
                properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false,
                    dismissOnClickOutside=false,dismissOnBackPress=false)) {
                Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
                    if(tool=="rules") RuleManager(::exitTool)
                    else com.jucun.core.update.UpdateCenter { exitTool() }
                }
            }
        }
        val canScan = !isScanning && !isArchiving && !loading
        ScanJourney(current,files.isNotEmpty(),canScan) { step ->
            if(step==0) scope.launch { scanScroll.scrollTo(0) }
            page=step
        }
        fun sourceFolder(picked: Uri?) {
            folder=picked
            photos=arrayListOf()
            page=0
            refreshGrants++
            files=emptyList()
            currentScanId=null
            resume=null
            approved=emptySet()
            destination=null
            archivePreview=emptyList()
            archiveSummary=""
            status="范围已更新，请开始扫描"
            scope.launch { scanScroll.scrollTo(0) }
        }
        val firstFolder = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                if (FolderPicker(context).handleResult(uri,write=false) != null) sourceFolder(uri)
                else status = "无法读取，请重新选择文件夹"
            }
        }
        if(loading || isArchiving) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (current==0) {
        val targets = photos.ifEmpty { folder?.let { listOf(it) } ?: roots }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scanScroll)) {
        if (canScan) resume?.let { task ->
            val savedMode = ScanMode.values().firstOrNull { it.name == task.knowledgeVersionsSnapshot } ?: ScanMode.SMART
            Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text("待继续 · ${savedMode.title}扫描")
                    Text(displayPath(Uri.parse(task.treeUri)),style = MaterialTheme.typography.bodySmall)
                    Button(onClick = {
                        mode = savedMode
                        requestScan(savedMode) {
                            runCatching { startScan(task.roots(),savedMode,task) }.onFailure { status = friendly(it) }
                        }
                    }) { Text("继续上次扫描") }
                }
            }
        }
        if (!isScanning) {
        Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                if (photos.isEmpty()) ScanRange(phone,roots,folder,canScan,::sourceFolder)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("图库 · 已选 ${photos.size} 张", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(enabled = canScan, onClick = {
                        photos = arrayListOf()
                        status = "已切回文件夹扫描"
                    }) { Text("切回文件夹") }
                }
                OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = canScan, onClick = {
                    runCatching { pickPhotos.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
                        .onFailure { status = "无法打开图库，请改用文件夹扫描" }
                }) {
                    Icon(Icons.Rounded.PhotoLibrary,null,Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (photos.isEmpty()) "选图库图片" else "重新选择图片")
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        ModeChoices(mode,canScan,qwenSupported,photos.isNotEmpty()) {
            mode = it
            requestScan(it)
        }
        if(mode==ScanMode.DEEP && ready) TextButton(onClick={tool="updates"},enabled=canScan) {
            Text("管理已安装的千问模型")
        }
        if(status.isNotBlank() && status!="扫描只生成分类建议，确认移动前不会改动原文件。" && files.isEmpty())
            Text(status,Modifier.padding(vertical=6.dp),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                BlockTitle(Icons.Rounded.DocumentScanner,Accent.Blue,"正在识别文件","完成后自动进入分类核对",solid=true)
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
        var advanced by rememberSaveable { mutableStateOf(false) }
        TextButton(onClick={advanced=!advanced},enabled=canScan) {
            Icon(Icons.Rounded.Tune,null,Modifier.size(18.dp))
            Text(if(advanced) "  收起分类设置" else "  分类设置")
            Icon(if(advanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,null)
        }
        if(advanced) {
        RuleLink(rules,canScan) { tool="rules" }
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
                Text("仅在本机记住最近 100 次改分类的文件名和分类，用来推荐。",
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
        }
        if(!isScanning && !loading) {
            val needsModel=mode==ScanMode.DEEP && (!ready || !qwenSupported)
            StepAction(when {
                targets.isEmpty() -> if (phone) "检查访问权限" else "选择文件夹"
                needsModel -> "下载千问，开启深度扫描"
                photos.isNotEmpty() -> "识别图库中的 ${photos.size} 张图片"
                files.isNotEmpty() || resume!=null -> "开始新的${mode.title}扫描"
                else -> "开始${mode.title}扫描"
            },when {
                photos.isNotEmpty() -> "只分类，不移动图库原图。"
                needsModel -> ""
                else -> ""
            },canScan) {
                when {
                    targets.isEmpty() -> if (phone) grants() else firstFolder.launch(null)
                    else -> requestScan(mode) {
                        scope.launch { scanScroll.scrollTo(0) }
                        startScan(targets,mode)
                    }
                }
            }
        }
        }
        if(current==2) {
            val prepareTarget: (Uri, CategoryKey?) -> Unit = { picked, fixed ->
                    fixedLabel = null
                    archivePreview = emptyList()
                    approved = emptySet()
                    destination = null
                    moveNote="正在核对目标目录…"
                    isArchiving = true
                    scope.launch {
                        try {
                            val bound = bindings.keys.intersect(labels)
                            val planLayout = layout
                            archivePreview = withContext(Dispatchers.IO) {
                                val snapshot = review.movable.filter { f ->
                                    val src=Uri.parse(f.uri)
                                    src.scheme==picked.scheme && src.authority==picked.authority &&
                                        (fixed==null || belongsToFolder(f.category to f.subCategory,fixed,bound))
                                }
                                check(snapshot.isNotEmpty()) { "没有可移到这里的文件，请选择与原文件相同的存储服务" }
                                check(writable(context,picked) || FolderPicker(context).handleResult(picked)!=null) {
                                    "目标文件夹不可写，请重新授权"
                                }
                                val root=requireNotNull(docRoot(context,picked))
                                check(!isBin(root.uri.toString()) && root.name!=BIN) { "不能归档到回收站" }
                                val docs = SafDocuments(context)
                                val blocked = docs.journal.tickets().filter { it.trash }.map { identity(it.to) }
                                check(identity(root.uri.toString()) !in blocked) { "不能归档到回收目录" }
                                check(root.isDirectory && root.canWrite()) { "目标目录不可写" }
                                val cache = mutableMapOf<List<String>,String?>()
                                val planner = ArchivePlanner(planLayout)
                                snapshot.map { f ->
                                    ensureActive()
                                    val parts = planner.folders(f.category,f.lastModified,fixed!=null)
                                    if (!cache.containsKey(parts)) {
                                        var dir: androidx.documentfile.provider.DocumentFile? = root
                                        for (part in parts) dir = dir?.findFile(part)
                                        cache[parts]=dir?.uri?.toString()
                                    }
                                    val dest=cache[parts]
                                    ArchivePreviewItem(f.uri,f.name,f.category,if(fixed!=null) f.category else parts.joinToString("/"),
                                        f.parentUri,dest,dest==null || f.parentUri?.let(::identity)!=identity(dest),parts)
                                }
                            }
                            approved=archivePreview.filter { it.needsMove && it.source !in excluded }.map { it.source }.toSet()
                            refreshGrants++
                            destination = picked
                            fixedLabel = fixed
                            if (fixed != null) {
                                directoryStore.put(fixed,picked)
                                bindings = bindings + (fixed to picked)
                            } else currentScanId?.let { id ->
                                if (picked.toString() == lastTarget && drafts.getString("layout:$id","CATEGORY")==layout.name) {
                                    val saved = drafts.getStringSet("checked:$id",emptySet()).orEmpty()
                                    approved = archivePreview.filter { it.needsMove && it.source in saved && it.source !in excluded }.map { it.source }.toSet()
                                }
                                lastTarget = picked.toString()
                                drafts.edit().putString(id,lastTarget).putString("layout:$id",layout.name).putStringSet("checked:$id",approved).apply()
                            }
                            moveNote=when {
                                archivePreview.none { it.needsMove } -> "文件已在目标位置，无需再次移动。"
                                approved.isNotEmpty() -> "已勾选 ${approved.size} 份，可以取消不想移动的文件。"
                                else -> ""
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            destination=null
                            approved=emptySet()
                            archivePreview=emptyList()
                            moveNote=friendly(e)
                        }
                        finally { isArchiving = false }
                    }
            }
            val prepareMove: (Uri) -> Unit = { prepareTarget(it,null) }
            if(destination==null) {
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(moveScroll),
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(onClick={page=1},modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)) {
                        Text("返回分类 · 使用自动去向")
                    }
                    if(archiveSummary.isNotBlank()) {
                        Surface(onClick=orders,enabled=canScan,shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {
                            BlockTitle(Icons.Rounded.TaskAlt,Accent.Mint,archiveSummary,
                                "查看整理历史和撤销选项",Modifier.padding(16.dp))
                        }
                    }
                    if(moveNote.isNotBlank()) Text(moveNote,style=MaterialTheme.typography.bodyMedium)
            Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    BlockTitle(Icons.Rounded.DriveFileMove,Accent.Blue,"归档方式")
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        ArchiveLayout.values().forEach { choice ->
                            FilterChip(selected=layout==choice,enabled=canScan,label={ Text(choice.title) },onClick={
                                if(layout!=choice) {
                                    layout=choice
                                    destination=null
                                    archivePreview=emptyList()
                                    fixedLabel=null
                                    approved=emptySet()
                                    currentScanId?.let { drafts.edit().remove("checked:$it").apply() }
                                    moveNote=""
                                }
                            })
                        }
                    }
                    Text(when(layout) {
                        ArchiveLayout.CATEGORY -> "按一级分类建文件夹，例如「学业」。"
                        ArchiveLayout.MONTH -> "按最后修改时间归档，例如「2026-12」。"
                        ArchiveLayout.BOTH -> "先按一级分类，再按最后修改时间归档，例如「学业 / 2026-12」。"
                    },style=MaterialTheme.typography.bodyMedium)
                    if(layout!=ArchiveLayout.CATEGORY) Text("没有修改时间的文件归入「日期未知」。",style=MaterialTheme.typography.bodySmall)
                    Text("仅在想换位置或按月份整理时选择其他文件夹。",style=MaterialTheme.typography.bodySmall,
                        color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

                    val counts=remember(review) { review.movable.groupingBy { it.category }.eachCount() }
                    Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {
                        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                            Text("可整理 ${review.movable.size} 份",style=MaterialTheme.typography.titleMedium)
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                counts.forEach { (category,n) -> StatusPill("$category  $n") }
                            }
                            if(review.pending.isNotEmpty()) Text("另有 ${review.pending.size} 份待确认，将留在原处。",style=MaterialTheme.typography.bodySmall)
                        }
                    }
            CategoryFolderPanel(review.movable,labels,canScan,bindings,unbind = { key ->
                directoryStore.put(key,null)
                bindings = bindings - key
                approved = emptySet()
                destination = null
                fixedLabel = null
                archivePreview = emptyList()
                moveNote = "已解除绑定，原文件保留在当前位置"
            }, preview = { uri,key -> prepareTarget(uri,key) })
            lastTarget?.let { value ->
                OutlinedButton(enabled = canScan,onClick = { prepareMove(Uri.parse(value)) }) {
                    Text("继续整理 · ${path(value)}",maxLines = 2)
                }
            }
                    TextButton(onClick=grants,enabled=canScan) { Icon(Icons.Rounded.FolderShared,null);Text(" 管理目录权限") }
                }
                Box(Modifier.fillMaxWidth().padding(vertical=10.dp)) {
                    if(review.movable.first().uri.startsWith("file:") && !phone)
                        Button(onClick=grants,modifier=Modifier.fillMaxWidth()) { Text("重新开启手机文件访问") }
                    else if(review.movable.first().uri.startsWith("file:"))
                        PhoneDirectoryPicker("自选文件夹并预览",canScan,prepareMove)
                    else FolderPickerButton("授权其他文件夹并预览",canScan,prepareMove)
                }
            } else {
                val id = currentScanId
                val candidates=remember(archivePreview) { archivePreview.filter { it.needsMove }.map { it.source }.toSet() }
                val missing=remember(archivePreview,refreshGrants,phone) {
                    if (review.movable.first().uri.startsWith("file:") && phone) emptyList()
                    else candidates.map(::treeOf).distinct().filterNot { writable(context,it) }
                }
                if (id!=null && fixedLabel==null && archivePreview.isNotEmpty()) {
                    LaunchedEffect(approved,id,destination) {
                        drafts.edit().putStringSet("checked:$id",approved.toSet()).apply()
                    }
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    BlockTitle(Icons.Rounded.FolderOpen,Accent.Gold,if(fixedLabel!=null) "固定目录" else "目标文件夹",
                        target(),Modifier.weight(1f))
                    TextButton(onClick=::leaveStep,enabled=canScan) { Text("更换") }
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("已选 ${approved.size} / ${candidates.size} 份",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    if(candidates.isNotEmpty()) TextButton(enabled=canScan,onClick={
                        approved=if(approved==candidates) emptySet() else candidates
                    }) { Text(if(approved==candidates) "取消全选" else "全选可移动文件") }
                }
                GroupPreview(archivePreview,approved,canScan,::previewPath,Modifier.weight(1f),header={
                    if(moveNote.isNotBlank()) Text(moveNote,style=MaterialTheme.typography.bodySmall)
                    if(archivePreview.size<review.movable.size) Text("仅显示当前目录或存储服务匹配的文件，其他文件留在原处。",style=MaterialTheme.typography.bodySmall)
                    missing.forEach { required ->
                        if(required.scheme=="file") {
                            TextButton(onClick=grants) { Text("请重新开启手机文件访问") }
                        } else {
                            Text("移动需要原目录的写权限 · ${DocumentsContract.getTreeDocumentId(required)}")
                            FolderPickerButton("授权此目录用于移动",canScan) { chosen ->
                                moveNote=if(chosen==required && FolderPicker(context).handleResult(chosen)!=null)
                                    "已取得移动授权" else "所选目录不匹配或未获得写权限"
                                refreshGrants++
                            }
                        }
                    }
                }) { approved=it }
                if(candidates.isEmpty()) StepAction("返回分类结果","已在目标目录，不会重复移动。",canScan) { page=1 }
                else StepAction(if(approved.isEmpty()) "请勾选要移动的文件" else "复核移动 ${approved.size} 份",
                    if(missing.isNotEmpty()) "有原目录尚未授权，未获写权限的文件会跳过。"
                    else "核对原位置和目标位置，下一步可处理重名文件。",canScan && approved.isNotEmpty()) {
                    val root=destination
                    val fixed=fixedLabel
                    val chosen=selectedForMove(review,archivePreview,approved)
                    if(root==null || chosen.isEmpty() || (fixed!=null &&
                        (directoryStore.read()[fixed]!=root || chosen.any {
                            !belongsToFolder(it.category to it.subCategory,fixed,bindings.keys.intersect(labels))
                        }))) {
                        moveNote="分类或目录已变化，请重新预览"
                        approved=emptySet()
                    } else {
                        val paths=archivePreview.associateBy { it.source }
                        requests=chosen.map { file ->
                            MoveRequest(file,root.toString(),fixed!=null,folders=paths.getValue(file.uri).folders)
                        }
                        directStart=false
                        showArchiveConfirmDialog=true
                    }
                }
            }
        }
        if (current==1) {
            val pending=review.pending
            LaunchedEffect(pending.isEmpty()) {
                if(pending.isEmpty() && reviewOnly) { reviewOnly=false; resultsState.requestScrollToItem(0) }
            }
            val visible=if(reviewOnly && pending.isNotEmpty()) pending else files
            val movable=review.movable.size
            var direct by remember(review,activeBindings,refreshGrants,phone) { mutableStateOf<DirectPlan?>(null) }
            var routeError by remember(review,activeBindings,refreshGrants,phone) { mutableStateOf("") }
            LaunchedEffect(review,activeBindings,refreshGrants,phone) {
                if(movable>0) try { direct=planDirect(context,review.movable,activeBindings) }
                catch(e:CancellationException) { throw e }
                catch(e:Exception) { routeError=friendly(e) }
            }
            val plan=direct
            val checked=remember(plan,excluded) { plan?.ready.orEmpty()-excluded }
            fun chooseDirect(keys:Set<String>) {
                if(plan==null) return
                excluded=(excluded-plan.ready)+(plan.ready-keys)
                currentScanId?.let { drafts.edit().putStringSet("skip:$it",excluded).apply() }
            }
            fun startDirect(execute:Boolean) {
                if(!canScan || showArchiveConfirmDialog || plan==null || checked.isEmpty()) return
                val fresh=directoryStore.read().filterKeys { it in labels }
                val chosen=plan.requests(review,checked,fresh.mapValues { it.value.toString() })
                if(chosen.isEmpty()) {
                    bindings=fresh
                    refreshGrants++
                    status="分类或位置已改变，请重新核对。"
                    showStats=true
                    return
                }
                requests=chosen
                directStart=execute
                showArchiveConfirmDialog=true
            }
            val c=MaterialTheme.colorScheme
            val t=MaterialTheme.typography
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    FilterChip(!reviewOnly,{reviewOnly=false;resultsState.requestScrollToItem(0)},{Text("全部 ${files.size}")})
                    FilterChip(reviewOnly,{reviewOnly=true;resultsState.requestScrollToItem(0)},{Text("待确认 ${pending.size}")},enabled=pending.isNotEmpty())
                }
                IconButton(onClick={showStats=true}) { Icon(Icons.Rounded.Info,"扫描详情",tint=c.onSurfaceVariant) }
            }
            if(showStats) AlertDialog(onDismissRequest={showStats=false},title={Text("扫描详情")},
                text={ Text(status) },confirmButton={TextButton(onClick={showStats=false}) { Text("知道了") }})
            LazyColumn(Modifier.fillMaxWidth().weight(1f),state=resultsState,contentPadding=PaddingValues(vertical=8.dp)) {
                item(key="scan-summary") {
                    Column(Modifier.fillMaxWidth().background(heroBrush(),MaterialTheme.shapes.large).padding(16.dp),
                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        val classified = remember(files,categories) {
                            files.count { it.classificationStatus == "CLASSIFIED" && it.category in categories && it.category != "未分类" }
                        }
                        BlockTitle(if(reviewOnly) Icons.Rounded.HelpOutline else Icons.Rounded.FactCheck,
                            if(reviewOnly) Accent.Gold else Accent.Mint,
                            when {
                                reviewOnly -> "待确认 " + pending.size + " 份"
                                review.next == NextAction.FINISHED -> "已整理 " + review.settled.size + " 份"
                                else -> "已分类 " + classified + " / " + files.size + " 份"
                            },if (galleryResult) "图库原图保留在原处" else "",solid=true)
                        if(skipped>0) Text("跳过 $skipped 项不可读取的内容",color=c.error,style=t.bodySmall)
                        if(review.recheck>0 && movable>0) Text("${review.recheck} 份需重新扫描后才能移动。",style=t.bodySmall)
                        if(archiveSummary.isNotBlank()) Text(archiveSummary,style=t.bodySmall,color=c.primary)
                        if(status.startsWith("已选择") || status.startsWith("保存失败")) Text(status,style=t.bodySmall,color=c.primary)
                    }
                    if(movable>0 && !reviewOnly) {
                        if(routeError.isNotBlank()) {
                            Text(routeError,color=c.error)
                            OutlinedButton(onClick=::adjustTarget) { Text("调整去向") }
                        } else DirectSummary(plan,checked,canScan,::chooseDirect,::adjustTarget) { startDirect(false) }
                        plan?.grants?.forEach { required ->
                            Text("需要写入权限 · "+readablePlace(displayPath(required)),Modifier.padding(vertical=8.dp))
                            if (plan.ready.isNotEmpty() || plan.grants.size > 1) {
                                OutlinedButton(enabled = canScan, onClick = { requestWrite(required) }) {
                                    Text("授权此文件夹")
                                }
                            }
                        }
                    }
                }
                if(visible.isEmpty()) item {
                    Text("已全部确认",Modifier.padding(18.dp))
                    TextButton(onClick={reviewOnly=false}) { Text("查看全部文件") }
                }
                items(visible,key={ it.uri }) { file ->
                var expanded by remember(file.uri) { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)
                    .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
                    .padding(16.dp)) {
                    val uncertain = file.classificationStatus != "CLASSIFIED" || file.category !in categories || file.category == "未分类"
                    val moved = file.uri in review.settled
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        CategoryMark(file.category,uncertain)
                        Column(Modifier.weight(1f)) {
                            Text(when {
                                file.classificationStatus == "FAILED" -> "识别失败"
                                file.classificationStatus == "PENDING" -> "尚未识别"
                                uncertain -> "待确认"
                                else -> labelOf(file)
                            },color=if(uncertain) c.error else c.primary,style=t.titleLarge,fontWeight=FontWeight.SemiBold)
                            if (moved) Text("已移动",style=t.labelMedium,color=c.onSurfaceVariant)
                        }
                        if (plan?.rows?.get(file.uri)?.available == true)
                            Checkbox(file.uri in checked,{ add ->
                                chooseDirect(if(add) checked+file.uri else checked-file.uri)
                            },enabled=canScan)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(file.name,style=t.bodyMedium,color=c.onSurface,maxLines=if(expanded) Int.MAX_VALUE else 2,
                        overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    plan?.rows?.get(file.uri)?.let { line ->
                        when {
                            line.problem.isNotBlank() -> Text(line.problem,style=t.bodyMedium,color=c.error)
                            line.inPlace -> Text("已在目标文件夹",color=c.primary)
                            line.dir!=null -> Text(if(file.uri !in checked) "留在原处" else
                                "移到 · "+readablePlace(line.dir.path),style=t.bodyMedium,color=c.primary)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    remember(file, learning, examples, labels) { recommend(file) }?.let { pick ->
                        val label = listOf(pick.label.first,pick.label.second).filter { it.isNotBlank() }.joinToString(" / ")
                        TextButton(enabled = canScan, onClick = { correctingFile = file }) {
                            Text("常用分类 · $label")
                        }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.SpaceBetween) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "收起" else "详情")
                        }
                        if (ImageText.supports(file.name,file.mimeType)) {
                            TextButton(onClick = {
                                val photos = visible.filter { ImageText.supports(it.name,it.mimeType) }
                                preview = photos to photos.indexOfFirst { it.uri == file.uri }.coerceAtLeast(0)
                            }) {
                                Icon(Icons.Rounded.Photo,null,Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("看图")
                            }
                        }
                        TextButton(
                            colors=ButtonDefaults.textButtonColors(containerColor=MaterialTheme.colorScheme.primary.copy(.085f)),
                            shape=MaterialTheme.shapes.small,
                            enabled=canScan,
                            onClick = {
                                correctingFile = file

                            }
                        ) {
                            Text(if(uncertain) "选择分类" else "修改分类",fontWeight=FontWeight.SemiBold)
                        }
    
                    }
                    if (expanded) {
                        HorizontalDivider()
                        Spacer(Modifier.height(10.dp))
                        val presentation=remember(file.size,file.lastModified,Locale.getDefault(),java.util.TimeZone.getDefault().id) {
                            listOfNotNull(
                                if (galleryResult) "图库" else null,
                                if (file.size >= 0) formatFileSize(file.size) else null,
                                if (file.lastModified > 0) formatTime(file.lastModified) else null
                            ).joinToString("  ·  ")
                        }
                        Text(presentation,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))

                        file.parentUri?.let { parent ->
                            TextButton(onClick = { locate(parent) },enabled = canScan,
                                contentPadding=PaddingValues(horizontal=2.dp,vertical=4.dp)) {
                                Icon(Icons.Rounded.FolderOpen,"打开所在目录",Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(remember(parent,file.uri in review.settled) { (if(file.uri in review.settled) "当前位置 · " else "原位置 · ")+readablePlace(path(parent)) },style=t.bodyMedium)
                            }
                        }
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
            when(review.next) {
                NextAction.PICK_TARGET -> when {
                    reviewOnly -> StepAction("返回全部文件","待确认的文件会留在原处。",canScan) {
                        reviewOnly=false; resultsState.requestScrollToItem(0)
                    }
                    routeError.isNotEmpty() -> StepAction("重新检查去向","",canScan) { refreshGrants++ }
                    plan==null -> StepAction("正在准备文件去向…","",false) {}
                    plan.ready.isEmpty() && plan.grants.isNotEmpty() -> {
                        val required = plan.grants.first()
                        StepAction("授权文件夹", "请选择“" + displayPath(required).substringAfterLast('/') +
                            "”，再点“使用此文件夹”。授权后仍需确认移动。", canScan && requestedTree == null) {
                            requestWrite(required)
                        }
                    }
                    plan.ready.isEmpty() && plan.blocked>0 -> StepAction("调整去向","当前目录不可用，文件仍在原处。",canScan,::adjustTarget)
                    plan.ready.isEmpty() && pending.isNotEmpty() -> StepAction("继续确认分类","已分类的文件都在对应文件夹。",canScan) {
                        reviewOnly=true;resultsState.requestScrollToItem(0)
                    }
                    plan.ready.isEmpty() -> StepAction("打开已整理的文件夹","文件已在对应位置。",canScan) {
                        review.movable.firstOrNull()?.parentUri?.let(locate)
                    }
                    checked.isEmpty() -> StepAction("全选可移动文件","也可以单独勾选文件。",canScan) { chooseDirect(plan.ready) }
                    else -> StepAction("确认移动 ${checked.size} 份文件",
                        "仅移动勾选项，重名跳过，可撤销。",canScan && !showArchiveConfirmDialog) { startDirect(true) }
                }
                NextAction.CHOOSE_LABEL -> StepAction("确认分类","",canScan) {
                    reviewOnly=true
                    resultsState.requestScrollToItem(0)
                    correctingFile=pending.first()
                }
                NextAction.SCAN_FOLDER -> {
                    Text("移动原图需从文件夹扫描",style=t.bodySmall)
                    if(phone) PhoneDirectoryPicker("选择图片所在文件夹",canScan,::sourceFolder)
                    else FolderPickerButton("选择图片所在文件夹",canScan) { uri ->
                        if(FolderPicker(context).handleResult(uri,false)!=null) sourceFolder(uri)
                        else { status="未取得目录访问权限";showStats=true }
                    }
                }
                NextAction.FINISHED -> StepAction("查看整理历史","本次文件已移动，可以在历史中撤销。",canScan,orders)
                NextAction.RESCAN -> StepAction("重新选择扫描范围","缺少原始校验记录，文件仍在原处。",canScan) { page=0 }
            }
        }
    }

    if (showArchiveConfirmDialog) {
        MoveDialog(requests,null,{ showArchiveConfirmDialog = false },locate,directStart) { tickets,undo ->
            directStart=false
            val movedUris=tickets.map { it.moved }.toSet()
            completed=if(undo) completed-movedUris else completed+movedUris
            val bySource = tickets.associateBy { if (undo) it.moved else it.source }
            files = files.map { f ->
                val t = bySource[f.uri]
                if (t == null) f else if (undo) f.copy(uri=t.source,parentUri=t.from,name=t.name)
                    else f.copy(uri=t.moved,parentUri=t.to,name=t.targetName)
            }
            currentScanId?.let { drafts.edit().remove(it).remove("layout:$it").remove("checked:$it").apply() }
            approved = emptySet()
            archivePreview = emptyList()
            destination = null
            lastTarget = null
            fixedLabel=null
            moveNote=""
            archiveSummary = if (undo) "已恢复 ${tickets.size} 份" else "本次移动 ${tickets.size} 份"
            page=1
            reviewOnly=false
            resultsState.requestScrollToItem(0)
        }
    }

    preview?.let { (photos,start) ->
        // Freeze the order while reviewing pending photos, but show saved edits immediately.
        val latest = remember(files) { files.associateBy { it.uri } }
        val pager = rememberPagerState(initialPage = start) { photos.size }
        androidx.compose.ui.window.Dialog(onDismissRequest = { preview = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("图片预览",style = MaterialTheme.typography.titleMedium)
                        Text("${pager.currentPage + 1} / ${photos.size}")
                        TextButton(onClick = { preview = null }) { Text("关闭") }
                    }
                    HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(horizontal = 14.dp), pageSpacing = 10.dp,
                        key = { photos[it].uri }) { index ->
                        val file = latest[photos[index].uri] ?: photos[index]
                        val classified = file.classificationStatus == "CLASSIFIED" && file.category in categories && file.category != "未分类"
                        Card(Modifier.fillMaxSize(),colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment = Alignment.CenterVertically) {
                                CategoryMark(file.category,!classified)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(if (classified) labelOf(file) else "待确认",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = if (classified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                                    Text(file.name,style = MaterialTheme.typography.bodySmall,maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                }
                                TextButton(enabled = !isArchiving && !pager.isScrollInProgress,
                                    onClick = { correctingFile = file }) {
                                    Text(if (classified) "修改分类" else "选择分类")
                                }
                            }
                            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds(),
                                contentAlignment = Alignment.Center) {
                                var loaded by remember { mutableStateOf(false) }
                                var picture by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
                                LaunchedEffect(file.uri) {
                                    picture = ImageText.preview(context,Uri.parse(file.uri))
                                    loaded = true
                                }
                                val bitmap = picture
                                if (bitmap != null) {
                                    var zoom by remember { mutableFloatStateOf(1f) }
                                    var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                                    val transform = rememberTransformableState { factor,pan,_ ->
                                        zoom = (zoom * factor).coerceIn(1f,5f)
                                        val dx = constraints.maxWidth * (zoom-1)/2
                                        val dy = constraints.maxHeight * (zoom-1)/2
                                        offset = androidx.compose.ui.geometry.Offset(
                                            (offset.x+pan.x).coerceIn(-dx,dx),(offset.y+pan.y).coerceIn(-dy,dy))
                                    }
                                    androidx.compose.foundation.Image(bitmap.asImageBitmap(),file.name,
                                        Modifier.fillMaxSize().transformable(state = transform,canPan = { zoom > 1f })
                                            .graphicsLayer {
                                                scaleX = zoom
                                                scaleY = zoom
                                                translationX = offset.x
                                                translationY = offset.y
                                            })
                                    if (zoom > 1f) FilledTonalButton(onClick = { zoom = 1f; offset = androidx.compose.ui.geometry.Offset.Zero },
                                        modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)) { Text("还原") }
                                } else if (loaded) Text("无法预览，请检查原图或重新授权。")
                                else CircularProgressIndicator()
                            }
                        }
                    }
                    Text(if (photos.size > 1) "左右滑动换图 · 双指放大" else "双指放大",
                        Modifier.align(Alignment.CenterHorizontally).padding(14.dp),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    correctingFile?.let { file ->
        AlertDialog(onDismissRequest = { correctingFile = null }, title = { Text("选择分类") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(file.name)
                    val available = labels

                    val pick = recommend(file)?.label
                    var bodyPick by remember(file.uri) { mutableStateOf<CategoryKey?>(null) }
                    val currentKey = remember(file.uri) { habitId(file.uri) }
                    if (learning && file.matchedKeyword != "人工指定" && file.classificationReason != "沿用人工纠正" &&
                        examples.none { it.id == currentKey }) {
                        BodyRecommendation(file,files,examples,available,save = {
                            examples = it
                            store.save(it)
                        }, choose = { bodyPick = it })
                    }
                    val choices = (listOfNotNull(bodyPick,pick) + frequent + available).filter { it in available }.distinct() + listOf("未分类" to "")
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
                                    completed=completed-file.uri
                                    status = if(category=="未分类") "已标记为待确认" else "已选择 $title"
                                    archiveSummary=""
                                } catch (e: Exception) { status = "保存失败 · "+friendly(e);showStats=true }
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

@Composable
private fun CategoryMark(category: String, uncertain: Boolean) {
    val (icon,accent) = when {
        uncertain -> Icons.Rounded.HelpOutline to Accent.Coral
        category == "学业" -> Icons.Rounded.School to Accent.Blue
        category == "科研" -> Icons.Rounded.Science to Accent.Violet
        category == "竞赛" -> Icons.Rounded.EmojiEvents to Accent.Gold
        category == "工作" -> Icons.Rounded.Work to Accent.Sky
        category == "生活" -> Icons.Rounded.Favorite to Accent.Mint
        else -> Icons.Rounded.Folder to Accent.Blue
    }
    AccentIcon(icon,accent,40.dp)
}
