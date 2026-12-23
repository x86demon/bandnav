package dev.bandnav.core

import kotlin.math.abs

/** Finds the trail colour of each part of the route. */
internal class TrailMatcher(private val path: RoutePath, private val ground: Ground, private val n: Int) {
    private class Segment(val a: Pos, val b: Pos, val trails: Set<Trail>)
    private class Run(val trail: Trail, var from: Int, var to: Int) { val length get() = to - from }

    fun sections(ways: List<Way>): List<Section> {
        val marks = marks(ways)
        closeHoles(marks)
        val runs = joinShort(runs(marks))
        changeEarly(runs, marks)
        runs.last().to = kotlin.math.ceil(path.total).toInt()
        return runs.map { Section(it.trail, it.from, it.to) }
    }

    /** Trails that run along the route at each place: close to it and in its direction. */
    private fun marks(ways: List<Way>): List<MutableSet<Trail>> {
        val grid = HashMap<Long, MutableList<Segment>>()
        for (w in ways) if (w.trails.isNotEmpty()) for ((a, b) in ground.pos(w.line).zipWithNext()) {
            val s = Segment(a, b, w.trails)
            for (cx in cells(minOf(a.x, b.x), maxOf(a.x, b.x))) for (cy in cells(minOf(a.y, b.y), maxOf(a.y, b.y)))
                grid.getOrPut(cell(cx, cy)) { ArrayList() } += s
        }
        return List(n) { i ->
            val s = i * STEP.toDouble()
            val p = path.at(s)
            val b = path.bearing(s - 10, s + 10)
            val found = HashSet<Trail>()
            for (g in grid[cell(p.x, p.y, CELL)].orEmpty()) {
                if (distance(p, g.a, g.b) > MATCH_M) continue
                val d = abs(turnAngle(b, bearing(g.a, g.b))) % 180
                if (minOf(d, 180 - d) <= 35) found += g.trails
            }
            found
        }
    }

    private fun cells(from: Double, to: Double) = Math.floorDiv((from - 25).toInt(), CELL)..Math.floorDiv((to + 25).toInt(), CELL)

    private fun closeHoles(marks: List<MutableSet<Trail>>) {
        for (c in Trail.marked) {
            var last = -1
            for (i in marks.indices) if (c in marks[i]) {
                if (last >= 0 && i - last <= SHORT_M / STEP) for (j in last + 1 until i) marks[j] += c
                last = i
            }
        }
    }

    /** Follows one colour as far as it goes, then takes the one that goes farthest from there. */
    private fun runs(marks: List<Set<Trail>>): MutableList<Run> {
        val runs = ArrayList<Run>()
        var i = 0
        while (i < n) {
            var best = Trail.NONE
            var end = i
            for (c in Trail.marked) {
                var j = i
                while (j < n && c in marks[j]) j++
                if (j > end) { best = c; end = j }
            }
            if (best == Trail.NONE) while (end < n && marks[end].isEmpty()) end++
            runs += Run(best, i * STEP, end * STEP)
            i = end
        }
        return runs
    }

    /** Short parts join the longer neighbour. */
    private fun joinShort(runs: MutableList<Run>): MutableList<Run> {
        var k = 0
        while (k < runs.size && runs.size > 1) {
            val run = runs[k]
            val left = runs.getOrNull(k - 1)
            val right = runs.getOrNull(k + 1)
            if (run.length < SHORT_M) {
                if (left != null && (right == null || left.length >= right.length)) left.to = run.to else right!!.from = run.from
            } else if (left != null && left.trail == run.trail) {
                left.to = run.to
            } else {
                k++
                continue
            }
            runs.removeAt(k)
            k = 0
        }
        return runs
    }

    /** When the next trail is the longer one, change to it as soon as it joins the path. */
    private fun changeEarly(runs: List<Run>, marks: List<Set<Trail>>) {
        for ((a, b) in runs.zipWithNext()) {
            if (a.trail == Trail.NONE || b.trail == Trail.NONE || b.length <= a.length) continue
            var i = b.from / STEP
            while (i > 0 && b.trail in marks[i - 1] && (i - 1) * STEP >= a.from + SHORT_M) i--
            a.to = i * STEP
            b.from = i * STEP
        }
    }

    private companion object {
        const val STEP = RouteBuilder.STEP
        const val CELL = 100
        const val MATCH_M = 22 // how far a path may be from the route
        const val SHORT_M = 80
    }
}
