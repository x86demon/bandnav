package dev.bandnav.core

/** Colours of painted trail signs. The order decides when two trails share a path: the same route always gives the same colours. */
public enum class Trail {
    RED, BLUE, GREEN, YELLOW, BLACK, NONE;

    /** The name used by the watchface. */
    public val key: String = name.lowercase()

    public companion object {
        public val marked: List<Trail> = listOf(RED, BLUE, GREEN, YELLOW, BLACK)

        /** From the tags of a hiking relation: the painted stripe, then the way colour of the symbol, then the colour of the line on maps. */
        public fun of(osmcSymbol: String?, colour: String?): Trail? {
            val s = osmcSymbol.orEmpty().split(":")
            return sequenceOf(s.getOrNull(2), s[0], colour).firstNotNullOfOrNull { part ->
                val c = part?.substringBefore('_')?.lowercase()
                marked.find { it.key == c }
            }
        }
    }
}

public data class Box(val south: Double, val north: Double, val west: Double, val east: Double) {
    public fun contains(lat: Double, lon: Double): Boolean = lat in south..north && lon in west..east

    public companion object {
        private const val MARGIN = 0.008 // degrees, more than half a screen

        public fun around(points: List<GpxPoint>): Box = Box(
            points.minOf { it.lat } - MARGIN, points.maxOf { it.lat } + MARGIN,
            points.minOf { it.lon } - MARGIN * 1.6, points.maxOf { it.lon } + MARGIN * 1.6,
        )
    }
}

public class Coords(public val lat: DoubleArray, public val lon: DoubleArray) {
    public val size: Int get() = lat.size
}

/**
 * nodes has the numbers of the map for places where several ways can meet, and 0 for all others.
 * name is kept for streets only. highway is null for a marked trail on something that is not a road or path, such as a ferry.
 */
public class Way(public val id: Long, public val highway: String?, public val trails: Set<Trail>, public val nodes: LongArray, public val line: Coords, public val name: String? = null)

/** A stream or a river. */
public class Water(public val id: Long, public val line: Coords)

/**
 * kind: peak, saddle, spring, alpine_hut, wilderness_hut, viewpoint, shelter or waterfall; as landmarks station, castle, museum, church, park or monument;
 * as shops mall, supermarket, convenience, market or shop; to eat milk_bar, fast_food, bakery, cafe or restaurant. ele, cuisine, hours and takeaway are texts of the map.
 * The id of a place drawn as an outline is negative, because nodes and ways count separately.
 */
public data class Poi(val id: Long, val kind: String, val name: String?, val ele: String?, val lat: Double, val lon: Double, val brand: String? = null, val cuisine: String? = null, val hours: String? = null, val takeaway: String? = null)

/** Outer borders and holes together; a place is in the forest when it is inside an odd number of rings. */
public class Forest(public val id: Long, public val rings: List<Coords>)

/** Rings as for a forest, but without the first corner again at the end. */
public class Building(public val rings: List<Coords>) {
    /** The same building, read twice or from two regions. */
    internal val key: Any = rings[0].let { listOf(it.lat[0], it.lon[0], it.size, it.lat[it.size - 1], it.lon[it.size - 1]) }
}

/** What the map has around a route. Ways are whole, also outside the box. */
public class Near(
    public val ways: List<Way>,
    public val water: List<Water>,
    public val pois: List<Poi>,
    public val forests: List<Forest> = emptyList(),
    public val buildings: List<Building> = emptyList(),
) {
    public companion object {
        /** For a route across a border: things present in several regions count once. */
        public fun join(parts: List<Near>): Near = parts.singleOrNull() ?: Near(
            parts.flatMap { it.ways }.groupBy { it.id }.map { (_, same) -> same.reduce(::join) },
            parts.flatMap { it.water }.distinctBy { it.id },
            parts.flatMap { it.pois }.distinctBy { it.id },
            parts.flatMap { it.forests }.distinctBy { it.id },
            parts.flatMap { it.buildings }.distinctBy { it.key },
        )

        /** A region file knows only the junctions with its own ways. */
        private fun join(a: Way, b: Way) =
            if (a.nodes.size != b.nodes.size) a else Way(a.id, a.highway, a.trails + b.trails, LongArray(a.nodes.size) { maxOf(a.nodes[it], b.nodes[it]) }, a.line, a.name)
    }
}
