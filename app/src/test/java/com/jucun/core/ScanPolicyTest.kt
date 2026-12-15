package com.jucun.core

import com.jucun.core.classification.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ScanPolicyTest {
    @Test fun threeModesNeverShareAutomaticCacheKeys() {
        assertEquals(3,ScanMode.values().map { it.version }.distinct().size)
    }
    @Test fun excerptsPreserveShortTextAndBoundLongInput() {
        val short = "课题简介".repeat(160)
        assertEquals(short,ScanPolicy.excerpt(short))
        val long = "标题"+"文".repeat(7000)+"摘要"+"字".repeat(9000)+"结尾"
        val sampled = ScanPolicy.excerpt(long)
        assertTrue(sampled.length <= 640)
        assertTrue(sampled.startsWith("标题") && sampled.contains("摘要") && sampled.endsWith("结尾"))
        assertTrue(ScanPolicy.excerpt(short+"。").length <= 640)
    }
    @Test fun closeScoresAreNotAccepted() {
        assertNull(ScanPolicy.clear(mapOf("A" to .71f,"B" to .70f),.60f,.045f))
        assertNull(ScanPolicy.clear(mapOf("A" to .41f),.60f,.045f))
        assertEquals("A",ScanPolicy.clear(mapOf("A" to .75f,"B" to .60f),.60f,.045f))
    }
    @Test fun shortlistReservesSpaceForRuleAndName() {
        val scores = (1..37).associate { it.toString() to 1f / it }
        val picked = ScanPolicy.shortlist(scores,mapOf("36" to 5f),"37")
        assertEquals(listOf("1","2","3","36","37"),picked.toList())
        assertEquals(5, ScanPolicy.shortlist(scores,mapOf("2" to 4f),"1").size)
    }
    @Test fun conflictingGradesGoToReview() {
        val text = "大学英语四级考试 成绩报告单"
        assertTrue(ScanPolicy.conflicts(text,"学业/课程资料"))
        assertFalse(ScanPolicy.conflicts(text,"学业/成绩证明"))
    }
    @Test fun bakedEmbeddingsMatchTheEntireCategoryTree() {
        val expected = CategoryTree.allSubCategories.map { it.first+"/"+it.second }.toSet()
        for ((name,dimension) in mapOf("zh" to 512,"en" to 384)) {
            File("src/main/assets/categories-$name.bin").inputStream().buffered().let {
                java.io.DataInputStream(it).use { input ->
                    val found = mutableSetOf<String>()
                    assertEquals(37,input.readInt())
                    repeat(37) {
                        assertTrue(found.add(input.readUTF()))
                        assertEquals(dimension,input.readInt())
                        val norm = (1..dimension).sumOf { input.readFloat().toDouble().let { x -> x*x } }
                        assertEquals(1.0,norm,.005)
                    }
                    assertEquals(expected,found)
                    assertEquals(-1,input.read())
                }
            }
        }
    }
}
