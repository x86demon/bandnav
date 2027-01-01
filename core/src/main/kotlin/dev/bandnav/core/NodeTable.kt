package dev.bandnav.core

import java.nio.ByteBuffer

/** Collects node numbers and notes which of them came more than once: only there can paths meet. */
internal class NodeIds(private val scratch: Scratch) {
    private val all = SortedLongs(scratch)

    fun add(id: Long) {
        if (id !in 1..MAX_ID) throw damaged()
        all.add(id)
    }

    /** All numbers once, in order, as number * 2 + shared: about 2 bytes for each. */
    fun toTable(): NodeTable {
        val file = scratch.file()
        val out = Appender(file)
        var count = 0
        var written = 0L
        var last = 0L
        var shared = 0L
        fun put() {
            if (last == 0L) return
            val value = last * 2 + shared
            out.varint(value - written)
            written = value
            if (++count == NodeTable.MOST) throw RegionException("This region is too large.")
        }
        all.each { id -> if (id == last) shared = 1 else { put(); last = id; shared = 0 } }
        put()
        out.flush()
        return NodeTable(file.mapped(), count, scratch.file().zeros(count * 8L).mapped())
    }

    private companion object {
        const val MAX_ID = 1L shl 50
    }

    /** Goes through the packed numbers, from any place whose value is known. */
    class Cursor(private val bytes: ByteBuffer) {
        var pos = 0
            private set
        var value = 0L
            private set

        fun moveTo(pos: Int, value: Long) { this.pos = pos; this.value = value }

        fun next(): Boolean {
            if (pos == bytes.limit()) return false
            var delta = 0L
            var shift = 0
            do {
                val b = bytes.get(pos++).toInt()
                delta = delta or ((b and 0x7F).toLong() shl shift)
                shift += 7
            } while (b < 0)
            value += delta
            return true
        }
    }
}

/**
 * Positions of the collected nodes, in 1e-7 degrees. A region with buildings has some 15 million nodes, so their numbers stay
 * packed as they came from NodeIds, and every 32nd of them is also kept as it is, to search from there. positions: 8 zero bytes for each.
 */
internal class NodeTable(packed: ByteBuffer, private val size: Int, private val positions: ByteBuffer) {
    private val walk = NodeIds.Cursor(packed)
    private val search = NodeIds.Cursor(packed)
    private val values = LongArray(size / BLOCK + 1) // number * 2 + shared before each block
    private val places = IntArray(size / BLOCK + 1)
    private var at = 0
    private var last = 0L

    init {
        for (i in 0 until size) {
            if (i % BLOCK == 0) { values[i / BLOCK] = walk.value; places[i / BLOCK] = walk.pos }
            walk.next()
        }
        rewind(0)
    }

    /** Nodes in a region file come sorted, so the next one is close to the last one. */
    fun put(id: Long, lat: Int, lon: Int) {
        if (id < last) rewind(block(id))
        last = id
        while (at < size && walk.value shr 1 < id) { at++; walk.next() }
        if (at == size || walk.value shr 1 != id) return
        positions.putInt(at * 8, lat xor MISSING) // so that zero means missing
        positions.putInt(at * 8 + 4, lon)
    }

    private fun rewind(block: Int) {
        at = block * BLOCK
        walk.moveTo(places[block], values[block])
        walk.next()
    }

    /** The block that has this number, if any has. */
    private fun block(id: Long): Int {
        var lo = 0
        var hi = values.lastIndex
        while (lo < hi) {
            val m = (lo + hi + 1) / 2
            if (m * BLOCK < size && values[m] shr 1 < id) lo = m else hi = m - 1
        }
        return lo
    }

    /** Place of a node in this table, or -1 when the region has no such node. */
    fun find(id: Long): Int {
        val block = block(id)
        search.moveTo(places[block], values[block])
        for (i in block * BLOCK until minOf(size, (block + 1) * BLOCK)) {
            search.next()
            val here = search.value shr 1
            if (here >= id) return if (here == id && lat(i) != MISSING) i else -1
        }
        return -1
    }

    fun lat(i: Int): Int = positions.getInt(i * 8) xor MISSING
    fun lon(i: Int): Int = positions.getInt(i * 8 + 4)

    /** The number of a node where several ways can meet, or 0. */
    fun sharedId(i: Int): Long {
        search.moveTo(places[i / BLOCK], values[i / BLOCK])
        repeat(i % BLOCK + 1) { search.next() }
        return if (search.value and 1 == 1L) search.value shr 1 else 0
    }

    companion object {
        const val MOST = Int.MAX_VALUE / 8
        private const val MISSING = Int.MIN_VALUE
        private const val BLOCK = 32
    }
}
