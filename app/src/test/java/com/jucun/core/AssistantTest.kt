package com.jucun.core

import com.jucun.core.ui.home.*
import com.jucun.core.model.FileInfo
import org.junit.Test
import org.junit.Assert.*

class AssistantTest {
    private val f = FileInfo("a","a","uri",null,null,10,100,"",classificationStatus="CLASSIFIED")
    private fun copyOf(group:String?, size:Long=10) = Review("a",emptyList(),"",group,size)
    @Test fun keepOnePerGroup() {
        val a=copyOf("a")
        val b=copyOf("b",20)
        assertEquals(40L, extraBytes(listOf(a,a,a,b,b,copyOf(null))))
        assertEquals(0L, extraBytes(listOf(a,b)))
    }
    @Test fun uncertainSizes() {
        assertEquals(0L,extraBytes(listOf(copyOf("a"),copyOf("a",-1))))
    }
    @Test fun ageBoundary() {
        val t = 180L*86400000+100
        assertTrue(adviceFor(f,f,t-1).isEmpty())
        assertTrue("半年未修改" in adviceFor(f,f,t))
        assertFalse("半年未修改" in adviceFor(f.copy(lastModified=0),null,t))
    }
    @Test fun ignoreChanges() {
        val k=reviewKey(f,listOf("新增"),null)
        assertEquals(k,reviewKey(f,listOf("新增"),null))
        assertNotEquals(k,reviewKey(f.copy(lastModified=101),listOf("新增"),null))
        assertNotEquals(k,reviewKey(f,listOf("待确认"),null))
    }

    @Test fun versionCandidatesRequireEvidence() {
        val a=f.copy(uri="a",name="矩存计划书_v1.0.docx")
        val b=f.copy(uri="b",name="矩存计划书-最终版.docx")
        assertEquals(versionGroup(a),versionGroup(b))
        assertTrue(conflicts(listOf(a,b),emptyMap()).isEmpty())
        assertTrue(conflicts(listOf(a,b),mapOf("a" to "X","b" to "X")).isEmpty())
        assertEquals(2,conflicts(listOf(a,b),mapOf("a" to "X","b" to "Y")).size)
        assertEquals(2,conflicts(listOf(a,b.copy(size=11)),emptyMap()).size)
    }

    @Test fun versionsStayInSameFolderAndType() {
        val a=f.copy(name="工作计划.pdf",parentUri="one")
        assertEquals(versionGroup(a),versionGroup(a.copy(name="工作计划（2）.PDF")))
        assertNotEquals(versionGroup(a),versionGroup(a.copy(name="工作计划（2）.pdf",parentUri="two")))
        assertNotEquals(versionGroup(a),versionGroup(a.copy(name="工作计划.docx")))
        assertNull(versionGroup(a.copy(name="IMG_001.jpg")))
    }

    @Test fun firstDownloadCheckIsABaseline() {
        fun check(known: Boolean) = suggestions(f,null,known,true,false,false,0,1000,emptySet())
        assertTrue(check(true).isEmpty())
        assertEquals(listOf("新增"),check(false))
    }

    @Test fun recentOpenSuppressesDormantAdvice() {
        val now=180L*86400000+100
        assertTrue(stale(100,0,now))
        assertFalse(stale(100,now-100,now))
        assertFalse(stale(0,0,now))
        assertFalse(stale(now,100,now))
        assertFalse(stale(now+10,0,now))
        assertTrue(suggestions(f,f,false,false,false,false,now-1,now,emptySet()).isEmpty())
    }

    @Test fun repeatedDownloadNeedsVerifiedDuplicate() {
        assertTrue(downloadPath("local:/storage/emulated/0/Download/nested"))
        assertFalse(downloadPath("local:/storage/Downloader"))
        assertFalse(downloadPath("local:/Download-old"))
        fun reasons(download: Boolean, matched: Boolean) = suggestions(f,f,false,download,matched,false,0,500,emptySet())
        assertEquals(listOf("重复下载"),reasons(true,true))
        assertEquals(listOf("内容重复"),reasons(false,true))
        assertTrue(reasons(true,false).isEmpty())
    }

    @Test fun suppressOnlyChosenType() {
        val reasons=suggestions(f,null,false,true,true,true,0,500,setOf("重复下载"))
        assertEquals(listOf("版本冲突","新增"),reasons)
        assertTrue(suggestions(f,null,false,true,true,true,0,500,adviceTypes.toSet()).isEmpty())
    }

    @Test fun noticeMarkerIgnoresOrderingButDetectsChanges() {
        val a=copyOf(null).copy(key="1")
        val b=a.copy(key="2")
        assertEquals(noticeMarker(listOf(a,b)),noticeMarker(listOf(b,a)))
        assertNotEquals(noticeMarker(listOf(a)),noticeMarker(listOf(a,b)))
    }
    @Test fun downloadScopeDoesNotRequirePriorClassification() {
        assertNull(assistantScope(null,false))
        assertEquals(DOWNLOAD_ONLY,assistantScope(null,true))
        assertEquals(setOf(1,6,12,24,72,168),intervals.keys)
    }
}
