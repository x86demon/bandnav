package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.cos
import kotlin.math.sin
import kotlin.system.measureTimeMillis

/** The turning map, the choices of the app, the forecast. */
class VersionFiveTest {
    private val nothing = Near(emptyList(), emptyList(), emptyList())

    /** Made up: corners in metres east and north of a point, walked in steps of 10 m. */
    private fun walk(vararg corners: Pair<Int, Int>): Gpx {
        val points = ArrayList<GpxPoint>()
        fun add(x: Double, y: Double) { points += GpxPoint(50 + y / 111320, 15 + x / (111320 * cos(Math.toRadians(50.0))), 500 + y / 20) }
        add(corners[0].first.toDouble(), corners[0].second.toDouble())
        for ((a, b) in corners.toList().zipWithNext()) {
            val steps = maxOf(1, (Math.hypot((b.first - a.first).toDouble(), (b.second - a.second).toDouble()) / 10).toInt())
            for (i in 1..steps) add(a.first + (b.first - a.first) * i / steps.toDouble(), a.second + (b.second - a.second) * i / steps.toDouble())
        }
        return Gpx("Made up", points)
    }

    /** East, north, west, then south over the start and on: the four sides are up one after the other. */
    private val crossing = walk(0 to 0, 700 to 0, 700 to 600, 0 to 600, 0 to -700, -600 to -700, -600 to -100, 500 to 400)
    private val zigzag = walk(0 to 0, 300 to 250, 310 to 700, 800 to 650, 780 to 100, 1300 to 90, 1250 to 130, 1900 to 900, 1890 to 300)
    private val straight = walk(0 to 0, 0 to 1500)

    private fun python(gpx: Gpx, near: File, choice: MapChoice): String {
        val dir = File(Reference.build, "python").apply { deleteRecursively(); mkdirs() }
        val input = File(dir, "route.gpx").apply {
            writeText("<gpx><trk><name>${gpx.name}</name><trkseg>" + gpx.points.joinToString("") { "<trkpt lat=\"${it.lat}\" lon=\"${it.lon}\"><ele>${it.ele}</ele></trkpt>" } + "</trkseg></trk></gpx>")
        }
        val process = ProcessBuilder("python3", "-I", "-B", File(Reference.hike, "tools/route.py").path, input.path, near.path, dir.path)
            .redirectErrorStream(true).apply { environment()["MAPS"] = choice.name.lowercase() }.start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { output }
        return File(dir, "trailmap.lua").readText()
    }

    @Test fun everyChoiceAsThePython() {
        val empty = File(Reference.build, "nothing.json").apply { writeText("""{"ways":[],"rels":{},"water":[],"pois":[]}""") }
        for (choice in MapChoice.entries) {
            println("example ${choice.name}: " + sameTrailmap(python(Reference.gpx, File(Reference.work, "near.json"), choice), TrailmapLua.write(Reference.route, choice = choice)))
            for (gpx in listOf(crossing, zigzag, straight)) sameTrailmap(python(gpx, empty, choice), TrailmapLua.write(RouteBuilder.build(gpx, nothing), choice = choice))
        }
    }

    @Test fun planAndTilesOfEachChoice() {
        val r = RouteBuilder.build(crossing, nothing)
        assertEquals(setOf(0, 90, 180, 270), r.plan.map { it.up }.toSet())
        assertTrue(r.plan.zipWithNext().all { (a, b) -> a.from < b.from && a.up != b.up })
        val both = r.maps(MapChoice.BOTH)
        val route = r.maps(MapChoice.ROUTE)
        val north = r.maps(MapChoice.NORTH)
        assertTrue(both.north && !route.north && north.north)
        assertEquals(setOf(90, 180, 270), both.turned.keys)
        assertEquals(both.plan, route.plan)
        assertTrue(north.plan.isEmpty() && north.turned.isEmpty())
        assertEquals(r.tiles.have, north.tiles)
        assertEquals(both.tiles, (north.tiles + route.tiles).distinct().sorted())
        assertEquals(listOf(Turning(0, 0)), RouteBuilder.build(straight, nothing).plan)
        assertTrue("  north = true, plan = {  },\n  turned = {  },\n" in TrailmapLua.write(r, choice = MapChoice.NORTH))
    }

    @Test fun aRouteOf300km() {
        val radius = 299_000 / 6.283185 / 111320
        val loop = Gpx("Long", List(60_000) {
            val a = 6.283185307 * it / 59_999
            GpxPoint(50 + radius * sin(a), 15 + radius * cos(a) / cos(Math.toRadians(50.0)), 700 + 300 * sin(a * 40))
        })
        lateinit var r: RouteModel
        lateinit var text: String
        val ms = measureTimeMillis { r = RouteBuilder.build(loop, nothing); text = TrailmapLua.write(r) }
        println("300 km: ${r.metres} m, plan of ${r.plan.size}, ${MapChoice.entries.joinToString { c -> r.maps(c).let { "$c ${it.tiles.size + it.turned.values.sumOf { t -> t.size }}" } }} tiles, ${text.length} characters, $ms ms")
        assertTrue("$ms ms", ms < 20_000)
    }

