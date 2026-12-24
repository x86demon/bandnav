package dev.bandnav.core

/** Groups of places the user can have on the map; kinds are those of Poi, the more important first. */
public enum class Sight(internal vararg val kinds: String) {
    HUTS("alpine_hut", "wilderness_hut"), SHELTERS("shelter"), WATER("spring", "waterfall"), PEAKS("peak", "saddle"), VIEWS("viewpoint"),
    CHURCHES("church"), CASTLES("castle"), MUSEUMS("museum"), MONUMENTS("monument"),
    MALLS("mall"), SUPERMARKETS("supermarket"), MARKETS("market"), GROCERIES("convenience"), SHOPS("shop"),
    STATIONS("station"), PARKS("park");

    public companion object {
        /** What the map shows unless the user chooses. */
        public val usual: Set<Sight> = setOf(HUTS, SHELTERS, WATER, PEAKS, VIEWS, CHURCHES, CASTLES, MUSEUMS, STATIONS, PARKS)
    }
}

/** The places for the map of one route. favourites are names or brands, such as Lidl; picked are ids of places. Both come first and keep their names. */
public data class Wish(val sights: Set<Sight> = Sight.usual, val favourites: List<String> = emptyList(), val picked: Set<Long> = emptySet())

/**
 * A place shown on the map. at is where its symbol stands, in metres on the ground of the route. kind: a place in the hills, a landmark, a shop or something to eat.
 * Only a favourite or picked place has a name; it is then told by name when the route passes it.
 */
public data class Mark(val kind: Kind, val at: Pos, val name: String? = null, val place: Pos = at, val passes: List<Int> = emptyList(), val listed: Boolean = false) {
    /** The letter names the picture of the watchface; the first kinds win where there is room for one only. */
    public enum class Kind(public val letter: Char) {
        HUT('h'), ROOF('t'), WATER('w'), TOP('s'), VIEW('v'), STATION('r'), CASTLE('k'), MUSEUM('m'), CHURCH('c'), PARK('p'), MONUMENT('o'), SHOP('a'), FOOD('z')
    }
}

/**
 * Chooses the places near the route and moves their symbols beside its line and off each other. All distances are those of circles,
 * so the result is right on a map turned to any side, and the band has nothing to work out.
 */
public object Marks {
    public const val REACH: Int = 150 // metres from the route
    /** A favourite may be a street further. */
    public const val FAR: Int = 300
    private const val CLEAR = 33 // pixels from the middle of the line to that of a symbol
    private const val APART = 46 // pixels
    private const val SHIFT = 41 // pixels that a symbol may stand away from its place
    private const val SAME = 100 // metres: of several nameless shelters or springs in one place, one is enough
    private val KINDS = mapOf(
        "alpine_hut" to Mark.Kind.HUT, "wilderness_hut" to Mark.Kind.HUT, "shelter" to Mark.Kind.ROOF, "spring" to Mark.Kind.WATER,
        "waterfall" to Mark.Kind.WATER, "peak" to Mark.Kind.TOP, "saddle" to Mark.Kind.TOP, "viewpoint" to Mark.Kind.VIEW,
        "station" to Mark.Kind.STATION, "castle" to Mark.Kind.CASTLE, "museum" to Mark.Kind.MUSEUM, "church" to Mark.Kind.CHURCH, "park" to Mark.Kind.PARK,
        "monument" to Mark.Kind.MONUMENT, "mall" to Mark.Kind.SHOP, "supermarket" to Mark.Kind.SHOP, "market" to Mark.Kind.SHOP, "convenience" to Mark.Kind.SHOP, "shop" to Mark.Kind.SHOP,
    ) + Places.FOOD.associateWith { Mark.Kind.FOOD }
    private val ORDER = Sight.entries.flatMap { it.kinds.asList() }.withIndex().associate { (i, k) -> k to i }

