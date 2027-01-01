package dev.bandnav.core

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.TreeMap

/**
 * Layout of a region file, big endian:
 *   header     magic, version, size of the file, positions of the tables, counts
 *   features   kind, id, contents; numbers are varints, positions are differences in 1e-7 degrees
 *   texts      values of the highway tag, then the names of streets
 *   cells      for each cell of the grid the features in it, as differences of their places in the file
 *   directory  number of the cell and place of its list, sorted
 * Buildings are many and small. All that start in one cell are one feature: number, position of the cell, and for each its rings,
 * whose positions are differences in units of 5e-6 degrees, about half a metre.
 */
internal object RegionFormat {
    const val MAGIC = 0x42_4E_52_47 // BNRG
    const val VERSION = 4 // 1 had no buildings, 2 no names of streets and no landmarks, 3 no shops and nothing to eat
    const val HEADER = 48
    const val POI = 0
    const val WAY = 1
    const val WATER = 2
    const val FOREST = 3
    const val BUILDINGS = 4
    const val BUILDING_UNIT = 50 // 1e-7 degrees
    const val COLUMNS = 12_000

    // About 2.2 x 2.1 km in Poland.
    fun row(lat: Int): Int = (lat + 900_000_000) / 200_000
    fun column(lon: Int): Int = ((lon + 1_800_000_000L) / 300_000).toInt()

    // The corner of a cell, in the units of buildings.
    fun lat(row: Int): Long = (row * 200_000L - 900_000_000) / BUILDING_UNIT
    fun lon(column: Int): Long = (column * 300_000L - 1_800_000_000) / BUILDING_UNIT
}

internal class RegionWriter(private val file: File, scratch: Scratch) : Closeable {
    private val out = BufferedOutputStream(FileOutputStream(file), 1 shl 16)
    private var at = 0L
    private val record = ByteArrayOutputStream()
    private val highways = LinkedHashMap<String, Int>()
    private val names = LinkedHashMap<String, Int>()
    private val counts = IntArray(5)
    private val buildings = TreeMap<Long, Cell>() // by place, so that the file does not depend on the order of the map
    private val places = SortedLongs(scratch) // cell in the upper half, feature in the lower
    private var list = LongArray(1 shl 8) // the places of one feature, and at the end of one cell
    private var listed = 0

    init { put { write(ByteArray(RegionFormat.HEADER)) } }

    override fun close() = out.close()

    fun poi(id: Long, kind: String, lat: Int, lon: Int, tags: Tags) = feature(RegionFormat.POI, id) {
        text(kind)
        text((tags[Key.NAME] ?: tags[Key.BRAND]).orEmpty())
        text(tags[Key.ELE].orEmpty())
        zigzag(lat.toLong())
        zigzag(lon.toLong())
        for (k in MORE) text(tags[k].orEmpty().take(200))
        place(RegionFormat.row(lat), RegionFormat.column(lon))
    }

    fun way(id: Long, highway: String?, name: String?, trails: Int, nodes: IntArray, table: NodeTable) = feature(RegionFormat.WAY, id) {
        varint(if (highway == null) 0L else highways.getOrPut(highway) { highways.size + 1 }.toLong())
        varint(trails.toLong())
        varint(if (name == null) 0L else names.getOrPut(name) { names.size + 1 }.toLong())
        line(nodes, table)
        // Only nodes where ways can meet: how many others are before it, and its number. A zero ends the list.
        var last = 0L
        var next = 0
        for ((i, n) in nodes.withIndex()) table.sharedId(n).let { if (it != 0L) { varint(i - next + 1L); zigzag(it - last); last = it; next = i + 1 } }
        varint(0)
        placeNodes(nodes, table)
    }

    fun water(id: Long, nodes: IntArray, table: NodeTable) = feature(RegionFormat.WATER, id) {
        line(nodes, table)
        placeNodes(nodes, table)
    }

    fun forest(id: Long, rings: List<IntArray>, table: NodeTable) = feature(RegionFormat.FOREST, id) {
        varint(rings.size.toLong())
        for (r in rings) line(r, table)
        // A large forest can surround a place without having a border near it.
        val all = rings.flatMap { it.asList() }
        for (row in RegionFormat.row(all.minOf(table::lat))..RegionFormat.row(all.maxOf(table::lat)))
            for (column in RegionFormat.column(all.minOf(table::lon))..RegionFormat.column(all.maxOf(table::lon))) place(row, column)
    }

    private companion object { val MORE = listOf(Key.BRAND, Key.CUISINE, Key.HOURS, Key.TAKEAWAY) }

    private class Cell { val bytes = ByteArrayOutputStream(); var count = 0 }

