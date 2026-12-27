package dev.bandnav.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Port of watchface/tools/route.py. It gives the same results, so the order of every comparison matters. */
public object RouteBuilder {
    internal const val STEP = 5 // metres between the places where the route is examined
    private const val MAX_METRES = 300_000
    private const val OVER_PAD = 28
    private const val FLAT = 10 // metres
    // Pixels seen to each side, ahead and behind, with some more for a position beside the route.
    private val Device.side get() = w / 2 + 26
    // On the map that follows the route you are lower. With the climb panel open you are not, so behind is the same on both maps.
    private val Device.ahead get() = low + 28
    private val Device.behind get() = h - mid + 28
    private const val PLAN_BACK = 20 // metres
    private const val PLAN_AHEAD = 80 // metres
    private const val PLAN_LIMIT = 70 // degrees
    private const val PLAN_HOLD = 60 // metres
    private const val OVERLAP = 30 // metres: a turned map is there a little before and after its part

    public fun build(gpx: Gpx, near: Near, device: Device = Device.BAND_9_PRO): RouteModel {
        val ground = Ground(gpx.points[0].lat, gpx.points[0].lon)
        val path = path(gpx, ground)
        val n = (path.total / STEP).toInt() + 1
        val range = if (path.ele.any { it == null }) null else path.ele.maxOf { it!! } - path.ele.minOf { it!! }
        val flat = range?.takeIf { it < FLAT }?.let(::roundEven)
        val grid = tiles(path, n, TileGrid.MPP, device)
        val plan = plan(path)
        return RouteModel(
            gpx.name?.ifBlank { null } ?: "Hike", ground, path, simplify(path.points, 3.0),
            TrailMatcher(path, ground, n).sections(near.ways), TurnFinder(path, ground, n).turns(near.ways),
            points(path, ground, n, near.pois), if (range == null || flat != null) emptyList() else heights(path), flat, grid, overview(path.points, device),
            plan, turned(path, n, grid, plan, device), StreetFinder(path, ground, n).streets(near.ways), device,
        )
    }

    /** The same route on a map with so many metres in a pixel. */
    public fun zoom(route: RouteModel, mpp: Double): RouteModel = if (mpp == route.tiles.mpp) route else with(route) {
        val n = (path.total / STEP).toInt() + 1
        val grid = tiles(path, n, mpp, device)
        RouteModel(name, ground, path, kept, sections, turns, points, heights, flat, grid, overview, plan, turned(path, n, grid, plan, device), streets, device)
    }

    /** The same route for another screen. */
    public fun fit(route: RouteModel, device: Device): RouteModel = if (device == route.device) route else with(route) {
        val n = (path.total / STEP).toInt() + 1
        val grid = tiles(path, n, TileGrid.MPP, device)
        RouteModel(name, ground, path, kept, sections, turns, points, heights, flat, grid, overview(path.points, device), plan, turned(path, n, grid, plan, device), streets, device)
    }

    private fun path(gpx: Gpx, ground: Ground): RoutePath {
        val points = ArrayList<Pos>()
        val ele = ArrayList<Double?>()
        for (g in gpx.points) {
            val p = ground.pos(g.lat, g.lon)
            if (points.isEmpty() || points.last().to(p) > 0.5) { points += p; ele += g.ele }
        }
        if (points.size < 2) throw GpxException("This GPX file has only one point. A route needs at least two.")
        val path = RoutePath(points, ele)
        if (path.total > MAX_METRES) throw GpxException("This route is longer than ${MAX_METRES / 1000} km. That is too much for one watchface.")
        return path
    }

    /** Every 25 m, smoothed. Ups and downs under 2 m are noise. */
    private fun heights(path: RoutePath): List<Height> {
        val at = List((path.total / 25).toInt() + 1) { minOf(path.total, it * 25.0) } + path.total
        val raw = at.map(path::height)
        val smooth = raw.indices.map { raw.subList(maxOf(0, it - 1), minOf(raw.size, it + 2)).average() }
        var ref = smooth[0]
        var up = 0.0
        var down = 0.0
        return at.zip(smooth) { s, h ->
            if (h - ref >= 2) { up += h - ref; ref = h } else if (ref - h >= 2) { down += ref - h; ref = h }
            Height(roundEven(s), decimal(h, 1).toDouble(), roundEven(up), roundEven(down))
        }
    }

