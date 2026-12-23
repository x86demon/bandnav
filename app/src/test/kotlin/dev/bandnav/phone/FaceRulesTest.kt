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
}
