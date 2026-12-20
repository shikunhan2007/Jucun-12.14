package com.jucun.core

import com.jucun.core.model.FileInfo
import com.jucun.core.scanner.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FolderFlowTest {
    @get:Rule val tmp=TemporaryFolder(File("build/tmp/folder-tests").apply { mkdirs() })
    private val a=FileInfo("a","作业.pdf","src/a","src","application/pdf",11,23,"学业","高数",
        sha256="a".repeat(64),classificationStatus="CLASSIFIED")
    private val b=a.copy(uri="src/b",name="购物.pdf",category="生活",subCategory="")
    private fun item(f:FileInfo,root:String="phone")=DirectItem(f,
        Destination(Route(root,autoFolders(f.category,true)),"$root/矩存整理/${f.category}",null,autoFolders(f.category,true)))
    private fun plan(vararg entries:DirectItem)=DirectPlan(entries.associateBy { it.file.uri },emptySet())
    private fun review(vararg files:FileInfo)=reviewPlan(files.toList(),setOf("学业","生活"),false)
    private fun attempt(block:()->Unit) { assertTrue(runCatching(block).isFailure) }

    @Test fun classificationProvidesPathsWithoutPicker() {
        val p=plan(item(a),item(b,"sd"))
        val req=p.requests(review(a,b),p.ready,emptyMap())
        assertEquals(listOf("phone","sd"),req.map { it.root })
        assertEquals(listOf(listOf("矩存整理","学业"),listOf("矩存整理","生活")),req.map { it.folders })
        assertTrue(req.all { it.home && !it.fixed })
        assertEquals(2,p.groups.size)
    }
    @Test fun cannotSmugglePathComponentsIntoHome() {
        for (s in listOf("学业/高数","..","",BIN,"未分类","..\\work")) attempt { autoFolders(s,true) }
        attempt { checkedRoute(listOf("Other","学业"),"学业",false,true) }
        attempt { checkedRoute(listOf("矩存整理","生活"),"学业",false,true) }
        attempt { checkedRoute(listOf("矩存整理","学业"),"学业",true,true) }
        val parts=autoFolders(a.category,true)
        assertEquals(parts,checkedRoute(parts,a.category,false,true))
        assertEquals(listOf("学业"),autoFolders(a.category,false))
    }
    @Test fun excludesUnselectedPendingAndAlreadyThere() {
        val c=a.copy(uri="c",classificationStatus="NEEDS_REVIEW")
        val d=b.copy(uri="d")
        val e=a.copy(uri="e")
        val p=plan(item(a),item(b),item(d).copy(inPlace=true),DirectItem(e,null,"no permission"))
        assertEquals(setOf(a.uri,b.uri),p.ready)
        assertEquals(1,p.blocked)
        assertEquals(1,p.settled)
        val review=review(a,b,c,d,e)
        assertEquals(listOf(b),p.requests(review,p.ready-a.uri,emptyMap()).map { it.file })
        for (f in listOf(c,d,e)) assertTrue(p.requests(review,setOf(a.uri,f.uri),emptyMap()).isEmpty())
        assertTrue(p.requests(review,emptySet(),emptyMap()).isEmpty())
    }
    @Test fun moreSpecificFixedBindingWinsAndNeverSilentlyChanges() {
        val key="学业" to "高数"
        val main="学业" to ""
        val bound=mapOf(main to "home",key to "math")
        assertEquals(key,boundCategory(a,bound.keys))
        assertEquals(main,boundCategory(a,setOf(main)))
        val p=plan(DirectItem(a,Destination(Route("math",emptyList(),key),"Math","Math",emptyList())))
        val req=p.requests(review(a),p.ready,bound).single()
        assertTrue(req.fixed)
        assertTrue(req.folders.isEmpty())
        for(next in listOf(bound-key,bound+(key to "other"),emptyMap())) assertTrue(p.requests(review(a),p.ready,next).isEmpty())
    }
    @Test fun changedInputOrGalleryCancelsConfirmation() {
        val p=plan(item(a))
        for (f in listOf(a.copy(sha256="x"),a.copy(category="生活"),a.copy(name="another")))
            assertTrue(p.requests(review(f),p.ready,emptyMap()).isEmpty())
        assertTrue(p.requests(reviewPlan(listOf(a),setOf("学业"),true),p.ready,emptyMap()).isEmpty())
        assertTrue(p.requests(review(a),p.ready,mapOf(("学业" to "") to "added")).isEmpty())
    }

    private fun transfer(from:File,to:File,action:FolderAction) {
        val snap=folderSnapshot(from)
        applyFolderChange(FolderChange(from,to,action,snap,"test")) {}
        assertFalse(from.exists())
        assertTrue(to.isDirectory)
    }
    @Test fun moveRenameTrashRestoreNestedFilesAndEmptyDirectories() {
        val home=tmp.newFolder("矩存整理")
        val src=home.resolve("学业").apply { mkdir() }
        src.resolve("空文件夹").mkdir()
        src.resolve("高数").mkdir()
        src.resolve("高数/笔记.txt").writeText("不可丢失")
        src.resolve(".hidden").writeText("hidden")
        val renamed=home.resolve("课程")
        val moved=tmp.newFolder("文档").resolve("课程")
        val deleted=tmp.newFolder(BIN,"unique").resolve("课程")
        assertEquals(2,folderSnapshot(src).files)
        assertEquals(2,folderSnapshot(src).folders)
        transfer(src,renamed,FolderAction.RENAME)
        transfer(renamed,moved,FolderAction.MOVE)
        transfer(moved,deleted,FolderAction.TRASH)
        transfer(deleted,moved,FolderAction.RESTORE)
        assertEquals("不可丢失",moved.resolve("高数/笔记.txt").readText())
        assertEquals("hidden",moved.resolve(".hidden").readText())
        assertTrue(moved.resolve("空文件夹").isDirectory)
    }
    @Test fun noMergingReplacementOrRecursion() {
        val f=tmp.newFolder("学业")
        val g=tmp.newFolder("生活")
        f.resolve("a").writeText("original")
        g.resolve("a").writeText("other")
        for(target in listOf(g,g.resolve("a"),f,f.resolve("child"))) attempt { checkFolderPath(f,target) }
        assertEquals("original",f.resolve("a").readText())
        assertEquals("other",g.resolve("a").readText())
    }
    @Test fun contentsOrIdentityChangedBeforeConfirmation() {
        val f=tmp.newFolder("home")
        val out=tmp.root.resolve("renamed")
        val operation=FolderChange(f,out,FolderAction.RENAME,folderSnapshot(f),"id")
        f.resolve("later").writeText("do not move")
        attempt { applyFolderChange(operation) {} }
        attempt { applyFolderChange(operation.copy(snapshot=folderSnapshot(f))) { error("changed") } }
        assertTrue(f.resolve("later").isFile)
        assertFalse(out.exists())
    }
    @Test fun nestedRecycleAreaIsProtected() {
        val f=tmp.newFolder("home")
        f.resolve(BIN).mkdir()
        attempt { folderSnapshot(f) }
    }
    @Test fun mapsUndoRecordsWithoutMatchingSiblingOrDoubleApplication() {
        val original=Ticket("1","b",false,"a","root/学业资料/a","root/学业资料","root/学业/sub","digest",5,
            moved="root/学业/sub/a",synced=true)
        fun shift(value:String)=relocatePath(value,"root/学业","other/课程")
        val t=original.mapLocations(::shift)
        assertEquals(original.source,t.source)
        assertEquals("other/课程/sub/a",t.moved)
        assertEquals("other/课程/sub",t.to)
        assertEquals(t,t.mapLocations(::shift))
        assertEquals("other/课程",shift("root/学业"))
    }
}
