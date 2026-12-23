package dev.bandnav.phone

import dev.bandnav.core.GpxPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionIndexTest {
    private fun square(id: String, west: Double, east: Double, parent: String? = null, name: String = id, hole: String = "") =
        """{"properties":{"id":"$id","name":"$name","parent":${parent?.let { "\"$it\"" }},"urls":{"pbf":"https://download.geofabrik.de/$id-latest.osm.pbf"}},"geometry":{"type":"MultiPolygon","coordinates":[[[[$west,50],[$east,50],[$east,51],[$west,51],[$west,50]]$hole]]}}"""

    private val index = RegionIndex.parse("""{"type":"FeatureCollection","features":[${listOf(
        square("land", 10.0, 20.0, "world", hole = ",[[18,50.4],[19,50.4],[19,50.6],[18,50.6],[18,50.4]]"), square("world", 0.0, 40.0), square("left", 10.0, 15.05, "land", "Lewy<br />(Left Part)"), square("right", 14.95, 20.0, "land"),
        """{"properties":{"id":"no-file","name":"x"},"geometry":null}""",
    ).joinToString(",")}]}""")

    private fun walk(vararg lon: Double) = lon.map { GpxPoint(50.5, it, null) }
    private fun ask(route: List<GpxPoint>, vararg installed: String) = index.cover(route, installed.toSet())
    private fun List<Region>.ids() = map { it.id }.toSet()

    @Test fun newestMap() {
        fun remote(day: String) = Remote("https://download.geofabrik.de/europe/poland/left-$day.osm.pbf", 1, null, "")
        fun installed(date: String, buildings: Int? = 5, streets: Int? = 5, shops: Boolean? = true) = Installed("left", "Left", "", 1, date, 0, buildings, streets, shops)
        assertEquals("2026-12-22", mapDate(remote("261222").url))
        assertTrue(installed("2026-12-22").isNewest(remote("261222")))
        assertEquals("a newer one", false, installed("2026-12-21").isNewest(remote("261222")))
        assertEquals("prepared without buildings", false, installed("2026-12-22", null).isNewest(remote("261222")))
        assertEquals("prepared without street names", false, installed("2026-12-22", streets = null).isNewest(remote("261222")))
        assertEquals("prepared without shops", false, installed("2026-12-22", shops = null).isNewest(remote("261222")))
        assertEquals("no date known", false, installed("").isNewest(remote("latest")))
        val zone = java.time.ZoneId.of("Europe/Warsaw")
        fun at(s: String) = java.time.Instant.parse(s).toEpochMilli()
        assertEquals("19:12", downloadedToday(at("2026-12-23T18:12:00Z"), at("2026-12-23T22:30:00Z"), zone))
        assertEquals("the next day", null, downloadedToday(at("2026-12-23T18:12:00Z"), at("2026-12-23T23:30:00Z"), zone))
    }

    @Test fun namesAndPlaces() {
        assertEquals("Left Part", index["left"]!!.name)
        assertEquals("Lewy", index["left"]!!.local)
        assertEquals("world, land", index.place(index["left"]!!))
        assertEquals(4, index.regions.size)
        assertEquals("lodz", plain("Łódź"))
    }

    @Test fun smallestRegionForEachPart() {
        assertEquals(setOf("left"), ask(walk(11.0, 12.0)).missing.ids())
        assertEquals(setOf("left", "right"), ask(walk(14.0, 16.0)).missing.ids())
        // In the strip where both borders overlap one of them is enough.
        assertEquals(setOf("right"), ask(walk(14.98, 15.0, 15.5)).missing.ids())
        assertEquals(setOf("left"), ask(walk(14.0, 15.0)).missing.ids())
    }

    @Test fun usesWhatIsThere() {
        assertEquals(setOf("right"), ask(walk(14.0, 16.0), "left").missing.ids())
        val whole = ask(walk(14.0, 16.0), "land")
        assertTrue(whole.missing.isEmpty())
        assertEquals(setOf("land"), whole.installed.ids())
        assertTrue(ask(walk(30.0), "land").installed.isEmpty())
        assertTrue(ask(walk(50.0)).unknown)
        assertTrue(!index["land"]!!.contains(50.5, 18.5) && index["land"]!!.contains(50.3, 18.5))
    }

    @Test fun longRoutesAreReadInPieces() {
        val route = List(1000) { GpxPoint(50 + it * 0.001, 15.0, null) }
        val pieces = Regions.pieces(route)
        assertEquals(7, pieces.size)
        assertEquals(route.last(), pieces.last().last())
        for ((a, b) in pieces.zipWithNext()) assertEquals(a.last(), b.first())
        assertEquals(1, Regions.pieces(Hike.gpx.points).size)
    }
}
