package com.jucun.core

import com.jucun.core.model.FileInfo
import com.jucun.core.scanner.verifyCandidates
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest
import java.io.File
import java.util.concurrent.CancellationException

class DuplicateScanTest {
    private fun row(path: String, size: Long) =
        FileInfo(path,File(path).name,path,null,null,size,0,"",sha256 = "stale")

    @Test fun rangeAndContentDetermineGroups() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("jucun-range").toFile()
        try {
            val sub = File(root,"sub").apply { mkdir() }
            File(sub,"one").writeText("same")
            File(sub,"two").writeText("diff")
            File(root,"copy").writeText("same")
            File(root,"unique").writeText("long file")
            val touched = mutableSetOf<String>()
            suspend fun scan(folder: File) = verifyCandidates(folder.walk().filter { it.isFile }
                .map { row(it.path,it.length()) }.toList(),{}) { file ->
                touched.add(file.name)
                MessageDigest.getInstance("SHA-256").digest(File(file.uri).readBytes()).contentToString()
            }
            assertEquals(0,scan(sub).groups)
            val all = scan(root)
            assertEquals(4,all.total)
            assertEquals(setOf("one","copy"),all.files.map { it.name }.toSet())
            assertFalse("unique" in touched)
        } finally { root.deleteRecursively() }
        Unit
    }

    @Test fun unknownSizeAndReadFailure() = runBlocking {
        val result = verifyCandidates(listOf(row("a",-1),row("b",10),row("failed",10)),{}) {
            if (it.name == "failed") null else "fresh"
        }
        assertEquals(1,result.skipped)
        assertEquals(1,result.groups)
        assertTrue(result.files.all { it.sha256 == "fresh" })
    }

    @Test(expected = CancellationException::class)
    fun cancellationPropagates() {
        runBlocking { verifyCandidates(listOf(row("a",0),row("b",0)),{}) { throw CancellationException() } }
    }
}