    private fun points(path: RoutePath, ground: Ground, n: Int, pois: List<Poi>): List<RoutePoint> {
        val places = List(n) { path.at(it * STEP.toDouble()) }
        // No reach is longer than a cell, so a point without the route in the cells around it is too far away.
        val cells = places.mapTo(HashSet()) { cell(it.x, it.y, 100) }
        val found = ArrayList<RoutePoint>()
        for (p in pois) if (p.kind in PLACES) {
            val q = ground.pos(p.lat, p.lon)
            if ((-1..1).none { a -> (-1..1).any { b -> cell(q.x + a * 100, q.y + b * 100, 100) in cells } }) continue
            val i = places.indices.minBy { (places[it].x - q.x).let { d -> d * d } + (places[it].y - q.y).let { d -> d * d } }
            val s = i * STEP
            if (places[i].to(q) > (REACH[p.kind] ?: 90)) continue
            val name = p.name?.ifEmpty { null }
            // Of several nameless shelters or springs in one place, one is enough.
            if ((p.kind == "shelter" || p.kind == "spring") && name == null && found.any { abs(s - it.at) < 150 }) continue
            found += RoutePoint(s, if (p.kind.endsWith("_hut")) "hut" else p.kind, name?.let(::short), p.ele)
        }
        return found.sortedBy { it.at }
    }

    /** Landmarks of a city are only on the map: there are too many for a list. */
    private val PLACES = setOf("alpine_hut", "wilderness_hut", "peak", "saddle", "viewpoint", "waterfall", "spring", "shelter")
    private val REACH = mapOf("peak" to 60, "saddle" to 40, "viewpoint" to 60, "spring" to 30, "shelter" to 40)

    private fun short(name: String) =
        if (name.codePointCount(0, name.length) <= 17) name else name.substring(0, name.offsetByCodePoints(0, 16)).trimEnd() + "."

    private fun tiles(path: RoutePath, n: Int, mpp: Double, device: Device): TileGrid {
        val size = TileGrid.TILE * mpp
        val edge = device.ahead * mpp // metres of map around the whole route: any side of it can be ahead
        val halfW = device.side * mpp
        val halfH = device.behind * mpp
        val left = path.points.minOf { it.x } - edge
        val right = path.points.maxOf { it.x } + edge
        val top = path.points.maxOf { it.y } + edge
        val bottom = path.points.minOf { it.y } - edge
        val cols = ceil((right - left) / size).toInt()
        val rows = ceil((top - bottom) / size).toInt()
        val have = sortedSetOf<Int>()
        for (j in 0 until n) {
            val p = path.at(j * STEP.toDouble())
            for (r in maxOf(0, floor((top - p.y - halfH) / size).toInt())..minOf(rows - 1, floor((top - p.y + halfH) / size).toInt()))
                for (c in maxOf(0, floor((p.x - halfW - left) / size).toInt())..minOf(cols - 1, floor((p.x + halfW - left) / size).toInt()))
                    have += r * cols + c
        }
        return TileGrid(left, top, cols, rows, have.toList(), mpp)
    }

    /** The way ahead must differ from the side that is up for a while, and the turn begins at the bend. */
    private fun plan(path: RoutePath): List<Turning> {
        fun apart(a: Double, b: Int) = abs(turnAngle(a, b.toDouble()))
        fun quarter(a: Double) = (a / 90 + 0.5).toInt() % 4 * 90
        var up = quarter(path.bearing(0.0, 40.0))
        var since = -1
        val plan = arrayListOf(Turning(0, up))
        val total = path.total.toInt()
        for (s in 0..total) {
            val way = path.bearing(s - PLAN_BACK.toDouble(), s + PLAN_AHEAD.toDouble())
            if (apart(way, up) <= PLAN_LIMIT) { since = -1; continue }
            if (since < 0) since = s
            if (s - since < PLAN_HOLD) continue
            val next = quarter(way)
            if (next != up) {
                val begin = (since until minOf(total, s + PLAN_AHEAD)).firstOrNull {
                    val bend = path.bearing(it - 3.0, it + 20.0)
                    apart(bend, next) < apart(bend, up)
                } ?: since
                plan += Turning(maxOf(begin, plan.last().from + 1), next)
                up = next
            }
            since = -1
        }
        return plan
    }

