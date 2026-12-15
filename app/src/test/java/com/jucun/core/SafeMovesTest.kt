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
    private val docs = object : Documents {
        override fun key(uri: String) = File(uri).canonicalPath
        override fun checkWrite(uri: String) { check(writable) }
        override fun find(parent: String, name: String) = File(parent,name).takeIf { it.exists() }?.path
        override fun hash(uri: String) = MessageDigest.getInstance("SHA-256").digest(File(uri).readBytes())
            .joinToString("") { "%02x".format(it) }
        override fun bin(parent: String, id: String) = File(parent,"$BIN/$id").apply { mkdirs() }.path
        override fun move(uri: String, from: String, to: String): String {
            check(!unsupported)
            val f = File(uri)
            val target = Files.move(f.toPath(),File(to,f.name).toPath()).toString()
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
}
