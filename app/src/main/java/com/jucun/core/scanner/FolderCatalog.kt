package com.jucun.core.scanner

import android.content.Context
import android.net.Uri
import android.system.Os
import androidx.room.withTransaction
import com.jucun.core.database.JucunDatabase
import com.jucun.core.ui.files.followFiles
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class CatalogFolder(val uri:String,val created:Boolean,val original:String?=null)

private fun File.link()=Uri.fromFile(this).toString()
private fun File.id()=Os.stat(path).let { "${it.st_dev}:${it.st_ino}" }

internal class FolderCatalog(private val ctx:Context) {
    private val prefs=ctx.getSharedPreferences("organized_folders",0)
    private fun read(key:String)=prefs.getStringSet(key,emptySet()).orEmpty().toSet()
    private fun trash()=prefs.all.filterKeys { it.startsWith("trash:") }.mapKeys { it.key.removePrefix("trash:") }
    fun created(key:String)=key in read("created")

    fun remember(uri:String,created:Boolean) {
        val folders=read("folders")
        if(!created && uri in folders) return
        val edit=prefs.edit().putStringSet("folders",folders+uri)
        if(created) {
            edit.putStringSet("created",read("created")+uri)
            if(uri.startsWith("file:")) edit.putString("owner:$uri",checkedFile(ctx,Uri.parse(uri)).id())
        }
        check(edit.commit()) { "未能保存文件夹记录" }
    }

    fun list():List<CatalogFolder> {
        val owned=read("created")
        val active=read("folders").filterNot(::isBin).map { CatalogFolder(it,it in owned) }
        return active.sortedWith(compareByDescending<CatalogFolder> { it.created }.thenBy { it.uri })+
            trash().map { (key,original)->CatalogFolder(key,true,original as String) }
    }

    fun defaultRoute(base:Uri,category:String):Route {
        val normal=autoFolders(category,true)
        if(base.scheme!="file") return Route(base.toString(),normal)
        val home=File(filePath(base),ORGANIZED)
        val actual=prefs.getString("route:"+home.link(),null)
        val child=prefs.getString("route:"+File(home,category).link(),null)
        return when {
            child!=null -> Route(child,emptyList())
            actual!=null -> Route(actual,autoFolders(category,false))
            else -> Route(base.toString(),normal)
        }
    }

    private fun ownedFolder(uri:String):File {
        check(phoneAccess() && uri.startsWith("file:")) { "请开启手机文件访问权限" }
        check(created(uri)) { "仅管理矩存新建的文件夹" }
        val folder=checkedFile(ctx,Uri.parse(uri))
        check(folder.isDirectory && folder.canRead() && folder.canWrite() && folder !in volumes(ctx)) { "位置已变化或不可写" }
        check(folder.id()==prefs.getString("owner:$uri",null)) { "此路径下的文件夹已变化，已停止操作。请先在手机文件管理器中核对。" }
        return folder
    }

    suspend fun plan(uri:String,action:FolderAction,input:String=""):FolderChange=withContext(Dispatchers.IO) {
        moveLock.withLock {
            reconcile()
            val from=ownedFolder(uri)
            val base=volumes(ctx).first { accessible(it,from) }
            check((action==FolderAction.RESTORE)==isBin(uri)) { "请先恢复文件夹" }
            val target=when(action) {
                FolderAction.RENAME -> {
                    require(validMoveName(input)) { "名称无效，请勿输入路径或特殊符号" }
                    File(from.parentFile,input)
                }
                FolderAction.MOVE -> File(checkedFile(ctx,Uri.parse(input)),from.name)
                FolderAction.TRASH -> File(File(File(base,BIN),UUID.randomUUID().toString()),from.name)
                FolderAction.RESTORE -> filePath(Uri.parse(checkNotNull(prefs.getString("trash:$uri",null))))
            }
            check(accessible(base,target)) { "只能在原存储区内移动" }
            check(isBin(target.link())==(action==FolderAction.TRASH)) { "不能移动到回收站内部" }
            checkFolderPath(from,target)
            if(action!=FolderAction.TRASH) check(target.parentFile?.canWrite()==true) { "目标父目录不存在或不可写" }
            FolderChange(from,target,action,folderSnapshot(from),from.id())
        }
    }

