package com.jucun.core.ui.home

import android.content.Context
import android.net.Uri
import android.os.Environment
import com.jucun.core.database.*
import com.jucun.core.scanner.*
import com.jucun.core.util.Sha256Utils
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

internal data class CheckResult(val reviews: List<Review>, val skipped: Int, val count: Int)
private val checkLock=Mutex()
internal const val DOWNLOAD_ONLY="[]"

internal fun assistantScope(task: ScanSession?, downloads: Boolean): String? =
    task?.selectedDomainsSnapshot ?: if (downloads) DOWNLOAD_ONLY else null

internal suspend fun inspectFiles(ctx: Context,dao: JucunDao,task: ScanSession?,downloads: Boolean,
    excluded: Set<String>, muted: Set<String>, report: suspend (String)->Unit = {}): CheckResult =
    withContext(Dispatchers.IO) {
        checkLock.withLock {
            val prefs=ctx.getSharedPreferences("assistant",0)
            val marks=ctx.getSharedPreferences("library_marks",0)
            val job=currentCoroutineContext().job
            val roots=task?.roots().orEmpty()
            val scanner=FileTreeScanner(ctx)
            val extra=if (downloads && phoneAccess()) volumes(ctx).map { File(it,Environment.DIRECTORY_DOWNLOADS) }
                .filter { it.isDirectory }.map { Uri.fromFile(it) } else emptyList()
            val trees=(roots+extra).distinct()
            check(trees.isNotEmpty()) { "未找到可读的下载目录，请检查权限或先扫描指定目录" }
            val (files,missed)=scanner.enumerate(trees,excluded,report)
            val previous=task?.let { dao.getFilesByScanId(it.scanId).associateBy { row -> identity(row.uri) } }.orEmpty()
            val downloadRoots=extra.map { identity(it.toString()).trimEnd('/')+"/" }
            val scanned=roots.mapNotNull { root ->
                runCatching {
                    val doc=if (root.scheme=="content" && root.pathSegments.size==2) requireNotNull(docRoot(ctx,root)).uri else root
                    identity(doc.toString()).trimEnd('/')+"/"
                }.getOrNull()
            }
            val baseline=prefs.getStringSet("downloadBaseline",null)
            val initial=mutableSetOf<String>()
            val latest=if (extra.isNotEmpty() && downloadRoots.any { dir->scanned.none { dir.startsWith(it) } }) dao.latestIndex().associateBy { identity(it.uri) } else emptyMap()
            val hashes=mutableMapOf<String,String>()
            val verified=if (listOf("内容重复","重复下载","版本冲突").all { it in muted }) null
                else verifyCandidates(files,report) { f ->
                    Sha256Utils.calculateSha256(ctx,Uri.parse(f.uri)) { job.ensureActive() }?.also { hashes[f.uri]=it }
                }
            val duplicates=verified?.files.orEmpty().associate { it.uri to it.sha256 }
            val downloadGroups=verified?.files.orEmpty().filter {
                downloadPath(identity(it.uri).substringBeforeLast('/'))
            }.mapNotNull { it.sha256 }.toSet()
            val collisions=if ("版本冲突" in muted) emptyMap() else conflicts(files,hashes)
            val now=System.currentTimeMillis()
            val reviews=files.mapNotNull { f ->
                job.ensureActive()
                val key=identity(f.uri)
                val extraOnly=downloadRoots.any { key.startsWith(it) } && scanned.none { key.startsWith(it) }
                val old=previous[key] ?: if(extraOnly) latest[key] else null
                val known=if (!extraOnly) false else {
                    val signature=adviceDigest("$key|${f.size}|${f.lastModified}")
                    if (baseline==null) initial.add(signature)
                    baseline==null || signature in baseline
                }
                val hash=duplicates[f.uri]
                val conflict=collisions[f.uri]
                val reasons=suggestions(f,old?.info(),known,hash!=null && hash in downloadGroups,
                    hash!=null,conflict!=null,marks.getLong("opened:"+f.uri,0),now,muted)
                if (reasons.isEmpty()) return@mapNotNull null
                val group=hash?.takeIf { "重复下载" in reasons || "内容重复" in reasons }
                Review(f.name,reasons,reviewKey(f,reasons,group),group,f.size,
                    reviewKey(f,emptyList(),null),f.parentUri.orEmpty(),conflict?.takeIf { "版本冲突" in reasons })
            }
            job.ensureActive()
            if (extra.isNotEmpty() && baseline==null && prefs.getBoolean("downloads",false) &&
                prefs.getStringSet("excluded",emptySet())==excluded)
                prefs.edit().putStringSet("downloadBaseline",initial).apply()
            val hidden=prefs.getStringSet("hidden",emptySet()).orEmpty()
            CheckResult(reviews.filterNot { it.key in hidden || it.noticeKey in hidden },
                missed+(verified?.skipped ?: 0)+if(downloads && extra.isEmpty()) 1 else 0,files.size)
        }
    }
