package dev.bandnav.core

/** A part of the route on one trail; distances in metres from the start. */
public data class Section(val trail: Trail, val from: Int, val to: Int)

/** action: 2 left, 3 right, 4 and 5 slightly left and right, 8 and 9 back to the left and right. */
public data class Turn(val at: Int, val action: Int)

/** kind: hut, peak, saddle, viewpoint, waterfall, spring or shelter. */
public data class RoutePoint(val at: Int, val kind: String, val name: String?, val ele: String?)

/** Height at a place, and the climb and descent up to it. */
public data class Height(val at: Int, val metres: Double, val up: Int, val down: Int)

/** From this distance on the turned map has this side of the world up: 0, 90, 180 or 270 degrees. */
public data class Turning(val from: Int, val up: Int)

/** Which maps a watchface holds: the one that follows the route, the one with north up, or both. */
public enum class MapChoice { BOTH, ROUTE, NORTH }

/** The maps of one choice, as trailmap.lua gives them. turned lists the tiles of each side but north. */
public class Maps(public val north: Boolean, public val tiles: List<Int>, public val plan: List<Turning>, public val turned: Map<Int, List<Int>>) {
    /** Tiles as files: one for each side a tile is shown from. */
    public val pictures: Int get() = tiles.size + turned.values.sumOf { it.size }
}

/** The map picture is cut into square tiles; have lists the numbers (row * cols + column) the map with north up can show. */
public class TileGrid(
    public val left: Double, public val top: Double, public val cols: Int, public val rows: Int, public val have: List<Int>,
    /** Metres in a pixel. */
    public val mpp: Double = MPP,
) {
    public companion object {
        public const val MPP: Double = 1.1 // the closest map
        /** A long route gets the first of these with which the band can open its watchface. */
        public val ZOOMS: List<Double> = listOf(MPP, 1.2, 1.3, 1.4, 1.5, 1.6, 1.8, 2.0)
        public const val TILE: Int = 180
    }
}

/** The picture of the whole route: its left top corner in metres, metres in a pixel, and its size in pixels. */
public data class Overview(val left: Double, val top: Double, val mpp: Double, val w: Int = W, val h: Int = H) {
    public companion object {
        public const val W: Int = 336
        public const val H: Int = 372
    }
}

public class RouteModel internal constructor(
    public val name: String,
    public val ground: Ground,
    public val path: RoutePath,
    /** Indexes of the points that are enough to follow the route. */
    public val kept: IntArray,
    public val sections: List<Section>,
    public val turns: List<Turn>,
    public val points: List<RoutePoint>,
    /** Empty on a flat route and when the GPX has no usable heights. */
    public val heights: List<Height>,
    /** Metres between the lowest and the highest place, when that is too little for a climb view. */
    public val flat: Int?,
    public val tiles: TileGrid,
    public val overview: Overview,
    /** Where the map that follows the route turns. */
    public val plan: List<Turning>,
    /** The tiles each side of that map needs, by the number they have with north up. */
    public val turned: Map<Int, List<Int>>,
    /** Without gaps from start to finish, or empty when no part of the route is on a street with a name. */
    public val streets: List<Street> = emptyList(),
    /** Its screen decides how much map is needed around the route. */
    public val device: Device = Device.BAND_9_PRO,
) {
    /** The content of streets.lua, or null. */
    public fun streetsLua(): String? = StreetFinder.toLua(streets)

    public fun maps(choice: MapChoice = MapChoice.BOTH): Maps {
        val turns = if (choice == MapChoice.NORTH) emptyMap() else turned
        val have = if (choice == MapChoice.ROUTE) emptyList() else tiles.have
        return Maps(
            choice != MapChoice.ROUTE, (have + turns[0].orEmpty()).distinct().sorted(),
            if (choice == MapChoice.NORTH) emptyList() else plan, turns.filterKeys { it != 0 },
        )
    }

    public val metres: Int = roundEven(path.total)
    public val climb: Int? = heights.lastOrNull()?.up
    public val descent: Int? = heights.lastOrNull()?.down

    /** Walking time as the watchface plans it: kmh on the flat plus an hour for each 600 m of climb. */
    public fun plannedSeconds(kmh: Double = KMH): Int = (metres / kmh * 3.6 + (climb ?: 0) * 6 + 0.5).toInt()

    /** Metres on each trail colour, in the order in which the colours first appear. */
    public val metresByTrail: Map<Trail, Int> =
        sections.groupingBy { it.trail }.fold(0) { sum, s -> sum + minOf(s.to, metres) - s.from }

    public companion object {
        public const val KMH: Double = 4.0
    }
}
