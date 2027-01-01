package dev.bandnav.core

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Temporary files for what does not fit in the memory of an app. Each loses its name at once, so nothing stays behind
 * even when the system stops the app in the middle.
 */
internal class Scratch(private val beside: File) : Closeable {
    private val files = ArrayList<RandomAccessFile>()

    fun file(): RandomAccessFile {
        val path = File(beside.path + ".tmp")
        return RandomAccessFile(path, "rw").also { files += it; path.delete(); it.setLength(0) }
    }

    override fun close() { for (f in files) f.close() }
}

/** The whole file as memory that the system can put aside. */
internal fun RandomAccessFile.mapped(): ByteBuffer {
    if (length() > Int.MAX_VALUE) throw RegionException("This region is too large.")
    try {
        return channel.map(FileChannel.MapMode.READ_WRITE, 0, length())
    } catch (e: IOException) {
        throw RegionException("This region is too large for this phone.")
    }
}

/** Really written, because a full disk must be an error here and not a crash at the first use of the memory. */
internal fun RandomAccessFile.zeros(bytes: Long): RandomAccessFile {
    val block = ByteArray(1 shl 16)
    var left = bytes
    while (left > 0) { write(block, 0, minOf(left, block.size.toLong()).toInt()); left -= block.size }
    return this
}

/** Writes at the end of the file. Closing it only empties the buffer. */
internal class Appender(private val file: RandomAccessFile) : OutputStream() {
    private val buffer = ByteArray(1 shl 16)
    private var used = 0
    var at = file.length()
        private set

    override fun write(b: Int) {
        if (used == buffer.size) flush()
        buffer[used++] = b.toByte()
        at++
    }

    fun int(v: Int) { for (shift in 24 downTo 0 step 8) write(v ushr shift) }

    override fun flush() { file.write(buffer, 0, used); used = 0 }
    override fun close() = flush()
}

/** Sorts more numbers than fit in the memory: short sorted runs go to a file as differences and are joined at the end. None is negative. */
internal class SortedLongs(scratch: Scratch) {
    private val file = scratch.file()
    private val out = Appender(file)
    private var buffer = LongArray(1 shl 12)
    private var used = 0
    private val starts = ArrayList<Long>()

    fun add(value: Long) {
        if (used == buffer.size) if (used < MOST) buffer = buffer.copyOf(used * 2) else flush()
        buffer[used++] = value
    }

    private fun flush() {
        buffer.sort(0, used)
        starts += out.at
        var last = 0L
        for (i in 0 until used) { out.varint(buffer[i] - last); last = buffer[i] }
        used = 0
    }

    /** All numbers in order, equal ones as often as they came. Can be called once. */
    fun each(visit: (Long) -> Unit) {
        flush()
        out.flush()
        buffer = LongArray(0)
        val runs = java.util.PriorityQueue<Run>(maxOf(1, starts.size), { a, b -> a.value.compareTo(b.value) })
        for ((i, from) in starts.withIndex()) Run(from, starts.getOrElse(i + 1) { out.at }).let { if (it.next()) runs += it }
        while (true) {
            val run = runs.poll() ?: break
            val until = runs.peek()?.value ?: Long.MAX_VALUE
            var more: Boolean
            do { visit(run.value); more = run.next() } while (more && run.value <= until)
            if (more) runs += run
        }
        file.close()
    }

    private inner class Run(private var from: Long, private val to: Long) {
        private val bytes = ByteArray(1 shl 14)
        private var pos = 0
        private var end = 0
        var value = 0L
            private set

        fun next(): Boolean {
            if (pos == end && from == to) return false
            var delta = 0L
            var shift = 0
            do {
                if (pos == end) fill()
                val b = bytes[pos++].toInt()
                delta = delta or ((b and 0x7F).toLong() shl shift)
                shift += 7
            } while (b < 0)
            value += delta
            return true
        }

        private fun fill() {
            val n = minOf(to - from, bytes.size.toLong()).toInt()
            file.seek(from)
            file.readFully(bytes, 0, n)
            from += n
            pos = 0
            end = n
        }
    }

    private companion object { const val MOST = 1 shl 21 }
}
