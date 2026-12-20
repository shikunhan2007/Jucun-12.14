package com.jucun.core.scanner

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.jucun.core.model.FileInfo
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.io.File

internal data class Route(val root:String,val parts:List<String>,val bound:CategoryKey?=null) {
    val fixed get()=parts.isEmpty()
    val home get()=parts.size==2
    fun request(f:FileInfo)=MoveRequest(f,root,fixed,folders=parts,home=home)
}

internal fun boundCategory(f:FileInfo, keys:Set<CategoryKey>):CategoryKey? =
    listOf(f.category to f.subCategory, f.category to "").firstOrNull { it in keys }

// Resolve at most once per destination, independent of how many files are in the folder.
internal data class Destination(val route:Route,val path:String,val existing:String?,val missing:List<String>)
internal data class DirectItem(val file:FileInfo,val dir:Destination?,val problem:String="",val inPlace:Boolean=false) {
    val available get()=dir!=null && problem.isEmpty() && !inPlace
}
internal class DirectPlan(val rows:Map<String,DirectItem>,val grants:Set<Uri>) {
    val groups=rows.values.filter { it.available }.groupBy { requireNotNull(it.dir) }
    val ready=groups.values.flatten().map { it.file.uri }.toSet()
    val blocked=rows.values.count { it.problem.isNotBlank() }
    val settled=rows.values.count { it.inPlace }
    fun requests(review:ReviewPlan,selected:Set<String>,bindings:Map<CategoryKey,String>):List<MoveRequest> {
        if (review.gallery || selected.isEmpty() || !ready.containsAll(selected)) return emptyList()
        val result=ArrayList<MoveRequest>()
        for(f in review.movable) if(f.uri in selected) {
            val entry=rows[f.uri] ?: return emptyList()
            val route=entry.dir?.route ?: return emptyList()
            val key=boundCategory(f,bindings.keys)
            if(f!=entry.file || !entry.available || key!=route.bound ||
                (key!=null && bindings[key]!=route.root)) return emptyList()
            result.add(route.request(f))
        }
        return result.takeIf { it.size==selected.size && it.map { r->r.file.uri }.toSet()==selected }.orEmpty()
    }
}

internal fun readablePlace(path:String):String {
    val primary=android.os.Environment.getExternalStorageDirectory().absolutePath
    return when {
        path==primary -> "手机存储"
        path.startsWith("$primary/") -> "手机存储 / "+path.removePrefix("$primary/")
        path.startsWith("primary:") -> "手机存储 / "+path.removePrefix("primary:")
        else -> path
    }
}

internal fun inspectRoute(ctx:Context,route:Route):Destination {
    val picked=Uri.parse(route.root)
    check(!isBin(route.root)) { "文件夹在回收站，请先恢复" }
    val root=checkNotNull(docRoot(ctx,picked)) { "整理位置无法读取" }
    check(root.isDirectory && root.canWrite() && root.name!=BIN) { "目标文件夹不可写或已移动" }
    var dir:DocumentFile?=root
    val missing=mutableListOf<String>()
    for(name in route.parts) {
        val parent=dir
        dir=if (parent==null) null else if (picked.scheme=="file") {
            val child=checkedFile(ctx,Uri.fromFile(File(filePath(parent.uri),name)))
            if (!child.exists()) null else DocumentFile.fromFile(child)
        } else {
            val hits=parent.listFiles().filter { it.name.equals(name,true) }
            check(hits.size<=1) { "存在多个同名文件夹" }
            hits.singleOrNull()
        }
        if (dir==null) missing.add(name)
        else check(dir.name==name && dir.isDirectory && dir.canWrite()) { "「$name」名称冲突或不可写" }
    }
    val path=(listOf(displayPath(picked).trimEnd('/'))+route.parts).joinToString("/")
    return Destination(route,path,dir?.uri?.toString(),missing)
}

// Read only. Creating folders belongs exclusively to MoveService after a confirmation.
internal suspend fun planDirect(ctx:Context,files:List<FileInfo>,bound:Map<CategoryKey,Uri>):DirectPlan=withContext(Dispatchers.IO) {
    val disks=volumes(ctx).sortedByDescending { it.path.length }
    val catalog=FolderCatalog(ctx)
    moveLock.withLock { catalog.reconcile() }
    val grants=linkedSetOf<Uri>()
    val permission=mutableMapOf<Uri,Boolean>()
    val cache=mutableMapOf<Route,Result<Destination>>()
    val routes=mutableMapOf<Pair<Uri,String>,Route>()
    val rows=linkedMapOf<String,DirectItem>()
    for(f in files) {
        ensureActive()
        rows[f.uri]=try {
            val src=Uri.parse(f.uri)
            val disk=if(src.scheme=="file") checkNotNull(disks.firstOrNull { accessible(it,filePath(src)) }) {
                "请检查手机文件访问权限"
            } else null
            val base=if (disk!=null) Uri.fromFile(disk) else treeOf(f.uri)
            val key=boundCategory(f,bound.keys)
            val route=when {
                key!=null -> Route(bound.getValue(key).toString(),emptyList(),key)
                else -> routes.getOrPut(base to f.category) {
                    catalog.defaultRoute(base,f.category)
                }
            }
            val target=Uri.parse(route.root)
            check(src.scheme==target.scheme && src.authority==target.authority) { "固定目录和原文件的存储服务不同，请调整去向" }
            if(disk!=null) check(accessible(disk,filePath(target))) { "固定目录在其他存储卷，请调整去向" }
            else {
                val missing=listOf(base,target).distinct().filterNot { u -> permission.getOrPut(u) { writable(ctx,u) } }
                grants.addAll(missing)
                check(missing.isEmpty()) { "需先允许写入这个目录" }
            }
            val dir=cache.getOrPut(route) { runCatching { inspectRoute(ctx,route) } }.getOrThrow()
            DirectItem(f,dir,inPlace=dir.existing?.let { identity(it)==identity(requireNotNull(f.parentUri)) }==true)
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { DirectItem(f,null,friendly(e)) }
    }
    DirectPlan(rows,grants)
}