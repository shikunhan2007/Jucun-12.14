package com.jucun.core.scanner

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract.Document
import androidx.documentfile.provider.DocumentFile
import com.jucun.core.classification.*
import com.jucun.core.database.JucunDatabase
import com.jucun.core.database.UserProfile
import com.jucun.core.extraction.*
import com.jucun.core.extractor.DocxTextExtractor
import com.jucun.core.model.FileInfo
import com.jucun.core.util.Sha256Utils
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

class FileTreeScanner(internal val context: Context) {
    internal suspend fun enumerate(trees: List<Uri>, report: suspend (String) -> Unit) = enumerate(trees, emptySet(), report)

    internal suspend fun enumerate(trees: List<Uri>, ignored: Set<String>, report: suspend (String) -> Unit): Pair<List<FileInfo>,Int> {
        require(trees.isNotEmpty()) { "请先添加可读取的目录" }
        val docs = SafDocuments(context)
        val job = currentCoroutineContext().job
        val excluded = moveLock.withLock { docs.journal.tickets().filter { it.trash }.map { identity(it.to) }.toSet() }

        var skipped = 0
        val entries = mutableListOf<FileInfo>()
        val visited = hashSetOf<String>()
        suspend fun visit(directory: Uri) {
            job.ensureActive()
            val children = docs.children(directory) { job.ensureActive() }
            for (child in children) {
                job.ensureActive()
                val uri = child.uri.toString()
                val key = identity(uri)
                if (key in ignored || !visited.add(key)) continue
                if (child.mime == Document.MIME_TYPE_DIR) {
                    if (child.name.equals(BIN,true) || key in excluded) continue
                    try { visit(child.uri) }
                    catch (e: CancellationException) { throw e }
                    catch (e: SecurityException) { if (directory.scheme == "file" && !phoneAccess()) throw e else skipped++ }
                    catch (_: Exception) { skipped++ }
                } else {
                    entries.add(FileInfo(uri,child.name,uri,directory.toString(),child.mime,child.size,
                        child.modified,"待分析",classificationStatus = "PENDING"))
                    if (entries.size % 100 == 0) report("已发现 ${entries.size} 份文件")
                }
            }
        }
        var readable = 0
        for (tree in trees) {
            job.ensureActive()
            try {
                // A nested SAF document must remain the selected subtree.
                val uri = if (tree.scheme == "content" && tree.pathSegments.size == 4 && tree.pathSegments[2] == "document")
                    tree else requireNotNull(docRoot(context,tree)).uri
                val key = identity(uri.toString())
                if (ignored.any { root -> key == root || key.startsWith(root.trimEnd('/') + "/") }) {
                    readable++
                    continue
                }
                if (key in excluded || isBin(uri.toString())) continue
                if (key in visited) continue
                visit(uri)
                visited.add(key)
                readable++
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { skipped++ }
        }
        check(readable > 0) { "没有可读目录，请检查存储设备或重新添加文件夹" }
        return entries to skipped
    }

    internal suspend fun duplicates(trees: List<Uri>, report: suspend (String) -> Unit): DuplicateResult =
        withContext(Dispatchers.IO) {
            val (entries, skipped) = enumerate(trees,report = report)
            val job = currentCoroutineContext().job
            val result = verifyCandidates(entries, report) { file ->
                job.ensureActive()
                val uri = Uri.parse(file.uri)
                if (uri.scheme == "file" && !phoneAccess()) throw SecurityException()
                Sha256Utils.calculateSha256(context,uri) { job.ensureActive() }
            }
            job.ensureActive()
            result.copy(skipped = skipped + result.skipped)
        }

    suspend fun scan(
        trees: List<Uri>, rules: List<CustomRule>, mode: ScanMode = ScanMode.SMART,
        previous: Map<String,FileInfo> = emptyMap(),
        listed: suspend (List<FileInfo>) -> Unit = {},
        progress: suspend (Int, Int, String, FileInfo?) -> Unit = { _,_,_,_ -> }
    ): List<FileInfo> = withContext(Dispatchers.IO) {
        require(StandardRules.valid(rules)) {
            "请先设置有效且不重名的分类"
        }
        val job = currentCoroutineContext().job
        val (fresh, unreadable) = if (trees.firstOrNull()?.isGalleryItem() == true) {
            val selected = trees.distinct()
            val photos = selected.mapIndexedNotNull { index, uri ->
                job.ensureActive()
                try {
                    require(uri.isGalleryItem())
                    val resolver = context.contentResolver
                    val mime = resolver.getType(uri)
                    var name = "图库图片 ${index + 1}"
                    var size = -1L
                    // Photo Picker does not expose document-tree columns such as last_modified.
                    val fields = arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE)
                    try {
                        resolver.query(uri, fields, null, null, null)?.use { row ->
                            if (row.moveToFirst()) {
                                row.getColumnIndex(fields[0]).takeIf { it >= 0 && !row.isNull(it) }?.let { name = row.getString(it) }
                                row.getColumnIndex(fields[1]).takeIf { it >= 0 && !row.isNull(it) }?.let { size = row.getLong(it) }
                            }
                        }
                    } catch (_: IllegalArgumentException) { /* Some providers only supply MIME type. */ }
                    if (!ImageText.supports(name, mime)) return@mapIndexedNotNull null
                    FileInfo(uri.toString(), name, uri.toString(), null, mime, size,
                        0L, "待分析", classificationStatus = "PENDING")
                } catch (e: CancellationException) { throw e }
                  catch (_: Exception) { null }
            }
            check(photos.isNotEmpty()) { "无法读取所选图片，请从图库重新选择 JPG、PNG 等图片" }
            photos to (selected.size - photos.size)
        } else enumerate(trees) { progress(-1,0,it,null) }
        val entries = resumeQueue(fresh,previous)
        var skipped = unreadable
        listed(entries)
        val pipeline = Pipeline(context,rules,mode,job)
        val result = mutableListOf<FileInfo>()
        try {
            for ((index, file) in entries.withIndex()) {
                if (file.uri.startsWith("file:") && !phoneAccess()) throw SecurityException()
                job.ensureActive()
                if (file.classificationStatus != "PENDING") {
                    result.add(file)
                    continue
                }
                if (index == 0 || index % 256 == 0 || entries[index-1].classificationStatus != "PENDING") pipeline.prepare(entries.subList(index,minOf(entries.size,index+256)))
                job.ensureActive()
                val known = pipeline.knownDigest(file)
                progress(index,skipped,if (known == null) "校验 · ${file.name}" else "复用历史 · ${file.name}",null)
                val next = try {
                    val digest = known ?: checkNotNull(Sha256Utils.calculateSha256(context,Uri.parse(file.uri)) { job.ensureActive() })
                    pipeline.run(file.copy(sha256 = digest)) { stage ->
                        progress(index,skipped,"$stage · ${file.name}",null)
                    }.also { result.add(it) }
                } catch (e: CancellationException) { throw e }
                  catch (e: SecurityException) { throw e }
                  catch (e: LocalClassificationException) { throw e }
                  catch (_: Exception) { skipped++; file.copy(category = "读取失败",classificationStatus = "FAILED") }
                progress(index,skipped,"",next)
            }
            job.ensureActive()
            progress(entries.size,skipped,"",null)
            result
        } finally { pipeline.close() }
    }
}