    /** Corners without the first one again at the end. */
    fun building(rings: List<IntArray>, table: NodeTable) {
        val row = RegionFormat.row(table.lat(rings[0][0]))
        val column = RegionFormat.column(table.lon(rings[0][0]))
        val cell = buildings.getOrPut(row.toLong() * RegionFormat.COLUMNS + column) { Cell() }
        cell.count++
        cell.bytes.varint(rings.size.toLong())
        var lat = RegionFormat.lat(row)
        var lon = RegionFormat.lon(column)
        for (r in rings) {
            cell.bytes.varint(r.size.toLong())
            for (n in r) {
                val y = Math.floorDiv(table.lat(n) + RegionFormat.BUILDING_UNIT / 2, RegionFormat.BUILDING_UNIT).toLong()
                val x = Math.floorDiv(table.lon(n) + RegionFormat.BUILDING_UNIT / 2, RegionFormat.BUILDING_UNIT).toLong()
                cell.bytes.zigzag(y - lat)
                cell.bytes.zigzag(x - lon)
                lat = y
                lon = x
            }
        }
    }

    private fun writeBuildings() {
        for ((key, cell) in buildings) {
            val row = (key / RegionFormat.COLUMNS).toInt()
            val column = (key % RegionFormat.COLUMNS).toInt()
            feature(RegionFormat.BUILDINGS, key) {
                varint(cell.count.toLong())
                cell.bytes.writeTo(this)
                place(row, column)
            }
        }
        counts[RegionFormat.BUILDINGS] = buildings.values.sumOf { it.count }
        buildings.clear()
    }

    fun finish(): RegionInfo {
        writeBuildings()
        val texts = at
        put {
            varint(highways.size.toLong())
            for (h in highways.keys) text(h)
            varint(names.size.toLong())
            for (n in names.keys) text(n)
        }
        val directory = ByteArrayOutputStream()
        listed = 0
        fun cell() {
            if (listed == 0) return
            directory.write(ByteBuffer.allocate(8).putInt((list[0] ushr 32).toInt()).putInt(at.toInt()).array())
            put {
                varint(listed.toLong())
                var last = 0L
                for (i in 0 until listed) { val f = list[i] and 0xFFFFFFFFL; varint(f - last); last = f }
            }
            listed = 0
        }
        places.each { if (listed > 0 && it ushr 32 != list[0] ushr 32) cell(); enlist(it) }
        cell()
        val directoryAt = at
        put { directory.writeTo(this) }
        out.close()
        val header = ByteBuffer.allocate(RegionFormat.HEADER).putInt(RegionFormat.MAGIC).putInt(RegionFormat.VERSION)
            .putLong(at).putInt(texts.toInt()).putInt(directoryAt.toInt()).putInt(directory.size() / 8)
        for (c in counts) header.putInt(c)
        RandomAccessFile(file, "rw").use { it.write(header.array()); it.fd.sync() }
        return RegionInfo(at, counts[RegionFormat.WAY], counts[RegionFormat.WATER], counts[RegionFormat.POI], counts[RegionFormat.FOREST], counts[RegionFormat.BUILDINGS], names.size)
    }

    private inline fun feature(kind: Int, id: Long, content: OutputStream.() -> Unit) {
        counts[kind]++
        put {
            write(kind)
            zigzag(id)
            content()
        }
    }

    private inline fun put(content: OutputStream.() -> Unit) {
        record.reset()
        record.content()
        if (at + record.size() > Int.MAX_VALUE) throw RegionException("This region is too large.")
        record.writeTo(out)
        at += record.size()
    }

    private fun OutputStream.text(s: String) = s.toByteArray().let { varint(it.size.toLong()); write(it) }

    private fun OutputStream.line(nodes: IntArray, table: NodeTable) {
        varint(nodes.size.toLong())
        var lat = 0L
        var lon = 0L
        for (n in nodes) {
            zigzag(table.lat(n) - lat)
            zigzag(table.lon(n) - lon)
            lat = table.lat(n).toLong()
            lon = table.lon(n).toLong()
        }
    }

    private fun placeNodes(nodes: IntArray, table: NodeTable) {
        listed = 0
        for (n in nodes) {
            val row = RegionFormat.row(table.lat(n))
            val column = RegionFormat.column(table.lon(n))
            val key = key(row, column)
            if ((listed - 1 downTo 0).none { list[it] == key }) { enlist(key); places.add(key) }
        }
    }

    private fun place(row: Int, column: Int) = places.add(key(row, column))

    private fun enlist(value: Long) {
        if (listed == list.size) list = list.copyOf(listed * 2)
        list[listed++] = value
    }

    private fun key(row: Int, column: Int) = ((row * RegionFormat.COLUMNS + column).toLong() shl 32) or at
}
