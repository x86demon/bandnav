package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** What the app writes, read by phone.lua of the watchface. */
class PhonePlaceTest {
    private val lua = File(System.getProperty("bandnav.root")!!, "watchface/src")

    private fun route(size: Int) = FaceRoute.read(
        """
        |  lat0 = 50.7, lon0 = 15.7, kx = 70500.5, ky = 111320.0,
        |  pts = { {0.0,0.0,0},{$size.4,-812.3,$size} },
        |  left = 0, total = $size,
        |  sections = { { colour = "red", from = 0, to = $size } },
        |  turns = {},
        """.trimMargin(), null)!!

    @Test fun theWatchfaceReadsIt() {
        for (size in listOf(900, 15_000, 63_000)) {
            val r = route(size)
            val place = PhonePlace(r)
            val lines = ArrayList<String>()
            for (i in 0 until 600) {
                val x = -4000.0 + (i * 7919L) % (size + 8000)
                val y = -4500.0 + (i * 3571L) % 8000
                val now = 1_790_000_000L + i * 13
                val v = place.values(50.7 + y / 111320.0, 15.7 + x / 70500.5, now)
                assertTrue("$v", v.air in 0..9999 && v.uv in 40..999 && v.temp in 0..199 && v.humidity in 0..996)
                lines += "{ ${v.air}, ${v.uv}, ${v.temp}, ${v.humidity}, $x, $y, $now }"
            }
            val friends = (0 until 400).map { i ->
                val x = -4000.0 + (i * 7919L) % (size + 8000)
                val y = -4500.0 + (i * 3571L) % 8000
                val heard = 1_790_000_000L + i * 97
                val v = place.lost(i % 8 + 1, 50.7 + y / 111320.0, 15.7 + x / 70500.5, heard)
                assertTrue("$v", v.air in 0..9999 && v.uv in 40..999 && v.temp in 0..199 && v.humidity in 0..996)
                "{ ${v.air}, ${v.uv}, ${v.temp}, ${v.humidity}, $x, $y, $heard, ${i % 8 + 1} }"
            }
            val back = PhonePlace.back(8)
            val end = PhonePlace.ended(7)
            val script = """
                package.path = "${lua.path}/?.lua"
                local phone = require("phone")
                local grid = phone.grid({ { 0.0, 0.0 }, { $size.4, -812.3 } })
                local last
                for _, v in ipairs { ${lines.joinToString(", ")} } do
                  local x, y, step = phone.decode(grid, v[1], v[2], v[3], v[4])
                  assert(math.abs(x - v[5]) <= grid.unit / 2 + 0.6 and math.abs(y - v[6]) <= grid.unit / 2 + 0.6, "place")
                  assert(phone.age(step, v[7]) == 0 and math.abs(phone.age(step, v[7] + 100) - 100) <= 10, "age")
                  local key = v[1] .. "/" .. v[2] .. "/" .. v[3] .. "/" .. v[4]
                  assert(key ~= last, "every message is new"); last = key
                end
                for _, v in ipairs { ${friends.joinToString(", ")} } do
                  local kind, number, x, y, heard = phone.decode(grid, v[1], v[2], v[3], v[4])
                  assert(kind == "friend" and number == v[8], "friend")
                  assert(math.abs(x - v[5]) <= grid.unit / 2 + 0.6 and math.abs(y - v[6]) <= grid.unit / 2 + 0.6, "place of a friend")
                  for late = 180, 3300, 60 do local at = require("friends").heard(heard, v[7] + late); assert(at <= v[7] and at > v[7] - 180, "heard last") end
                end
                local kind, number, x = phone.decode(grid, ${back.air}, ${back.uv}, ${back.temp}, ${back.humidity})
                assert(kind == "friend" and number == 8 and not x, "back")
                assert(phone.decode(grid, ${end.air}, ${end.uv}, ${end.temp}, ${end.humidity}) == "ended", "end")
                io.write("fine ", grid.unit)
            """.trimIndent()
            val file = File.createTempFile("phone", ".lua").apply { writeText(script); deleteOnExit() }
            val p = ProcessBuilder("lua", file.path).redirectErrorStream(true).start()
            val said = p.inputStream.bufferedReader().readText()
            assertEquals("fine " + when (size) { 63_000 -> 8; else -> if (size == 900) 2 else 3 }, said)
        }
    }

    @Test fun farAwayIsTheEdge() {
        val v = PhonePlace(route(900)).values(0.0, 0.0, 0)
        assertEquals(0, v.air)
        assertTrue(v.uv in 40..999)
    }
}
