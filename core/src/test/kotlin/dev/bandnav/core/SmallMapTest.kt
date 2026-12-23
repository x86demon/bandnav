package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.DeflaterOutputStream

/** Hand-made maps: the parts of the format that the real extract does not use, and damaged files. */
class SmallMapTest {
    @get:Rule val dir = TemporaryFolder()

    private class Message : ByteArrayOutputStream() {
        fun number(field: Int, v: Long) = apply { varint(field * 8L); varint(v) }
        fun bytes(field: Int, v: ByteArray) = apply { varint(field * 8L + 2); varint(v.size.toLong()); write(v) }
        fun text(field: Int, v: String) = bytes(field, v.toByteArray())
        fun message(field: Int, body: Message.() -> Unit) = bytes(field, Message().apply(body).toByteArray())
        fun list(field: Int, v: List<Long>, one: OutputStream.(Long) -> Unit) = bytes(field, ByteArrayOutputStream().apply { v.forEach { one(it) } }.toByteArray())
        fun deltas(field: Int, v: List<Long>) = list(field, v.mapIndexed { i, x -> x - (v.getOrNull(i - 1) ?: 0) }) { zigzag(it) }
    }

    private class Thing(val id: Long, vararg val tags: Pair<String, String>, val refs: List<Long> = emptyList(), val lat: Double = 0.0, val lon: Double = 0.0)

    private fun nodes(vararg at: Pair<Double, Double>) = at.mapIndexed { i, (lat, lon) -> Thing(i + 1L, lat = lat, lon = lon) }

    private fun file(vararg blocks: ByteArray, feature: String = "DenseNodes", zip: Boolean = true): File {
        val out = ByteArrayOutputStream()
        fun blob(type: String, data: ByteArray) {
            val blob = Message()
            if (zip) blob.number(2, data.size.toLong()).bytes(3, ByteArrayOutputStream().also { o -> DeflaterOutputStream(o).use { it.write(data) } }.toByteArray()) else blob.bytes(1, data)
            val header = Message().text(1, type).number(3, blob.size().toLong()).toByteArray()
            DataOutputStream(out).writeInt(header.size)
            out.write(header)
            out.write(blob.toByteArray())
        }
        blob("OSMHeader", Message().text(4, "OsmSchema-V0.6").text(4, feature).toByteArray())
        blocks.forEach { blob("OSMData", it) }
        return dir.newFile().apply { writeBytes(out.toByteArray()) }
    }

    /** field: 1 plain nodes, 2 dense nodes, 3 ways, 4 relations of ways. */
    private fun block(field: Int, things: List<Thing>, granularity: Long = 100, offset: Long = 0): ByteArray {
        val texts = listOf("") + things.flatMap { t -> t.tags.flatMap { it.toList() } }.distinct()
        fun raw(v: Double) = Math.round((v * 1e9 - offset) / granularity)
        fun Message.tags(t: Thing) {
            list(2, t.tags.map { texts.indexOf(it.first).toLong() }) { varint(it) }
            list(3, t.tags.map { texts.indexOf(it.second).toLong() }) { varint(it) }
        }
        fun zig(v: Long) = (v shl 1) xor (v shr 63)
        val group: Message.() -> Unit = {
            if (field == 2) message(2) {
                deltas(1, things.map { it.id })
                deltas(8, things.map { raw(it.lat) })
                deltas(9, things.map { raw(it.lon) })
                list(10, things.flatMap { t -> t.tags.flatMap { listOf(texts.indexOf(it.first).toLong(), texts.indexOf(it.second).toLong()) } + 0L }) { varint(it) }
            } else for (t in things) message(field) {
                number(1, if (field == 1) zig(t.id) else t.id)
                tags(t)
                when (field) {
                    1 -> number(8, zig(raw(t.lat))).number(9, zig(raw(t.lon)))
                    3 -> deltas(8, t.refs)
                    4 -> { list(8, t.refs) { varint(0) }; deltas(9, t.refs); list(10, t.refs) { varint(1) } }
                }
            }
        }
        // The scale stands behind the group, as in real files.
        return Message().apply { message(2, group); message(1) { texts.forEach { text(1, it) } }; number(17, granularity); number(19, offset); number(20, offset) }.toByteArray()
    }

    private fun near(pbf: File, box: Box = Box(49.99, 50.03, 14.99, 15.03)): Near {
        val out = File(dir.root, "out-${System.nanoTime()}")
        RegionShrinker().shrink(pbf, out, {}, { false })
        return RegionFile(out).use { it.near(box) }
    }

    private val square = arrayOf(50.0 to 15.0, 50.0 to 15.02, 50.02 to 15.02, 50.02 to 15.0)

