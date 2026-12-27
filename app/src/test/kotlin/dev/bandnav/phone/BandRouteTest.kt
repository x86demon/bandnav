package dev.bandnav.phone

import dev.bandnav.core.*
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

object Hike {
    val root = File(System.getProperty("bandnav.root")!!, "watchface")
    val gpx = File(root, "work/route.gpx").inputStream().use(GpxReader::read)
    val route: RouteModel by lazy { RouteBuilder.build(gpx, near()) }

    /** The map around the route as the tools on the PC wrote it; see Support.kt of the core. */
    private fun near(): Near {
        val map = Json.parseToJsonElement(File(root, "work/near.json").readText()).jsonObject
        fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull
        fun line(g: JsonArray) = Coords(DoubleArray(g.size) { g[it].jsonArray[0].jsonPrimitive.double }, DoubleArray(g.size) { g[it].jsonArray[1].jsonPrimitive.double })
        val trails = map.getValue("rels").jsonObject.mapValues { (_, r) -> Trail.of(r.jsonObject.text("osmc:symbol"), r.jsonObject.text("colour")) }
        return Near(
            map.getValue("ways").jsonArray.mapIndexed { i, w ->
                val g = w.jsonObject.getValue("g").jsonArray
                Way(i.toLong(), w.jsonObject.text("highway"), w.jsonObject.getValue("rels").jsonArray.mapNotNull { trails[it.jsonPrimitive.content] }.toSet(), LongArray(g.size) { g[it].jsonArray[2].jsonPrimitive.long }, line(g))
            },
            emptyList(),
            map.getValue("pois").jsonArray.mapIndexed { i, p ->
                val at = p.jsonObject.getValue("at").jsonArray
                Poi(i.toLong(), p.jsonObject.text("kind")!!, p.jsonObject.text("name"), p.jsonObject.text("ele"), at[0].jsonPrimitive.double, at[1].jsonPrimitive.double)
            },
        )
    }
}

