package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Names of streets and landmarks: made up, and a walk through the centre of Prague. */
class StreetsTest {
    private val k = 111320 * Math.cos(Math.toRadians(50.0))
    private fun line(vararg p: Pair<Int, Int>) = Coords(DoubleArray(p.size) { 50 + p[it].second / 111320.0 }, DoubleArray(p.size) { 15 + p[it].first / k })
    private fun way(name: String?, vararg p: Pair<Int, Int>) = Way(0, "residential", emptySet(), LongArray(p.size), line(*p), name)
    private fun walk(ways: List<Way>, vararg p: Pair<Int, Int>): RouteModel {
        val points = p.toList().zipWithNext().flatMap { (a, b) -> List(50) { a.first + (b.first - a.first) * it / 50.0 to a.second + (b.second - a.second) * it / 50.0 } } + p.last().let { it.first.toDouble() to it.second.toDouble() }
        return RouteBuilder.build(Gpx("x", points.map { GpxPoint(50 + it.second / 111320, 15 + it.first / k, 100.0) }), Near(ways, emptyList(), emptyList()))
    }
    private fun names(r: RouteModel) = r.streets.map { Triple(it.name, it.from, it.to) }

    @Test fun besideTheStreetAndRoundTheCorner() {
        val r = walk(listOf(way("Długa", 12 to -20, 12 to 500), way("Krótka", -100 to 300, 400 to 300), way("Poprzeczna", -50 to 150, 80 to 150)), 0 to 0, 0 to 292, 300 to 292)
        assertEquals(listOf("Długa", "Krótka"), r.streets.map { it.name })
        assertEquals(292.0, r.streets[1].from.toDouble(), 15.0)
        assertEquals(0, r.streets[0].from); assertEquals(r.streets[0].to, r.streets[1].from); assertEquals(592.0, r.streets[1].to.toDouble(), 1.1)
        assertEquals("return { { 0, \"Długa\" }, { ${r.streets[1].from}, \"Krótka\" } }\n", StreetFinder.toLua(r.streets))
    }

    @Test fun gapsAndNothing() {
        assertEquals("a crossing", listOf(Triple("A", 0, 400)), names(walk(listOf(way("A", 0 to 0, 0 to 180), way(null, 0 to 180, 0 to 215), way("A", 0 to 215, 0 to 400)), 0 to 0, 0 to 400)))
        val r = walk(listOf(way("A", 0 to 0, 0 to 150), way("B", 0 to 300, 0 to 400)), 0 to 0, 0 to 400)
        assertEquals(listOf("A", null, "B"), r.streets.map { it.name })
        assertTrue(StreetFinder.toLua(r.streets)!!.contains(", \"\" }"))
        assertEquals("a few steps", listOf("A"), walk(listOf(way("A", 0 to 0, 0 to 200), way("B", 0 to 200, 0 to 215), way("A", 0 to 215, 0 to 400)), 0 to 0, 0 to 400).streets.map { it.name })
        assertEquals("only crossed", emptyList<Street>(), walk(listOf(way("A", -50 to 100, 50 to 100)), 0 to 0, 0 to 400).streets)
        assertNull(StreetFinder.toLua(emptyList()))
    }

    @Test fun cityWalk() {
        assertTrue(RegionFile(City.file).use { it.info.streets!! } > 1000)
        val near = City.near
        val r = RouteBuilder.build(City.gpx, near)
        println("streets found: " + names(r))
        assertTrue(r.streets.map { it.name }.containsAll(listOf("Karlova", "Karlův most", "Mostecká")))
        assertTrue("no landmarks in the list of places", r.points.none { it.kind in setOf("church", "station", "museum", "castle", "park") })
        val marks = Marks.find(r, near.pois)
        println("marks: " + marks.groupingBy { it.kind }.eachCount() + ", landmarks near: " + near.pois.groupingBy { it.kind }.eachCount())
        assertTrue(marks.any { it.kind == Mark.Kind.CHURCH })
        File(Reference.build, "city-streets.lua").writeText(StreetFinder.toLua(r.streets)!!)
    }
}
