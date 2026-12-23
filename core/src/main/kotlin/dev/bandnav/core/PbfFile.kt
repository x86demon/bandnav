package dev.bandnav.core

import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.CancellationException
import java.util.zip.Inflater

/** Tags that matter for hiking; all others are skipped without looking at them. */
internal enum class Key(val text: String) {
    HIGHWAY("highway"), WATERWAY("waterway"), NATURAL("natural"), TOURISM("tourism"), AMENITY("amenity"), LANDUSE("landuse"),
    NAME("name"), ELE("ele"), TYPE("type"), ROUTE("route"), COLOUR("colour"), SYMBOL("osmc:symbol"),
    BUILDING("building"), RAILWAY("railway"), LEISURE("leisure"), HISTORIC("historic"), SHELTER("shelter_type"),
    SHOP("shop"), BRAND("brand"), CUISINE("cuisine"), HOURS("opening_hours"), TAKEAWAY("takeaway"),
}

/** Receives the contents of the map. Arrays and tags are reused: copy what has to be kept. Coordinates are in 1e-7 degrees. */
internal abstract class OsmVisitor(val kind: Kind) {
    enum class Kind { NODE, WAY, RELATION }

    open fun node(id: Long, lat: Int, lon: Int, tags: Tags) {}
    open fun way(id: Long, refs: LongArray, count: Int, tags: Tags) {}
    open fun relation(id: Long, wayMembers: LongArray, count: Int, tags: Tags) {}
}

internal class Tags(private val strings: Strings) {
    private val values = IntArray(Key.entries.size)

    fun clear() = values.fill(-1)
    fun set(key: Int, value: Int) { strings.keyOf(key).let { if (it >= 0) values[it] = value } }
    operator fun get(key: Key): String? = values[key.ordinal].let { if (it < 0) null else strings[it] }
}

/** The texts of one block. Most are never needed, so they are decoded on demand. */
internal class Strings {
    private var buffer = ByteArray(0)
    private var starts = IntArray(1024)
    private var lengths = IntArray(1024)
    private var keys = ByteArray(1024)
    private var count = 0

    fun reset(bytes: ByteArray) { buffer = bytes; count = 0 }

    fun add(start: Int, length: Int) {
        if (count == starts.size) { starts = starts.copyOf(count * 2); lengths = lengths.copyOf(count * 2); keys = keys.copyOf(count * 2) }
        starts[count] = start
        lengths[count] = length
        keys[count++] = UNKNOWN
    }

    operator fun get(i: Int): String {
        if (i !in 0 until count) throw damaged()
        return String(buffer, starts[i], lengths[i], Charsets.UTF_8)
    }

    /** Number of the key with this text, or -1. */
    fun keyOf(i: Int): Int {
        if (i !in 0 until count) throw damaged()
        if (keys[i] == UNKNOWN) keys[i] = (if (lengths[i] > LONGEST) -1 else BY_TEXT[get(i)] ?: -1).toByte()
        return keys[i].toInt()
    }

    private companion object {
        const val UNKNOWN: Byte = -2
        val BY_TEXT = Key.entries.associate { it.text to it.ordinal }
        val LONGEST = Key.entries.maxOf { it.text.length }
    }
}

/** Reads an .osm.pbf file block by block, as often as needed. Blocks without the wanted kind are skipped after the first time. */
internal class PbfFile(private val file: File, private val cancelled: () -> Boolean) : Closeable {
    private class Blob(val at: Long, val size: Int, var kinds: Int = -1)

    private val input = RandomAccessFile(file, "r")
    private val blobs = ArrayList<Blob>()
    private val inflater = Inflater()
    private var packed = ByteArray(0)
    private var raw = ByteArray(0)
    private val wire = Wire(raw)
    private val strings = Strings()
    private val tags = Tags(strings)
    private var groups = IntArray(64)
    private var refs = LongArray(2048)
    private var keyList = IntArray(64)
    private var valueList = IntArray(64)