    @Test fun plainNodesAndUnpackedBlobs() {
        val path = Thing(7, "highway" to "path", refs = listOf(1, 2, 99)) // node 99 is outside the region
        val peak = Thing(50, "natural" to "peak", "name" to "Śnieżka", "ele" to "1603", lat = 50.01, lon = 15.01)
        for ((field, zip) in listOf(1 to false, 2 to true)) {
            val n = near(file(block(field, nodes(*square) + peak, granularity = 1000, offset = 5_000_000), block(3, listOf(path)), zip = zip))
            assertEquals(listOf(50.0, 50.0), n.ways.single().line.lat.asList())
            assertEquals(listOf(15.0, 15.02), n.ways.single().line.lon.asList())
            assertEquals(Poi(50, "peak", "Śnieżka", "1603", 50.01, 15.01), n.pois.single())
        }
    }

    @Test fun coloursComeFromAllRelations() {
        val ways = block(3, listOf(Thing(7, "highway" to "path", refs = listOf(1, 2)), Thing(8, "route" to "ferry", refs = listOf(2, 3))))
        fun hiking(id: Long, vararg tags: Pair<String, String>) = Thing(id, "type" to "route", "route" to "hiking", *tags, refs = listOf(7, 8))
        val n = near(file(block(2, nodes(*square)), ways, block(4, listOf(
            hiking(1, "osmc:symbol" to "yellow:white:yellow_bar"), hiking(2, "colour" to "RED"), hiking(3, "colour" to "#123456"),
            Thing(4, "type" to "route", "route" to "bicycle", "colour" to "green", refs = listOf(7)),
        ))))
        assertEquals(listOf("path", null), n.ways.map { it.highway })
        assertEquals(setOf(Trail.RED, Trail.YELLOW), n.ways[0].trails)
        assertEquals(listOf(0L, 2L), n.ways[0].nodes.asList()) // only node 2 is on both
    }

    @Test fun forestsFromWaysAndRelations() {
        val inner = arrayOf(50.005 to 15.005, 50.005 to 15.01, 50.01 to 15.01)
        val ways = block(3, listOf(
            Thing(10, refs = listOf(1, 2, 3)), Thing(11, refs = listOf(1, 4, 3)), // two halves, the second one backwards
            Thing(12, refs = listOf(5, 6, 7, 5)), Thing(13, "natural" to "wood", refs = listOf(5, 6, 7, 5)), Thing(14, refs = listOf(3, 4)),
        ))
        val n = near(file(block(2, nodes(*square, *inner)), ways, block(4, listOf(
            Thing(1, "type" to "multipolygon", "landuse" to "forest", refs = listOf(10, 11, 12)),
            Thing(2, "type" to "multipolygon", "landuse" to "forest", refs = listOf(14)), // open: a part is missing
        ))), Box(50.012, 50.013, 15.012, 15.013)) // inside, far from every border
        assertEquals(listOf(1L), n.forests.map { it.id })
        assertEquals(listOf(4, 5), n.forests[0].rings.map { it.size }.sorted())
    }

    /** A block with a courtyard over the edge of a cell, a house, a shed, and one whose tag says that it is none. */
    @Test fun buildings() {
        fun box(lat: Double, lon: Double, size: Double) = listOf(lat to lon, lat to lon + size * 1.55, lat + size to lon + size * 1.55, lat + size to lon)
        val corners = box(50.0199, 15.0, 0.0008) + box(50.0201, 15.0004, 0.0004) + box(50.001, 15.001, 0.00018) + box(50.003, 15.003, 0.00005) + box(50.005, 15.005, 0.0003)
        fun ring(first: Long) = listOf(first, first + 1, first + 2, first + 3, first)
        val out = File(dir.root, "buildings")
        val pbf = file(block(2, nodes(*corners.toTypedArray())), block(3, listOf(
            Thing(1, refs = listOf(1, 2, 3)), Thing(2, refs = listOf(3, 4, 1)), Thing(3, refs = ring(5)),
            Thing(4, "building" to "yes", refs = ring(9)), Thing(5, "building" to "shed", refs = ring(13)), Thing(6, "building" to "no", refs = ring(17)),
        )), block(4, listOf(Thing(1, "type" to "multipolygon", "building" to "apartments", refs = listOf(1, 2, 3)))))
        assertEquals(2, RegionShrinker().shrink(pbf, out, {}, { false }).buildings)
        RegionFile(out).use { region ->
            assertEquals(2, region.info.buildings)
            val all = region.near(Box(49.99, 50.03, 14.99, 15.03)).buildings
            assertEquals(listOf(listOf(4), listOf(4, 4)), all.map { b -> b.rings.map { it.size }.sorted() }.sortedBy { it.size })
            for (b in all) for (r in b.rings) for (i in 0 until r.size)
                assertTrue(corners.any { kotlin.math.abs(it.first - r.lat[i]) < 3e-6 && kotlin.math.abs(it.second - r.lon[i]) < 3e-6 })
            // Only the part of the block in the next cell is in this box.
            assertEquals(1, region.near(Box(50.0205, 50.0206, 15.0001, 15.0002)).buildings.size)
            val twice = region.near(Box(49.99, 50.03, 14.99, 15.03))
            assertEquals(2, Near.join(listOf(twice, twice)).buildings.size)
        }
    }