private class Pipeline(
    private val context: Context, private val rules: List<CustomRule>, private val mode: ScanMode, private val job: Job
) : AutoCloseable {
    private val dao = JucunDatabase.getDatabase(context).jucunDao()
    private val version = (rules.versionFor(mode) + "-shared-" + QwenEngine.installed(context))
    private val byLabel = rules.associateBy { it.label }
    private val original = rules.mapNotNull(StandardRules::original)
    private val local = SmartFileClassifier(context,original)
    private val documents = rules.filter { r -> r.parent.isNotEmpty() || r.terms.isNotBlank() || !r.purpose.isNullOrBlank() || !r.examples.isNullOrBlank() || rules.none { it.parent == r.name } }
    private val documentEdits = documents.filter { StandardRules.original(it) == null || !it.examples.isNullOrBlank() }
    private val bge = lazy { BgeClassifier(context.applicationContext) }
    private val qwen = lazy { LocalQwenClassifier(QwenEngine(context.applicationContext,job)) }
    private var bgeFailed = false
    private var unavailable: String? = null

    private var cachedRows = emptyMap<String,List<com.jucun.core.database.ScannedFile>>()
    suspend fun prepare(files: List<FileInfo>) {
        cachedRows = dao.reusable(files.map { it.uri },version).groupBy { it.uri }
    }

    fun knownDigest(file: FileInfo) = reusableDigest(file, cachedRows[file.uri].orEmpty())

    suspend fun run(f: FileInfo, stage: suspend (String) -> Unit): FileInfo {
        val webExt = f.name.substringAfterLast('.', "").substringBefore(" (").lowercase()
        val web = webExt in com.jucun.core.extraction.WebText.extensions
        val cached = cachedRows[f.uri]?.firstOrNull {
            if (web && !it.userConfirmed && it.classificationReason?.startsWith("网页源码 · ") != true) return@firstOrNull false
            it.name == f.name && it.sha256 == f.sha256 && f.sha256 != null
        }
        if (cached != null && (rules.any { it.main == cached.category && it.sub == cached.subCategory } || (cached.userConfirmed && cached.category == "未分类"))) {
            return f.copy(category = cached.category,subCategory = cached.subCategory,
                classificationStatus = if (cached.category == "未分类") "NEEDS_REVIEW" else "CLASSIFIED",confidence = if (cached.userConfirmed) 0f else cached.confidence,
                matchedKeyword = "CACHE",classificationReason = if (cached.userConfirmed) "沿用人工纠正" else
                    cached.classificationReason ?: "沿用历史分类")
        }
        fun answer(label: String?, via: String, reason: String, score: Float = 0f): FileInfo {
            val rule = label?.let(byLabel::get)
            val ok = rule != null
            return f.copy(category = rule?.main ?: "未分类",subCategory = rule?.sub.orEmpty(),
                classificationStatus = if (ok) "CLASSIFIED" else "NEEDS_REVIEW",
                classificationReason = (if (web) "网页源码 · " else if (ImageText.supports(f.name, f.mimeType) && via in listOf("BGE","Qwen3","正文规则")) "图片文字 · " else "") + "$via · $reason",confidence = score,matchedKeyword = via)
        }
        val image = ImageText.supports(f.name, f.mimeType)
        val candidatesPool = documents
        val edited = documentEdits
        val base = f.name.substringBeforeLast('.')
        val nameScores = edited.associate { it.label to it.score(base) }
        val explicit = ScanPolicy.clear(nameScores,1f,1f)
        val standard = if (image) null else local.diagnose(f.name).let {
            "${it.finalCategory}/${it.finalSubCategory}".takeIf { category -> category in byLabel }
        }
        val named = explicit ?: standard ?: ScanPolicy.clear(rules.associate { it.label to
            if (it.name.length >= 2 && base.contains(it.name,true)) it.name.length.toFloat() else 0f },2f,1f)
        if (mode == ScanMode.FAST && image) return answer(null,"图片","智能扫描可识别图片文字").copy(classificationStatus = "NO_TEXT")
        if (mode == ScanMode.FAST) return answer(named,"文件名规则",if (named == null) "没有明确匹配" else "命中分类规则")
        if (!image && mode == ScanMode.SMART && named != null && ((nameScores[named] ?: 0f) >= 4f ||
                original.any { item -> "${item.mainCategory}/${item.subCategory}" == named &&
                    item.positiveExamples.any { it.length >= 4 && f.name.contains(it,true) } }))
            return answer(named,"文件名规则","匹配典型文件名或自定义关键词")

        stage(if (image) "识别图片文字" else "提取正文")
        val uri = Uri.parse(f.uri)
        val sample = mode == ScanMode.SMART
        val raw = if (web) {
            com.jucun.core.extraction.WebText.read(context, uri, webExt)
        } else if (image) {
            val words = ImageText.read(context, uri)
            job.ensureActive()
            if (words == null) return answer(null,"图片读取失败","请检查图片是否能打开，或手动选择分类")
                .copy(classificationStatus = "NO_TEXT")
            if (words.count { it.isLetterOrDigit() } < 8)
                return answer(null,"图片","文字太少，未自动分类").copy(classificationStatus = "NO_TEXT")
            words
        } else when (val ext = f.name.substringAfterLast('.',"").lowercase()) {
            "doc","docx" -> DocxTextExtractor.inspect(context,uri,legacyExtension = ext == "doc").let {
                if (it.isPdf) PdfTextExtractor.extract(context,uri,sample) else it.text
            }
            "pdf" -> PdfTextExtractor.extract(context,uri,sample)
            "pptx" -> PptxTextExtractor.extract(context,uri)
            "xlsx" -> XlsxTextExtractor.extract(context,uri)
            else -> null
        }
        job.ensureActive()
        if (raw.isNullOrBlank()) return if (sample && named != null)
            answer(named,"文件名规则","未取得正文，依据文件名推荐")
        else answer(null,"未提取","没有可用正文，请人工确认").copy(classificationStatus = "NO_TEXT")
        val text = if (sample) ScanPolicy.excerpt(raw) else raw
        val userScores = edited.associate { it.label to it.score(text) }
        val scoresByRule = local.diagnose(f.name,extractedText = text).subCategoryScores + userScores
        val strong = ScanPolicy.clear(userScores,2f,1f) ?: ScanPolicy.clear(scoresByRule,6f,2.5f)
        if (sample && strong != null && (named == null || named == strong) &&
            !ScanPolicy.conflicts(text,byLabel[strong]?.origin ?: strong))
            return answer(strong,"正文规则","匹配分类知识库或自定义关键词")
        var candidates = candidatesPool
        if (sample || candidatesPool.size > 20) {
            stage("BGE 语义匹配")
            val scores = if (bgeFailed) emptyMap() else try {
                bge.value.customScores(f.name.take(40)+"\n"+text.take(180),candidatesPool)
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { bgeFailed = true; emptyMap() }
              catch (_: LinkageError) { bgeFailed = true; emptyMap() }
            job.ensureActive()
            val best = ScanPolicy.clear(scores,.63f,.05f)
            if (sample && best != null && (named == null || named == best) && (strong == null || strong == best))
                return answer(best,"BGE","与自定义分类的语义最接近",scores.getValue(best))
            if (scores.isNotEmpty()) {
                val shortlist = ScanPolicy.shortlist(scores,scoresByRule,named)
                candidates = candidatesPool.filter { it.label in shortlist }
            } else if (candidatesPool.size > 20) {
                val shortlist = ScanPolicy.shortlist(emptyMap(),scoresByRule,named)
                if (shortlist.isEmpty()) return answer(null,"待确认","语义筛选不可用，请手动选择")
                candidates = candidatesPool.filter { it.label in shortlist }
                if (candidates.isEmpty()) return answer(null,"待确认","请手动选择")
            }
        }
        if (!QwenEngine.supported()) return answer(null,"待确认","此设备无法运行 Qwen3，请人工确认")
        if (!QwenEngine.installed(context)) return answer(null,"待确认","请手动选择分类，或安装增强模型后重试")
        unavailable?.let { return answer(null,"待确认",it) }
        stage("Qwen3 判别")
        val prediction = try {
            qwen.value.custom(text,candidates,sample)
        } catch (e: CancellationException) { throw e }
          catch (e: Exception) {
            val detail = friendly(e)
            if (!sample) throw LocalClassificationException(detail)
            unavailable = detail
            return answer(null,"待确认",detail)
        }
        val label = prediction.category?.first
        return answer(label,"Qwen3",prediction.reason,prediction.confidence)
    }

    override fun close() {
        try { if (qwen.isInitialized()) qwen.value.close() }
        finally { if (bge.isInitialized()) bge.value.close() }
    }
}
