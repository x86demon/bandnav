package dev.bandnav.phone

import dev.bandnav.core.FacePacker
import dev.bandnav.core.FaceSize
import org.junit.Assert.*
import org.junit.Test

class FaceRulesTest {
    private val preview = ByteArray(FacePacker.PREVIEW_W * FacePacker.PREVIEW_H * 4)
    private fun face(size: Int) = FacePacker.pack("167220001", "x", mapOf("lua/main.lua" to ByteArray(size)), preview)

    @Test fun onlyAWholeFileThatIsNotTooLarge() {
        assertNull(FaceRules.problem(face(100)))
        assertEquals(FaceRules.DAMAGED, FaceRules.problem(face(100).copyOf(200)))
        assertEquals(FaceRules.DAMAGED, FaceRules.problem(ByteArray(0)))
        val overhead = face(0).size
        assertNull(FaceRules.problem(face(FaceSize.MAX - overhead)))
        assertEquals(FaceRules.TOO_LARGE, FaceRules.problem(face(FaceSize.MAX - overhead + 4)))
    }

    /** With more files the band shows only a black screen. */
    @Test fun notMoreFilesThanTheBandOpens() {
        fun face(files: Int) = FacePacker.pack("167220001", "x", List(files - 1) { "lua/a$it.lua" to ByteArray(4) }.toMap() + ("lua/main.lua" to ByteArray(4)), preview)
        assertEquals(FaceSize.FILES, FacePacker.count(face(FaceSize.FILES)))
        assertNull(FaceRules.problem(face(FaceSize.FILES)))
        assertEquals(FaceRules.TOO_MANY, FaceRules.problem(face(FaceSize.FILES + 1)))
    }
}
