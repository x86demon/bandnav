package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.system.measureTimeMillis

/** The region of the reference route, prepared once for all tests. */
object Region {
    val pbf = File(Reference.root, "demo/data/kralovehradecky.osm.pbf")
    val near: Near by lazy {
        val small = File(Reference.build, "region.bnr")
        System.gc()
        var peak = 0L
        val watch = Thread { while (true) { peak = maxOf(peak, Runtime.getRuntime().run { totalMemory() - freeMemory() }); Thread.sleep(20) } }
        watch.isDaemon = true
        watch.start()
        var last = 0f
        lateinit var info: RegionInfo
        val ms = measureTimeMillis { info = RegionShrinker().shrink(pbf, small, { assertTrue(it >= last && it <= 1.0001f); last = it }, { false }) }
        assertTrue("progress ended at $last", last > 0.999f)
        println("region: $ms ms, heap at most ${peak / 1_000_000} MB with garbage, limit ${Runtime.getRuntime().maxMemory() / 1_000_000} MB, $info")
        RegionFile(small).use {
            assertEquals(info, it.info)
            lateinit var near: Near
            val load = measureTimeMillis { near = it.near(Box.around(Reference.gpx.points)) }
            println("near: ${near.ways.size} ways, ${near.water.size} streams, ${near.pois.size} points, ${near.forests.size} forests, ${near.buildings.size} buildings, $load ms")
            near
        }
    }
}

/** The middle of Prague. */
object City {
    val file: File by lazy { File(Reference.build, "city.bnr").also { RegionShrinker().shrink(File(Reference.root, "demo/data/praha.osm.pbf"), it, {}, { false }) } }
    val gpx: Gpx by lazy { File(Reference.root, "demo/routes/praha.gpx").inputStream().use(GpxReader::read) }
    val near: Near by lazy { RegionFile(file).use { it.near(Box.around(gpx.points)) } }
}

/** The real extract against the choice that watchface/tools/near.py made from it. */
class RegionTest {
    private val near = Region.near

    private fun same(a: Coords, b: Coords) = a.lat.contentEquals(b.lat) && a.lon.contentEquals(b.lon)

    @Test fun waysAndTrailsAreTheSame() {
        val want = Reference.near.ways
        assertEquals(want.size, near.ways.size)
        val uses = want.flatMap { it.nodes.asList() }.groupingBy { it }.eachCount()
        for ((w, g) in want.zip(near.ways)) {
            assertEquals(w.highway, g.highway)
            assertEquals(w.trails, g.trails)
            assertEquals(w.nodes.size, g.nodes.size)
            for ((a, b) in w.nodes.zip(g.nodes)) if (b != 0L || uses.getValue(a) > 1) assertEquals(a, b)
            assertTrue("way ${g.id}", same(w.line, g.line))
        }
    }

    @Test fun streamsAreTheSame() {
        assertEquals(Reference.near.water.size, near.water.size)
        for ((w, g) in Reference.near.water.zip(near.water)) assertTrue("stream ${g.id}", same(w.line, g.line))
    }

    @Test fun pointsAreTheSame() {
        // near.py knows no landmarks and shops.
        val got = near.pois.filter { it.kind in setOf("peak", "saddle", "spring", "alpine_hut", "wilderness_hut", "viewpoint", "shelter", "waterfall") }
        fun same(a: Poi, b: Poi) = a.kind == b.kind && a.name == b.name && a.ele == b.ele && kotlin.math.abs(a.lat - b.lat) < 1e-7 && kotlin.math.abs(a.lon - b.lon) < 1e-7
        val want = Reference.near.pois
        assertEquals(want.map { listOf(it.kind, it.name, it.ele) }, got.map { listOf(it.kind, it.name, it.ele) })
        for ((w, g) in want.zip(got)) { assertEquals(w.lat, g.lat, 1e-7); assertEquals(w.lon, g.lon, 1e-7) }
    }

    /** The middle of a city, where there are many. */
    @Test fun shopsAndFoodHaveTheirFacts() {
        assertTrue(RegionFile(City.file).use { it.info.shops })
        val near = City.near
        val route = RouteBuilder.build(City.gpx, near)
        val began = System.nanoTime()
        val marks = Marks.find(route, near.pois, Wish(Sight.entries.toSet(), listOf("Albert", "Billa")))
        val toEat = Places.toEat(route, near.pois)
        println("city: ${near.pois.size} places, ${marks.size} marks, ${marks.count { it.name != null }} favourites, ${toEat.size} to eat, ${(System.nanoTime() - began) / 1_000_000} ms, lua ${Marks.toLua(marks)!!.length} bytes")
        assertTrue(marks.any { it.name != null } && toEat.size > 50)
        val shops = near.pois.filter { it.kind in setOf("mall", "supermarket", "convenience", "market", "shop") }
        val food = near.pois.filter { it.kind in Places.FOOD }
        println("shops ${shops.size}, food ${food.size}, brands ${shops.count { it.brand != null }}, hours ${food.count { it.hours != null }}, read ${food.count { f -> f.hours?.let(OpeningHours::parse) != null }}")
        assertTrue(shops.size > 10 && food.size > 100)
        assertTrue("most hours can be read", food.count { it.hours != null && OpeningHours.parse(it.hours!!) != null } > food.count { it.hours != null } * 0.7)
        assertTrue("all have a name", (shops + food).none { it.name.isNullOrBlank() })
        assertTrue(shops.any { it.brand != null } && food.any { it.hours != null } && food.any { it.cuisine != null } && food.any { it.takeaway != null })
    }

    @Test fun sameWatchfaceData() = assertEquals(TrailmapLua.write(Reference.route), TrailmapLua.write(RouteBuilder.build(Reference.gpx, near)))

    @Test fun canBeCancelled() {
        val out = File(Reference.build, "cancelled.bnr")
        var calls = 0
        assertThrows(CancellationException::class.java) { RegionShrinker().shrink(Region.pbf, out, {}, { ++calls > 50 }) }
        assertFalse(out.exists())
        assertFalse(File(out.path + ".part").exists())
    }
}
