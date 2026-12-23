package dev.bandnav.core

import kotlin.math.abs

/** A part of the route on one street, in metres from the start. name is null between streets. */
public data class Street(val name: String?, val from: Int, val to: Int)

/** Finds the names of the streets along the route. The route is often on the pavement, so the street may be some metres away. */
internal class StreetFinder(private val path: RoutePath, private val ground: Ground, private val n: Int) {
    private class Segment(val a: Pos, val b: Pos, val name: String)
    private class Run(val name: String?, var from: Int, var to: Int) { val length get() = to - from }

    fun streets(ways: List<Way>): List<Street> {
        val names = names(ways)
        if (names.all { it.isEmpty() }) return emptyList()
        closeHoles(names)
        val runs = joinShort(runs(names))
        if (runs.all { it.name == null }) return emptyList()
        runs.last().to = kotlin.math.ceil(path.total).toInt()
        return runs.map { Street(it.name, it.from, it.to) }
    }

    /** Streets that run along the route at each place. One that is clearly farther than another does not count. */
    private fun names(ways: List<Way>): List<MutableSet<String>> {
        val grid = HashMap<Long, MutableList<Segment>>()
        for (w in ways) w.name?.let { name ->
            for ((a, b) in ground.pos(w.line).zipWithNext()) {
                val s = Segment(a, b, name)
                for (cx in cells(minOf(a.x, b.x), maxOf(a.x, b.x))) for (cy in cells(minOf(a.y, b.y), maxOf(a.y, b.y)))
                    grid.getOrPut(cell(cx, cy)) { ArrayList() } += s
            }
        }
        return List(n) { i ->
            val s = i * STEP.toDouble()
            val p = path.at(s)
            val way = path.bearing(s - 10, s + 10)
            val far = HashMap<String, Double>()
            for (g in grid[cell(p.x, p.y, CELL)].orEmpty()) {
                val d = distance(p, g.a, g.b)
                if (d > MATCH_M) continue
                val turn = abs(turnAngle(way, bearing(g.a, g.b))) % 180
                if (minOf(turn, 180 - turn) <= 35) far.merge(g.name, d, ::minOf)
            }
            val best = far.values.minOrNull() ?: 0.0
            far.filterValues { it <= best + CLEAR_M }.keys.toMutableSet()
        }
    }

    private fun cells(from: Double, to: Double) = Math.floorDiv((from - MATCH_M).toInt() - 1, CELL)..Math.floorDiv((to + MATCH_M).toInt() + 1, CELL)

    /** A crossing or a square without a name does not end the street. */
    private fun closeHoles(names: List<MutableSet<String>>) {
        val last = HashMap<String, Int>()
        for (i in names.indices) for (name in names[i].toList()) {
            val before = last.put(name, i) ?: continue
            if (i - before in 2..HOLE_M / STEP) for (j in before + 1 until i) names[j] += name
        }
    }

    /** Follows one street as far as it goes, then takes the one that goes farthest from there. */
    private fun runs(names: List<Set<String>>): MutableList<Run> {
        val runs = ArrayList<Run>()
        var i = 0
        while (i < n) {
            var best: String? = null
            var end = i
            for (name in names[i].sorted()) {
                var j = i
                while (j < n && name in names[j]) j++
                if (j > end) { best = name; end = j }
            }
            if (best == null) while (end < n && names[end].isEmpty()) end++
            runs += Run(best, i * STEP, end * STEP)
            i = end
        }
        return runs
    }

    /** A name for a few steps cannot be read while walking: it joins the longer neighbour. */
    private fun joinShort(runs: MutableList<Run>): MutableList<Run> {
        while (runs.size > 1) {
            val same = (1 until runs.size).firstOrNull { runs[it].name == runs[it - 1].name }
            if (same != null) { runs[same - 1].to = runs[same].to; runs.removeAt(same); continue }
            val k = runs.indices.filter { runs[it].length < SHORT_M }.minByOrNull { runs[it].length } ?: break
            val left = runs.getOrNull(k - 1)
            val right = runs.getOrNull(k + 1)
            if (left != null && (right == null || left.length >= right.length)) left.to = runs[k].to else right!!.from = runs[k].from
            runs.removeAt(k)
        }
        return runs
    }

    companion object {
        private const val STEP = RouteBuilder.STEP
        private const val CELL = 100
        private const val MATCH_M = 25.0
        private const val CLEAR_M = 8.0
        private const val HOLE_M = 45
        private const val SHORT_M = 25

        /** The content of streets.lua, or null when the route has none: where each begins and its name, "" between streets. */
        fun toLua(streets: List<Street>): String? = if (streets.isEmpty()) null else
            streets.joinToString(", ", "return { ", " }\n") { "{ ${it.from}, ${TrailmapLua.quoted(it.name.orEmpty())} }" }
    }
}