    private fun turned(path: RoutePath, n: Int, grid: TileGrid, plan: List<Turning>, device: Device): Map<Int, List<Int>> {
        val found = sortedMapOf<Int, java.util.SortedSet<Int>>()
        val fullW = (grid.cols * TileGrid.TILE).toDouble()
        val fullH = (grid.rows * TileGrid.TILE).toDouble()
        val size = TileGrid.TILE.toDouble()
        var first = 0 // the parts before it are over
        for (j in 0 until n) {
            val s = j * STEP
            val p = path.at(s.toDouble())
            val px = (p.x - grid.left) / grid.mpp
            val py = (grid.top - p.y) / grid.mpp
            while (first + 1 < plan.size && s > plan[first + 1].from + OVERLAP) first++
            var k = first
            while (k < plan.size && s >= plan[k].from - OVERLAP) {
                val up = plan[k++].up
                if (k < plan.size && s > plan[k].from + OVERLAP) continue
                val u = when (up) { 0 -> px; 90 -> py; 180 -> fullW - px; else -> fullH - py }
                val v = when (up) { 0 -> py; 90 -> fullW - px; 180 -> fullH - py; else -> px }
                val cols = if (up % 180 == 0) grid.cols else grid.rows
                val rows = if (up % 180 == 0) grid.rows else grid.cols
                for (r in maxOf(0, floor((v - device.ahead) / size).toInt())..minOf(rows - 1, floor((v + device.behind) / size).toInt()))
                    for (c in maxOf(0, floor((u - device.side) / size).toInt())..minOf(cols - 1, floor((u + device.side) / size).toInt())) {
                        val row = when (up) { 0 -> r; 90 -> c; 180 -> grid.rows - 1 - r; else -> grid.rows - 1 - c }
                        val col = when (up) { 0 -> c; 90 -> grid.cols - 1 - r; 180 -> grid.cols - 1 - c; else -> r }
                        found.getOrPut(up) { sortedSetOf() } += row * grid.cols + col
                    }
            }
        }
        return found.mapValues { it.value.toList() }
    }

    private fun overview(points: List<Pos>, device: Device): Overview {
        val (_, _, w, h) = device.over
        val x0 = points.minOf { it.x }
        val x1 = points.maxOf { it.x }
        val y0 = points.minOf { it.y }
        val y1 = points.maxOf { it.y }
        val mpp = maxOf((x1 - x0) / (w - 2 * OVER_PAD), (y1 - y0) / (h - 2 * OVER_PAD), 0.5)
        return Overview((x0 + x1) / 2 - mpp * w / 2, (y0 + y1) / 2 + mpp * h / 2, mpp, w, h)
    }
}

/**
 * Indexes of the points that are enough to keep the line within the given metres. The two halves start at the farthest point,
 * so that a loop works. No recursion: the stack of a phone is small.
 */
internal fun simplify(points: List<Pos>, metres: Double): IntArray {
    val keep = BooleanArray(points.size)
    val mid = points.indices.maxBy { points[0].to(points[it]) }
    for (i in intArrayOf(0, mid, points.lastIndex)) keep[i] = true
    val open = arrayListOf(0 to mid, mid to points.lastIndex)
    while (open.isNotEmpty()) {
        val (a, b) = open.removeAt(open.lastIndex)
        var worst = metres
        var split = -1
        for (i in a + 1 until b) {
            val d = distance(points[i], points[a], points[b])
            if (d > worst) { worst = d; split = i }
        }
        if (split > 0) { keep[split] = true; open += a to split; open += split to b }
    }
    return points.indices.filter { keep[it] }.toIntArray()
}

/** Number of a square cell with the given size in metres. */
internal fun cell(x: Double, y: Double, size: Int): Long = cell(floor(x / size).toInt(), floor(y / size).toInt())
internal fun cell(cx: Int, cy: Int): Long = (cx.toLong() shl 32) or (cy.toLong() and 0xFFFFFFFFL)
