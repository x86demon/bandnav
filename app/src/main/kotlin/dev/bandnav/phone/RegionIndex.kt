package dev.bandnav.phone

import dev.bandnav.core.GpxPoint
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.cos

val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** A region of Geofabrik. Its name is in English, local has the name used in the country. */
class Region(val id: String, val name: String, val local: String?, val parent: String?, val url: String, private val rings: List<DoubleArray>) {
    private val west = rings.minOf { r -> r.filterIndexed { i, _ -> i % 2 == 0 }.min() }
    private val east = rings.maxOf { r -> r.filterIndexed { i, _ -> i % 2 == 0 }.max() }
    private val south = rings.minOf { r -> r.filterIndexed { i, _ -> i % 2 == 1 }.min() }
    private val north = rings.maxOf { r -> r.filterIndexed { i, _ -> i % 2 == 1 }.max() }

    /** Only to compare regions with each other. */
    val area: Double = rings.sumOf { r ->
        var sum = 0.0
        for (i in 0 until r.size - 3 step 2) sum += r[i] * r[i + 3] - r[i + 2] * r[i + 1]
        abs(sum) * cos(Math.toRadians(r[1]))
    }

    /** Inside an odd number of rings, so that holes are left out. */
    fun contains(lat: Double, lon: Double): Boolean {
        if (lat !in south..north || lon !in west..east) return false
        var inside = false
        for (r in rings) {
            var j = r.size - 2
            for (i in r.indices step 2) {
                val a = r[i + 1]
                val b = r[j + 1]
                if ((a > lat) != (b > lat) && lon < (r[j] - r[i]) * (lat - a) / (b - a) + r[i]) inside = !inside
                j = i
            }
        }
        return inside
    }
}

/** What a route needs: regions on the phone that cover a part of it, and those to download. */
class Coverage(val installed: List<Region>, val missing: List<Region>, val unknown: Boolean)

/** The list of regions with their borders. All comparing happens on the phone. */
class RegionIndex(val regions: List<Region>) {
    private val byId = regions.associateBy { it.id }

    operator fun get(id: String): Region? = byId[id]

    /** Where a region is, such as "Europe, Poland". */
    fun place(region: Region): String = generateSequence(region.parent?.let(byId::get)) { it.parent?.let(byId::get) }.map { it.name }.toList().reversed().joinToString(", ")

    /** The smallest region around a place. */
    fun at(lat: Double, lon: Double): Region? = regions.filter { it.contains(lat, lon) }.minByOrNull { it.area }

    fun cover(route: List<GpxPoint>, installed: Set<String>): Coverage {
        val step = maxOf(1, route.size / 2000)
        val points = route.filterIndexed { i, _ -> i % step == 0 || i == route.lastIndex }
        val have = prune(points, regions.filter { r -> r.id in installed && points.any { r.contains(it.lat, it.lon) } })
        val open = points.filter { p -> have.none { it.contains(p.lat, p.lon) } }
        val smallest = open.map { p -> at(p.lat, p.lon) }
        return Coverage(have, prune(open, smallest.filterNotNull().distinct()), null in smallest)
    }

    /** Borders overlap a little: leaves out regions whose part of the route is covered by the others, the least useful first. */
    private fun prune(points: List<GpxPoint>, regions: List<Region>): List<Region> {
        val left = regions.sortedBy { r -> points.count { r.contains(it.lat, it.lon) } }.toMutableList()
        for (r in left.toList()) {
            val others = left - r
            if (points.none { p -> r.contains(p.lat, p.lon) && others.none { it.contains(p.lat, p.lon) } }) left -= r
        }
        return left.reversed()
    }

    companion object {
        @Serializable private class Properties(val id: String, val name: String, val parent: String? = null, val urls: Map<String, String> = emptyMap())
        @Serializable private class Geometry(val coordinates: List<List<List<DoubleArray>>>)
        @Serializable private class Feature(val properties: Properties, val geometry: Geometry?)
        @Serializable private class File(val features: List<Feature>)

        fun parse(text: String): RegionIndex = RegionIndex(json.decodeFromString<File>(text).features.mapNotNull { f ->
            val url = f.properties.urls["pbf"] ?: return@mapNotNull null
            val rings = f.geometry?.coordinates?.flatten()?.filter { it.size > 2 }.orEmpty()
            if (rings.isEmpty()) return@mapNotNull null
            // Such as "Nord-Norge<br />(Northern Norway)".
            val names = f.properties.name.split(Regex("<br */?>")).map { it.replace(Regex("<[^>]*>"), "").trim() }
            val english = names.getOrNull(1)?.removeSurrounding("(", ")")
            Region(
                f.properties.id, english ?: names[0], names[0].takeIf { english != null }, f.properties.parent, url,
                rings.map { ring -> DoubleArray(ring.size * 2) { ring[it / 2][it % 2] } },
            )
        })
    }
}
