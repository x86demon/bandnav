package dev.bandnav.phone

import dev.bandnav.core.Forecast
import dev.bandnav.core.Gps
import dev.bandnav.core.MapChoice
import dev.bandnav.core.Sky
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class VersionFiveTest {
    private val hike = File(System.getProperty("bandnav.root")!!, "watchface/src")

    private fun lua(script: String): List<String> {
        val process = ProcessBuilder("lua", "-e", "package.path = './?.lua;' .. package.path; $script").directory(hike).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { output }
        return output.trimEnd('\n').split('\n')
    }

    @Test fun routesOfVersion4OpenWithTheDefaults() {
        val old = """{"number":1,"name":"a","metres":5,"climb":null,"seconds":1,"parts":[],"look":{"scheme":"light","forest":true},"made":1,"bytes":2}"""
        val saved = json.decodeFromString<Saved>(old)
        assertEquals(Look("light", forest = true), saved.look)
        assertFalse("its scripts know nothing of a forecast", saved.takesForecast)
        with(saved.look) {
            assertEquals(MapChoice.BOTH, map)
            assertEquals(listOf(true, true, true, true, true, true, true), listOf(overview, turn, ahead, trip, settings, vibration, forecast))
            assertEquals(Gps.ALWAYS, gps)
            assertTrue("places are on for older routes too", places)
        }
    }

    @Test fun choicesOfTheBandAreKept() {
        val chosen = Look("osm", streams = false, map = MapChoice.NORTH, overview = false, trip = false, gps = Gps.SCREEN, vibration = false, forecast = false, places = false)
        assertEquals(chosen, json.decodeFromString<Look>(json.encodeToString(chosen)))
        val next = Look("light").withBandOf(chosen)
        assertEquals(chosen.copy(scheme = "light", streams = true, places = true), next)
        assertEquals("another scheme keeps them", MapChoice.NORTH, next.with(dev.bandnav.core.Schemes.byId("contrast")).map)
    }

    @Test fun everyCombinationOfScreens() {
        for (bits in 0 until 32) {
            val look = Look(overview = bits and 1 != 0, turn = bits and 2 != 0, ahead = bits and 4 != 0, trip = bits and 8 != 0, settings = bits and 16 != 0)
            assertEquals(Page.MAP, look.pages().first())
            assertEquals(1 + Integer.bitCount(bits), look.pages().size)
            with(look.setup.screens) { assertEquals(bits, listOf(overview, turn, ahead, trip, settings).foldRight(0) { on, n -> n * 2 + if (on) 1 else 0 }) }
        }
    }

    private fun weather(now: Moment, hours: List<Moment>) = Weather(Provider.OPEN_METEO, now, Day(0.0, 1.0), hours, emptyList())

    @Test fun threeHourStepsFillEveryHour() {
        val from = 1_798_000_000L / 3600 * 3600
        val steps = (1..4).map { Moment(from + it * 10800, it.toDouble(), code = if (it == 2) 500 else 800) }
        val f = forecastOf(weather(Moment(from, -0.4, code = 804), steps), from + 1200)
        assertEquals(from, f.from)
        assertEquals(13, f.hours.size) // to the last step
        assertEquals(listOf(Sky(0, 'o'), Sky(0, 'o'), Sky(1, 'c'), Sky(1, 'c'), Sky(1, 'c'), Sky(2, 'r'), Sky(2, 'r'), Sky(2, 'r'), Sky(3, 'c')), f.hours.take(9))
    }

    @Test fun atMost72HoursAndNothingWhereNothingIsKnown() {
        val from = 1_798_000_000L / 3600 * 3600
        val long = weather(Moment(from, 1.0, code = 800), List(100) { Moment(from + (it + 1) * 3600, 2.0) })
        assertEquals(72, forecastOf(long, from).hours.size)
        assertEquals(Sky(2, null), forecastOf(long, from).hours[1])
        val holes = weather(Moment(from, Double.NaN), listOf(Moment(from + 4 * 3600, 500.0), Moment(from + 8 * 3600, 3.0)))
        assertEquals(List(7) { null } + listOf(Sky(3, null), Sky(3, null)), forecastOf(holes, from).hours)
        assertNull(forecastOf(weather(Moment(from, Double.POSITIVE_INFINITY), emptyList()), from).toLua())
    }

    @Test fun skies() {
        assertEquals("tlrrllssfwcpppo", listOf(200, 511, 300, 501, 611, 616, 600, 622, 741, 781, 800, 801, 802, 803, 804).joinToString("") { skyKind(it)!!.toString() })
        assertNull(skyKind(999))
    }

    @Test fun distancesAsTheWatchfaceWritesThem() {
        val values = listOf(0.0, 99.4, 99.5, 100.0, 999.4, 1000.0, 1050.0, 5550.0, 9949.0, 9949.999, 9950.0, 10_000.0, 10_499.0, 10_500.0, 123_456.0) + List(300) { it * 997.3 / 7 }
        val theirs = lua("local t = require('trail'); for _, m in ipairs { ${values.joinToString()} } do print(t.metres(m)) end")
        assertEquals(theirs, values.map(BandRoute::metres))
        assertEquals(listOf("9.9 km", "10 km", "123 km"), listOf(9949.0, 9950.0, 123_456.0).map(BandRoute::metres))
    }

    @Test fun textsAndSunsetAsOnTheBand() {
        val texts = listOf("Turn", "Wodospad Szklarki", "Schronisko pod Łabskim", "12°", "-12°", "Mały Szyszak, 1440 m", "WWWWWWWWWW")
        val theirs = lua("local t = require('trip'); for _, s in ipairs { ${texts.joinToString { "'$it'" }} } do print(t.width(s, 28), t.cut(s, 20, 120)) end")
        assertEquals(theirs, texts.map { "${BandText.width(it, 28)}\t${BandText.cut(it, 20, 120)}" })
        val places = listOf(50.0 to 15.0, -33.0 to 151.0, 69.0 to 19.0, 40.0 to -120.0)
        val times = List(12) { 1_798_000_000L + it * 2_629_800 }
        val cases = places.flatMap { p -> times.map { Triple(it, p.first, p.second) } }
        val list = cases.joinToString { "{${it.first}, ${it.second}, ${it.third}}" }
        val suns = lua("local t = require('trip'); for _, c in ipairs { $list } do local a, b, up = t.sun(c[1], c[2], c[3]); print(a or 'none', b or 'none', up and 'up' or '-') end")
        assertEquals(suns, cases.map { c -> BandText.sun(c.first, c.second, c.third).let { "${it.rise ?: "none"}\t${it.set ?: "none"}\t${if (it.up) "up" else "-"}" } })
        // The arrival at every hour of a day, and the daylight on the way.
        val zone = java.time.ZoneId.systemDefault()
        val hours = cases.flatMap { c -> List(24) { Triple(c.first + it * 3600L, c.second, c.third) } }.shuffled(kotlin.random.Random(1)).take(150)
        val each = hours.joinToString { "{${it.first}, ${it.second}, ${it.third}}" }
        val arrivals = lua("local t = require('trip'); for _, c in ipairs { $each } do local a, b, w, e = t.arrival(c[1] - 9000, c[1], c[2], c[3]); local l = {}; for _, s in ipairs(t.light(c[1] - 9000, c[1] + 90000, c[2], c[3])) do l[#l + 1] = s[1] .. '-' .. s[2] end; print(a, b, w and 1 or 0, e, table.concat(l, ' '), t.day(c[1], c[2], c[3]) and 1 or 0) end")
        assertEquals("times in $zone", arrivals, hours.map { (t, lat, lon) ->
            val a = BandText.arrival(t - 9000, t, lat, lon)
            "${a.words}\t${a.short}\t${if (a.warning) 1 else 0}\t${a.end}\t${BandText.light(t - 9000, t + 90000, lat, lon).joinToString(" ") { "${it.first}-${it.second}" }}\t${if (BandText.night(t, lat, lon)) 0 else 1}"
        })
    }

    @Test fun rainAsOnTheBand() {
        val from = 1_798_700_400L
        for (kinds in listOf("ccrrcc", "rrrrrr", "ssc", "cctrr", "cccccc", "ccccrr", "cl")) {
            val forecast = Forecast(from, kinds.map { Sky(3, it) })
            val table = "{ from = $from, ${kinds.map { "{ 3, '$it' }" }.joinToString()} }"
            val theirs = lua("local w = require('weather'); local f = $table; local wet = w.wet(f, $from + 600, $from + 18000); print(w.words(f, wet, $from + 600, $from + 18000) or 'none'); for _, s in ipairs(wet) do print(s.from, s.to, s.kind) end")
            val wet = BandText.wet(forecast, from + 600, from + 18000)
            assertEquals(kinds, theirs, listOf(BandText.words(wet, from + 600, from + 18000) ?: "none") + wet.map { "${it.from}\t${it.to}\t${it.kind}" })
        }
    }

    @Test fun airAndSunForTheWatch() {
        val now = 1_798_704_000L
        val air = Air.read("""{"current":{"time":$now,"us_aqi":56.4,"uv_index":0.35},"hourly":{"time":[$now,${now + 3600},${now + 86400}],"us_aqi":[56,null,120]}}""")!!
        assertEquals(listOf(56, 0.35, mapOf(now to 56, now + 86400 to 120)), listOf(air.now, air.uv, air.hours))
        for (bad in listOf("", "<html>", "[]")) assertNull(bad, Air.read(bad))
        assertNull("nonsense is no air", Air.read("""{"current":{"us_aqi":9000,"uv_index":88}}""")!!.let { it.now ?: it.uv })
        val plain = Weather(Provider.OPEN_METEO, Moment(now, 1.0), Day(0.0, 2.0), listOf(Moment(now + 3600, 1.0)), List(2) { Day(0.0, 2.0, 800) })
        val w = plain.with(air, 50.0, 15.0, now)
        assertEquals(listOf(56, 0.35, 56, 120, null), listOf(w.now.aqi, w.now.uv, w.today.aqi, w.days[0].aqi, w.days[1].aqi))
        assertTrue("the sun of every day", (listOf(w.today) + w.days).withIndex().all { (i, d) -> d.sunrise!! / 86400 == now / 86400 + i && d.sunset!! > d.sunrise!! })
        assertTrue("without the air too", plain.with(null, 50.0, 15.0, now).let { it.today.sunset != null && it.now.aqi == null })
        assertEquals("Moderate", Air.name(56))
    }

    @Test fun thePlaceOfTheWeatherHasAName() {
        fun poi(id: Long, kind: String, name: String?, lat: Double) = dev.bandnav.core.Poi(id, kind, name, null, lat, 15.0)
        fun near(vararg p: dev.bandnav.core.Poi) = dev.bandnav.core.Near(emptyList(), emptyList(), p.toList())
        assertEquals("Hut", placeName(near(poi(1, "peak", "Far peak", 50.03), poi(2, "alpine_hut", "Hut", 50.01), poi(3, "peak", null, 50.0), poi(4, "cafe", "Cafe", 50.0)), 50.0, 15.0))
        assertNull("too far", placeName(near(poi(1, "station", "Station", 50.06)), 50.0, 15.0))
    }

    @Test fun weatherOfTheDrawnBandChangesLikeOnTheBand() {
        val forecast = Forecast(1000 * 3600L, listOf(Sky(4, 'r'), Sky(5, 'r'), Sky(6, 'r'), Sky(6, 'o'), null))
        val times = List(6) { (1000 + it) * 3600L }
        assertEquals(listOf(Sky(4, 'r'), null, Sky(6, 'r'), Sky(6, 'o'), null, null), BandText.changes(forecast, times))
    }
}