    private fun pixels(png: ByteArray) = ImageIO.read(png.inputStream()).let { it.getRGB(0, 0, it.width, it.height, null, 0, it.width) }

    @Test fun tilesAreTurnedAsByTheScriptOfTheWatchface() {
        val r = RouteBuilder.build(crossing, nothing)
        var draws = 0
        val counting = Rasteriser { d, x, y, w, h -> if (w == TileGrid.TILE && h == TileGrid.TILE) draws++; Java2D.draw(d, x, y, w, h) }
        val steps = ArrayList<Float>()
        val face = unpack(FaceBuilder(assets(), counting).build("167220001", "x", r, nothing, Schemes.dark, Layers(), stamp = 5, progress = steps::add))
        val maps = r.maps()
        val names = maps.tiles.map { "t$it" } + maps.turned.flatMap { (up, ids) -> ids.map { "${"tuvw"[up / 90]}$it" } }
        assertEquals(names.map { "lua/$it.png" }.toSet(), face.files.keys.filter { Regex("lua/[tuvw]\\d+\\.png").matches(it) }.toSet())
        assertEquals((maps.tiles + maps.turned.values.flatten()).toSet().size, draws)
        assertEquals(names.size, steps.size)
        assertTrue(steps.zipWithNext().all { (a, b) -> a < b } && steps.last() == 1f)

        val dir = File(Reference.build, "turned").apply { deleteRecursively(); mkdirs() }
        val map = MapDrawing.map(r, nothing, Schemes.dark, Layers())
        for ((up, clockwise) in listOf(90 to 270, 180 to 180, 270 to 90)) {
            // A tile with the route on it, so that a wrong direction shows.
            val t = maps.turned.getValue(up).maxBy { pixels(face.files.getValue("lua/${"tuvw"[up / 90]}$it.png")).toSet().size }
            val flat = IndexedPng.encode(Java2D.draw(map, t % r.tiles.cols * 180, t / r.tiles.cols * 180, 180, 180), 180, 180, 64)
            File(dir, "t.png").writeBytes(flat)
            run(dir, "magick", "t.png", "-rotate", "$clockwise", "+repage", "PNG8:turned.png")
            assertArrayEquals("up $up", pixels(File(dir, "turned.png").readBytes()), pixels(face.files.getValue("lua/${"tuvw"[up / 90]}$t.png")))
        }
    }

    @Test fun setupAndForecastFiles() {
        assertEquals(
            "return { stamp = \"1798000000123\", map = \"route\", gps = \"always\", vibration = true, screens = { overview = true, turn = true, ahead = true, trip = true, settings = true } }\n",
            Setup().toLua(1798000000123, MapChoice.BOTH),
        )
        val other = Setup(Gps.SCREEN, false, Screens(false, false, true, false, true))
        assertEquals(
            "return { stamp = \"7\", map = \"north\", gps = \"screen\", vibration = false, screens = { overview = false, turn = false, ahead = true, trip = false, settings = true } }\n",
            other.toLua(7, MapChoice.NORTH),
        )
        assertTrue("map = \"route\"" in other.toLua(7, MapChoice.ROUTE))
        assertEquals(
            "return { from = 1798000000, { 4, \"r\" }, { -3 }, false, { 0 } }\n",
            Forecast(1798000000, listOf(Sky(4, 'r'), Sky(-3, null), null, Sky(0, '"'))).toLua(),
        )
        assertNull(Forecast(0, emptyList()).toLua())
        assertNull(Forecast(0, List(5) { null }).toLua())
        assertEquals(72, Forecast(0, List(100) { Sky(it, 'c') }).toLua()!!.count { it == 'c' })
    }

    @Test fun aForecastIsAddedToAFinishedFile() {
        val r = RouteBuilder.build(straight, nothing)
        val builder = FaceBuilder(assets(), Java2D)
        val drawn = builder.draw(r, nothing, Schemes.light, Layers())
        val forecast = Forecast(1798000000, listOf(Sky(4, 'r')))
        val plain = builder.pack("167220001", "Śnieżka", drawn, stamp = 9)
        val full = builder.pack("167220001", "Śnieżka", drawn, forecast = forecast, stamp = 9)
        assertFalse("lua/forecast.lua" in unpack(plain).files)
        assertArrayEquals(full, FacePacker.put(plain, "lua/forecast.lua", forecast.toLua()!!.toByteArray()))
        assertArrayEquals(full, FacePacker.put(full, "lua/forecast.lua", forecast.toLua()!!.toByteArray()))
        assertThrows(FaceException::class.java) { FacePacker.put(full.copyOf(full.size - 4), "lua/forecast.lua", ByteArray(1)) }
    }

