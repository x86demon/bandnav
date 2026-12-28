package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.system.measureTimeMillis

class RouteTest {
    private val nothing = Near(emptyList(), emptyList(), emptyList())

    @Test fun sameRouteAsThePython() {
        println("trailmap: " + sameTrailmap(File(Reference.work, "trailmap.lua").readText(), TrailmapLua.write(Reference.route)))
    }

    /** A copy of watchface/ with our trailmap.lua instead of the one from the PC. */
    @Test fun luaTestsPass() {
        val dir = File(Reference.build, "luacheck")
        dir.deleteRecursively()
        for (d in listOf("src", "tests")) File(Reference.hike, d).copyRecursively(File(dir, d))
        File(Reference.work, "dark").copyRecursively(File(dir, "work/dark")) // the walk checks that each tile is there
        File(dir, "work/trailmap.lua").writeText(TrailmapLua.write(Reference.route))
        for (test in listOf("test_trail", "test_walk", "test_parts", "test_friends")) println("$test: " + run(dir, "lua", "tests/$test.lua").trim().lines().last())
    }

    private fun line(vararg p: Triple<Double, Double, Double?>) = Gpx(null, p.map { GpxPoint(it.first, it.second, it.third) })

    @Test fun routeWithoutHeightsOrTrails() {
        for (middle in listOf(null, 505.0)) { // missing, and too flat to be of use
            val r = RouteBuilder.build(line(Triple(50.0, 15.0, 500.0), Triple(50.01, 15.0, middle), Triple(50.01, 15.02, 500.0)), nothing)
            assertEquals(emptyList<Height>(), r.heights)
            assertNull(r.climb)
            assertEquals(listOf(Section(Trail.NONE, 0, r.sections[0].to)), r.sections)
            assertEquals("Hike", r.name)
            assertFalse("heights" in TrailmapLua.write(r))
            assertEquals(if (middle == null) null else 5, r.flat)
            assertEquals(middle != null, "  flat = 5,\n" in TrailmapLua.write(r))
            assertEquals(mapOf(Trail.NONE to r.metres), r.metresByTrail)
        }
    }

    @Test fun walkingSpeed() {
        val r = Reference.route
        assertNull(r.flat)
        assertFalse("kmh" in TrailmapLua.write(r))
        assertTrue("  kmh = 3.5,\n" in TrailmapLua.write(r, 3.5))
        assertTrue("  kmh = 5,\n" in TrailmapLua.write(r, 5.0))
        assertEquals(r.plannedSeconds(), r.plannedSeconds(4.0))
        assertEquals(r.metres * 3.6 / 2 , (r.plannedSeconds(2.0) - r.climb!! * 6).toDouble(), 1.0)
    }

    private fun loop(metres: Double, points: Int): Gpx {
        val radius = metres / 6.283185 / 111320
        return Gpx("Loop", List(points) {
            val a = 6.283185307 * it / (points - 1)
            GpxPoint(50 + radius * sin(a), 15 + radius * cos(a) / cos(Math.toRadians(50.0)), 700 + 300 * sin(a))
        })
    }

    @Test fun loopKeepsItsShape() {
        val r = RouteBuilder.build(loop(6_000.0, 400), nothing)
        assertTrue("${r.metres}", abs(r.metres - 6000) < 30)
        assertTrue("${r.kept.size}", r.kept.size in 20..200)
        assertEquals(0, r.kept.first())
        assertEquals(r.path.points.lastIndex, r.kept.last())
        assertTrue("climb ${r.climb}", r.climb!! in 580..600)
    }

    @Test fun longRoute() {
        val gpx = loop(40_000.0, 100_000)
        lateinit var r: RouteModel
        val ms = measureTimeMillis { r = RouteBuilder.build(gpx, Reference.near) }
        println("40 km route: ${r.tiles.have.size} tiles, ${gpx.points.size} points to ${r.kept.size}, $ms ms")
        assertTrue(ms < 20_000)
    }

    @Test fun simplifyingDoesNotOverflowTheStack() {
        val zigzag = Gpx(null, List(20_000) { GpxPoint(50 + it * 1e-5, 15 + (it % 2) * 1e-4, null) })
        assertTrue(RouteBuilder.build(zigzag, nothing).kept.size > 19_000)
    }

    @Test fun refusesRoutesWithoutLengthOrEnd() {
        assertThrows(GpxException::class.java) { RouteBuilder.build(line(Triple(50.0, 15.0, null), Triple(50.000001, 15.0, null)), nothing) }
        assertThrows(GpxException::class.java) { RouteBuilder.build(line(Triple(50.0, 15.0, null), Triple(54.0, 15.0, null)), nothing) }
    }

    @Test fun namesCannotBreakTheScript() {
        val evil = "a\"]] .. os.exit(3) --\\\n\t1ż"
        val dir = File(Reference.build, "names").apply { mkdirs() }
        File(dir, "trailmap.lua").writeText(TrailmapLua.write(RouteBuilder.build(line(Triple(50.0, 15.0, null), Triple(50.01, 15.0, null)).copy(name = evil), nothing)))
        val bytes = run(dir, "lua", "-e", "package.path = './?.lua'; io.write(table.concat({ require('trailmap').name:byte(1, -1) }, ' '))")
        assertEquals(evil.toByteArray().joinToString(" ") { (it.toInt() and 0xFF).toString() }, bytes)
    }
}
