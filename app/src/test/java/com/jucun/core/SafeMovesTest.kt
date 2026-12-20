package com.jucun.core

import com.jucun.core.model.FileInfo
import com.jucun.core.scanner.*
import com.jucun.core.util.DuplicateFileDetector
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class SafeMovesTest {
    @get:Rule val temp = TemporaryFolder(File("build/tmp/safety-tests").apply { mkdirs() })
    private val bytes = ByteArray(130041) { (it % 251).toByte() }
    private val src by lazy { temp.newFile("报告.pdf").apply { writeBytes(bytes) } }
    private val keep by lazy { temp.newFile("副本.pdf").apply { writeBytes(bytes) } }
    private val dest by lazy { temp.newFolder("学业") }
    private var writable = true
    private var interrupt = false
    private var unsupported = false
    private var stagedMove = false
    private var afterRename = false
    private val docs = object : Documents {
        override fun key(uri: String) = File(uri).canonicalPath
        override fun checkWrite(uri: String) { check(writable) }
        override fun find(parent: String, name: String) = File(parent,name).takeIf { it.exists() }?.path
        override fun hash(uri: String) = MessageDigest.getInstance("SHA-256").digest(File(uri).readBytes())
            .joinToString("") { "%02x".format(it) }
        override fun bin(parent: String, id: String) = File(parent,"$BIN/$id").apply { mkdirs() }.path
        override fun erase(uri: String,box: String,id: String) {
            check(File(uri).parentFile == File(temp.root,"$BIN/$id") && File(uri).parent == box)
            check(File(uri).delete())
        }
        override fun staged(uri: String) = stagedMove
        override fun rename(uri: String,parent: String,name: String): String {
            val result = Files.move(File(uri).toPath(), File(parent,name).toPath()).toString()
            if (afterRename) error("provider stopped after rename")
            return result
        }
        override fun move(uri: String, from: String, to: String, targetName: String): String {
            check(!unsupported)
            val f = File(uri)
            val target = Files.move(f.toPath(),File(to,targetName).toPath()).toString()
            if (interrupt) error("provider disconnected")
            return target
        }
    }
    private fun app() = SafeMoves(File(temp.root,"journal"),docs) { a,b ->
        Files.move(a.toPath(),b.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }
    private fun info(f: File) = FileInfo(f.path,f.name,f.path,f.parent,"application/pdf",f.length(),
        f.lastModified(),"学业",sha256 = docs.hash(f.path))
    private fun rejects(block: () -> Unit) { assertTrue(runCatching(block).isFailure) }

    @Test fun recycleAndRestoreAfterRestart() {
        val t = app().send(info(src),"a",keeper = info(keep))
        assertFalse(src.exists())
        assertArrayEquals(bytes,File(t.moved).readBytes())
        assertArrayEquals(bytes,keep.readBytes())
        app().restore(app().tickets().single())
        assertArrayEquals(bytes,src.readBytes())
        assertTrue(app().tickets().isEmpty())
        rejects { app().restore(t) }
    }
    @Test fun archiveUndoAfterRestart() {
        app().send(info(src),"batch",dest.path)
        assertFalse(src.exists())
        val ticket = app().tickets().single()
        assertFalse(ticket.trash)
        app().restore(ticket)
        assertArrayEquals(bytes,src.readBytes())
    }
    @Test fun undoAfterFolderRenamedAndRestarted() {
        val t=app().send(info(src),"batch",dest.path)
        app().markSynced(t)
        val other=temp.root.resolve("新文件夹")
        applyFolderChange(FolderChange(dest,other,FolderAction.RENAME,folderSnapshot(dest),"test")) {}
        repeat(2) {
            app().shiftFolder { value ->
                if(value==dest.path || value.startsWith(dest.path+File.separator)) other.path+value.removePrefix(dest.path)
                else value
            }
        }
        val reloaded=app().tickets().single()
        assertEquals(other.path,reloaded.to)
        assertArrayEquals(bytes,File(reloaded.moved).readBytes())
        app().restore(reloaded)
        assertArrayEquals(bytes,src.readBytes())
        assertTrue(app().tickets().isEmpty())
    }

    @Test fun noOverwriteOnMoveOrRestore() {
        val collision = File(dest,src.name).apply { writeText("existing") }
        rejects { app().send(info(src),"a",dest.path) }
        assertEquals("existing",collision.readText())
        val t = app().send(info(src),"b",keeper = info(keep))
        src.writeText("new")
        rejects { app().restore(t) }
        assertEquals("new",src.readText())
        assertArrayEquals(bytes,File(t.moved).readBytes())
        assertEquals(t,app().tickets().single())
    }
    @Test fun cannotRemoveLastCopyOrStaleCopy() {
        val f = info(src)
        rejects { app().send(f,"a") }
        rejects { app().send(f,"a",keeper = f) }
        val other = info(keep)
        keep.writeText("changed")
        rejects { app().send(f,"a",keeper = other) }
        keep.writeBytes(bytes)
        src.writeText("changed")
        rejects { app().send(f,"a",keeper = other) }
        assertEquals("changed",src.readText())
        assertArrayEquals(bytes,keep.readBytes())
    }
    @Test fun historyAndAliasAreOneFile() {
        val f = info(src)
        val alias = f.copy(uri = File(temp.root,"./报告.pdf").path)
        assertTrue(DuplicateFileDetector.findDuplicates(listOf(f,f,alias),docs::key).isEmpty())
        assertEquals(2,DuplicateFileDetector.findDuplicates(listOf(f,f,alias,info(keep)),docs::key).single().size)
    }
    @Test fun lostPermissionAndUnsupportedMove() {
        writable = false
        rejects { app().send(info(src),"a",dest.path) }
        writable = true
        unsupported = true
        rejects { app().send(info(src),"a",dest.path) }
        assertArrayEquals(bytes,src.readBytes())
        assertTrue(app().tickets().isEmpty())
    }
    @Test fun interruptedProviderIsRecoverable() {
        interrupt = true
        rejects { app().send(info(src),"a",dest.path) }
        assertFalse(src.exists())
        val pending = app().tickets().single()
        assertTrue(pending.moved.isEmpty())
        rejects { app().restore(pending) }
        assertArrayEquals(bytes,src.readBytes())
        interrupt = false
        app().restore(app().tickets().single())
        assertTrue(app().tickets().isEmpty())
    }
    @Test fun changedArchiveIsNeverMoved() {
        val t = app().send(info(src),"a",dest.path)
        File(t.moved).writeText("newer")
        rejects { app().restore(t) }
        assertEquals("newer",File(t.moved).readText())
    }
    @Test fun journalWriteFailureStopsBeforeMove() {
        val offline = SafeMoves(File(temp.root,"offline"),docs) { _,_ -> error("disk full") }
        rejects { offline.send(info(src),"a",dest.path) }
        assertArrayEquals(bytes,src.readBytes())
        assertFalse(File(dest,src.name).exists())
    }

    @Test fun permissionCanBeRenewedAfterRestart() {
        val t = app().send(info(src),"a",keeper = info(keep))
        writable = false
        rejects { app().restore(t) }
        assertArrayEquals(bytes,File(t.moved).readBytes())
        writable = true
        app().restore(app().tickets().single())
        assertArrayEquals(bytes,src.readBytes())
    }

    @Test fun collisionRenameAndUndoAfterRestart() {
        val existing = File(dest,src.name).apply { writeText("preserve") }
        val out = freeName(src.name) { File(dest,it).exists() }
        assertEquals("报告 (1).pdf",out)
        app().send(info(src),"batch",dest.path,targetName=out)
        assertFalse(src.exists())
        assertArrayEquals(bytes,File(dest,out).readBytes())
        val reopened = app()
        reopened.restore(reopened.tickets().single())
        assertEquals("preserve",existing.readText())
        assertArrayEquals(bytes,src.readBytes())
        assertFalse(File(dest,out).exists())
    }

    @Test fun interruptedRenamedMove() {
        interrupt = true
        rejects { app().send(info(src),"one",dest.path,targetName="自选.pdf") }
        assertFalse(src.exists())
        interrupt = false
        app().restore(app().tickets().single())
        assertArrayEquals(bytes,src.readBytes())
    }

    @Test fun interruptedStagedRename() {
        stagedMove = true
        afterRename = true
        rejects { app().send(info(src),"one",dest.path,targetName="临时.pdf") }
        afterRename = false
        app().restore(app().tickets().single())
        assertArrayEquals(bytes,src.readBytes())
    }

    @Test fun stagedRollbackOnRejectedMove() {
        stagedMove = true
        unsupported = true
        rejects { app().send(info(src),"one",dest.path,targetName="临时.pdf") }
        assertArrayEquals(bytes,src.readBytes())
        assertTrue(app().tickets().isEmpty())
    }

    @Test fun renamedUndoInterruption() {
        stagedMove = true
        val t = app().send(info(src),"one",dest.path,targetName="自选.pdf")
        interrupt = true
        rejects { app().restore(t) }
        interrupt = false
        app().restore(app().tickets().single())
        assertArrayEquals(bytes,src.readBytes())
    }

    @Test fun ignoreSingleFailureRetryAndIsolateBatch() = kotlinx.coroutines.runBlocking {
        val requests = listOf(info(src), info(keep))
        val blocker = File(dest,src.name).apply { writeText("keep") }
        val result = runItems(requests,java.util.concurrent.atomic.AtomicBoolean(),{ _,_ -> }) {
            app().send(it,"first",dest.path)
        }
        assertTrue(result.first().isFailure)
        assertTrue(result.last().isSuccess)
        val retry = requests.filterIndexed { i,_ -> result[i].isFailure }
        retry.forEach { app().send(it,"retry",dest.path,targetName="retry.pdf") }
        app().tickets().filter { it.batch == "retry" }.forEach { app().restore(it) }
        assertArrayEquals(bytes,src.readBytes())
        assertEquals("keep",blocker.readText())
        assertFalse(keep.exists())
        assertEquals("first",app().tickets().single().batch)
    }

    @Test fun stopAfterActiveFile() = kotlinx.coroutines.runBlocking {
        val stop = java.util.concurrent.atomic.AtomicBoolean()
        val result = runItems(listOf(info(src),info(keep)),stop,{ _,_ -> stop.set(true) }) {
            app().send(it,"first",dest.path)
        }
        assertEquals(1,result.size)
        assertTrue(result.single().isSuccess)
        assertArrayEquals(bytes,keep.readBytes())
        app().restore(app().tickets().single())
        assertArrayEquals(bytes,src.readBytes())
    }

    @Test fun rejectUnsafeRename() {
        listOf("../bad",".","..","a/b","bad:","",BIN).forEach { bad ->
            rejects { app().send(info(src),"bad",dest.path,targetName=bad) }
        }
        assertArrayEquals(bytes,src.readBytes())
    }

    @Test fun restoreToAlternateRetainsJournalUntilSync() {
        val t = app().send(info(src),"large",explicitTrash=true)
        app().markSynced(t)
        val ready = app().tickets().single()
        assertEquals("学业",ready.category)
        assertEquals(bytes.size.toLong(),ready.bytes)
        val file=app().restore(ready,true,dest.path)
        assertArrayEquals(bytes,File(file).readBytes())
        val pending=app().tickets().single()
        assertEquals(dest.path,pending.restoreDir)
        assertTrue(pending.restoring)
        app().finish(pending)
        assertTrue(app().tickets().isEmpty())
        assertFalse(src.exists())
    }

    @Test fun interruptedMoveCanBeInspectedWithoutRepeating() {
        interrupt=true
        rejects { app().send(info(src),"new",dest.path,retryBatch="old") }
        interrupt=false
        val ticket=app().inspect(app().tickets().single())
        assertEquals("old",ticket.retryBatch)
        assertFalse(ticket.synced)
        assertArrayEquals(bytes,File(ticket.moved).readBytes())
        assertEquals(ticket,app().inspect(ticket))
        app().markSynced(ticket)
        rejects { app().markSynced(ticket) }
        app().restore(app().tickets().single())
        assertArrayEquals(bytes,src.readBytes())
    }

    @Test fun purgeOnlyAfterSyncAndNeverKeeper() {
        val t=app().send(info(src),"d",keeper=info(keep))
        rejects { app().purge(t) }
        app().markSynced(t)
        val ready=app().tickets().single()
        app().purge(ready)
        assertFalse(File(t.moved).exists())
        assertArrayEquals(bytes,keep.readBytes())
        assertTrue(app().tickets().single().purging)
        rejects { app().purge(ready) }
        app().finish(ready)
    }

    @Test fun purgeRejectsChangedFileAndArchives() {
        val t=app().send(info(src),"d",explicitTrash=true)
        app().markSynced(t)
        File(t.moved).writeText("replacement")
        rejects { app().purge(app().tickets().single()) }
        assertEquals("replacement",File(t.moved).readText())
        val a=app().send(info(keep),"a",dest.path)
        app().markSynced(a)
        rejects { app().purge(app().tickets().single { !it.trash }) }
        assertArrayEquals(bytes,File(a.moved).readBytes())
    }

    @Test fun sizeThresholdsAndGroups() {
        val f=info(src)
        val rows=listOf(99999999L,100000000L,500000000L,1000000000L,-1L).map { f.copy(size=it) }
        for ((limit,count) in listOf(100 to 3,500 to 2,1000 to 1))
            assertEquals(count,com.jucun.core.ui.files.largeFiles(rows,limit).size)
        assertEquals("学业" to 1699999999L,com.jucun.core.ui.files.breakdown(rows,"分类").single())
        assertEquals("文档",com.jucun.core.ui.files.breakdown(rows,"类型").single().first)
    }
}
