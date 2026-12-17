package com.jucun.core

import com.jucun.core.model.FileInfo
import com.jucun.core.scanner.*
import com.jucun.core.ui.files.*
import org.junit.Assert.*
import org.junit.Test

class LibraryTaskTest {
    private val a = FileInfo("a","Report.pdf","a","folder","application/pdf",20,501,"学业","课程资料",
        sha256 = "a".repeat(64),classificationStatus = "CLASSIFIED")
    private val b = a.copy(uri = "b",name = "假期.JPG",size = 10,lastModified = 999,category = "生活",subCategory = "旅行")
    private val pending = a.copy(category = "待分析",sha256 = null,classificationStatus = "PENDING")
    @Test fun resumeOnlyVerifiedUnchangedFiles() {
        val fresh = listOf(b.copy(classificationStatus = "PENDING",sha256 = null),pending)
        val queue = resumeQueue(fresh,mapOf("a" to a,"b" to b.copy(size = 9)))
        assertEquals(a,queue.first())
        assertEquals("PENDING",queue.last().classificationStatus)
    }
    @Test fun deletedAndFailedItemsAreNotResumed() {
        assertEquals(listOf(pending),resumeQueue(listOf(pending),mapOf("b" to b,"a" to a.copy(classificationStatus = "FAILED"))))
        assertEquals(listOf(pending),resumeQueue(listOf(pending),mapOf("a" to a.copy(lastModified = 500))))
    }
    @Test fun manualLabelsAndHashesRoundTrip() {
        val stored = a.record("session",true)
        assertTrue(stored.userConfirmed)
        assertEquals(a,stored.info())
        assertEquals("学业/课程资料",pending.withIndex(stored).label)
        assertEquals("未分类",pending.copy(size=90).withIndex(stored).label)
    }
    @Test fun searchAndTypes() {
        assertEquals(listOf(a),filterLibrary(listOf(a,b),"rePORT","文档","学业/课程资料","名称",false))
        assertEquals(listOf(b),filterLibrary(listOf(a,b),"","图片","生活","大小",true))
        assertTrue(filterLibrary(listOf(a,b),"","视频","","名称",true).isEmpty())
    }
    @Test fun sortBothDirections() {
        val files = listOf(a,b)
        assertEquals(a,filterLibrary(files,"","","","大小",true).first())
        assertEquals(b,filterLibrary(files,"","","","日期",true).first())
        assertEquals(a,filterLibrary(files,"","","","名称",false).first())
        assertEquals(b,filterLibrary(files,"","","","名称",true).first())
    }

    @Test fun returnToFolderKeepsOffsetAndClampsShorterLists() {
        val positions=BrowsePositions()
        positions.save("parent",34,80)
        positions.save("child",8,32)
        assertEquals(34 to 80,positions.read("parent",50))
        assertEquals(4 to 0,positions.read("child",4))
        assertEquals(0 to 0,positions.read("other",99))
    }
    @Test fun tabsAndFiltersHaveIndependentScrollPositions() {
        fun key(tab:String="目录",q:String="",desc:Boolean=false,smart:Boolean=false)=
            browserListKey("root",tab,q,"","","名称",desc,smart)
        assertEquals(6,setOf(key(),key("最近"),key("收藏"),key(q="pdf"),key(desc=true),key(smart=true)).size)
    }
    @Test fun browserHistoryIsBounded() {
        val positions=BrowsePositions()
        repeat(41) { positions.save("$it",it+1,2) }
        assertEquals(0 to 0,positions.read("0",70))
        assertEquals(41 to 2,positions.read("40",70))
    }
}
