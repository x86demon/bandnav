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
        val suns = lua("local t = require('trip'); for _, c in ipairs { ${cases.joinToString { "{${it.first}, ${it.second}, ${it.third}}" }} } do print(t.sunset(c[1], c[2], c[3]) or 'none') end")
        assertEquals(suns, cases.map { BandText.sunset(it.first, it.second, it.third)?.toString() ?: "none" })
    }

    @Test fun weatherOfTheDrawnBandChangesLikeOnTheBand() {
        val forecast = Forecast(1000 * 3600L, listOf(Sky(4, 'r'), Sky(5, 'r'), Sky(6, 'r'), Sky(6, 'o'), null))
        val times = List(6) { (1000 + it) * 3600L }
        assertEquals(listOf(Sky(4, 'r'), null, Sky(6, 'r'), Sky(6, 'o'), null, null), BandText.changes(forecast, times))
    }
}