    /** Regions made by the first version of the app go on working. */
    @Test fun regionWithoutBuildings() {
        val out = File(dir.root, "old")
        RegionShrinker().shrink(file(block(2, nodes(*square)), block(3, listOf(Thing(7, "highway" to "path", refs = listOf(1, 2))))), out, {}, { false })
        // Older files had no place for the name in a way: kind, id, highway and trails come before it.
        val now = out.readBytes()
        val at = 48 + (0 until now.size - 48).first { now[48 + it].toInt() == 1 && now[49 + it].toInt() == 14 }
        val old = now.copyOfRange(0, at + 4) + now.copyOfRange(at + 5, now.size)
        val b = java.nio.ByteBuffer.wrap(old).putInt(4, 1).putLong(8, old.size.toLong())
        val directory = b.getInt(20) - 1
        b.putInt(16, b.getInt(16) - 1).putInt(20, directory)
        repeat(b.getInt(24)) { b.putInt(directory + 8 * it + 4, b.getInt(directory + 8 * it + 4) - 1) }
        out.writeBytes(old)
        RegionFile(out).use {
            assertNull(it.info.buildings)
            assertNull(it.info.streets)
            assertEquals(1, it.near(Box(49.99, 50.03, 14.99, 15.03)).ways.size)
        }
    }

    @Test fun regionsJoinAtTheBorder() {
        val nodes = block(2, nodes(*square))
        val across = Thing(7, "highway" to "path", refs = listOf(1, 2, 3))
        val a = near(file(nodes, block(3, listOf(across))))
        val b = near(file(nodes, block(3, listOf(across, Thing(8, "highway" to "path", refs = listOf(2, 4))))))
        val both = Near.join(listOf(a, b))
        assertEquals(listOf(7L, 8L), both.ways.map { it.id })
        assertEquals(listOf(0L, 2L, 0L), both.ways[0].nodes.asList())
    }

    @Test fun refusesDamagedAndForeignFiles() {
        val good = file(block(2, nodes(*square)), block(3, listOf(Thing(7, "highway" to "path", refs = listOf(1, 2)))))
        fun refused(content: ByteArray, message: String) {
            val f = dir.newFile().apply { writeBytes(content) }
            val e = assertThrows(RegionException::class.java) { near(f) }
            assertTrue(e.message, message in e.message!!)
        }
        val bytes = good.readBytes()
        refused(ByteArray(0), "damaged")
        refused("<html>not a map</html>".toByteArray(), "not an OpenStreetMap")
        // Only a cut between two blocks goes unnoticed; the download is checked by its checksum.
        for (cut in 1..40) refused(bytes.copyOf(bytes.size - cut), "")
        refused(file(block(2, nodes(*square)), feature = "HistoricalInformation").readBytes(), "newer version")
        // Any changed byte gives a result or a clear exception, never another error.
        val plain = file(block(2, nodes(*square)), block(3, listOf(Thing(7, "highway" to "path", refs = listOf(1, 2)))), zip = false).readBytes()
        for (i in plain.indices) for (v in listOf(0, 0x7F, -1)) {
            val f = File(dir.root, "changed").apply { writeBytes(plain.copyOf().also { it[i] = v.toByte() }) }
            try { near(f) } catch (_: RegionException) {}
        }
        assertEquals(emptyList<String>(), dir.root.list()!!.filter { it.endsWith(".part") })
    }

    @Test fun refusesDamagedRegions() {
        val out = File(dir.root, "region")
        val ways = listOf(Thing(7, "highway" to "path", refs = listOf(1, 2)), Thing(8, "building" to "yes", refs = listOf(1, 2, 3, 4, 1)))
        RegionShrinker().shrink(file(block(2, nodes(*square)), block(3, ways)), out, {}, { false })
        val good = out.readBytes()
        val changed = File(dir.root, "changed")
        for (i in good.indices) for (v in listOf(0, 0x7F, -1)) {
            changed.writeBytes(good.copyOf().also { it[i] = v.toByte() })
            try { RegionFile(changed).use { it.near(Box(49.99, 50.03, 14.99, 15.03)) } } catch (_: RegionException) {}
        }
        changed.writeBytes(good.copyOf(good.size - 1))
        assertThrows(RegionException::class.java) { RegionFile(changed) }
    }
}
