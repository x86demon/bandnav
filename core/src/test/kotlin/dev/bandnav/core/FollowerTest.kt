package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class FollowerTest {
    /** A made-up route by its corners; every corner is a turn. */
    private fun route(corners: List<Pair<Int, Int>>, changes: List<Int> = emptyList()): FaceRoute {
        var s = 0.0
        val at = corners.mapIndexed { i, c -> if (i > 0) s += hypot((c.first - corners[i - 1].first).toDouble(), (c.second - corners[i - 1].second).toDouble()); s }
        val ends = changes + s.toInt()
        val colours = listOf("red", "blue", "green")
        return FaceRoute.read("return {\n  lat0 = 50.000000, lon0 = 15.000000, kx = 71555.000, ky = 111320,\n  left = 0.0, top = 0.0, total = ${s.toInt()},\n" +
            "  pts = { ${corners.indices.joinToString(",") { "{${corners[it].first}.0,${corners[it].second}.0,${at[it].toInt()}}" }} },\n" +
            "  sections = { ${ends.mapIndexed { i, e -> "{ colour = \"${colours[i]}\", from = ${if (i == 0) 0 else ends[i - 1]}, to = $e }" }.joinToString()} },\n" +
            "  turns = { ${(1 until corners.lastIndex).joinToString { "{ at = ${at[it].toInt()}, action = ${it % 2 + 2} }" }} },\n}\n", "return { { 0, \"Le\\\"wa\" }, { ${at[1].toInt()}, \"Piaskowa\" } }")!!
    }

    private fun FaceRoute.place(s: Double): Pos {
        val i = (1 until at.size).first { s <= at[it] || it == at.lastIndex }
        val k = ((s - at[i - 1]) / (at[i] - at[i - 1])).coerceIn(0.0, 1.0)
        return Pos(x[i - 1] + (x[i] - x[i - 1]) * k, y[i - 1] + (y[i] - y[i - 1]) * k)
    }

    private fun Follower.at(p: Pos) = next(50 + p.y / 111320, 15 + p.x / 71555)

    private val shapes = mapOf(
        "loop" to listOf(0 to 0, 0 to 800, 700 to 800, 700 to 0, 0 to 0),
        "shared path" to listOf(0 to 0, 0 to 300, -500 to 700, 0 to 1100, 500 to 700, 0 to 300, 0 to 0),
        "there and back" to listOf(0 to 0, 0 to 1000, 300 to 1500, 0 to 1000, 0 to 0),
        "legs 60 m apart" to listOf(0 to 0, 0 to 500, 500 to 900, 600 to 500, 60 to 450, 60 to 60, 0 to 0),
    )

    @Test fun everyTurnOnceAndNothingElse() {
        for ((name, corners) in shapes) for (step in listOf(1.4, 7.0, 14.0)) for (noise in listOf(0.0, 5.0)) {
            val r = route(corners)
            val f = Follower(r)
            val random = Random(3)
            val seen = ArrayList<Pair<Follower.Kind, Double>>()
            var jx = 0.0
            var jy = 0.0
            var s = 0.0
            var worst = 0.0
            while (s < r.total + step) {
                jx = jx * 0.9 + random.nextGaussian() * noise * 0.4
                jy = jy * 0.9 + random.nextGaussian() * noise * 0.4
                val p = r.place(s)
                val here = f.at(Pos(p.x + jx, p.y + jy))
                worst = maxOf(worst, abs(here.along - minOf(s, r.total)))
                here.alert?.let { seen += it to s }
                s += step
            }
            val what = "$name, $step m, noise $noise: ${seen.joinToString { "${it.first} ${it.second.toInt()}" }}, worst ${worst.toInt()} m"
            println(what)
            assertEquals(what, List(r.turns.size) { Follower.Kind.TURN } + Follower.Kind.FINISH, seen.map { it.first })
            for ((turn, told) in r.turns.zip(seen)) assertTrue("$what, turn at ${turn.at}", turn.at - told.second in -5.0..55.0)
        }
    }

    @Test fun changesOfTrail() {
        val r = route(listOf(0 to 0, 0 to 800, 700 to 800, 700 to 0), changes = listOf(300, 810))
        val f = Follower(r)
        val seen = (0..r.total.toInt()).mapNotNull { s -> f.at(r.place(s.toDouble())).let { h -> h.alert?.let { "$it ${h.change?.key} ${h.action} ${h.street}" } } }
        assertEquals(listOf("TRAIL blue 1 null", "TRAIL green 3 Piaskowa", "TURN null 2 null", "FINISH null 14 null"), seen)
        assertEquals("Le\"wa", r.streets[0].name)
    }

    @Test fun offTheRouteAndBack() {
        val r = route(shapes.getValue("loop"))
        val f = Follower(r)
        fun walk(places: List<Pos>) = places.mapNotNull { f.at(it).alert }
        assertEquals("the way to the start", emptyList<Follower.Kind>(), walk((400 downTo 0 step 5).map { Pos(-it.toDouble(), 0.0) }))
        assertEquals(emptyList<Follower.Kind>(), walk((0..400).map { Pos(0.0, it.toDouble()) }))
        assertEquals("one bad position", emptyList<Follower.Kind>(), walk(listOf(Pos(120.0, 400.0), Pos(0.0, 402.0))))
        assertEquals(listOf(Follower.Kind.OFF), walk((0..200).map { Pos(-it.toDouble(), 402.0) }))
        assertEquals(emptyList<Follower.Kind>(), walk((200 downTo 0).map { Pos(-it.toDouble(), 402.0) }))
        assertEquals("a second time", listOf(Follower.Kind.OFF), walk((0..100).map { Pos(-it.toDouble(), 402.0) }))
    }

    @Test fun startAndFinishAreOnePlace() {
        for ((name, corners) in shapes) for (g in 0 until 360 step 20) {
            val r = route(corners)
            val f = Follower(r)
            val a = Math.toRadians(g.toDouble())
            val first = f.at(Pos(25 * cos(a), 25 * sin(a)))
            assertNull("$name $g", first.alert)
            assertTrue("$name $g: ${first.along}", first.along < r.total / 2)
        }
    }

    @Test fun readsARealWatchface() {
        val built = Reference.route
        val face = FacePacker.pack("167220001", "x", mapOf("lua/main.lua" to ByteArray(3), "lua/trailmap.lua" to TrailmapLua.write(built).toByteArray()), ByteArray(230 * 328 * 4))
        val r = FaceRoute.read(face)!!
        assertEquals(built.metres.toDouble(), r.total, 0.0)
        assertEquals(built.turns, r.turns)
        assertEquals(built.sections, r.sections)
        assertNull(FaceRoute.read(face.copyOf(face.size / 2)))
        assertNull("not a route", FaceRoute.read(FacePacker.pack("167220001", "x", mapOf("lua/main.lua" to ByteArray(3)), ByteArray(230 * 328 * 4))))
        val f = Follower(r)
        val alerts = (0..r.total.toInt() step 3).mapNotNull { s -> f.at2(r, r.place(s.toDouble())).alert }
        println("real route: ${r.turns.size} turns, ${r.sections.size} sections, alerts $alerts")
        assertEquals(Follower.Kind.FINISH, alerts.last())
        assertTrue("${alerts.size}", alerts.size in r.turns.size - 2..r.turns.size + r.sections.size)
    }

    private fun Follower.at2(r: FaceRoute, p: Pos): Follower.Step {
        val lat0 = 50.0; val lon0 = 15.0
        return next(lat0 + (p.y - r.y(lat0)) / (r.y(lat0 + 1) - r.y(lat0)), lon0 + (p.x - r.x(lon0)) / (r.x(lon0 + 1) - r.x(lon0)))
    }
}
