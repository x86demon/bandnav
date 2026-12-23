package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FaceCheckTest {
    private val preview = ByteArray(FacePacker.PREVIEW_W * FacePacker.PREVIEW_H * 4) { (it / 4000).toByte() }
    private val png = IndexedPng.encode(IntArray(64) { -1 }, 8, 8, 4)
    private val files = mapOf("lua/main.lua" to ByteArray(5), "lua/a.png" to png, "lua/trail.lua" to ByteArray(9))
    private val face = FacePacker.pack("167220001", "Śnieżka", files, preview)

    private fun refused(file: ByteArray): String = assertThrows(FaceException::class.java) { FacePacker.check(file) }.message!!

    private fun changed(at: Int, change: (Int) -> Int) = face.copyOf().also {
        val b = ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(at, change(b.getInt(at)))
    }

    @Test fun aWholeFilePasses() {
        FacePacker.check(face)
        FacePacker.check(FacePacker.rename(face, "x".repeat(63)))
        // One pixel of every colour, so that the preview has single pixels.
        FacePacker.check(FacePacker.pack("167220001", "x", files, ByteArray(preview.size) { (it / 4).toByte() }))
    }

    /** Made on the PC with the same layout and, like the faces of version 3, without the newest scripts. */
    @Test fun olderFacesPass() {
        for (name in listOf("dark.face", "light.face")) FacePacker.check(File(Reference.work, name).readBytes())
    }

    @Test fun aCutFileIsRefused() {
        for (size in listOf(0, 3, 0x100, 0x120, face.size / 2, face.size - 4, face.size - 1)) refused(face.copyOf(size))
        refused(face + ByteArray(4))
    }

    @Test fun aFlippedOffsetIsRefused() {
        val offsets = listOf(0x20, 0xAC, 0xB4, 0xB4 + 40, 0x108, 0x110 + 8, 0x110 + 12, 0x110 + 16 + 8)
        for (at in offsets) refused(changed(at) { it xor 0x10 })
        for (at in offsets) refused(changed(at) { it xor Int.MIN_VALUE })
    }

    @Test fun missingMainLuaIsRefused() {
        val at = String(face, Charsets.ISO_8859_1).indexOf("lua/main.lua")
        assertEquals("lua/main.lua is missing", refused(face.copyOf().also { it[at + 4] = 'n'.code.toByte() }))
        assertEquals("wrong file name", refused(face.copyOf().also { "lua/../x.lua".toByteArray().copyInto(it, at) }))
        val twice = FacePacker.pack("167220001", "x", files + ("lua/b.png" to png), preview)
        val second = String(twice, Charsets.ISO_8859_1).indexOf("lua/b.png")
        assertEquals("wrong file name", refused(twice.copyOf().also { it[second + 4] = 'a'.code.toByte() }))
        val mainAt = 0x110 + 16 * files.size
        assertEquals("the screen does not start lua/main.lua", refused(changed(mainAt) { it xor 1 }))
    }

    @Test fun aCutPictureIsRefused() {
        for (bad in listOf(png.copyOf(png.size - 1), png.copyOfRange(1, png.size), ByteArray(0))) {
            assertEquals("a picture is damaged", refused(FacePacker.pack("167220001", "x", files + ("lua/a.png" to bad), preview)))
        }
    }

    @Test fun noByteOfTheStructureBreaksTheCheck() {
        for (at in (0 until 0x200) + (face.size - 200 until face.size)) {
            for (bit in listOf(1, 0x80)) try { FacePacker.check(face.copyOf().also { it[at] = (it[at].toInt() xor bit).toByte() }) } catch (e: FaceException) { }
        }
    }
}
