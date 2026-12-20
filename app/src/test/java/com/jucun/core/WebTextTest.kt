package com.jucun.core

import com.jucun.core.extraction.WebText
import com.jucun.core.model.FileInfo
import com.jucun.core.ui.files.*
import org.junit.Assert.*
import org.junit.Test

class WebTextTest {
    @Test fun filters() {
        for (ext in listOf("HTML", "JS", "CSS")) {
            val f = FileInfo("1","demo.$ext","file:///demo",null,"text/plain",100,1,"未分类","")
            assertEquals(ext, f.kind())
            assertTrue(parseSearch("找一下"+ext.lowercase()+"文件").accepts(f))
            assertTrue(ext.lowercase() in searchable)
            assertFalse(parseSearch(ext).accepts(f.copy(name="demo.txt")))
        }
    }
    @Test fun html() {
        val s = "<style>hide</style><p>课程作业</p><script>hide()</script>"
        assertEquals("<p>课程作业</p>", WebText.sample(s.byteInputStream(),"html")!!.trim())
    }
    @Test fun code() {
        for (ext in listOf("js","css")) {
            val s = "/* 竞赛项目 */"
            assertEquals(s, WebText.sample(s.byteInputStream(),ext))
            assertNull(WebText.sample("a\u0000b".byteInputStream(),ext))
            assertEquals(16384,WebText.sample("a".repeat(100000).byteInputStream(),ext)!!.length)
        }
    }
}
