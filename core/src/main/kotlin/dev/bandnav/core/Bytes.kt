package dev.bandnav.core

import java.io.OutputStream
import java.nio.Buffer

/** Called on ByteBuffer itself, position() would bind to a method that older Android versions do not declare. */
internal fun Buffer.moveTo(at: Int) { position(at) }

internal fun OutputStream.varint(value: Long) {
    var v = value
    while (v and 0x7FL.inv() != 0L) {
        write((v.toInt() and 0x7F) or 0x80)
        v = v ushr 7
    }
    write(v.toInt())
}

internal fun OutputStream.zigzag(value: Long) = varint((value shl 1) xor (value shr 63))
