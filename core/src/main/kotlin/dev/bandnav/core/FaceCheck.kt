package dev.bandnav.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A watchface file is not whole. The message says what is wrong, for developers. */
public class FaceException(message: String) : Exception(message)

/** Limits of a finished file. */
public object FaceSize {
    /** Tried on a Smart Band 9 Pro: 1,000 files open, with 1,053 the band stays black. 1.6 MB in 632 files open too. */
    public const val FILES: Int = 1_000
    public const val WARN: Int = 1_600_000
    public const val MAX: Int = 3_000_000
}

/** Reads a finished file from end to end, as far as FacePacker lays it out. */
internal object FaceCheck {
    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val IEND = byteArrayOf(0, 0, 0, 0, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte())
    private val NAME = Regex("lua(/[A-Za-z0-9_-][A-Za-z0-9_.-]*)+")

    fun run(face: ByteArray) {
        val b = ByteBuffer.wrap(face).order(ByteOrder.LITTLE_ENDIAN)
        fun int(at: Int): Int {
            need(at >= 0 && at <= face.size - 4) { "the file is cut off" }
            return b.getInt(at)
        }
        need(face.size > FacePacker.TABLE && int(0) == FacePacker.MAGIC && int(0x10) == 0x800 && int(0x1C) == 1) { "not a watchface" }
        need((0x28 until 0x31).all { face[it] in '0'.code.toByte()..'9'.code.toByte() } && face[0x31] == 0.toByte()) { "wrong id" }
        need((FacePacker.NAME_AT..FacePacker.NAME_AT + FacePacker.NAME_BYTES).any { face[it] == 0.toByte() }) { "the name has no end" }

        val previewAt = int(0x20)
        need(previewAt == int(0xAC) && previewAt > FacePacker.TABLE && previewAt <= face.size - 20) { "wrong place of the preview" }
        val count = int(0xB0 + 8 * 5)
        need(count in 1..(previewAt - FacePacker.TABLE) / 16) { "wrong number of files" }
        val mainAt = FacePacker.TABLE + 16 * count
        need(mainAt + 16 <= previewAt) { "wrong number of files" }
        for (i in 0 until 10) {
            need(int(0xB0 + 8 * i) == (if (i == 0) 1 else if (i == 5) count else 0)) { "wrong table" }
            need(int(0xB4 + 8 * i) == (if (i == 0) 0x100 else if (i < 6) FacePacker.TABLE else mainAt)) { "wrong table" }
        }
        need(int(0x100) == 0 && int(0x104) == 0 && int(0x108) == mainAt && int(0x10C) == 16) { "wrong screen" }

        // The files lie one after the other, so none can overlap or leave the file.
        val names = ArrayList<String>(count)
        var next = mainAt + 16
        for (i in 0 until count) {
            val entry = FacePacker.TABLE + 16 * i
            val at = int(entry + 8)
            val size = int(entry + 12)
            need(int(entry) == (FacePacker.FILE_ID or i) && int(entry + 4) == 0 && at == next && size >= 20 && size <= previewAt - at) { "wrong file entry" }
            val sizes = int(at)
            val path = sizes ushr 24
            val length = sizes and 0xFFFFFF
            need(20 + path + length == size) { "wrong file size" }
            val name = String(face, at + 20, path)
            need(NAME.matches(name) && name !in names) { "wrong file name" }
            names += name
            if (name.endsWith(".png")) {
                val from = at + 20 + path
                need(length >= PNG.size + IEND.size && face.has(PNG, from) && face.has(IEND, from + length - IEND.size)) { "a picture is damaged" }
            }
            next = at + size + (-size and 3)
        }
        need(next == previewAt) { "wrong place of the preview" }
        val main = names.indexOf("lua/main.lua")
        need(main >= 0) { "lua/main.lua is missing" }
        need(int(mainAt) == (FacePacker.FILE_ID or main)) { "the screen does not start lua/main.lua" }
        preview(face, previewAt, ::int)
    }

    /** Runs of pixels that must make exactly one picture and end where the file ends. */
    private fun preview(face: ByteArray, at: Int, int: (Int) -> Int) {
        need(int(at) == 0x400 && Device.entries.any { int(at + 4) == (it.previewW or (it.previewH shl 16)) }) { "wrong preview" }
        val pixels = (int(at + 4) and 0xFFFF) * (int(at + 4) ushr 16)
        need(int(at + 12) == 0x5AA521E0 && int(at + 16) == ((pixels * 4 shl 4) or 4)) { "wrong preview" }
        val length = int(at + 8)
        need(length >= 8 && length <= face.size - at - 12 && face.size - at == (12 + length + 3 and 3.inv())) { "the preview is cut off" }
        val end = at + 12 + length
        var p = at + 20
        var seen = 0
        while (p < end) {
            val n = face[p].toInt() and 0xFF
            val literal = n and 0x80 != 0
            val run = n and 0x7F
            need(run > 0) { "wrong preview" }
            p += 1 + 4 * (if (literal) run else 1)
            seen += run
        }
        need(p == end && seen == pixels) { "the preview does not decode" }
    }

    private fun ByteArray.has(part: ByteArray, at: Int) = part.indices.all { this[at + it] == part[it] }

    private inline fun need(ok: Boolean, reason: () -> String) {
        if (!ok) throw FaceException(reason())
    }
}
