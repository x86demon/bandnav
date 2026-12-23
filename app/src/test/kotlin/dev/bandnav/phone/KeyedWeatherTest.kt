package dev.bandnav.phone

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.net.ServerSocket
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import kotlin.concurrent.thread

/** The two services with a key, with answers written after their documentation. No real key was used. */
class KeyedWeatherTest {
    private val zone = ZoneId.of("Europe/Prague")
    private val now = Instant.parse("2026-11-24T14:25:00Z").epochSecond
    private val three = Instant.parse("2026-11-24T15:00:00Z").epochSecond

    private val current = """{"coord":{"lon":14.42,"lat":50.09},"weather":[{"id":600,"main":"Snow","description":"light snow","icon":"13d"}],"base":"stations",
        "main":{"temp":-0.4,"feels_like":-5.6,"temp_min":-1.5,"temp_max":0.6,"pressure":1015,"humidity":81},"visibility":10000,"wind":{"speed":5,"deg":290,"gust":8},
        "clouds":{"all":90},"dt":${now - 300},"sys":{"country":"CZ","sunrise":1795501800,"sunset":1795532200},"timezone":3600,"id":1,"name":"Prague","cod":200}"""

    // Three hours apart, from 15:00 UTC for five days. The temperature rises by 3 degrees from row to row for eight rows.
    private val forecast = buildJsonObject {
        put("cod", "200")
        put("list", buildJsonArray {
            for (i in 0 until 40) add(buildJsonObject {
                put("dt", three + i * 10800)
                putJsonObject("main") { put("temp", i % 8 * 3.0); put("temp_min", i % 8 * 3.0 - 1); put("temp_max", i % 8 * 3.0 + 1); put("pressure", 1010); put("humidity", 70) }
                putJsonArray("weather") { addJsonObject { put("id", if (i == 3) 600 else if (i == 5) 500 else 803) } }
                putJsonObject("clouds") { put("all", 60) }
                putJsonObject("wind") { put("speed", if (i == 6) 10 else 2); put("deg", 90) }
                put("pop", if (i == 3) 0.8 else 0.1)
            })
        })
        putJsonObject("city") { put("name", "Prague"); put("timezone", 3600); put("sunrise", 1795501800); put("sunset", 1795532200) }
    }.toString()

    @Test fun openWeatherAnswer() {
        val w = OpenWeather.weather(current, forecast, now)
        assertEquals(listOf(-0.4, -5.6, 600, 81, 10, 290), w.now.run { listOf(temp, feels, code, humidity, rain, direction) })
        assertEquals(18.0, w.now.wind!!, 1e-9)
        // One entry for each hour, because the band has no other clock for them.
        assertEquals(72, w.hours.size)
        assertEquals(three, w.hours[0].time)
        assertTrue(w.hours.zipWithNext().all { (a, b) -> b.time - a.time == 3600L })
        assertEquals(listOf(0.0, 1.0, 2.0, 3.0), w.hours.take(4).map { it.temp })
        // Today, to 23:00 of Prague, has the rows of 15, 18 and 21 UTC.
        assertEquals(-1.5, w.today.low, 1e-9)
        assertEquals(7.0, w.today.high, 1e-9)
        assertEquals(4, w.days.size) // the fifth day has not all its rows
        assertEquals(600, w.days[0].code) // snow counts before rain
        assertEquals(listOf(80, 90), listOf(w.days[0].rain, w.days[0].direction))
        assertEquals(36.0, w.days[0].wind!!, 1e-9)
        assertEquals(803, w.days[3].code)
        assertEquals(1795501800L, w.today.sunrise)
        assertEquals("Praha", gadgetbridgeJson(w, now, "Praha")["location"]!!.jsonPrimitive.content)
        for (bad in listOf("", "{}", "<html>", """{"cod":401,"message":"Invalid API key."}""")) {
            assertThrows(WeatherException::class.java) { OpenWeather.weather(bad, forecast, now) }
            assertThrows(WeatherException::class.java) { OpenWeather.weather(current, bad, now) }
        }
        assertThrows(WeatherException::class.java) { OpenWeather.weather(current, forecast, now + 86400) }
    }

    private fun hour(time: Long, temp: Double) =
        """{"time_epoch":$time,"time":"x","temp_c":$temp,"condition":{"text":"Light snow","code":1213},"wind_kph":12.5,"wind_degree":200,"humidity":80,"chance_of_rain":10,"chance_of_snow":70,"feelslike_c":-3,"pressure_mb":1012,"cloud":75,"uv":1,"dewpoint_c":-4}"""

