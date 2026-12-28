package dev.bandnav.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Packs Lua watchfaces. The layout is described in watchface/packer/facepack.py. It is the same for all devices but for the size of the preview. */
public object FacePacker {
    public const val PREVIEW_W: Int = 230 // of the Smart Band 9 Pro
    public const val PREVIEW_H: Int = 328
    public const val NAME_BYTES: Int = 63

    internal const val MAGIC = 0x1234A55A
    internal const val FILE_ID = 0x05000000
    internal const val TABLE = 0x110
    internal const val NAME_AT = 0x68
    private const val JOINER = 0x200D // holds the parts of an emoji together

    /** files: "lua/main.lua" to content. previewBgra: four bytes for each pixel, in the size of the device. */
    public fun pack(id: String, name: String, files: Map<String, ByteArray>, previewBgra: ByteArray, device: Device = Device.BAND_9_PRO): ByteArray =
        assemble(id, name, files, encodePreview(previewBgra, device.previewW, device.previewH))

    /** The same watchface with one file added or replaced. Throws FaceException unless the file is whole. */
    public fun put(face: ByteArray, path: String, content: ByteArray): ByteArray = put(face, mapOf(path to content))

    internal fun put(face: ByteArray, new: Map<String, ByteArray>): ByteArray {
        val files = files(face)
        val b = little(face)
        fun text(from: Int) = String(face, from, (from until face.size).first { face[it] == 0.toByte() } - from)
        return assemble(text(0x28), text(NAME_AT), files + new, face.copyOfRange(b.getInt(0x20), face.size))
    }

    /** What is in a finished watchface. Throws FaceException unless the file is whole. */
    internal fun files(face: ByteArray): Map<String, ByteArray> {
        check(face)
        val b = little(face)
        return (0 until b.getInt(0xB0 + 40)).associate { i ->
            val at = b.getInt(TABLE + 16 * i + 8)
            val sizes = b.getInt(at)
            val from = at + 20 + (sizes ushr 24)
            String(face, at + 20, sizes ushr 24) to face.copyOfRange(from, from + (sizes and 0xFFFFFF))
        }
    }

    private fun assemble(id: String, name: String, files: Map<String, ByteArray>, preview: ByteArray): ByteArray {
        require("lua/main.lua" in files) { "lua/main.lua is missing" }
        require(id.length == 9 && id.all { it in '0'..'9' }) { "the id must have nine digits" }
        val title = name.toByteArray()
        require(title.size <= NAME_BYTES) { "the name is too long" }
        val names = files.keys.sorted()
        val mainAt = TABLE + 16 * names.size

        val body = ByteArrayOutputStream()
        val entries = names.mapIndexed { i, n ->
            val at = mainAt + 16 + body.size()
            val path = n.toByteArray()
            val data = files.getValue(n)
            require(data.size < 1 shl 24 && path.size <= 255) { "file too large: $n" }
            val size = 20 + path.size + data.size
            body.write(little(20).putInt(data.size or (path.size shl 24)).array())
            body.write(path)
            body.write(data)
            body.write(ByteArray(-size and 3))
            intArrayOf(FILE_ID or i, 0, at, size)
        }
        val previewAt = mainAt + 16 + body.size()

        val out = little(previewAt + preview.size + (-preview.size and 3))
        out.putInt(0, MAGIC).putInt(0x10, 0x800).putInt(0x1C, 1).putInt(0x20, previewAt).putInt(0xAC, previewAt)
        out.putAll(0x28, id.toByteArray())
        out.putAll(NAME_AT, title)
        for (i in 0 until 10) {
            out.putInt(0xB0 + 8 * i, if (i == 0) 1 else if (i == 5) names.size else 0)
            out.putInt(0xB4 + 8 * i, if (i == 0) 0x100 else if (i < 6) TABLE else mainAt)
        }
        out.moveTo(0x100)
        for (v in intArrayOf(0, 0, mainAt, 16)) out.putInt(v)
        for (e in entries) for (v in e) out.putInt(v)
        for (v in intArrayOf(FILE_ID or names.indexOf("lua/main.lua"), 0, 0, 0)) out.putInt(v)
        out.put(body.toByteArray()).put(preview)
        return out.array()
    }

    /** Throws FaceException unless the file is whole. */
    public fun check(face: ByteArray): Unit = FaceCheck.run(face)

    /** The number of files in a whole watchface. */
    public fun count(face: ByteArray): Int = ByteBuffer.wrap(face).order(ByteOrder.LITTLE_ENDIAN).getInt(0xB0 + 8 * 5)

    /** The same watchface with another name. */
    public fun rename(face: ByteArray, name: String): ByteArray {
        require(face.size > TABLE && little(face).getInt(0) == MAGIC) { "not a watchface" }
        val title = name.toByteArray()
        require(title.size <= NAME_BYTES) { "the name is too long" }
        return face.copyOf().also { title.copyInto(it.apply { fill(0, NAME_AT, NAME_AT + NAME_BYTES + 1) }, NAME_AT) }
    }

    /** The longest start of the name that fits into the file, never cutting a character in two. */
    public fun trimName(name: String): String {
        var bytes = 0
        var end = 0
        while (end < name.length) {
            val c = name.codePointAt(end)
            bytes += if (c < 0x80) 1 else if (c < 0x800) 2 else if (c < 0x10000) 3 else 4
            if (bytes > NAME_BYTES) return name.substring(0, end).trimEnd { it == ' ' || it.code == JOINER }
            end += Character.charCount(c)
        }
        return name
    }

    /** Runs of equal pixels. A single pixel has the marker 0x81, as the original compiler writes it. */
    private fun encodePreview(bgra: ByteArray, w: Int, h: Int): ByteArray {
        require(bgra.size == w * h * 4) { "preview must be $w x $h BGRA" }
        val pixels = IntArray(w * h).also { little(bgra).asIntBuffer().get(it) }
        val out = little(20 + pixels.size * 5)
        out.moveTo(20)
        var i = 0
        while (i < pixels.size) {
            var n = 1
            while (n < 127 && i + n < pixels.size && pixels[i + n] == pixels[i]) n++
            out.put((if (n == 1) 0x81 else n).toByte()).putInt(pixels[i])
            i += n
        }
        val end = out.position()
        out.putInt(0, 0x400).putShort(4, w.toShort()).putShort(6, h.toShort()).putInt(8, end - 12)
        out.putInt(12, 0x5AA521E0).putInt(16, (bgra.size shl 4) or 4)
        return out.array().copyOf(end)
    }

    private fun little(size: Int) = little(ByteArray(size))
    private fun little(bytes: ByteArray) = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    private fun ByteBuffer.putAll(at: Int, bytes: ByteArray) { for (i in bytes.indices) put(at + i, bytes[i]) }
}
