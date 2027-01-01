package dev.bandnav.core

import dev.bandnav.core.OsmVisitor.Kind
import java.io.File
import java.io.IOException
import kotlin.math.abs

/** buildings and streets (the number of their names) are null for a region made before BandNav kept them, and shops is false. */
public data class RegionInfo(val bytes: Long, val ways: Int, val streams: Int, val points: Int, val forests: Int, val buildings: Int?, val streets: Int? = null, val shops: Boolean = true)

/**
 * Makes a small region file out of an OpenStreetMap extract: paths, roads, marked trails, streams, forests, buildings and points for hikers.
 * The extract is read four times instead of being held in memory: relations, ways, their nodes, and the ways again with positions.
 */
public class RegionShrinker {
    /** Throws RegionException for a bad file and CancellationException when cancelled says so. out appears only when it is complete. */
    public fun shrink(pbf: File, out: File, progress: (Float) -> Unit, cancelled: () -> Boolean): RegionInfo {
        val part = File(out.path + ".part")
        try {
            val info = PbfFile(pbf, cancelled).use { map -> Scratch(out).use { scratch -> RegionWriter(part, scratch).use { copy(map, it, scratch, progress) } } }
            if (!part.renameTo(out)) throw IOException("cannot rename to ${out.name}")
            return info
        } finally {
            part.delete()
        }
    }

    private fun copy(map: PbfFile, out: RegionWriter, scratch: Scratch, progress: (Float) -> Unit): RegionInfo {
        // The first scan reads everything, because only then it is known what is in which block.
        val relations = Relations()
        map.scan(relations) { progress((it * FIRST).toFloat()) }
        val ways = map.bytes(Kind.WAY).toDouble()
        val nodes = map.bytes(Kind.NODE).toDouble()
        val all = 2 * ways + nodes
        fun part(from: Double, size: Double): (Float) -> Unit = { progress((FIRST + (1 - FIRST) * (from + size * it) / all).toFloat()) }

        val needed = NodeIds(scratch)
        map.scan(NeededNodes(relations, needed), part(0.0, ways))
        val table = needed.toTable()
        map.scan(Nodes(table, out), part(ways, nodes))
        val writer = Ways(relations, table, out, scratch)
        map.scan(writer, part(ways + nodes, ways))
        writer.writeAreas()
        return out.finish()
    }

    /** Colours of the trails on each way, and the ways that make up forests and buildings with several borders. */
    private class Relations : OsmVisitor(Kind.RELATION) {
        val trails = HashMap<Long, Int>()
        val forests = ArrayList<Pair<Long, LongArray>>()
        val buildings = ArrayList<LongArray>()
        val members = HashSet<Long>()

        override fun relation(id: Long, wayMembers: LongArray, count: Int, tags: Tags) {
            val type = tags[Key.TYPE]
            if (type == "route" && tags[Key.ROUTE].let { it == "hiking" || it == "foot" }) {
                val trail = Trail.of(tags[Key.SYMBOL], tags[Key.COLOUR])
                val bit = if (trail == null) 0 else 1 shl trail.ordinal
                for (i in 0 until count) trails.merge(wayMembers[i], bit, Int::or)
            } else if (type == "multipolygon" && (isForest(tags) || isBuilding(tags))) {
                val ways = wayMembers.copyOf(count)
                if (isForest(tags)) forests += id to ways else buildings += ways
                members += ways.asList()
            }
        }
    }

    private class NeededNodes(private val relations: Relations, private val ids: NodeIds) : OsmVisitor(Kind.WAY) {
        override fun way(id: Long, refs: LongArray, count: Int, tags: Tags) {
            if (role(tags, id in relations.trails) != Role.NONE || id in relations.members || (isClosed(refs, count) && (isForest(tags) || isBuilding(tags))))
                for (i in 0 until count) ids.add(refs[i])
        }
    }

    private class Nodes(private val table: NodeTable, private val out: RegionWriter) : OsmVisitor(Kind.NODE) {
        override fun node(id: Long, lat: Int, lon: Int, tags: Tags) {
            table.put(id, lat, lon)
            (poiKind(tags) ?: landmark(tags)?.takeIf { it !in SIZES } ?: business(tags))?.let { out.poi(id, it, lat, lon, tags) }
        }
    }

    private class Ways(private val relations: Relations, private val table: NodeTable, private val out: RegionWriter, scratch: Scratch) : OsmVisitor(Kind.WAY) {
        private val outlines = HashMap<Long, Long>() // where in the file: the number of nodes, then the nodes
        private val outlineFile = scratch.file()
        private val outlineOut = Appender(outlineFile)