    private fun date(day: Int, code: Int) = """{"date":"2026-11-${24 + day}","date_epoch":${1795478400 + day * 86400},
        "day":{"maxtemp_c":${2 + day},"mintemp_c":${-4 + day},"maxwind_kph":20.2,"daily_chance_of_rain":20,"daily_chance_of_snow":60,"condition":{"code":$code},"uv":1},
        "astro":{"sunrise":"07:20 AM","sunset":"04:07 PM","moonrise":"No moonrise"},
        "hour":[${List(24) { hour(1795474800L + day * 86400 + it * 3600, it / 2.0) }.joinToString(",")}]}"""

    private val weatherApi = """{"location":{"name":"Prague","tz_id":"Europe/Prague","localtime_epoch":$now},
        "current":{"last_updated_epoch":${now - 600},"temp_c":-0.4,"feelslike_c":-5.6,"condition":{"text":"Moderate snow","code":1219},"wind_kph":18.4,"wind_degree":290,"humidity":81,"uv":0.2,"pressure_mb":1015,"dewpoint_c":-3,"cloud":90},
        "forecast":{"forecastday":[${date(0, 1063)},${date(1, 1000)},${date(2, 1276)}]}}"""

    @Test fun weatherApiAnswer() {
        val w = WeatherApiCom.weather(weatherApi, now, zone)
        assertEquals(listOf(-0.4, -5.6, 601, 81, 70, 0.2), w.now.run { listOf(temp, feels, code, humidity, rain, uv) })
        assertEquals(listOf(-4.0, 2.0, 500, 60), w.today.run { listOf(low, high, code, rain) })
        assertEquals(Instant.parse("2026-11-24T06:20:00Z").epochSecond, w.today.sunrise)
        assertEquals(Instant.parse("2026-11-24T15:07:00Z").epochSecond, w.today.sunset)
        assertEquals(three, w.hours[0].time)
        assertEquals(56, w.hours.size) // all that the answer has
        assertTrue(w.hours.zipWithNext().all { (a, b) -> b.time - a.time == 3600L })
        assertEquals(listOf(800, 201), w.days.map { it.code })
        for (bad in listOf("", "{}", """{"error":{"code":2006,"message":"API key provided is invalid"}}""")) assertThrows(WeatherException::class.java) { WeatherApiCom.weather(bad, now, zone) }
    }

