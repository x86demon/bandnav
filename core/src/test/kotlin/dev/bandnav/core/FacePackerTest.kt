package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class FacePackerTest {
    private val preview = ByteArray(FacePacker.PREVIEW_W * FacePacker.PREVIEW_H * 4)
    private val main = mapOf("lua/main.lua" to ByteArray(5))

    @Test fun sameBytesAsThePython() {
        for (name in listOf("dark.face", "light.face")) {
            val original = File(Reference.work, name).readBytes()
            val face = unpack(original)
            assertArrayEquals(name, original, FacePacker.pack(face.id, face.name, face.files, face.preview))
            println("packer: $name, ${face.files.size} files, ${original.size} bytes, identical")
        }
    }

    @Test fun refusesWhatTheBandCannotRead() {
        assertThrows(IllegalArgumentException::class.java) { FacePacker.pack("167220001", "x", emptyMap(), preview) }
        for (id in listOf("1", "16722000a", "1672200011")) assertThrows(IllegalArgumentException::class.java) { FacePacker.pack(id, "x", main, preview) }
        assertThrows(IllegalArgumentException::class.java) { FacePacker.pack("167220001", "ż".repeat(32), main, preview) }
        assertThrows(IllegalArgumentException::class.java) { FacePacker.pack("167220001", "x", main, ByteArray(4)) }
        assertEquals("ż".repeat(31) + "x", unpack(FacePacker.pack("167220001", "ż".repeat(31) + "x", main, preview)).name)
    }

    @Test fun renamesAFinishedFile() {
        val face = FacePacker.pack("167220001", "ż".repeat(31) + "x", main, preview)
        assertArrayEquals(FacePacker.pack("167220001", "Śnieżka", main, preview), FacePacker.rename(face, "Śnieżka"))
        assertThrows(IllegalArgumentException::class.java) { FacePacker.rename(face, "x".repeat(64)) }
        assertThrows(IllegalArgumentException::class.java) { FacePacker.rename(ByteArray(4000), "x") }
    }

    @Test fun trimsNamesAtWholeCharacters() {
        assertEquals("Śnieżka", FacePacker.trimName("Śnieżka"))
        assertEquals("a".repeat(63), FacePacker.trimName("a".repeat(70)))
        assertEquals("ż".repeat(31), FacePacker.trimName("ż".repeat(40)))
        val mountain = String(Character.toChars(0x1F3D4))
        assertEquals(mountain.repeat(15), FacePacker.trimName(mountain.repeat(20)))
        assertEquals("a".repeat(62), FacePacker.trimName("a".repeat(62) + " bcd"))
    }
}
