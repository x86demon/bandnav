package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.cos

/** The places on the map. */
class MarksTest {
    private val route = RouteBuilder.build(Gpx("Made up", List(201) { GpxPoint(50 + it * 10 / 111320.0, 15.0, 500.0) }), Near(emptyList(), emptyList(), emptyList()))
    private var ids = 0L
    /** A place in metres east and north of the start of a route that goes 2 km north. */
    private fun poi(kind: String, x: Double, y: Double, name: String? = "a") = Poi(++ids, kind, name, null, 50 + y / 111320, 15 + x / (111320 * cos(Math.toRadians(50.0))))
    private fun find(vararg p: Poi, wish: Wish = Wish()) = Marks.find(route, p.toList(), wish)
    private fun clear(marks: List<Mark>, r: RouteModel) {
        for (m in marks) {
            val off = (0..r.metres step 2).minOf { r.path.at(it.toDouble()).to(m.at) }
            assertTrue("$m is $off m from the line", off >= 36.2)
            for (o in marks) if (o !== m) assertTrue("$m and $o", o.at.to(m.at) >= 50.5)
        }
    }

    @Test fun besideTheLineOnItsOwnSide() {
        for (x in listOf(-20.0, -5.0, 5.0, 20.0)) {
            val m = find(poi("alpine_hut", x, 1000.0)).single()
            assertEquals(Mark.Kind.HUT, m.kind)
            assertEquals("the side of $x", x > 0, m.at.x > 0)
            clear(listOf(m), route)
        }
        assertEquals("on the line", 1, find(poi("peak", 0.0, 1000.0)).size)
        with(find(poi("spring", 90.0, 700.0)).single().at) { assertEquals(90.0, x, 0.5); assertEquals(700.0, y, 0.5) }
    }

    @Test fun onlyNearTheRoute() {
        assertEquals(1, find(poi("viewpoint", 149.0, 1000.0)).size)
        assertEquals(0, find(poi("viewpoint", 153.0, 1000.0), poi("viewpoint", 0.0, 2200.0), poi("bench", 60.0, 500.0)).size)
    }

    @Test fun crowdedPlacesKeepTheHut() {
        val many = List(30) { poi("viewpoint", 60.0 + it % 5, 1000.0 + it) } + poi("alpine_hut", 62.0, 1010.0)
        val marks = Marks.find(route, many)
        assertEquals(Mark.Kind.HUT, marks.first().kind)
        assertTrue("${marks.size}", marks.size in 2..12)
        clear(marks, route)
        assertEquals("the order of the map does not matter", marks, Marks.find(route, many.reversed()))
        assertEquals(1, find(poi("shelter", 60.0, 500.0, null), poi("shelter", 60.0, 580.0, null)).size)
        assertEquals(2, find(poi("shelter", 60.0, 500.0, "a"), poi("shelter", 60.0, 580.0, "b")).size)
    }

    @Test fun inTheFileOnlyWhenWanted() {
        val near = Near(emptyList(), emptyList(), listOf(poi("waterfall", 90.0, 700.0)))
        val builder = FaceBuilder(assets(), Java2D)
        val drawn = builder.draw(route, near, Schemes.dark, Layers())
        assertEquals("return { { 90, 700, \"w\" } }\n", String(unpack(builder.pack("167220001", "x", drawn, marks = Marks.find(route, near.pois))).files.getValue("lua/marks.lua")))
        assertFalse("lua/marks.lua" in unpack(builder.pack("167220001", "x", drawn)).files)
        assertNull(Marks.toLua(emptyList()))
        for (base in Base.entries) for (k in Mark.Kind.entries) assertTrue("$base $k", "b${k.letter}.png" in assets().icons.getValue(base))
    }

