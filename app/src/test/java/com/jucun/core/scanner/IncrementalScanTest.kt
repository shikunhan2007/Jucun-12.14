package com.jucun.core.scanner

import com.jucun.core.database.ScannedFile
import com.jucun.core.model.FileInfo
import org.junit.Assert.*
import org.junit.Test

class IncrementalScanTest {
    private val file = FileInfo("a","a.doc","file:///a",null,"application/msword",32,100,"待分析")
    private val hash = "a".repeat(64)
    private val row = ScannedFile("1",file.uri,file.name,null,file.mimeType,"doc",32,100,"学业",
        "课程资料","",1f,"CLASSIFIED",null,false,10,hash)

    @Test fun unchanged() = assertEquals(hash,reusableDigest(file,listOf(row)))
    @Test fun newFile() = assertNull(reusableDigest(file,emptyList()))
    @Test fun changed() {
        for (f in listOf(file.copy(size=31),file.copy(lastModified=101),file.copy(uri="file:///b"),
            file.copy(name="b.doc"),file.copy(mimeType=null))) assertNull(reusableDigest(f,listOf(row)))
    }
    @Test fun missingMetadata() {
        assertNull(reusableDigest(file.copy(lastModified=0),listOf(row.copy(lastModified=0))))
        assertNull(reusableDigest(file.copy(size=-1),listOf(row.copy(size=-1))))
        assertNull(reusableDigest(file,listOf(row.copy(sha256="invalid"))))
    }
    @Test fun contradictoryHistory() =
        assertNull(reusableDigest(file,listOf(row,row.copy(sha256="b".repeat(64)))))
    @Test fun olderCorrectionCannotMaskNewContent() =
        assertNull(reusableDigest(file,listOf(row.copy(userConfirmed=true),row.copy(createdAt=11,size=48))))
}
