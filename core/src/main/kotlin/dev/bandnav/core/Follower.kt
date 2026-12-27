package dev.bandnav.core

import kotlin.math.abs
import kotlin.math.hypot

/** The route of a finished watchface, in the same metres as the band counts. */
public class FaceRoute internal constructor(
    private val lat0: Double, private val lon0: Double, private val kx: Double, private val ky: Double,
    internal val x: DoubleArray, internal val y: DoubleArray, internal val at: DoubleArray,
    public val total: Double, public val sections: List<Section>, public val turns: List<Turn>, public val streets: List<Street>,
) {
    internal fun x(lon: Double) = (lon - lon0) * kx
    internal fun y(lat: Double) = (lat - lat0) * ky

    /** Latitude and longitude of a place on the route. */
    public fun pointAt(along: Double): Pair<Double, Double> {
        val s = along.coerceIn(at.first(), at.last())
        val i = (1..at.lastIndex).first { at[it] >= s }
        val k = if (at[i] > at[i - 1]) (s - at[i - 1]) / (at[i] - at[i - 1]) else 0.0
        return lat0 + (y[i - 1] + (y[i] - y[i - 1]) * k) / ky to lon0 + (x[i - 1] + (x[i] - x[i - 1]) * k) / kx
    }

    /** The street that begins at a turn, or null. */
    public fun streetAt(along: Double): String? = streets.filter { it.name != null && abs(it.from - along) <= 30 }.minByOrNull { abs(it.from - along) }?.name

    public companion object {
        /** From trailmap.lua and streets.lua, which TrailmapLua and StreetFinder wrote. Null when this is no route of BandNav. */
        public fun read(face: ByteArray): FaceRoute? = try {
            val files = FacePacker.files(face)
            files["lua/trailmap.lua"]?.let { read(it.decodeToString(), files["lua/streets.lua"]?.decodeToString()) }
        } catch (e: FaceException) {
            null
        }

        internal fun read(map: String, streets: String?): FaceRoute? {
            // One entry for each line, and no text can hold the end of a line.
            fun line(key: String) = map.lineSequence().firstOrNull { it.startsWith("  $key = ") }.orEmpty()
            fun number(key: String, line: String) = Regex("\\b$key = (-?[0-9.]+)").find(line)?.groupValues?.get(1)?.toDoubleOrNull()
            val points = Regex("\\{(-?[0-9.]+),(-?[0-9.]+),([0-9]+)\\}").findAll(line("pts")).map { m -> m.groupValues.drop(1).map { it.toDouble() } }.toList()
            val ground = line("lat0")
            val sections = Regex("colour = \"([a-z]+)\", from = ([0-9]+), to = ([0-9]+)").findAll(line("sections")).mapNotNull { m ->
                val (colour, from, to) = m.destructured
                Trail.entries.find { it.key == colour }?.let { Section(it, from.toInt(), to.toInt()) }
            }.toList()
            if (points.size < 2 || sections.isEmpty()) return null
            val turns = Regex("at = ([0-9]+), action = ([0-9]+)").findAll(line("turns")).map { m -> Turn(m.groupValues[1].toInt(), m.groupValues[2].toInt()) }.toList()
            val names = Regex("\\{ ([0-9]+), \"((?:[^\"\\\\]|\\\\.)*)\" \\}").findAll(streets.orEmpty()).map { m ->
                m.groupValues[1].toInt() to m.groupValues[2].replace(Regex("\\\\([0-9]{3}|.)")) { c -> c.groupValues[1].let { if (it.length == 3) it.toInt().toChar().toString() else it } }
            }.toList()
            val total = number("total", line("left")) ?: points.last()[2]
            return FaceRoute(
                number("lat0", ground) ?: return null, number("lon0", ground) ?: return null, number("kx", ground) ?: return null, number("ky", ground) ?: return null,
                DoubleArray(points.size) { points[it][0] }, DoubleArray(points.size) { points[it][1] }, DoubleArray(points.size) { points[it][2] },
                total, sections, turns, names.mapIndexed { i, (from, name) -> Street(name.ifEmpty { null }, from, names.getOrNull(i + 1)?.first ?: total.toInt()) },
            )
        }
    }
}

/**
 * Follows a walk with the positions of the phone and tells when the band should look at its map: the same rules as trail.lua and buzz.lua,
 * without the step counter. The band decides itself whether it vibrates; this only wakes it at about the right place.
 */
