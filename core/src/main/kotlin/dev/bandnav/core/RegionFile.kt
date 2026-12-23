package dev.bandnav.core

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** A region prepared by RegionShrinker. Only the parts around a route are read. Not for use from several threads at once. */
public class RegionFile(file: File) : Closeable {
    private var map: ByteBuffer? = null
    private val highways: List<String>
    private val names: List<String>
    private val version: Int
    private val directory: Int
    private val cells: Int
    public val info: RegionInfo

    init {
        // The mapping stays valid after the file is closed.
        val b = RandomAccessFile(file, "r").use {
            if (it.length() !in RegionFormat.HEADER..Int.MAX_VALUE.toLong()) throw damagedRegion()
            it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length())
        }
        map = b
        val known = b.getInt() == RegionFormat.MAGIC
        version = b.getInt()
        if (!known || version !in 1..RegionFormat.VERSION || b.getLong() != b.capacity().toLong()) throw damagedRegion()
        val texts = b.getInt()
        directory = b.getInt()
        cells = b.getInt()
        val counts = IntArray(5) { b.getInt() }
        if (directory < 0 || cells < 0 || directory + 8L * cells != b.capacity().toLong()) throw damagedRegion()
        val (first, second) = guarded { b.moveTo(texts); List(b.count()) { b.text() } to if (version < 3) null else List(b.count()) { b.text() } }
        highways = first
        names = second.orEmpty()
        info = RegionInfo(b.capacity().toLong(), counts[RegionFormat.WAY], counts[RegionFormat.WATER], counts[RegionFormat.POI], counts[RegionFormat.FOREST], if (version == 1) null else counts[RegionFormat.BUILDINGS], second?.size, version >= 4)
    }

    override fun close() { map = null }

    /** Everything with a node in the box, and the forests that may cover a part of it, in the order of the map. */
    public fun near(box: Box): Near = guarded {
        val b = checkNotNull(map) { "the region is closed" }
        val ways = ArrayList<Way>()
        val water = ArrayList<Water>()
        val pois = ArrayList<Poi>()
        val forests = ArrayList<Forest>()
        val buildings = ArrayList<Building>()
        for (feature in features(b, box)) {
            b.moveTo(feature)
            val kind = b.get().toInt()
            val id = b.zigzag()
            when (kind) {
                RegionFormat.POI -> Poi(id, b.text(), b.text().ifEmpty { null }, b.text().ifEmpty { null }, b.zigzag() / 1e7, b.zigzag() / 1e7)
                    .let { if (version < 4) it else it.copy(brand = b.text().ifEmpty { null }, cuisine = b.text().ifEmpty { null }, hours = b.text().ifEmpty { null }, takeaway = b.text().ifEmpty { null }) }
                    .let { if (box.contains(it.lat, it.lon)) pois += it }
                RegionFormat.WAY -> {
                    val highway = b.count(highways.size)
                    val trails = b.count(31)
                    val name = if (version < 3) 0 else b.count(names.size)
                    val line = b.line()
                    if (!line.touches(box)) continue
                    val nodes = LongArray(line.size)
                    var last = 0L
                    var next = 0
                    while (true) {
                        val skip = b.count(nodes.size - next)
                        if (skip == 0) break
                        next += skip
                        last += b.zigzag()
                        nodes[next - 1] = last
                    }
                    ways += Way(id, if (highway == 0) null else highways[highway - 1], TRAILS[trails], nodes, line, if (name == 0) null else names[name - 1])
                }
                RegionFormat.WATER -> b.line().let { if (it.touches(box)) water += Water(id, it) }
                RegionFormat.FOREST -> List(b.count()) { b.line() }.let { if (it.covers(box)) forests += Forest(id, it) }
                RegionFormat.BUILDINGS -> {
                    val row = Math.floorDiv(id, RegionFormat.COLUMNS.toLong()).toInt()
                    val column = Math.floorMod(id, RegionFormat.COLUMNS.toLong()).toInt()
                    repeat(b.count()) { b.building(RegionFormat.lat(row), RegionFormat.lon(column)).let { if (it.covers(box)) buildings += Building(it) } }
                }
                else -> throw damagedRegion()
            }
        }
        Near(ways, water, pois, forests, buildings)
    }

    /** Places of the features in the cells of the box, each once and sorted. A building can reach over from the cell beside it. */
    private fun features(b: ByteBuffer, box: Box): IntArray {
        val found = HashSet<Int>()
        val rows = RegionFormat.row(units(box.south, 90))..RegionFormat.row(units(box.north, 90))
        val columns = RegionFormat.column(units(box.west, 180))..RegionFormat.column(units(box.east, 180))
        for (row in rows.first - 1..rows.last + 1) for (column in columns.first - 1..columns.last + 1) {
            val list = list(b, row * RegionFormat.COLUMNS + column) ?: continue
            b.moveTo(list)
            val inside = row in rows && column in columns
            var feature = 0
            repeat(b.count()) { feature += b.varint().toInt(); if (inside || b.get(feature).toInt() == RegionFormat.BUILDINGS) found += feature }
        }
        return found.toIntArray().apply { sort() }
    }

    private fun units(degrees: Double, limit: Int) = (degrees.coerceIn(-limit.toDouble(), limit.toDouble()) * 1e7).toInt()

    private fun list(b: ByteBuffer, cell: Int): Int? {
        var lo = 0
        var hi = cells - 1
        while (lo <= hi) {
            val m = (lo + hi) / 2
            val v = b.getInt(directory + 8 * m)
            if (v == cell) return b.getInt(directory + 8 * m + 4)
            if (v < cell) lo = m + 1 else hi = m - 1
        }
        return null
    }

    private fun Coords.touches(box: Box) = (0 until size).any { box.contains(lat[it], lon[it]) }

    private fun List<Coords>.covers(box: Box) =
        minOf { it.lat.min() } <= box.north && maxOf { it.lat.max() } >= box.south &&
            minOf { it.lon.min() } <= box.east && maxOf { it.lon.max() } >= box.west

    private inline fun <T> guarded(work: () -> T): T = try {
        work()
    } catch (e: BufferUnderflowException) {
        throw damagedRegion(e)
    } catch (e: IllegalArgumentException) { // a position outside the file
        throw damagedRegion(e)
    } catch (e: IndexOutOfBoundsException) {
        throw damagedRegion(e)
    } catch (e: NoSuchElementException) { // a ring without points
        throw damagedRegion(e)
    }

    private companion object {
        val TRAILS = List(32) { bits -> Trail.marked.filterTo(LinkedHashSet()) { bits and (1 shl it.ordinal) != 0 } }

        fun damagedRegion(cause: Throwable? = null) = RegionException("This region is damaged. Please download it again.", cause)

        fun ByteBuffer.varint(): Long {
            var v = 0L
            var shift = 0
            while (true) {
                val b = get().toInt()
                v = v or ((b and 0x7F).toLong() shl shift)
                if (b >= 0) return v
                shift += 7
                if (shift > 63) throw damagedRegion()
            }
        }

        fun ByteBuffer.zigzag(): Long = varint().let { (it ushr 1) xor -(it and 1) }

        /** A number of things that follow; each takes at least one byte, so a damaged number cannot fill the memory. */
        fun ByteBuffer.count(limit: Int = remaining()): Int = varint().let { if (it in 0..limit) it.toInt() else throw damagedRegion() }

        fun ByteBuffer.text(): String = String(ByteArray(count()).also { get(it) }, Charsets.UTF_8)

        fun ByteBuffer.building(lat: Long, lon: Long): List<Coords> {
            var y = lat
            var x = lon
            return List(count()) {
                val n = count()
                val lats = DoubleArray(n)
                val lons = DoubleArray(n)
                for (i in 0 until n) {
                    y += zigzag()
                    x += zigzag()
                    lats[i] = y * RegionFormat.BUILDING_UNIT / 1e7
                    lons[i] = x * RegionFormat.BUILDING_UNIT / 1e7
                }
                Coords(lats, lons)
            }
        }

        fun ByteBuffer.line(): Coords {
            val n = count()
            val lat = DoubleArray(n)
            val lon = DoubleArray(n)
            var y = 0L
            var x = 0L
            for (i in 0 until n) {
                y += zigzag()
                x += zigzag()
                lat[i] = y / 1e7
                lon[i] = x / 1e7
            }
            return Coords(lat, lon)
        }
    }
}
