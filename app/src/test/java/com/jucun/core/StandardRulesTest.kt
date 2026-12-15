package com.jucun.core

import com.jucun.core.classification.*
import org.junit.Assert.*
import org.junit.Test

class StandardRulesTest {
    private val rows = StandardRules.defaults

    @Test fun restoredTree() {
        assertTrue(StandardRules.valid(rows))
        assertEquals(listOf("学业","科研","竞赛","工作","生活"),rows.filter { it.parent.isEmpty() }.map { it.name })
        assertEquals(37,rows.mapNotNull(StandardRules::original).size)
        assertEquals(42,rows.size)
    }

    @Test fun userRulesSurvive() {
        val next = StandardRules.migrate(listOf(CustomRule("学业","高数"),CustomRule("旅行","机票")))
        assertEquals(43,next.size)
        assertEquals("高数",next.single { it.label == "学业" }.terms)
        assertTrue(next.any { it.label == "学业/课程资料" })
        assertTrue(next.any { it.label == "旅行" })
    }

    @Test fun renamePreservesKnowledgeAndUpdatesChildren() {
        val next = StandardRules.update(rows,0,rows.first().copy(name = "学校"))
        assertTrue(StandardRules.valid(next))
        val classifier = SmartFileClassifier(null,next.mapNotNull(StandardRules::original))
        val hit = classifier.diagnose("期末成绩单.pdf")
        assertEquals("学校",hit.finalCategory)
        assertEquals("成绩证明",hit.finalSubCategory)
        assertNotEquals(rows.versionFor(ScanMode.SMART),next.versionFor(ScanMode.SMART))
    }

    @Test fun rejectDuplicateAndOrphan() {
        assertFalse(StandardRules.valid(rows + CustomRule("课程资料","","学业")))
        assertFalse(StandardRules.valid(rows + CustomRule("培训","","不存在")))
        val next = StandardRules.update(rows,0,null)
        assertTrue(StandardRules.valid(next))
        assertFalse(next.any { it.main == "学业" })
    }

    @Test fun changingKeywordsReplacesOriginalMatching() {
        val sub = rows.first { it.parent.isNotEmpty() }
        assertNull(StandardRules.original(sub.copy(terms="自定规则")))
        assertTrue(StandardRules.valid(rows + CustomRule("讲座","报告会","学业")))
    }
}
