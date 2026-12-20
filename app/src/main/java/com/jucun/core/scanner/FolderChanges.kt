package com.jucun.core.scanner

import java.io.File
import java.nio.file.Files

internal enum class FolderAction(val title:String) { MOVE("移动"), RENAME("重命名"), TRASH("移入回收站"), RESTORE("恢复") }

internal data class FolderSnapshot(val files:Int,val folders:Int,val bytes:Long,val stamp:Long)
internal data class FolderChange(val from:File,val to:File,val action:FolderAction,val snapshot:FolderSnapshot,val id:String)

// A prefix must end at a component boundary. "学业" must never match "学业资料".
internal fun relocatePath(value:String,old:String,new:String):String =
    if(value==old || value.startsWith("$old/")) new+value.substring(old.length) else value

internal fun folderSnapshot(dir:File):FolderSnapshot {
    check(dir.isDirectory && dir.canonicalFile==dir.absoluteFile) { "文件夹已移动或不可访问" }
    var files=0
    var folders=0
    var size=0L
    var stamp=dir.lastModified()
    val stack=ArrayDeque<File>()
    stack.add(dir)
    while(stack.isNotEmpty()) {
        val next=stack.removeLast()
        val children=checkNotNull(next.listFiles()) { "有文件夹不可读取，已停止" }
        for(f in children) {
            check(!f.name.equals(BIN,true) && !Files.isSymbolicLink(f.toPath())) { "包含回收站或链接，请先单独处理" }
            stamp+=31L*f.path.hashCode()+f.lastModified()
            if (f.isDirectory) { stack.add(f);folders++ }
            else { check(f.isFile) { "含非常规文件，已停止" };files++;size+=f.length() }
        }
    }
    return FolderSnapshot(files,folders,size,stamp)
}

internal fun checkFolderPath(from:File,to:File) {
    require(validMoveName(to.name)) { "文件夹名称无效" }
    check(from.isDirectory && from.absoluteFile==from.canonicalFile && to.absoluteFile==to.canonicalFile) { "位置已变化或包含链接" }
    check(!to.path.equals(from.path,true) && !to.path.startsWith(from.path+File.separator,true)) { "不能移到原位置或自身内部" }
    check(!Files.exists(to.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)) { "已有同名文件或目录，不会覆盖" }
}

internal fun applyFolderChange(change:FolderChange,checkIdentity:()->Unit) {
    checkFolderPath(change.from,change.to)
    check(change.snapshot==folderSnapshot(change.from)) { "内容已变化，请重新确认" }
    checkIdentity()
    // Same-volume move only, no replacement, recursive copying or deletion.
    Files.move(change.from.toPath(),change.to.toPath())
}

internal fun Ticket.mapLocations(map:(String)->String):Ticket = copy(
    source=map(source),from=map(from),to=map(to),moved=map(moved),
    intermediate=map(intermediate),restoreDir=map(restoreDir)
)
