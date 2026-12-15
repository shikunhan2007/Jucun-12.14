package com.jucun.core

import com.jucun.core.classification.*
import com.jucun.core.scanner.ArchiveManager
import com.jucun.core.model.FileInfo
import org.junit.Assert.*
import org.junit.Test

class CustomRuleTest {
    private val a = CustomRule("出行票据","机票，登机牌;Train,机票")
    private val b = CustomRule("设计稿","海报、插画")

    @Test fun termsAndNames() {
        assertEquals(3,a.words.size)
        assertTrue(a.score("TRAIN ticket") > 0)
        assertTrue(b.score("插画样张") > 0)
        assertEquals(0f,b.score("航班信息"))
        assertTrue(CustomRule("临时素材","").valid())
    }
    @Test fun rejectInvalidFolders() {
        listOf("..","a/b","未分类","矩存回收站","a:"," .","", "a\\b","x.").forEach {
            assertFalse(CustomRule(it,"").valid())
        }
    }
    @Test fun invalidatePreviousRules() {
        val v = listOf(a,b).versionFor(ScanMode.SMART)
        assertNotEquals(v,listOf(a,b.copy(terms="海报")).versionFor(ScanMode.SMART))
        assertNotEquals(v,listOf(a,b.copy(name="图稿")).versionFor(ScanMode.SMART))
        assertNotEquals(v,listOf(a,b).versionFor(ScanMode.DEEP))
    }
    @Test fun onlyUserDefinedFoldersArePlanned() {
        val inputs = listOf("出行票据","设计稿","学业","未分类").map {
            FileInfo(it,it,it,null,null,1,0,it)
        }
        val plan = ArchiveManager(listOf(a.name,b.name)).createPreviewPlan(inputs,emptyMap())
        assertEquals(listOf("出行票据","设计稿"),plan.map { it.targetCategory })
        assertTrue(plan.all { it.needsMove })
    }
}