        override fun way(id: Long, refs: LongArray, count: Int, tags: Tags) {
            val role = role(tags, id in relations.trails)
            val member = id in relations.members
            val closed = isClosed(refs, count)
            val forest = closed && isForest(tags)
            val building = closed && isBuilding(tags)
            if (role == Role.NONE && !member && !forest && !building) return
            val line = IntArray(count)
            var n = 0
            for (i in 0 until count) table.find(refs[i]).let { if (it >= 0) line[n++] = it }
            if (n == 0) return
            val nodes = line.copyOf(n)
            when (role) {
                Role.POI -> (poiKind(tags) ?: landmark(tags) ?: business(tags)!!).let { kind -> if (kind !in SIZES || closed && area(ground(nodes)) >= SIZES.getValue(kind)) {
                    val lat = nodes.sumOf { table.lat(it) / 1e7 } / n
                    val lon = nodes.sumOf { table.lon(it) / 1e7 } / n
                    out.poi(-id, kind, Math.rint(lat * 1e7).toInt(), Math.rint(lon * 1e7).toInt(), tags)
                } }
                Role.WAY -> out.way(id, tags[Key.HIGHWAY], street(tags), relations.trails[id] ?: 0, nodes, table)
                Role.WATER -> out.water(id, nodes, table)
                Role.NONE -> {}
            }
            if (forest) writeForest(-id, listOf(nodes))
            if (building) writeBuilding(listOf(nodes))
            if (member) {
                outlines[id] = outlineOut.at
                outlineOut.int(n)
                for (node in nodes) outlineOut.int(node)
            }
        }

        /** Borders of forests are only drawn, so 3 m, two pixels, are close enough. It saves a tenth of the file. */
        private fun writeForest(id: Long, rings: List<IntArray>) {
            val small = rings.map { simple(it, ground(it), 3.0) }.filter { it.size >= 4 }
            if (small.isNotEmpty()) out.forest(id, small, table)
        }

        /** A shed is smaller than the dot of a path on the band. Courtyards follow the same limit. */
        private fun writeBuilding(rings: List<IntArray>) {
            val large = rings.filter { it.size >= 4 && it.first() == it.last() && area(ground(it)) >= SMALLEST }
            val small = large.map { simple(it, ground(it), 1.5) }.filter { it.size >= 4 }.map { it.copyOf(it.size - 1) }
            if (small.isNotEmpty()) out.building(small, table)
        }

        private fun simple(ring: IntArray, points: List<Pos>, metres: Double) = simplify(points, metres).map { ring[it] }.toIntArray()

        private fun ground(ring: IntArray): List<Pos> {
            val ground = Ground(table.lat(ring[0]) / 1e7, table.lon(ring[0]) / 1e7)
            return ring.map { ground.pos(table.lat(it) / 1e7, table.lon(it) / 1e7) }
        }

        private fun area(ring: List<Pos>) = abs(ring.zipWithNext { a, b -> a.x * b.y - b.x * a.y }.sum()) / 2

        fun writeAreas() {
            outlineOut.flush()
            val lines = outlineFile.mapped()
            fun line(at: Long) = IntArray(lines.getInt(at.toInt())) { lines.getInt(at.toInt() + 4 * (it + 1)) }
            fun rings(members: LongArray) = Rings.join(members.asList().mapNotNull { way -> outlines[way]?.let(::line) })
            for ((id, members) in relations.forests) writeForest(id, rings(members))
            for (members in relations.buildings) writeBuilding(rings(members))
        }
    }

    private enum class Role { NONE, POI, WAY, WATER }

