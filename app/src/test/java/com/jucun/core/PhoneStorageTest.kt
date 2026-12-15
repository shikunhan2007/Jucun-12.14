package com.jucun.core

import com.jucun.core.scanner.accessible
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PhoneStorageTest {
    private val base = File("shared").absoluteFile

    @Test fun sharedFoldersAreVisible() {
        assertTrue(accessible(base,base))
        listOf("Download/资料.pdf","Android/media/app/photo.jpg","Android/database.txt").forEach {
            assertTrue(it,accessible(base,File(base,it)))
        }
    }

    @Test fun restrictedDirectoriesAreExcluded() {
        listOf("Android/data","android/DATA/x","Android/obb/app","Android/sandbox/test").forEach {
            assertFalse(it,accessible(base,File(base,it)))
        }
    }

    @Test fun siblingWithSimilarPrefixIsOutsideVolume() {
        assertFalse(accessible(base,File(base.parentFile,"shared2/photo.jpg")))
        assertFalse(accessible(base,File(base,"../private")))
    }
}