public class Follower(private val route: FaceRoute) {
    public enum class Kind { TURN, TRAIL, OFF, FINISH }

    /** action: a turn as the watchface numbers them, 1 for straight on, 14 for the finish. change: the new trail when it begins there. */
    public class Step(
        public val off: Double, public val along: Double, public val offRoute: Boolean,
        public val action: Int, public val metres: Double, public val change: Trail?, public val street: String?, public val alert: Kind?,
    )

    private class Part { var d = 0.0; var along = 0.0; var dir = 1.0; var cost = 0.0; var start = false; var finish = false; var close = false }

    private val total = route.total
    private val real = minOf(300.0, total / 4)
    private val parts = List(route.x.size - 1) { Part() }
    private val trace = ArrayDeque<Pos>()
    private var along = 0.0
    private var base = 0.0
    private var sure = false
    private var seen = false
    private var from: Pos? = null
    private var way: Pos? = null

    private var been = false
    private var lost = false
    private var finished = false
    private var away = 0
    private val told = ArrayList<Double>()

    public fun next(lat: Double, lon: Double): Step {
        val part = locate(route.x(lon), route.y(lat))
        val offRoute = part.d > OFF_M
        if (!offRoute) along = part.along
        val here = part.along
        val turn = route.turns.find { it.at >= here - PAST_M }
        val i = route.sections.indexOfFirst { here < it.to }.let { if (it < 0) route.sections.lastIndex else it }
        val change = route.sections.getOrNull(i + 1)
        val changeAt = route.sections[i].to.toDouble()
        var action = turn?.action ?: FINISH
        var at = turn?.at?.toDouble() ?: total
        var trail: Trail? = null
        if (change != null) {
            val gap = abs(changeAt - at)
            if (gap <= TOGETHER_M) { if (route.turns.none { it.at > at + 1 && abs(it.at - changeAt) < gap }) trail = change.trail }
            else if (changeAt < at && changeAt - here <= STRAIGHT_M) { action = 1; at = changeAt; trail = change.trail }
        }
        val metres = maxOf(0.0, at - here)
        return Step(part.d, here, offRoute, action, metres, trail, if (action == FINISH) null else route.streetAt(at), alert(part.d, here, action, at, trail))
    }

    private fun alert(off: Double, here: Double, action: Int, at: Double, trail: Trail?): Kind? {
        if (off > OFF_M) {
            away++
            // One bad position is not a wrong way.
            if (been && !lost && !finished && away >= 2) { lost = true; return Kind.OFF }
            return null
        }
        away = 0
        been = true
        if (off <= BACK_M) lost = false
        if (total - here <= FINISH_M) return if (finished) null else { finished = true; Kind.FINISH }
        if (total - here > 200) finished = false
        if (action == FINISH || at - here > WARN_M) return null
        told.removeAll { here < it - AGAIN_M }
        if (told.any { abs(it - at) <= 15 }) return null
        told += at
        return if (trail != null) Kind.TRAIL else Kind.TURN
    }

