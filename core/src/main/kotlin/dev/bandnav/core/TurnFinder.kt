package dev.bandnav.core

import kotlin.math.abs

/** A turn is a clear change of direction where paths meet. Bends of the same path are not turns. */
internal class TurnFinder(private val path: RoutePath, private val ground: Ground, private val n: Int) {
    private class Found(val at: Int, val angle: Double)

    fun turns(ways: List<Way>): List<Turn> {
        val junctions = junctions(ways)
        val bend = DoubleArray(n) { angle(it * STEP, it * STEP) }
        val found = ArrayList<Found>()
        var i = 5
        while (i < n - 5) {
            val v = abs(bend[i])
            if (v >= CLEAR && (i - 5..i + 5).all { abs(bend[it]) <= v } && (v >= 140 || isJunction(junctions, path.at(i * STEP.toDouble())))) {
                found += Found(i * STEP, bend[i])
                i += 6
            } else i++
        }
        return merge(found).map { Turn(it.at, action(it.angle)) }
    }

    /** Change of direction from just before one place to just after another. */
    private fun angle(first: Int, last: Int) =
        turnAngle(path.bearing(first - 25.0, first - 3.0), path.bearing(last + 3.0, last + 25.0))

    /** Two turns close together are one turn, or none when the route goes on in the old direction. */
    private fun merge(turns: List<Found>): List<Found> {
        val merged = ArrayList<Found>()
        for (t in turns) {
            val last = merged.lastOrNull()
            if (last == null || t.at - last.at > 35) { merged += t; continue }
            merged.removeAt(merged.lastIndex)
            val net = angle(last.at, t.at)
            if (abs(net) >= CLEAR) merged += Found(last.at, net)
        }
        return merged
    }

    private fun action(angle: Double): Int {
        val left = if (abs(angle) < 60) 4 else if (abs(angle) < 140) 2 else 8
        return if (angle > 0) left + 1 else left
    }

    /** Places where at least three ends of ways meet; a way that passes through counts as two. */
    private fun junctions(ways: List<Way>): Map<Long, List<Pos>> {
        val ends = HashMap<Long, Int>()
        val roads = ways.filter { it.highway != null }
        for (w in roads) for ((i, node) in w.nodes.withIndex()) if (node != 0L) ends.merge(node, if (i == 0 || i == w.nodes.lastIndex) 1 else 2, Int::plus)
        val grid = HashMap<Long, MutableList<Pos>>()
        for (w in roads) for ((i, node) in w.nodes.withIndex()) if ((ends[node] ?: 0) >= 3) {
            ends[node] = 0
            val p = ground.pos(w.line.lat[i], w.line.lon[i])
            grid.getOrPut(cell(p.x, p.y, CELL)) { ArrayList() } += p
        }
        return grid
    }

    private fun isJunction(junctions: Map<Long, List<Pos>>, p: Pos) = (-1..1).any { a ->
        (-1..1).any { b -> junctions[cell(p.x + a * CELL, p.y + b * CELL, CELL)].orEmpty().any { p.to(it) <= 18 } }
    }

    private companion object {
        const val STEP = RouteBuilder.STEP
        const val CELL = 50
        const val CLEAR = 35 // degrees
    }
}