    @Test fun onlyTheChosenKinds() {
        val all = arrayOf(poi("alpine_hut", 80.0, 300.0), poi("church", 80.0, 600.0), poi("supermarket", 80.0, 900.0), poi("monument", 80.0, 1200.0), poi("fast_food", 80.0, 1500.0))
        assertEquals("shops, monuments and food are not there unless wanted", listOf(Mark.Kind.HUT, Mark.Kind.CHURCH), find(*all).map { it.kind })
        assertEquals(listOf(Mark.Kind.MONUMENT, Mark.Kind.SHOP), find(*all, wish = Wish(setOf(Sight.SUPERMARKETS, Sight.MONUMENTS))).map { it.kind })
        assertEquals(emptyList<Mark>(), find(*all, wish = Wish(emptySet())))
        val crowd = arrayOf(poi("shop", 80.0, 500.0), poi("convenience", 82.0, 500.0), poi("mall", 84.0, 500.0))
        with(find(*crowd, wish = Wish(setOf(Sight.SHOPS, Sight.GROCERIES, Sight.MALLS))).first().at) { assertEquals("the mall gets its own place", 84.0, x, 0.5) }
    }

    @Test fun favouritesComeFirstAndKeepTheirNames() {
        val lidl = poi("supermarket", -250.0, 700.0, "Lidl")
        val far = poi("supermarket", 320.0, 900.0, "Lidl")
        val street = poi("convenience", 60.0, 400.0, "Lidlowa 5")
        val brand = poi("convenience", 60.0, 1500.0, "Our corner").copy(brand = "lidl")
        val hut = poi("alpine_hut", -250.0, 700.0, "Hut")
        val marks = find(hut, lidl, far, street, brand, wish = Wish(favourites = listOf("Lidl ")))
        assertEquals(listOf("Lidl", "Our corner"), marks.map { it.name })
        assertEquals(listOf(listOf(700), listOf(1500)), marks.map { it.passes })
        val close = List(4) { poi("convenience", 80.0, 300.0 + it * 200, "Żabka") }
        val chain = find(*close.toTypedArray(), wish = Wish(emptySet(), listOf("żabka")))
        assertEquals("all are told when near, the list has one in half a kilometre", listOf(true, false, false, true), chain.map { it.listed })
        assertEquals("return { { 80, 300, \"a\", \"Żabka\", 80, 300, { 300 }, true } }\n", Marks.toLua(chain.take(1)))
    }

    @Test fun pickedPlacesAreAlwaysThere() {
        val food = poi("restaurant", 10.0, 1000.0, "Inn \"By the brook\"")
        val other = List(20) { poi("alpine_hut", 40.0, 960.0 + it * 5) }
        val marks = find(food, *other.toTypedArray(), wish = Wish(picked = setOf(food.id)))
        assertEquals(food.name, marks.first().name)
        assertEquals(Mark.Kind.FOOD, marks.first().kind)
        clear(marks, route)
        assertTrue(Marks.toLua(marks)!!.contains("\\\"By the brook\\\""))
        assertEquals("not picked", 0, find(food).size)
    }

    /** There and back on the same path: the route passes the place twice. */
    @Test fun passedTwice() {
        val back = RouteBuilder.build(Gpx("x", List(401) { GpxPoint(50 + (if (it <= 200) it else 400 - it) * 10 / 111320.0, 15.0, 500.0) }), Near(emptyList(), emptyList(), emptyList()))
        val m = Marks.find(back, listOf(poi("supermarket", 60.0, 500.0, "Lidl")), Wish(favourites = listOf("Lidl"))).single()
        assertEquals(2, m.passes.size)
        assertEquals(500.0, m.passes[0].toDouble(), 5.0)
        assertEquals(3500.0, m.passes[1].toDouble(), 5.0)
    }

    @Test fun example() {
        val marks = Marks.find(Reference.route, Reference.near.pois)
        println("example: $marks")
        clear(marks, Reference.route)
        assertTrue(marks.any { it.kind == Mark.Kind.HUT } && marks.any { it.kind == Mark.Kind.WATER })
        File(Reference.build, "marks.lua").writeText(Marks.toLua(marks)!!)
    }
}
