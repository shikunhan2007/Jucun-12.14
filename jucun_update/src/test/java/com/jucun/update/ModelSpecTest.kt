package com.jucun.update

import com.jucun.protocol.*
import org.junit.Assert.*
import org.junit.Test

class ModelSpecTest {
    private val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private fun matches(s:String) = ModelSpec.matches(s.byteInputStream(),3,abc)
    @Test fun acceptsComplete() = assertTrue(matches("abc"))
    @Test fun rejectsShort() = assertFalse(matches("ab"))
    @Test fun rejectsLong() = assertFalse(matches("abcd"))
    @Test fun rejectsWrongHash() = assertFalse(matches("abd"))
    @Test fun invalidPercentClamped() {
        assertEquals(0f,ModelState(Phase.FETCH,-1).progress,0f)
        assertEquals(1f,ModelState(Phase.SEND,199).progress,0f)
    }
    @Test fun doNotCancelDuringAtomicInstall() {
        assertTrue(Phase.SEND.active)
        assertFalse(Phase.SEND.cancellable)
        assertTrue(Phase.VERIFY.cancellable)
        assertTrue(Phase.RETRY.cancellable)
        assertFalse(Phase.DONE.cancellable)
        assertFalse(Phase.RETRY.active)
    }
    @Test fun modelUrlIsPinned() {
        assertEquals(64,ModelSpec.SHA.length)
        assertEquals("https://registry.ollama.ai/v2/library/qwen3/blobs/sha256:"+ModelSpec.SHA,ModelSpec.URL)
    }
}