    private val socket = ServerSocket(0)
    private val asked = ArrayList<String>()
    private var status = "200 OK"
    private var body: (String) -> String = { "" }
    private val base = "http://localhost:${socket.localPort}"
    private val client = WeatherClient("$base/meteo", "$base/ow", "$base/wa") { it.host == "localhost" }

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) runCatching {
                socket.accept().use { s ->
                    val line = s.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.toList() }[0]
                    synchronized(asked) { asked += line }
                    s.getOutputStream().run { write("HTTP/1.1 $status\r\nConnection: close\r\n\r\n${body(line)}".toByteArray()); flush() }
                }
            }
        }
    }

    @After fun close() = socket.close()

    private fun fetch(choice: WeatherChoice, key: String = "made-up-key&x") = runBlocking { client.fetch(50.09, 14.42, choice, now, zone, key) }
    private fun failure(choice: WeatherChoice, key: String = "made-up-key&x"): WeatherFailure = assertThrows(WeatherFailure::class.java) { fetch(choice, key) }

    @Test fun asksOnlyTheChosenService() {
        body = { if ("/forecast?" in it && "/ow/" in it) forecast else if ("/ow/" in it) current else weatherApi }
        assertEquals(Provider.OPENWEATHER, fetch(WeatherChoice.OPENWEATHER).provider)
        assertEquals(Provider.WEATHERAPI, fetch(WeatherChoice.WEATHERAPI).provider)
        assertEquals(
            listOf(
                "GET /ow/data/2.5/weather?lat=50.09&lon=14.42&units=metric&appid=made-up-key%26x HTTP/1.1",
                "GET /ow/data/2.5/forecast?lat=50.09&lon=14.42&units=metric&appid=made-up-key%26x HTTP/1.1",
                "GET /wa/v1/forecast.json?key=made-up-key%26x&q=50.09,14.42&days=7&aqi=no&alerts=no HTTP/1.1",
            ), asked,
        )
    }

    @Test fun saysWhatIsWrongAndAsksNobodyElse() {
        val cases = listOf(
            Triple("401 Unauthorized", """{"cod":401,"message":"Invalid API key."}""", WeatherFailure.Reason.KEY_REFUSED),
            Triple("401 Unauthorized", """{"error":{"code":2006,"message":"API key provided is invalid"}}""", WeatherFailure.Reason.KEY_REFUSED),
            Triple("403 Forbidden", """{"error":{"code":2007,"message":"quota"}}""", WeatherFailure.Reason.LIMIT),
            Triple("403 Forbidden", """{"error":{"code": 2008,"message":"disabled"}}""", WeatherFailure.Reason.KEY_REFUSED),
            Triple("429 Too Many Requests", "", WeatherFailure.Reason.LIMIT),
            Triple("500 Error", "", WeatherFailure.Reason.ANSWER),
            Triple("200 OK", "<html>", WeatherFailure.Reason.ANSWER),
        )
        for (choice in listOf(WeatherChoice.OPENWEATHER, WeatherChoice.WEATHERAPI)) for ((code, text, reason) in cases) {
            status = code
            body = { text }
            asked.clear()
            val e = failure(choice)
            assertEquals("$choice $code $text", reason, e.reason)
            assertFalse("made-up" in e.stackTraceToString() + WeatherModel.words(choice, e.reason))
            val path = if (choice == WeatherChoice.OPENWEATHER) "GET /ow/" else "GET /wa/"
            assertTrue(asked.isNotEmpty() && asked.all { it.startsWith(path) })
        }
        asked.clear()
        assertEquals(WeatherFailure.Reason.NO_KEY, failure(WeatherChoice.OPENWEATHER, "").reason)
        assertTrue(asked.isEmpty())
        socket.close()
        val e = failure(WeatherChoice.WEATHERAPI)
        assertEquals(WeatherFailure.Reason.NETWORK, e.reason)
        assertFalse("made-up" in e.stackTraceToString())
    }

    @Test fun testsAKeyInWords() = runBlocking {
        val at = System.currentTimeMillis() / 1000
        suspend fun test(key: String = "made-up") = WeatherModel.testKey(client, Provider.OPENWEATHER, key)
        body = { if ("/forecast?" in it) forecast.replace(Regex("\"dt\":(\\d+)")) { m -> "\"dt\":${m.groupValues[1].toLong() - now + at}" } else current.replace("${now - 300}", "$at") }
        assertEquals("The key works.", test())
        status = "401 Unauthorized"
        assertTrue(test().startsWith("The key was refused."))
        status = "429 Too Many Requests"
        assertEquals("The limit of this key is reached.", test())
        assertEquals("Type or paste your key first.", test(""))
        socket.close()
        assertEquals("No network. Try again.", test())
    }

    @Test fun onlyKnownHostsOverHttps() {
        for (ok in listOf("https://api.openweathermap.org/x", "https://api.weatherapi.com/x", "https://geocoding-api.open-meteo.com/x")) assertTrue(weatherHost(URL(ok)))
        for (bad in listOf("http://api.weatherapi.com/x", "https://api.weatherapi.com:8443/x", "https://weatherapi.com/x", "https://api.weatherapi.com.example.org/x")) assertFalse(bad, weatherHost(URL(bad)))
    }

    @Test fun placesByName() = runBlocking {
        body = { """{"results":[{"id":1,"name":"Praha","latitude":50.08804,"longitude":14.42076,"country":"Czechia","admin1":"Praha"},{"name":"Praga","latitude":52.25,"longitude":21.03,"country":"Poland","admin1":"Mazovia"},{"name":"nowhere"}],"generationtime_ms":1}""" }
        val found = PlaceSearch(base) { it.host == "localhost" }.find(" Praha & co ")
        assertEquals(listOf(Found("Praha", "Czechia", 50.09, 14.42), Found("Praga", "Mazovia, Poland", 52.25, 21.03)), found)
        assertEquals("GET /v1/search?name=Praha+%26+co&count=8&language=en&format=json HTTP/1.1", asked.single())
        assertEquals(emptyList<Found>(), PlaceSearch.read("""{"generationtime_ms":1}"""))
        assertThrows(java.io.IOException::class.java) { PlaceSearch.read("<html>") }
        assertEquals("abcdefghijklmnopqrstuvwx", shortName("abcdefghijklmnopqrstuvwxyz"))
    }
}
