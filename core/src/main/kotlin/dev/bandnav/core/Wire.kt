package dev.bandnav.core

/** Reads the protobuf wire format from a part of a buffer. Every read is checked against the end of the current message. */
internal class Wire(private var buffer: ByteArray) {
    var pos = 0
        private set
    private var end = 0

    fun open(bytes: ByteArray, from: Int, to: Int) {
        buffer = bytes
        pos = from
        end = to
    }

    /** Field number * 8 + type, or 0 at the end of the message. */
    fun tag(): Int = if (pos >= end) 0 else varint().toInt()

    fun varint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            if (pos >= end || shift > 63) throw damaged()
            val b = buffer[pos++].toInt()
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b >= 0) return result
            shift += 7
        }
    }

    fun zigzag(): Long = varint().let { (it ushr 1) xor -(it and 1) }

    fun length(): Int {
        val n = varint()
        if (n < 0 || n > end - pos) throw damaged()
        return n.toInt()
    }

    fun hasMore() = pos < end

    /** Goes into the message that starts here and stays there. */
    fun limit() { val n = length(); end = pos + n }

    /** Skips a block of bytes and tells where it starts. */
    fun bytes(length: Int): Int = pos.also { pos += length }

    /** Reads the message that starts here; what the body leaves unread is skipped. */
    inline fun message(body: () -> Unit) {
        val stop = length() + pos
        val outer = end
        end = stop
        body()
        pos = stop
        end = outer
    }

    /** Values of a packed list, one call for each. */
    inline fun packed(value: () -> Unit) = message { while (pos < end) value() }

    fun skip(tag: Int) {
        when (tag and 7) {
            0 -> varint()
            1 -> advance(8)
            2 -> advance(length())
            5 -> advance(4)
            else -> throw damaged()
        }
    }

    private fun advance(n: Int) { if (n > end - pos) throw damaged(); pos += n }
}

/** The message is a sentence for the user. */
public class RegionException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal fun damaged(cause: Throwable? = null) = RegionException("The map file is damaged or not complete. Please download it again.", cause)
