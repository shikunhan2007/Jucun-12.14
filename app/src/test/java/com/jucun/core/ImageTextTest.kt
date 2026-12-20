package com.jucun.core

import com.jucun.core.classification.*
import com.jucun.core.extraction.ImageText
import org.junit.Assert.*
import org.junit.Test

class ImageTextTest {
    @Test fun formats() {
        for (name in listOf("a.JPG", "b.jpeg", "c.png (1)")) assertTrue(ImageText.supports(name, null))
        assertTrue(ImageText.supports("no-extension","image/jpeg"))
        assertTrue(ImageText.supports("图库图片 1", "image/heic"))
        assertTrue(ImageText.supports("截图.WEBP", null))
        assertFalse(ImageText.supports("a.png.zip","application/zip"))
    }

    @Test fun boundedDecode() {
        assertEquals(1,ImageText.sample(1080,2400))
        assertEquals(2,ImageText.sample(4000,3000))
        assertEquals(4,ImageText.sample(1080,12000))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidHeader() { ImageText.sample(-1,0) }

    @Test fun sharesCategoriesAndPreservesEdits() {
        val docs = StandardRules.defaults
        val root = CustomRule("图片","",origin = "gallery-root")
        val sub = CustomRule("其他图片","","图片","gallery-fallback")
        assertEquals(docs,StandardRules.sharedRules(docs + root + sub))
        val edited = docs + root + sub.copy(name="课堂板书")
        assertEquals(edited,StandardRules.sharedRules(edited))
        assertEquals(docs,StandardRules.sharedRules(docs))
    }
}