class BandRouteTest {
    /** The preview has to say what the watchface says: asks the real scripts every 20 m. */
    @Test fun sameAnswersAsTheWatchface() {
        val dir = kotlin.io.path.createTempDirectory("bandroute").toFile()
        try {
            File(dir, "trailmap.lua").writeText(TrailmapLua.write(Hike.route))
            // A place that is passed, one only on the map and one that is told but not in the list.
            val streets = Hike.route.turns.mapIndexed { i, t -> Street(if (i % 4 == 3) null else "Street $i", t.at.toInt() + i % 3 * 20 - 20, Hike.route.metres) }
            val marks = listOf(Mark(Mark.Kind.HUT, Pos(0.0, 0.0)), Mark(Mark.Kind.FOOD, Pos(1.0, 2.0), "Inn", Pos(1.0, 2.0), listOf(503, 2207), true), Mark(Mark.Kind.SHOP, Pos(1.0, 2.0), "Shop", Pos(1.0, 2.0), listOf(611), false))
            File(dir, "marks.lua").writeText(Marks.toLua(marks)!!)
            File(dir, "ask.lua").writeText("""
                package.path = "${Hike.root}/src/?.lua;$dir/?.lua"
                local trail, ahead, trip, map = require("trail"), require("ahead"), require("trip"), require("trailmap")
                local streets = { ${streets.joinToString { "{ ${it.from}, \"${it.name.orEmpty()}\" }" }} }
                local points = ahead.points(map, ahead.legs(map), map.points, require("marks"))
                for s = 0, map.total, 20 do
                  -- locate without the search: the place is known
                  local r = { along = s, left = map.total - s, turn = 14, turn_in = map.total - s }
                  for i, c in ipairs(map.sections) do
                    if s < c.to or i == #map.sections then
                      r.colour = c.colour
                      if map.sections[i + 1] then r.next_colour, r.next_in = map.sections[i + 1].colour, c.to - s end
                      break
                    end
                  end
                  for _, t in ipairs(map.turns) do if t.at >= s - 8 then r.turn, r.turn_in = t.action, math.max(0, t.at - s); break end end
                  local action, dist, change = trail.manoeuvre(r, map.turns)
                  local h = trail.height(map, s)
                  local line = { s, r.colour, action, trail.metres(dist), change or "-", h.now, h.up, ahead.seconds(map, 0, s), ahead.seconds(map, s, map.total) }
                  for _, p in ipairs(ahead.list(map, points, r, 4)) do line[#line + 1] = p.kind .. " " .. trail.metres(math.max(0, p.at - s)) end
                  local p = ahead.place(points, s)
                  line[#line + 1] = p and trip.cut(p.name or p.kind, 24, 240 - trip.width(trail.metres(p.at - s), 24)) or "none"
                  local a = ahead.after(map, streets, s + dist, change)
                  line[#line + 1] = a and table.concat({ a.colour, a.street or "-", trail.metres(a.metres), a.action, a.next_colour or "-", a.next_street or "-" }, " ") or "end"
                  local n = ahead.near(require("marks"), s)
                  line[#line + 1] = n and n[4] or "-"
                  print(table.concat(line, "|"))
                end
            """.trimIndent())
            val process = ProcessBuilder("lua", "$dir/ask.lua").redirectErrorStream(true).start()
            val expected = process.inputStream.bufferedReader().readLines()
            assertEquals(expected.joinToString("\n"), 0, process.waitFor())

            val band = BandRoute(Hike.route, streets = streets)
            band.marks = marks
            val total = Hike.route.metres
            val actual = (0..total step 20).map { s ->
                val along = s.toDouble()
                val m = band.manoeuvre(along)
                val h = band.heights(along)!!
                (listOf(s, band.here(along).trail.key, m.action, BandRoute.metres(m.metres), m.change?.key ?: "-", h.now, h.up, band.seconds(0.0, along), band.seconds(along, total.toDouble())) +
                    band.ahead(along, 4).map { it.kind.name.lowercase() + " " + BandRoute.metres(maxOf(0.0, it.at - along)) } +
                    (band.place(along)?.let { p -> BandText.cut(p.name ?: p.kind.name.lowercase(), 24, 240 - BandText.width(BandRoute.metres(p.at - along), 24)) } ?: "none") +
                    (band.after(along + m.metres, m.change)?.let { "${it.trail.key} ${it.street ?: "-"} ${BandRoute.metres(it.metres)} ${it.action} ${it.nextTrail?.key ?: "-"} ${it.nextStreet ?: "-"}" } ?: "end") + (band.near(along)?.name ?: "-")).joinToString("|")
            }
            assertTrue(expected.size > 300 && expected.any { it.endsWith("|Inn") } && expected.any { it.endsWith("|Shop") } && expected.any { "pick" in it })
            assertEquals(expected.joinToString("\n"), actual.joinToString("\n"))
            println("band: ${actual.size} places say the same as the scripts")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun notesWithoutAClimb() {
        fun note(vararg ele: Double?) = climbNote(RouteBuilder.build(Gpx(null, ele.mapIndexed { i, e -> GpxPoint(50.0 + i * 0.001, 15.0, e) }), Near(emptyList(), emptyList(), emptyList())))
        assertEquals(null, climbNote(Hike.route))
        assertEquals("Flat route, no climb view", note(117.0, 121.9, 118.0))
        assertEquals("No heights in this file, no climb view", note(100.0, null, 300.0))
    }

    @Test fun routeWithoutMapOrHeights() {
        val route = RouteBuilder.build(Gpx(null, List(50) { GpxPoint(50.0 + it * 0.0005, 15.0, null) }), Near(emptyList(), emptyList(), emptyList()))
        val band = BandRoute(route)
        assertEquals(null, band.heights(100.0))
        assertEquals(listOf(BandRoute.Kind.FINISH), band.ahead(0.0, 4).map { it.kind })
        assertTrue(band.showcase in 0.0..route.metres.toDouble())
    }
}
