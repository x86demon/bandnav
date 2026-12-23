package dev.bandnav.phone

import dev.bandnav.core.Gpx
import dev.bandnav.core.GpxPoint
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.time.Instant
import java.time.ZoneId
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread

class WeatherTest {
    private val zone = ZoneId.of("Europe/Warsaw")
    private val now = Instant.parse("2026-11-24T14:25:00Z").epochSecond

    private val meteo = """{"utc_offset_seconds":3600,"current":{"time":1795530600,"temperature_2m":-0.4,"apparent_temperature":-5.6,"relative_humidity_2m":81,"weather_code":73,"wind_speed_10m":18.4,"wind_direction_10m":290,"uv_index":0.2},
        "hourly":{"time":[1795528800,1795532400,1795536000],"temperature_2m":[-0.2,-0.9,null],"weather_code":[73,3,3],"precipitation_probability":[65,40,10]},
        "daily":{"time":[1795474800,1795561200],"temperature_2m_min":[-3.2,-6.0],"temperature_2m_max":[1.4,-1.0],"weather_code":[73,0],"precipitation_probability_max":[80,5],"sunrise":[1795501800,1795588300],"sunset":[1795532200,1795618500]}}"""

    @Test fun openMeteoAnswer() {
        val w = OpenMeteo.weather(meteo, now)
        assertEquals(listOf(-0.4, -5.6, 601, 65, 81), w.now.run { listOf(temp, feels, code, rain, humidity) })
        assertEquals(-3.2, w.today.low, 0.0)
        assertEquals(listOf(false, true, true, false), listOf(1795502400, 1795532800, 1795580000, 1795590000).map { w.night(it.toLong()) })
        assertEquals(1, w.hours.size) // an hour without a temperature is left out
        assertEquals(listOf(800), w.days.map { it.code })
        assertThrows(WeatherException::class.java) { OpenMeteo.weather("{}", now) }
        assertThrows(WeatherException::class.java) { OpenMeteo.weather("<html>", now) }
    }

    @Test fun messageForGadgetbridge() {
        val j = gadgetbridgeJson(OpenMeteo.weather(meteo, now), now, "Praha")
        fun whole(key: String) = j[key]!!.jsonPrimitive.int
        assertEquals("Praha", j["location"]!!.jsonPrimitive.content)
        assertEquals(273, whole("currentTemp"))
        assertEquals(267, whole("feelsLikeTemp"))
        assertEquals(270, whole("todayMinTemp"))
        assertEquals(601, whole("currentConditionCode"))
        assertEquals(65, whole("precipProbability"))
        assertEquals(272, j["hourly"]!!.jsonArray[0].jsonObject["temp"]!!.jsonPrimitive.int)
        assertEquals(272, j["forecasts"]!!.jsonArray[0].jsonObject["maxTemp"]!!.jsonPrimitive.int)
        // What a source does not give is not in the message.
        val bare = Weather(Provider.OPENWEATHER, Moment(now, 1.0, code = 800), Day(0.0, 2.0, sunrise = now - 20_000, sunset = now + 5_000), emptyList(), emptyList())
        val own = gadgetbridgeJson(bare, now, "Praha")
        assertTrue("precipProbability" !in own && "uvIndex" !in own && "airQuality" !in own && "latitude" !in own)
        // Gadgetbridge takes these only as whole numbers of 32 bits.
        for (key in listOf("timestamp", "currentConditionCode", "sunRise", "sunSet")) assertNotNull(key, own[key]!!.jsonPrimitive.intOrNull)
        assertTrue(j.toString().length < 20_000)
    }

    @Test fun placeOfARoute() {
        val points = listOf(GpxPoint(50.12345, 15.98765, 500.0), GpxPoint(50.23456, 15.87654, 900.0), GpxPoint(50.3, 15.8, 700.0))
        assertEquals(50.23 to 15.88, weatherPlace(Gpx(null, points)))
        assertEquals(50.12 to 15.99, weatherPlace(Gpx(null, points.map { it.copy(ele = null) })))
        assertEquals("-0.10", degrees(-0.1))
        assertEquals("−4°|0°|13°", listOf(-4.4, -0.2, 12.6).joinToString("|", transform = ::celsius))
    }

    // A server on this computer in place of the service.
    private val socket = ServerSocket(0)
    private val base = "http://localhost:${socket.localPort}"
    private val asked = ArrayList<String>()
    private var answer: (String) -> String? = { null }
    private var refusal = "401 Unauthorized"
    private val client = WeatherClient("$base/meteo", "$base/ow", "$base/wa") { it.host == "localhost" }

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) runCatching {
                socket.accept().use { s ->
                    val request = s.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.joinToString("\n") }
                    synchronized(asked) { asked += request }
                    val text = answer(request.substringBefore('\n'))
                    val body = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(text.orEmpty().toByteArray()) } }.toByteArray()
                    s.getOutputStream().run { write("HTTP/1.1 ${if (text == null) refusal else "200 OK"}\r\nContent-Encoding: gzip\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush() }
                }
            }
        }
    }

    @After fun close() = socket.close()

    private fun fetch() = runBlocking { client.fetch(50.23, 15.88, WeatherChoice.OPEN_METEO, now, zone) }

    @Test fun asksWithARoundedPlaceAndSaysWhatFailed() {
        answer = { if ("/meteo" in it) meteo else null }
        assertEquals(Provider.OPEN_METEO, fetch().provider)
        assertTrue(asked.single().let { "/meteo/v1/forecast?latitude=50.23&longitude=15.88&" in it && "User-Agent: BandNav/1.0" in it })
        answer = { "<html>" }
        assertEquals(WeatherFailure.Reason.ANSWER, assertThrows(WeatherFailure::class.java) { fetch() }.reason)
        socket.close()
        assertEquals(WeatherFailure.Reason.NETWORK, assertThrows(WeatherFailure::class.java) { fetch() }.reason)
    }

    /** The real service for the centre of Prague. Only with -Pnet. */
    @Test fun realService() = runBlocking {
        assumeTrue(System.getProperty("bandnav.net") == "true")
        val at = System.currentTimeMillis() / 1000
        val w = WeatherClient().fetch(50.09, 14.42, WeatherChoice.OPEN_METEO, at, zone)
        println("weather: ${w.provider}, ${celsius(w.now.temp)}, ${w.now.code?.let(::sky)}, ${w.hours.size} hours, ${w.days.size} days")
        assertEquals(Provider.OPEN_METEO, w.provider)
    }
}