    /** Start and finish are often one place, and the way back is often the way out: trail.lua explains each step. */
    private fun locate(x: Double, y: Double): Part {
        val moved = remember(x, y)
        val before = from
        if (before == null) { way = null; from = Pos(x, y) } else {
            val m = hypot(x - before.x, y - before.y)
            if (m > 100) { way = null; from = Pos(x, y) } else if (m >= 12) { way = Pos((x - before.x) / m, (y - before.y) / m); from = Pos(x, y) }
        }
        var best = Double.MAX_VALUE
        for ((i, f) in parts.withIndex()) {
            val dx = route.x[i + 1] - route.x[i]
            val dy = route.y[i + 1] - route.y[i]
            val l2 = dx * dx + dy * dy
            val t = if (l2 > 0) (((x - route.x[i]) * dx + (y - route.y[i]) * dy) / l2).coerceIn(0.0, 1.0) else 0.0
            f.d = hypot(x - route.x[i] - t * dx, y - route.y[i] - t * dy)
            f.along = route.at[i] + t * (route.at[i + 1] - route.at[i])
            f.dir = way?.takeIf { l2 > 0 }?.let { (dx * it.x + dy * it.y) / Math.sqrt(l2) } ?: 1.0
            best = minOf(best, f.d)
        }
        var first = Double.MAX_VALUE
        var last = Double.MAX_VALUE
        for (f in parts) {
            f.start = f.along <= real
            f.finish = f.along >= total - real
            if (f.start) first = minOf(first, f.d) else if (f.finish) last = minOf(last, f.d)
        }
        val atStart = along < total / 2
        val ends = first <= (if (seen && atStart) HOLD_M else 41.0) && last <= HOLD_M && hypot(x - route.x[0], y - route.y[0]) <= HOLD_M
        for (f in parts) {
            f.close = f.d <= best + SAME_M || ends && (f.start && f.d <= first + SAME_M || f.finish && f.d <= last + SAME_M)
            val step = f.along - along
            f.cost = 3 * f.d + (if (step >= 0) 0.2 * step else -2 * step) + 30 * (1 - f.dir)
        }
        var pick = parts.filter { f ->
            when {
                ends && !sure -> f.close && !(if (atStart) f.finish else f.start)
                ends && atStart && f.start && moved <= 100 -> f.close
                else -> f.d <= best + SAME_M
            }
        }.minByOrNull { it.cost } ?: parts.minBy { it.d }
        val others = parts.filter { it.close && it.d <= HOLD_M && abs(it.along - pick.along) > 2 * LOOK_M }
        if (!seen || others.isNotEmpty() && moved > 100 && !sure) base = pick.along
        if (sure && pick.cost > 100 && (others.minOfOrNull { it.cost } ?: Double.MAX_VALUE) < 2 * pick.cost) { sure = false; base = pick.along }
        val look = if (pick.along < total / 2) LOOK_M else LOOK_END_M
        if (!sure && others.isNotEmpty() && fits(x, y, pick.along, look) < 0) {
            others.filter { fits(x, y, it.along, look) > 0 }.minByOrNull { it.d }?.let { pick = it; base = it.along }
        }
        if (pick.d <= OFF_M) {
            seen = true
            if (pick.along - base >= real || others.isEmpty() && pick.along >= real) sure = true
        }
        return pick
    }

    /** Keeps the places of the last metres, 2 m apart. Returns the metres since the last one. */
    private fun remember(x: Double, y: Double): Double {
        val last = trace.lastOrNull()
        val moved = if (last == null) Double.MAX_VALUE else hypot(x - last.x, y - last.y)
        if (moved > 400) { trace.clear(); trace += Pos(x, y); from = null; return moved }
        if (moved >= 2) trace += Pos(x, y)
        if (trace.size > 30) trace.removeFirst()
        return moved
    }

    /** Did the last metres lead forward on the route around this place? 1 yes, -1 no, 0 not clear. */
    private fun fits(x: Double, y: Double, along: Double, look: Double): Int {
        val o = trace.lastOrNull { hypot(x - it.x, y - it.y) >= look } ?: return 0
        val w = hypot(x - o.x, y - o.y)
        var d = Double.MAX_VALUE
        var before: Double? = null
        for (i in parts.indices) {
            val a = route.at[i]
            val b = route.at[i + 1]
            if (b < along - 2 * w || a > along + 2 * w || b <= a) continue
            val dx = route.x[i + 1] - route.x[i]
            val dy = route.y[i + 1] - route.y[i]
            val low = ((along - 2 * w - a) / (b - a)).coerceIn(0.0, 1.0)
            val high = ((along + 2 * w - a) / (b - a)).coerceIn(low, 1.0)
            val k = (((o.x - route.x[i]) * dx + (o.y - route.y[i]) * dy) / maxOf(1e-9, dx * dx + dy * dy)).coerceIn(low, high)
            val e = hypot(route.x[i] + k * dx - o.x, route.y[i] + k * dy - o.y)
            if (e < d) { d = e; before = a + k * (b - a) }
        }
        val gain = before?.let { (along - it) / w } ?: 0.0
        return if (gain >= 0.6) 1 else if (gain <= 0.3) -1 else 0
    }

    public companion object {
        /** A little later than on the band (40 m), so that it mostly agrees when it wakes. */
        public const val WARN_M: Int = 35
        private const val OFF_M = 45.0
        private const val BACK_M = 25.0
        private const val FINISH_M = 20
        private const val AGAIN_M = 150
        private const val PAST_M = 8
        private const val FINISH = 14
        private const val TOGETHER_M = 40
        private const val STRAIGHT_M = 300
        private const val SAME_M = 15.0
        private const val LOOK_M = 23.0
        private const val LOOK_END_M = 12.0
        private const val HOLD_M = 60.0
    }
}