    init {
        try {
            index()
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    override fun close() {
        inflater.end()
        input.close()
    }

    /** Bytes that a scan for this kind has to read. */
    fun bytes(kind: OsmVisitor.Kind): Long = blobs.filter { it.has(kind) }.sumOf { it.size.toLong() }

    fun scan(visitor: OsmVisitor, progress: (Float) -> Unit) = guarded {
        val all = bytes(visitor.kind).coerceAtLeast(1)
        var done = 0L
        for (blob in blobs) if (blob.has(visitor.kind)) {
            if (cancelled()) throw CancellationException("cancelled")
            block(blob, visitor)
            done += blob.size
            progress(done.toFloat() / all)
        }
    }

    private fun Blob.has(kind: OsmVisitor.Kind) = kinds and (1 shl kind.ordinal) != 0

    private inline fun <T> guarded(work: () -> T): T = try {
        work()
    } catch (e: EOFException) {
        throw damaged(e)
    } catch (e: java.util.zip.DataFormatException) {
        throw damaged(e)
    } catch (e: IndexOutOfBoundsException) {
        throw damaged(e)
    }

    /** Finds all blobs and checks that the file has nothing this reader does not understand. */
    private fun index() = guarded {
        val size = input.length()
        var at = 0L
        val header = ByteArray(MAX_HEADER)
        while (at < size) {
            input.seek(at)
            val n = input.readInt()
            if (n !in 1..MAX_HEADER) throw if (at == 0L) RegionException("This is not an OpenStreetMap .osm.pbf file.") else damaged()
            input.readFully(header, 0, n)
            var type = ""
            var length = -1L
            wire.open(header, 0, n)
            while (true) when (val t = wire.tag()) {
                0 -> break
                0x0A -> { val l = wire.length(); type = String(header, wire.bytes(l), l, Charsets.UTF_8) }
                0x18 -> length = wire.varint()
                else -> wire.skip(t)
            }
            at += 4 + n
            if (length !in 0..MAX_BLOB || at + length > size) throw damaged()
            if (at == 4L + n && type != "OSMHeader") throw RegionException("This is not an OpenStreetMap .osm.pbf file.")
            val blob = Blob(at, length.toInt())
            if (type == "OSMHeader") checkFeatures(unpack(blob)) else if (type == "OSMData") blobs += blob
            at += length
        }
        if (blobs.isEmpty()) throw damaged()
    }

    private fun checkFeatures(size: Int) {
        wire.open(raw, 0, size)
        while (true) when (val t = wire.tag()) {
            0 -> break
            0x22 -> {
                val n = wire.length()
                val feature = String(raw, wire.bytes(n), n, Charsets.UTF_8)
                if (feature != "OsmSchema-V0.6" && feature != "DenseNodes") throw RegionException("This map file needs a newer version of BandNav ($feature).")
            }
            else -> wire.skip(t)
        }
    }

    /** Unpacks a blob into the raw buffer and returns its size. */
    private fun unpack(blob: Blob): Int {
        if (packed.size < blob.size) packed = ByteArray(blob.size + blob.size / 4)
        input.seek(blob.at)
        input.readFully(packed, 0, blob.size)
        wire.open(packed, 0, blob.size)
        var size = 0
        var start = -1
        var length = 0
        var deflated = false
        while (true) when (val t = wire.tag()) {
            0 -> break
            0x10 -> size = wire.varint().let { if (it in 0..MAX_BLOB) it.toInt() else throw damaged() }
            0x0A, 0x1A -> { length = wire.length(); start = wire.bytes(length); deflated = t == 0x1A }
            0x22, 0x2A, 0x32, 0x3A -> throw RegionException("This map file is packed in a way BandNav cannot read.")
            else -> wire.skip(t)
        }
        if (start < 0) throw damaged()
        if (!deflated) size = length
        if (raw.size < size) raw = ByteArray(size + size / 4)
        if (!deflated) {
            packed.copyInto(raw, 0, start, start + length)
            return size
        }
        inflater.reset()
        inflater.setInput(packed, start, length)
        var n = 0
        while (n < size) {
            val got = inflater.inflate(raw, n, size - n)
            if (got == 0) throw damaged()
            n += got
        }
        return size
    }

    private fun block(blob: Blob, visitor: OsmVisitor) {
        val size = unpack(blob)
        strings.reset(raw)
        var count = 0
        var granularity = 100L
        var latOffset = 0L
        var lonOffset = 0L
        wire.open(raw, 0, size)
        // The scale of the coordinates may come after the groups, so the groups are read in a second round.
        while (true) when (val t = wire.tag()) {
            0 -> break
            0x0A -> wire.message {
                while (true) when (val s = wire.tag()) {
                    0 -> break
                    0x0A -> { val n = wire.length(); strings.add(wire.bytes(n), n) }
                    else -> wire.skip(s)
                }
            }
            0x12 -> {
                if (count == groups.size) groups = groups.copyOf(count * 2)
                groups[count++] = wire.pos
                wire.skip(t)
            }
            0x88 -> granularity = wire.varint()
            0x98 -> latOffset = wire.varint()
            0xA0 -> lonOffset = wire.varint()
            else -> wire.skip(t)
        }
        var kinds = 0
        for (g in 0 until count) {
            wire.open(raw, groups[g], size)
            wire.message {
                while (true) {
                    val t = wire.tag()
                    val kind = when (t) {
                        0 -> break
                        0x0A, 0x12 -> OsmVisitor.Kind.NODE
                        0x1A -> OsmVisitor.Kind.WAY
                        0x22 -> OsmVisitor.Kind.RELATION
                        else -> null
                    }
                    if (kind != null) kinds = kinds or (1 shl kind.ordinal)
                    if (kind != visitor.kind) wire.skip(t) else when (t) {
                        0x0A -> node(visitor, granularity, latOffset, lonOffset)
                        0x12 -> denseNodes(visitor, granularity, latOffset, lonOffset)
                        0x1A -> way(visitor)
                        0x22 -> relation(visitor)
                    }
                }
            }
        }
        blob.kinds = kinds
    }

    private fun degrees(v: Long, granularity: Long, offset: Long) = ((offset + granularity * v) / 100).toInt()

    private fun node(visitor: OsmVisitor, granularity: Long, latOffset: Long, lonOffset: Long) {
        var id = 0L
        var lat = 0L
        var lon = 0L
        val tagCount = entity { t ->
            when (t) {
                0x08 -> id = wire.zigzag()
                0x40 -> lat = wire.zigzag()
                0x48 -> lon = wire.zigzag()
                else -> wire.skip(t)
            }
        }
        useTags(tagCount)
        visitor.node(id, degrees(lat, granularity, latOffset), degrees(lon, granularity, lonOffset), tags)
    }

    /** Four lists side by side: ids, latitudes, longitudes, and tags with a 0 after each node. */
    private fun denseNodes(visitor: OsmVisitor, granularity: Long, latOffset: Long, lonOffset: Long) = wire.message {
        val lists = IntArray(4) { -1 }
        while (true) when (val t = wire.tag()) {
            0 -> break
            0x0A -> { lists[0] = wire.pos; wire.skip(t) }
            0x42 -> { lists[1] = wire.pos; wire.skip(t) }
            0x4A -> { lists[2] = wire.pos; wire.skip(t) }
            0x52 -> { lists[3] = wire.pos; wire.skip(t) }
            else -> wire.skip(t)
        }
        if (lists[0] < 0) return@message
        if (lists[1] < 0 || lists[2] < 0) throw damaged()
        val (ids, lats, lons, tagged) = lists.map { at -> Wire(raw).apply { if (at >= 0) { open(raw, at, raw.size); limit() } } }
        var id = 0L
        var lat = 0L
        var lon = 0L
        while (ids.hasMore()) {
            id += ids.zigzag()
            lat += lats.zigzag()
            lon += lons.zigzag()
            tags.clear()
            while (tagged.hasMore()) {
                val key = tagged.varint().toInt()
                if (key == 0) break
                tags.set(key, tagged.varint().toInt())
            }
            visitor.node(id, degrees(lat, granularity, latOffset), degrees(lon, granularity, lonOffset), tags)
        }
    }

    private fun way(visitor: OsmVisitor) {
        var id = 0L
        var n = 0
        val tagCount = entity { t ->
            when (t) {
                0x08 -> id = wire.varint()
                0x42 -> {
                    var ref = 0L
                    wire.packed { ref += wire.zigzag(); addRef(n++, ref) }
                }
                else -> wire.skip(t)
            }
        }
        useTags(tagCount)
        visitor.way(id, refs, n, tags)
    }

    private fun relation(visitor: OsmVisitor) {
        var id = 0L
        var n = 0
        var types = 0
        var ways = 0
        val tagCount = entity { t ->
            when (t) {
                0x08 -> id = wire.varint()
                0x4A -> {
                    var ref = 0L
                    wire.packed { ref += wire.zigzag(); addRef(n++, ref) }
                }
                // Types follow the ids in the file; only ways are kept.
                0x52 -> wire.packed {
                    val type = wire.varint()
                    if (types >= n) throw damaged()
                    if (type == 1L) refs[ways++] = refs[types]
                    types++
                }
                else -> wire.skip(t)
            }
        }
        if (types != n) throw damaged()
        useTags(tagCount)
        visitor.relation(id, refs, ways, tags)
    }

    /** Reads a node, way or relation: the tags here, other fields by the caller. Returns the number of tags. */
    private inline fun entity(field: (Int) -> Unit): Int {
        var keys = 0
        var values = 0
        wire.message {
            while (true) when (val t = wire.tag()) {
                0 -> break
                0x12 -> wire.packed { growTags(keys); keyList[keys++] = wire.varint().toInt() }
                0x1A -> wire.packed { growTags(values); valueList[values++] = wire.varint().toInt() }
                else -> field(t)
            }
        }
        if (keys != values) throw damaged()
        return keys
    }

    private fun useTags(count: Int) {
        tags.clear()
        for (i in 0 until count) tags.set(keyList[i], valueList[i])
    }

    private fun growTags(needed: Int) {
        if (needed < keyList.size && needed < valueList.size) return
        keyList = keyList.copyOf(needed * 2)
        valueList = valueList.copyOf(needed * 2)
    }

    private fun addRef(i: Int, ref: Long) {
        if (i == refs.size) refs = refs.copyOf(i * 2)
        refs[i] = ref
    }

    private companion object {
        const val MAX_HEADER = 64 * 1024
        const val MAX_BLOB = 32L * 1024 * 1024
    }
}
