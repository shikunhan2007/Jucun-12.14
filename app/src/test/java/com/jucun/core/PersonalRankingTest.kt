package com.jucun.core

import com.jucun.core.scanner.*
import org.junit.Assert.*
import org.junit.Test

class PersonalRankingTest {
    private val main = "学业" to ""
    private val a = "学业" to "考试资料"
    private val b = "学业" to "课程资料"
    private val c = "生活" to "账单"
    private val all = setOf(main,a,b,c)
    private val q = floatArrayOf(1f,0f)
    private fun row(id: Int, label: CategoryKey = a, v: FloatArray? = q) =
        Habit(id.toString(), "文档$id",label,v)
    private fun pick(vararg items: Habit) = bodyMatch(q,items.toList(),all)

    @Test fun twoDifferentExamples() {
        assertEquals(BodyMatch(a,2),pick(row(1),row(2,a,floatArrayOf(9f,1f))))
    }
    @Test fun sameFileOnlyVotesOnce() {
        assertNull(pick(row(1),row(1)))
        assertTrue(frequentLabels(listOf(row(1),row(1)),all).isEmpty())
    }
    @Test fun weakOrMixedExamples() {
        assertNull(pick(row(1),row(2,b)))
        assertNull(pick(row(1),row(2,a,floatArrayOf(0f,1f))))
        assertNull(pick(row(1),row(2),row(3,b)))
    }
    @Test fun missingOrWrongVectorSpace() {
        assertNull(pick(row(1),row(2,a,null),row(3,a,floatArrayOf(1f,0f,0f)),
            row(4,a,floatArrayOf(Float.NaN,0f)),row(5,a,FloatArray(2))))
    }
    @Test fun removedCategories() {
        val history = listOf(row(1),row(2))
        assertNull(bodyMatch(q,history,setOf(b)))
        assertTrue(frequentLabels(history,setOf(b)).isEmpty())
    }
    @Test fun frequencyBreaksTiesByRecencyAndCapsAtThree() {
        val history = listOf(row(1,b),row(2),row(3,c),row(4,main),row(5,b),
            row(6),row(7,c),row(8,main),row(9,c))
        assertEquals(listOf(c,b,a),frequentLabels(history,all))
    }
    @Test fun categoryRoutesAreExclusive() {
        val bound = setOf(main,a)
        assertTrue(belongsToFolder(a,a,bound))
        assertFalse(belongsToFolder(a,main,bound))
        assertTrue(belongsToFolder(b,main,bound))
        assertFalse(belongsToFolder(c,main,bound))
        assertFalse(belongsToFolder(b,a,bound))
        assertTrue(belongsToFolder(main,main,bound))
        assertTrue(belongsToFolder(a,main,setOf(main)))
    }
}
