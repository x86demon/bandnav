package dev.bandnav.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/** Metres east (x) and north (y) of the first point of the route. */
public data class Pos(val x: Double, val y: Double)

/** Flat map around the start. Good enough for a day's walk, and the watchface counts the same way. */
public class Ground(public val lat0: Double, public val lon0: Double) {
    public val kx: Double = KY * cos(lat0 * PI / 180)
    public fun pos(lat: Double, lon: Double): Pos = Pos((lon - lon0) * kx, (lat - lat0) * KY)
    public fun pos(line: Coords): List<Pos> = List(line.size) { pos(line.lat[it], line.lon[it]) }

    public companion object {
        public const val KY: Double = 111320.0
    }
}

/** The line of the route with the distance walked at each point. */
public class RoutePath internal constructor(public val points: List<Pos>, internal val ele: List<Double?>) {
    public val along: DoubleArray = DoubleArray(points.size)
    public val total: Double

    init {
        for (i in 1 until points.size) along[i] = along[i - 1] + points[i - 1].to(points[i])
        total = along.last()
    }

    /** Index of the part at distance s, and how far along that part it is, 0 to 1. */
    private inline fun <T> part(s: Double, use: (Int, Double) -> T): T {
        var lo = 0
        var hi = along.lastIndex
        while (hi - lo > 1) {
            val m = (lo + hi) / 2
            if (along[m] <= s) lo = m else hi = m
        }
        return use(lo, ((s - along[lo]) / maxOf(1e-9, along[hi] - along[lo])).coerceIn(0.0, 1.0))
    }

    public fun at(s: Double): Pos = part(s) { i, k ->
        val a = points[i]
        val b = points[i + 1]
        Pos(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k)
    }

    internal fun height(s: Double): Double = part(s) { i, k -> ele[i]!! + (ele[i + 1]!! - ele[i]!!) * k }

    /** Direction from one place of the route to another, in degrees from north. */
    public fun bearing(from: Double, to: Double): Double =
        bearing(at(from.coerceIn(0.0, total)), at(to.coerceIn(0.0, total)))

    public fun between(from: Double, to: Double): List<Pos> = buildList {
        add(at(from))
        for (i in points.indices) if (along[i] > from && along[i] < to) add(points[i])
        add(at(minOf(to, total)))
    }
}

internal fun Pos.to(other: Pos) = hypot(other.x - x, other.y - y)

internal fun bearing(a: Pos, b: Pos) = (atan2(b.x - a.x, b.y - a.y) * 180 / PI).mod(360.0)

/** Change of direction from bearing a to bearing b, -180 to 180. Right is positive. */
internal fun turnAngle(a: Double, b: Double) = (b - a + 540).mod(360.0) - 180

/** Distance from p to the straight line between a and b. */
internal fun distance(p: Pos, a: Pos, b: Pos): Double {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val l2 = dx * dx + dy * dy
    val t = if (l2 > 0) (((p.x - a.x) * dx + (p.y - a.y) * dy) / l2).coerceIn(0.0, 1.0) else 0.0
    return hypot(p.x - a.x - t * dx, p.y - a.y - t * dy)
}
