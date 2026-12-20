package com.jucun.core

import com.jucun.core.classification.VerifiedCopy
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.IOException

class VerifiedCopyTest {
    // Same-volume sandbox under the module. Some redirected Windows TEMP directories deny replacement.
    @get:Rule val folder = TemporaryFolder(java.io.File("build/tmp/verified-model").apply { mkdirs() })
    private val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private fun replace(source: java.io.File, dest: java.io.File) {
        java.nio.file.Files.move(source.toPath(),dest.toPath(),
            java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }
    private fun intact(data: String, progress: (Long)->Unit = {}) {
        val target = folder.newFile("live.gguf").apply { writeText("old") }
        val result = runCatching { VerifiedCopy.install(target,data.byteInputStream(),3,sha,progress,::replace) }
        assertTrue(result.isFailure)
        assertEquals("old",target.readText())
        assertEquals(listOf("live.gguf"),folder.root.list()!!.toList())
    }
    @Test fun interruptedCopyKeepsPrevious() = intact("abc") { throw IOException("interrupted") }
    @Test fun wrongHashKeepsPrevious() = intact("xyz")
    @Test fun shortReadKeepsPrevious() = intact("ab")
    @Test fun oversizeKeepsPrevious() = intact("abcd")
    @Test fun failedRenameDoesNotRemoveLiveModel() {
        val target = folder.newFile("live.gguf").apply { writeText("old") }
        assertTrue(runCatching {
            VerifiedCopy.install(target,"abc".byteInputStream(),3,sha) { _,_ -> throw IOException("read-only") }
        }.isFailure)
        assertEquals("old",target.readText())
        assertEquals(1,folder.root.list()!!.size)
    }
    @Test fun replacesOnlyAfterVerifiedAndSynced() {
        val target = folder.newFile("live.gguf").apply { writeText("old") }
        folder.newFile("model.tmp").writeText("incomplete")
        VerifiedCopy.install(target,"abc".byteInputStream(),3,sha,{
            assertEquals("old",target.readText())
        },::replace)
        assertEquals("abc",target.readText())
        assertEquals(1,folder.root.list()!!.size)
    }
}