    public fun find(route: RouteModel, pois: List<Poi>, wish: Wish = Wish()): List<Mark> {
        val step = 4.0
        val mpp = route.tiles.mpp
        fun free(place: Pos, near: List<Pos>, found: List<Mark>) =
            spots(place, (SHIFT * mpp).toInt()).firstOrNull { s -> near.none { it.to(s) < CLEAR * mpp } && found.none { it.at.to(s) < APART * mpp } }
        val line = HashMap<Long, MutableList<Pos>>()
        for (i in 0..(route.path.total / step).toInt()) route.path.at(i * step).let { line.getOrPut(cell(it.x, it.y, REACH)) { ArrayList() } += it }
        fun around(p: Pos) = (-1..1).flatMap { a -> (-1..1).flatMap { b -> line[cell(p.x + a * REACH, p.y + b * REACH, REACH)].orEmpty() } }
        val found = ArrayList<Mark>()
        // Those the user named, along the route. A picked place is shown in any case, also over another one.
        val chosen = pois.filter { it.kind in KINDS && !it.name.isNullOrEmpty() && (it.id in wish.picked || wish.favourites.any { f -> it.isOf(f) }) }.distinctBy { it.id }
            .map { it to Passes.of(route, route.ground.pos(it.lat, it.lon)) }.filter { (p, way) -> way.aside <= FAR || p.id in wish.picked }
            .sortedWith(compareBy({ it.first.id !in wish.picked }, { it.second.at.first() }, { it.first.id }))
        val listed = HashMap<String, Int>()
        for ((p, way) in chosen) {
            val place = route.ground.pos(p.lat, p.lon)
            val near = around(place)
            val picked = p.id in wish.picked
            val free = free(place, near, found) ?: if (picked) place else continue
            // Shops of one chain can stand at every corner: the list of what comes next names one in half a kilometre.
            val name = p.name!!
            val list = picked || listed[name].let { it == null || way.at.first() - it >= 500 }
            if (list) listed[name] = way.at.first()
            found += Mark(KINDS.getValue(p.kind), free, name, place, way.at, list)
        }
        val shown = chosen.mapTo(HashSet()) { it.first.id }
        val kinds = wish.sights.flatMapTo(HashSet()) { it.kinds.asList() }
        val nameless = ArrayList<Pair<String, Pos>>()
        val sorted = pois.filter { it.kind in kinds && it.id !in shown }.sortedWith(compareBy({ KINDS.getValue(it.kind) }, { if (KINDS[it.kind] == Mark.Kind.SHOP) ORDER[it.kind] else 0 }, { it.name.isNullOrEmpty() }, { it.id }))
        for (p in sorted) {
            val place = route.ground.pos(p.lat, p.lon)
            val near = around(place)
            if (near.none { it.to(place) <= REACH }) continue
            if (p.name.isNullOrEmpty() && (p.kind == "shelter" || p.kind == "spring")) {
                if (nameless.any { it.first == p.kind && it.second.to(place) < SAME }) continue
                nameless += p.kind to place
            }
            val free = free(place, near, found) ?: continue
            found += Mark(KINDS.getValue(p.kind), free)
        }
        return found
    }

    /** "Lidl" means the brand, or a name that is Lidl or begins with it, but not Lidlowa. */
    private fun Poi.isOf(favourite: String): Boolean {
        val f = favourite.trim().lowercase()
        return f.isNotEmpty() && listOfNotNull(brand, name).any { it.lowercase().let { n -> n == f || n.startsWith("$f ") } }
    }

    /** The place itself, then circles around it that grow. */
    private fun spots(p: Pos, metres: Int) = sequence {
        yield(p)
        for (r in 5..metres step 5) for (k in 0 until 16) {
            val a = k * Math.PI / 8
            yield(Pos(p.x + r * Math.sin(a), p.y + r * Math.cos(a)))
        }
    }

    /** The content of marks.lua, or null when there is nothing to show. */
    public fun toLua(marks: List<Mark>): String? = if (marks.isEmpty()) null else
        marks.joinToString(", ", "return { ", " }\n") { line(it) }

    private fun line(m: Mark): String {
        val short = "${roundEven(m.at.x)}, ${roundEven(m.at.y)}, \"${m.kind.letter}\""
        if (m.name == null) return "{ $short }"
        return "{ $short, ${TrailmapLua.quoted(m.name)}, ${roundEven(m.place.x)}, ${roundEven(m.place.y)}, { ${m.passes.joinToString()} }, ${m.listed} }"
    }
}