    suspend fun commit(change:FolderChange)=withContext(Dispatchers.IO) {
        moveLock.withLock {
            reconcile()
            val (from,to,action,_,id)=change
            val source=ownedFolder(from.link())
            val base=volumes(ctx).first { accessible(it,source) }
            check(source.id()==id && accessible(base,to) && checkedFile(ctx,Uri.fromFile(to))==to) { "文件夹已变化" }
            val journal=SafDocuments(ctx).journal
            check(journal.tickets().none { t -> t.pending &&
                t.mapLocations { relocatePath(it,from.link(),to.link()) }!=t }) { "有文件待核对，请先查看整理历史" }
            if(action==FolderAction.TRASH) {
                val bin=File(base,BIN)
                check(bin.canonicalFile==bin && (bin.isDirectory || bin.mkdir()))
                check(to.parentFile?.parentFile==bin && to.parentFile?.mkdir()==true) { "无法创建回收位置" }
            }
            val parent=requireNotNull(to.parentFile)
            check(parent.isDirectory && parent.canWrite() && Os.stat(from.path).st_dev==Os.stat(parent.path).st_dev) {
                "目标不可写或不在同一存储卷"
            }
            val record=JSONObject().put("old",from.link()).put("new",to.link()).put("action",action.name).put("id",id)
            withContext(NonCancellable) {
                applyFolderChange(change) {
                    check(from.id()==id)
                    check(prefs.edit().putString("pending",record.toString()).commit()) { "无法保存恢复记录" }
                }
                reconcile()
                runCatching { android.media.MediaScannerConnection.scanFile(ctx,arrayOf(from.path,to.path),null,null) }
                Unit
            }
        }
    }

    // Called under moveLock. If interrupted, repair metadata only, never repeat the rename.
    suspend fun reconcile() {
        val record=JSONObject(prefs.getString("pending",null) ?: return)
        val old=record.getString("old")
        val new=record.getString("new")
        val from=checkedFile(ctx,Uri.parse(old))
        val to=checkedFile(ctx,Uri.parse(new))
        val id=record.getString("id")
        if(from.isDirectory && from.id()==id && !to.exists()) {
            check(prefs.edit().remove("pending").commit())
            return
        }
        check(!from.exists() && to.isDirectory && to.id()==id) { "文件夹位置待核对，请检查原目录及目标目录" }
        val action=FolderAction.valueOf(record.getString("action"))
        fun shift(v:String)=relocatePath(v,old,new)
        val db=JucunDatabase.getDatabase(ctx)
        val dao=db.jucunDao()
        val hidden="bin:folder:"
        val previous=if(action==FolderAction.RESTORE) hidden+old else old
        val next=if(action==FolderAction.TRASH) hidden+new else new
        db.withTransaction { dao.shiftFolder(previous,next,old,new) }
        val marks=ctx.getSharedPreferences("library_marks",0)
        val recent=JSONArray(marks.getString("recent","[]"))
        val keys=marks.getStringSet("stars",emptySet()).orEmpty()+List(recent.length()){recent.getString(it)}
        followFiles(ctx,keys.filter { it.startsWith("$previous/") }.associateWith { relocatePath(it,previous,next) })
        SafDocuments(ctx).journal.shiftFolder(::shift)
        val fixed=CategoryFolders(ctx)
        fixed.read().forEach { (key,value)->
            val changed=shift(value.toString())
            if(changed!=value.toString()) fixed.put(key,Uri.parse(changed))
        }
        val edit=prefs.edit()
        for(key in listOf("folders","created")) edit.putStringSet(key,read(key).map(::shift).toSet())
        for((key,value) in prefs.all) if(key.startsWith("owner:")) {
            val uri=key.removePrefix("owner:")
            val updated=shift(uri)
            if(updated!=uri) edit.remove(key).putString("owner:$updated",value as String)
        }
        // Keep the original logical home, even if a user moves it more than once.
        val aliases=prefs.all.filterKeys { it.startsWith("route:") }
        aliases.forEach { (k,v)->edit.putString(k,shift(v as String)) }
        val base=volumes(ctx).first { accessible(it,from) }
        val home=File(base,ORGANIZED)
        val actual=aliases["route:"+home.link()] ?: home.link()
        if(from==home && actual==old) edit.putString("route:$old",new)
        if(from.parentFile?.link()==actual) {
            val key="route:"+File(home,from.name).link()
            if(aliases[key]==null && old !in aliases.values) edit.putString(key,new)
        }
        when(action) {
            FolderAction.TRASH -> edit.putString("trash:$new",old)
            FolderAction.RESTORE -> edit.remove("trash:$old")
            else -> trash().forEach { (key,original)->edit.putString("trash:$key",shift(original as String)) }
        }
        check(edit.remove("pending").commit()) { "位置已变更，请刷新以完成同步" }
    }
}