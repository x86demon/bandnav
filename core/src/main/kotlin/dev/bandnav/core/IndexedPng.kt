package dev.bandnav.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/** PNG with a palette of up to 256 colours, one byte for each pixel. Transparency is ignored. */
public object IndexedPng {
    private val SIGNATURE = 0x89504E470D0A1A0AuL.toLong()

    public fun encode(argb: IntArray, w: Int, h: Int, colours: Int): ByteArray {
        require(w > 0 && h > 0 && argb.size == w * h) { "wrong picture size" }
        require(colours in 2..256) { "a palette has 2 to 256 colours" }
        val palette = Palette.of(argb, colours)
        val rows = ByteArray((w + 1) * h)
        for (y in 0 until h) for (x in 0 until w) rows[y * (w + 1) + 1 + x] = palette.index(argb[y * w + x]).toByte()

        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        data.writeLong(SIGNATURE)
        data.chunk("IHDR") { writeInt(w); writeInt(h); write(byteArrayOf(8, 3, 0, 0, 0)) }
        data.chunk("PLTE") { for (c in palette.colours) { writeByte(c shr 16); writeByte(c shr 8); writeByte(c) } }
        data.chunk("IDAT") { write(deflate(rows)) }
        data.chunk("IEND") {}
        return out.toByteArray()
    }

    private fun DataOutputStream.chunk(type: String, content: DataOutputStream.() -> Unit) {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).run { writeBytes(type); content() }
        val body = bytes.toByteArray()
        writeInt(body.size - 4)
        write(body)
        writeInt(CRC32().apply { update(body) }.value.toInt())
    }

    private fun deflate(bytes: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        try {
            deflater.setInput(bytes)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }
}