    private companion object {
        const val FIRST = 0.35 // share of the first scan in the whole time
        const val SMALLEST = 100.0 // m2 of a building

        fun role(tags: Tags, trail: Boolean): Role = when {
            poiKind(tags) != null -> Role.POI
            trail || tags[Key.HIGHWAY] != null -> Role.WAY
            tags[Key.WATERWAY].let { it == "river" || it == "stream" } -> Role.WATER
            landmark(tags) != null || business(tags) != null -> Role.POI
            else -> Role.NONE
        }

        fun poiKind(tags: Tags): String? =
            tags[Key.NATURAL]?.takeIf { it == "peak" || it == "saddle" || it == "spring" }
                ?: tags[Key.TOURISM]?.takeIf { it == "alpine_hut" || it == "wilderness_hut" || it == "viewpoint" }
                ?: tags[Key.AMENITY]?.takeIf { it == "shelter" && tags[Key.SHELTER] != "public_transport" } // not the bus stops
                ?: tags[Key.WATERWAY]?.takeIf { it == "waterfall" }

        /** Named places that are easy to see from the street. A chapel or a small green tells nothing, so these two need a size. */
        fun landmark(tags: Tags): String? = when {
            tags[Key.NAME].isNullOrBlank() -> null
            tags[Key.RAILWAY] == "station" -> "station"
            tags[Key.HISTORIC] == "castle" -> "castle"
            tags[Key.TOURISM] == "museum" -> "museum"
            tags[Key.AMENITY] == "place_of_worship" -> "church"
            tags[Key.LEISURE] == "park" -> "park"
            tags[Key.HISTORIC] == "monument" -> "monument"
            else -> null
        }

        /** Shops and places to eat that have a name. */
        fun business(tags: Tags): String? {
            val name = tags[Key.NAME]?.ifBlank { null } ?: tags[Key.BRAND]?.ifBlank { null } ?: return null
            when (tags[Key.AMENITY]) {
                "restaurant", "fast_food", "cafe", "food_court" -> return when {
                    "milk_bar" in tags[Key.CUISINE].orEmpty() || "bar mleczny" in name.lowercase() -> "milk_bar"
                    tags[Key.AMENITY] == "food_court" -> "fast_food"
                    else -> tags[Key.AMENITY]
                }
                "marketplace" -> return "market"
            }
            return when (val shop = tags[Key.SHOP]) {
                null, in NO_SHOPS -> null
                "mall", "department_store" -> "mall"
                "supermarket", "convenience" -> shop
                "bakery", "pastry" -> "bakery"
                else -> "shop"
            }
        }

        /** Empty rooms, and services rather than things to buy. */
        val NO_SHOPS = setOf(
            "no", "vacant", "hairdresser", "beauty", "massage", "tattoo", "car_repair", "car", "car_parts", "tyres", "motorcycle", "travel_agency", "ticket", "pawnbroker", "money_lender",
            "funeral_directors", "laundry", "dry_cleaning", "tailor", "copyshop", "lottery", "bookmaker", "storage_rental", "estate_agent",
        )

        val SIZES = mapOf("church" to 400.0, "park" to 10_000.0) // m2

        /** Paths and tracks keep no names: in the hills the next place on the way matters more. */
        val STREETS = listOf("primary", "secondary", "tertiary", "trunk").flatMap { listOf(it, it + "_link") }.toSet() +
            setOf("residential", "living_street", "pedestrian", "unclassified", "service", "road", "footway", "cycleway")

        fun street(tags: Tags): String? = tags[Key.NAME]?.trim()?.takeIf { it.isNotEmpty() && tags[Key.HIGHWAY] in STREETS }

        fun isForest(tags: Tags) = tags[Key.LANDUSE] == "forest" || tags[Key.NATURAL] == "wood"
        fun isBuilding(tags: Tags) = tags[Key.BUILDING].let { it != null && it != "no" }
        fun isClosed(refs: LongArray, count: Int) = count >= 4 && refs[0] == refs[count - 1]
    }
}

/** Joins the ways of a border into closed rings. What stays open at the edge of the region is left out. */
internal object Rings {
    fun join(lines: List<IntArray>): List<IntArray> {
        val rings = ArrayList<IntArray>()
        val byEnd = HashMap<Int, MutableList<IntArray>>()
        for (l in lines) {
            if (l.size < 2) continue
            if (l.first() == l.last()) { if (l.size >= 4) rings += l; continue }
            byEnd.getOrPut(l.first()) { ArrayList() } += l
            byEnd.getOrPut(l.last()) { ArrayList() } += l
        }
        val used = HashSet<IntArray>() // arrays compare by identity
        for (first in lines) {
            if (first.size < 2 || first.first() == first.last() || !used.add(first)) continue
            val ring = first.toMutableList()
            while (ring.first() != ring.last()) {
                val next = byEnd[ring.last()]?.find { it !in used } ?: break
                used += next
                val forward = next.first() == ring.last()
                for (i in 1 until next.size) ring += if (forward) next[i] else next[next.lastIndex - i]
            }
            if (ring.first() == ring.last() && ring.size >= 4) rings += ring.toIntArray()
        }
        return rings
    }
}
