package com.jucun.core
import com.jucun.core.scanner.*
import org.junit.Test
import org.junit.Assert.*

class HabitTest {
    private val category = "学业" to "校园活动"
    private val other = "其他" to ""
    private val a = Habit("a","机器人招募.docx",category)
    private val b = Habit("b","机器人培训.pptx",category)
    private fun pick(vararg items: Habit) = suggestHabit("c","机器人赛程.pdf",items.toList(),setOf(category,other))
    @Test fun crossFormat() { assertEquals("机器人", pick(a,b)?.phrase) }
    @Test fun repeated() { assertNull(pick(a,a)) }
    @Test fun conflict() { assertNull(pick(a,b,Habit("d","机器人技术",other))) }
    @Test fun manual() { assertNull(pick(a,b,Habit("c","旧名",other))) }
    @Test fun removed() { assertNull(suggestHabit("c","机器人",listOf(a,b),setOf(other))) }
    @Test fun empty() { assertNull(pick()) }
    @Test fun unrelated() { assertNull(suggestHabit("c","旅游记录.pdf",listOf(a,b),setOf(category))) }
}
