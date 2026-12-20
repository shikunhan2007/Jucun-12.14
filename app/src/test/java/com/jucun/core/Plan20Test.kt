package com.jucun.core

import com.jucun.core.scanner.*
import com.jucun.core.classification.*
import com.jucun.core.update.BundleInstaller
import java.io.File
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class Plan20Test {
    private val utc = TimeZone.getTimeZone("UTC")
    private val local = TimeZone.getTimeZone("Asia/Shanghai")
    private val newYear = 1735660800000L // 2025-01-01 00:00 in Shanghai

    @Test fun categoriesRemainDefaultAndFixedFoldersStayFlat() {
        assertEquals(listOf("学业"), ArchivePlanner(ArchiveLayout.CATEGORY).folders("学业",newYear))
        for (layout in ArchiveLayout.values()) {
            assertTrue(ArchivePlanner(layout).folders("学业",newYear,true).isEmpty())
        }
    }
    @Test fun monthUsesLocalModificationTime() {
        assertEquals(listOf("2024-12"),ArchivePlanner(ArchiveLayout.MONTH,utc).folders("学业",newYear))
        assertEquals(listOf("2025-01"),ArchivePlanner(ArchiveLayout.MONTH,local).folders("学业",newYear))
        assertEquals(listOf("科研","2024-12"),ArchivePlanner(ArchiveLayout.BOTH,local).folders("科研",newYear-1))
    }
    @Test fun noInventedMonth() {
        assertEquals(listOf("日期未知"),ArchivePlanner(ArchiveLayout.MONTH).folders("工作",0))
        assertEquals(listOf("生活","日期未知"),ArchivePlanner(ArchiveLayout.BOTH).folders("生活",-1))
    }
    @Test fun retryKeepsReviewedPath() {
        val path = ArchivePlanner(ArchiveLayout.BOTH,local).folders("科研",newYear)
        assertEquals(listOf("科研","2025-01"),checkedFolders(path,"科研",false))
    }
    @Test fun rejectInvalidOrUnreviewedPaths() {
        for (path in listOf(listOf(".."),listOf("科研","../学校"),listOf("科研","2023-13"),
            listOf("学校","2023-12"),listOf("科研","2023-01","2024-01"),emptyList())) {
            assertTrue(runCatching { checkedFolders(path,"科研",false) }.isFailure)
        }
        assertTrue(runCatching { checkedFolders(listOf("科研"),"科研",true) }.isFailure)
    }
    @Test fun oldRulesHaveEditableExamples() {
        val r=StandardRules.defaults.first { it.label=="学业/成绩证明" }
        assertTrue(r.titles.contains("四六级"))
        assertTrue(r.usage.contains("成绩"))
        val updated=r.copy(purpose="学期考试的证明",examples="期末总评记录")
        assertTrue(updated.description.contains("学期考试的证明"))
        assertTrue(updated.score("期末总评记录.pdf")>0)
        assertEquals(listOf("期末总评记录"),StandardRules.original(updated)?.positiveExamples)
        assertNotEquals(listOf(r).versionFor(ScanMode.SMART),listOf(updated).versionFor(ScanMode.SMART))
    }
    @Test fun customDescriptionsSurviveParentRename() {
        val group=CustomRule("工作","")
        val child=CustomRule("笔记","会议","工作",purpose="记录",examples="月会")
        val updated=StandardRules.update(listOf(group,child),0,group.copy(name="项目"))
        assertEquals(child.copy(parent="项目"),updated.last())
        assertTrue(StandardRules.valid(updated))
        assertFalse(child.copy(examples="a".repeat(1025)).valid())
    }
    private fun verify(vararg entries: String) {
        val f=File.createTempFile("updates",".zip")
        try {
            ZipOutputStream(f.outputStream()).use { out ->
                entries.forEach { name ->
                    out.putNextEntry(ZipEntry(name))
                    out.write("{}".toByteArray())
                    out.closeEntry()
                }
            }
            BundleInstaller.validateZipArchive(f)
        } finally { f.delete() }
    }
    @Test fun validBundle() = verify("rules/data.json")
    @Test fun rejectUnsafeAndEmptyBundles() {
        assertTrue(runCatching { verify() }.isFailure)
        for (name in listOf("../a","/x","rules/../../t","a\\b")) {
            assertTrue(runCatching { verify(name) }.isFailure)
        }
    }
}
