package dev.bandnav.core

import java.io.ByteArrayOutputStream

/**
 * Collects node numbers and notes which of them came more than once: only there can paths meet.
 * Kept as short sorted runs of number * 2 + shared, about 2 bytes for each.
 */
internal class NodeIds {
    private val buffer = LongArray(1 shl 21)
    private var used = 0
    private val runs = ArrayList<ByteArray>()

    fun add(id: Long) {
        if (id !in 1..MAX_ID) throw damaged()
        if (used == buffer.size) flush()
        buffer[used++] = id shl 1
    }

    /** All numbers once, in order. */
    fun toTable(): NodeTable {
        flush()
        val merged = Run()
        val cursors = runs.map(::Cursor).filter { it.next() }.toMutableList()
        while (cursors.isNotEmpty()) {
            var least = 0
            for (i in 1 until cursors.size) if (cursors[i].value < cursors[least].value) least = i
            merged.add(cursors[least].value)
            if (!cursors[least].next()) cursors.removeAt(least)
        }
        runs.clear()
        return NodeTable(merged.finish(), merged.count)
    }

    private fun flush() {
        buffer.sort(0, used)
        runs += Run().apply { for (i in 0 until used) add(buffer[i]) }.finish()
        used = 0
    }

    private companion object {
        const val MAX_ID = 1L shl 50
    }

    private class Run {
        private val bytes = ByteArrayOutputStream()
        private var written = 0L
        private var last = -1L
        var count = 0
            private set

        fun add(value: Long) {
            if (last >= 0 && value shr 1 == last shr 1) { last = last or 1; return }
            put()
            last = value
            count++
        }

        fun finish(): ByteArray { put(); return bytes.toByteArray() }

        private fun put() {
            if (last < 0) return
            bytes.varint(last - written)
            written = last
        }
    }

    /** Goes through the numbers of a run, from any place whose value is known. */
    class Cursor(private val bytes: ByteArray) {
        var pos = 0
            private set
        var value = 0L
            private set

        fun moveTo(pos: Int, value: Long) { this.pos = pos; this.value = value }

        fun next(): Boolean {
            if (pos == bytes.size) return false
            var delta = 0L
            var shift = 0
            do {
                val b = bytes[pos++].toInt()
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
 * packed as they came from NodeIds, and every 32nd of them is also kept as it is, to search from there.
 */
internal class NodeTable(packed: ByteArray, private val size: Int) {
    private val walk = NodeIds.Cursor(packed)
    private val search = NodeIds.Cursor(packed)
    private val values = LongArray(size / BLOCK + 1) // number * 2 + shared before each block
    private val places = IntArray(size / BLOCK + 1)
    private val lat = IntArray(size) { MISSING }
    private val lon = IntArray(size)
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
        this.lat[at] = lat
        this.lon[at] = lon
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
            if (here >= id) return if (here == id && lat[i] != MISSING) i else -1
        }
        return -1
    }

    fun lat(i: Int): Int = lat[i]
    fun lon(i: Int): Int = lon[i]

    /** The number of a node where several ways can meet, or 0. */
    fun sharedId(i: Int): Long {
        search.moveTo(places[i / BLOCK], values[i / BLOCK])
        repeat(i % BLOCK + 1) { search.next() }
        return if (search.value and 1 == 1L) search.value shr 1 else 0
    }

    private companion object {
        const val MISSING = Int.MIN_VALUE
        const val BLOCK = 32
    }
}
