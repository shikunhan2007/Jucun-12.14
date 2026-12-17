package com.jucun.core

import com.jucun.core.model.FileInfo
import com.jucun.core.ui.files.*
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class NaturalSearchTest {
    private fun day(year: Int, month: Int, date: Int) = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai")).apply {
        clear()
        set(year,month - 1,date,0,0,0)
    }
    private fun parse(q: String) = parseSearch(q,day(2026,1,5))
    private val f = FileInfo("1","高等数学复习.PDF","file:///x","content://provider/document/primary%3ADownload%2FStudy",
        "application/pdf",100,day(2025,12,1).timeInMillis,"学业","课程资料")
    @Test fun previousMonthAcrossYears() {
        val q = parse("帮我找一下上个月的高数 PDF")
        assertEquals("PDF", q.format)
        assertEquals(listOf("高数"),q.terms)
        assertTrue(q.accepts(f))
        assertEquals("文件名匹配",q.metadata(f)?.why)
        assertFalse(q.accepts(f.copy(lastModified = day(2026,1,1).timeInMillis)))
        assertFalse(q.accepts(f.copy(lastModified = f.lastModified-1)))
        assertFalse(q.accepts(f.copy(lastModified = 0)))
    }
    @Test fun weekStartsOnMonday() {
        val q = parse("上周的文档")
        assertEquals(day(2025,12,29).timeInMillis,q.start)
        assertEquals(day(2026,1,5).timeInMillis,q.end)
    }
    @Test fun elapsedDays() {
        val q = parse("最近7天的Word文件")
        assertEquals(day(2025,12,30).timeInMillis,q.start)
        assertEquals(day(2026,1,6).timeInMillis,q.end)
        assertTrue(q.accepts(f.copy(name="报告.docx",lastModified=q.start)))
        assertFalse(q.accepts(f.copy(lastModified=q.start)))
    }
    @Test fun downloadsAndClassification() {
        val q = parse("帮我找一下上个月下载的有关人工智能的课程资料")
        assertTrue(q.accepts(f))
        assertFalse(q.accepts(f.copy(parentUri="file:///NotDownloads")))
        assertTrue(q.accepts(f.copy(parentUri="file:///storage/Download/a")))
        assertEquals("文件名与分类匹配",q.metadata(f.copy(name="人工智能.pdf"))?.why)
        assertNull(q.metadata(f))
    }
    @Test fun competition() {
        val q = parse("找一下之前参加软件创新大赛的计划书")
        assertTrue(q.matches("软创大赛项目计划书"))
        assertFalse(q.matches("校运会计划书"))
    }
    @Test fun onlyType() {
        val q = parse("找出所有PDF文件")
        assertTrue(q.terms.isEmpty())
        assertTrue(q.accepts(f.copy(name="试题.pdf (1)",mimeType=null)))
        assertFalse(q.accepts(f.copy(mimeType=DIRECTORY)))
    }
    @Test fun lab() {
        val q = parse("帮我找一下之前做的数字电路实验报告")
        assertTrue(q.matches("实验报告 · 数字电路设计"))
        assertFalse(q.matches("数字电路模拟题"))
    }
    @Test fun lowerCaseFormats() {
        assertTrue(parse("ppt").accepts(f.copy(name="图表.pptx")))
        assertTrue(parse("Excel").accepts(f.copy(name="表.XLSX")))
        assertTrue(parse("照片").accepts(f.copy(name="相册.jpg")))
        assertTrue(parse("英语四级").matches("CET-4"))
    }
    @Test fun explicitSearchStillLiteral() {
        assertTrue(filterLibrary(listOf(f),"高数","","","名称",false).isEmpty())
        assertEquals(listOf(f),filterLibrary(listOf(f),"复习","","","名称",false))
    }
    @Test fun rejectUnrelatedModelOutputs() {
        assertNull(refineTerms(listOf("数字电路实验"),"天气预报"))
        assertNull(refineTerms(listOf("数字电路实验"),""))
        assertEquals(listOf("数字电路"),refineTerms(listOf("数字电路实验"),"数字电路"))
    }
    @Test fun incompatibleSemanticSpaces() {
        val q=floatArrayOf(1f,0f)
        assertNull(semanticHit(q,floatArrayOf(1f)))
        assertNull(semanticHit(q,floatArrayOf(0f,1f)))
        assertNotNull(semanticHit(q,q))
    }
}