    @Test fun sizesOfTheExample() {
        val builder = FaceBuilder(assets(), Java2D)
        builder.build("167220001", "x", Reference.route, Reference.near, Schemes.dark, Layers()) // warm up
        for (choice in MapChoice.entries) {
            lateinit var face: ByteArray
            val ms = measureTimeMillis { face = builder.build("167220001", "x", Reference.route, Reference.near, Schemes.dark, Layers(), map = choice) }
            FacePacker.check(face)
            println("example ${choice.name}: ${face.size} bytes, ${unpack(face).files.keys.count { Regex("lua/[tuvw]\\d+\\.png").matches(it) }} tiles, $ms ms")
        }
    }

    /** The real scripts with every combination of screens and every map: each picture they show must be in the file. */
    @Test fun scriptsRunWithEveryChoice() {
        val r = RouteBuilder.build(crossing, nothing)
        val builder = FaceBuilder(assets(), Java2D)
        for (choice in MapChoice.entries) {
            val drawn = builder.draw(r, nothing, Schemes.dark, Layers(), choice = choice)
            val dir = File(Reference.build, "choices/${choice.name}").apply { deleteRecursively(); mkdirs() }
            File(Reference.hike, "tests/mock.lua").copyTo(File(dir, "mock.lua"))
            for (bits in 0 until 32) {
                val screens = Screens(bits and 1 != 0, bits and 2 != 0, bits and 4 != 0, bits and 8 != 0, bits and 16 != 0)
                val face = unpack(builder.pack("167220001", "x", drawn, Setup(screens = screens), Forecast(1797998400, List(72) { Sky(7, 'r') }), stamp = bits + 1L))
                for ((name, content) in face.files) File(dir, name.removePrefix("lua/")).writeBytes(content)
                File(dir, "check.lua").writeText(CHECK)
                run(dir, "lua", "check.lua", choice.name.lowercase())
            }
        }
    }

    private companion object {
        val CHECK = """
            package.path = "./?.lua;" .. package.path
            local M = require("mock")
            M.turns = true
            local choice = ...
            dofile("main.lua")
            local map, setup = require("trailmap"), require("setup")
            local function screen()
              local s = M.texts()
              assert(not s:find("Error"), s)
              if s:find("Tap here for the map") then return "settings" elseif M.find("/?h%d+%.png") then return "turn" elseif s:find("Arrive in") then return "trip"
              elseif s:find("of %d+%.%d km") then return "overview" elseif s:find("Finish") then return "ahead" end
              return "map"
            end
            local function pictures()
              for _, w in ipairs(M.widgets) do
                if w.kind == "image" and M.visible(w) then
                  local f = io.open(w.p.src, "rb"); assert(f, "missing " .. w.p.src); f:close()
                end
              end
            end
            local want = { "map" }
            for _, k in ipairs { "overview", "turn", "ahead", "trip", "settings" } do if setup.screens[k] then want[#want + 1] = k end end
            for i = 1, #want + 1 do
              local name = want[(i - 1) % #want + 1]
              assert(screen() == name, "screen " .. i .. " is " .. screen() .. " instead of " .. name .. ": " .. M.texts())
              pictures()
              if name == "trip" then assert(M.texts():find("7°"), "forecast") end
              if name == "settings" then assert(M.texts():find("Map |") and (M.find("/?d[an]%.png") == nil) == (choice == "both"), "the map button is pale without a choice: " .. M.texts()) end
              if i <= #want then M.tap(480) end
            end
            -- Along the whole route on the map, so that every tile it asks for is there.
            local used = {}
            for i = 2, #map.pts do
              local a, b = map.pts[i - 1], map.pts[i]
              for k = 0, 4 do
                M.now = M.now + 5
                M.place(map, a[1] + (b[1] - a[1]) * k / 5, a[2] + (b[2] - a[2]) * k / 5, math.deg(math.atan(b[1] - a[1], b[2] - a[2])) % 360)
                M.timer.cb()
                assert(not M.texts():find("Error"), M.texts())
                pictures()
                for _, l in ipairs { "t", "u", "v", "w" } do if M.find("^" .. l .. "%d") then used[l] = true end end
              end
            end
            if choice == "north" then assert(used.t and not (used.u or used.v or used.w)) else assert(used.t and used.u and used.v and used.w, "not all sides were up") end
        """.trimIndent()
    }
}
