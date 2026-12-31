package dev.bandnav.phone

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.bandnav.core.FaceBuilder
import dev.bandnav.core.Forecast
import dev.bandnav.core.Gps
import dev.bandnav.core.Gpx
import dev.bandnav.core.GpxPoint
import dev.bandnav.core.Layers
import dev.bandnav.core.MapChoice
import dev.bandnav.core.Near
import dev.bandnav.core.RouteBuilder
import dev.bandnav.core.Schemes
import dev.bandnav.core.Sky
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.system.measureTimeMillis

/** The forecast of a watchface and the drawn band, on a made up route and a server on this computer. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31])
class ForecastTest {
    private val app get() = ApplicationProvider.getApplicationContext<BandNavApp>().also { it.air = null } // no real service in a test
    private val socket = ServerSocket(0)
    private var answer: String? = ""

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) runCatching {
                val s = socket.accept()
                s.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.count() }
                // Null: no answer at all, the connection stays open.
                answer?.let { body -> s.use { it.getOutputStream().run { write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n$body".toByteArray()); flush() } } }
            }
        }
    }

    @Before fun start() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
    }

    @After fun close() = socket.close()

    private fun serve(port: Int = socket.localPort) {
        app.weather = { WeatherClient("http://localhost:$port") { url -> url.host == "localhost" } }
    }

    private fun good(): String {
        val hour = System.currentTimeMillis() / 3_600_000 * 3600
        val hours = List(90) { hour + it * 3600 }
        return """{"utc_offset_seconds":0,"current":{"time":$hour,"temperature_2m":-1.4,"weather_code":73},
            "hourly":{"time":$hours,"temperature_2m":${hours.map { 2.0 }},"weather_code":${hours.map { 3 }}},
            "daily":{"time":[${hour / 86400 * 86400}],"temperature_2m_min":[-7],"temperature_2m_max":[2]}}"""
    }

    private fun fetch(wait: Long = FORECAST_WAIT) = runBlocking { app.fetchForecast(50.0, 15.0, wait) }

    @Test fun aGoodAnswer() {
        serve()
        answer = good()
        val f = fetch()!!
        assertEquals(72, f.hours.size)
        assertEquals(Sky(-1, 's'), f.hours[0])
        assertEquals(Sky(2, 'o'), f.hours[71])
    }

    @Test fun noNetworkAndDamagedAnswers() {
        serve(1)
        assertNull(fetch())
        serve()
        for (bad in listOf("", "{}", "[]", "<html>", "null", "{\"current\":5}", "{\"current\":{\"time\":\"x\"}}", good().take(200), "{\"current\":{\"time\":1e999,\"temperature_2m\":\"NaN\",\"weather_code\":1}}")) {
            answer = bad
            assertNull(bad, fetch())
        }
        app.settings.weather = WeatherChoice.OPENWEATHER
        assertNull("no key", fetch())
    }

    @Test fun aSlowServiceDoesNotHoldTheWatchface() {
        serve()
        answer = null
        val ms = measureTimeMillis { assertNull(fetch(1_000)) }
        assertTrue("$ms ms", ms < 5_000)
    }

    /** Made up: a walk that turns to every side and crosses its start. */
    private val gpx = run {
        val corners = listOf(0 to 0, 700 to 0, 700 to 600, 0 to 600, 0 to -700, -600 to -700, -600 to -100, 500 to 400)
        Gpx("Made up", corners.zipWithNext().flatMap { (a, b) ->
            List(60) { i -> a.first + (b.first - a.first) * i / 60.0 to a.second + (b.second - a.second) * i / 60.0 }
        }.map { (x, y) -> GpxPoint(50 + y / 111320, 15 + x / (111320 * cos(Math.toRadians(50.0))), 500 + y / 20) })
    }
    private val nothing = Near(emptyList(), emptyList(), emptyList())

    @Test fun everyPageOfEveryLookCanBeDrawn() {
        for (device in dev.bandnav.core.Device.entries) everyPage(device)
    }

    private fun everyPage(device: dev.bandnav.core.Device) {
        val route = RouteBuilder.build(gpx, nothing, device)
        val picture = Bitmap.createBitmap(device.w, device.h, Bitmap.Config.ARGB_8888)
        for (map in MapChoice.entries) for (gps in Gps.entries) {
            val look = Look(map = map, gps = gps, vibration = gps == Gps.ALWAYS, device = device)
            val painter = BandPainter.of(app.faceFiles, LookPictures(route, nothing, Schemes.dark, look), BandRoute(route))
            val maps = route.maps(map)
            val tiles = HashMap<Int, Bitmap>()
            var along = 0.0
            while (along <= route.metres) {
                val up = painter.up(along)
                assertEquals(map == MapChoice.NORTH || up == 0, up == 0)
                assertEquals(if (map == MapChoice.NORTH) device.mid else device.low, painter.markerY())
                val seen = painter.placed(along)
                assertTrue("$map at $along, $up up: no tiles", seen.isNotEmpty())
                assertTrue(seen.all { it.id in (if (up == 0) maps.tiles else maps.turned.getValue(up)) })
                for (t in seen) tiles.getOrPut(t.id) { painter.pictures.tile(t.id) }
                for (page in device.pages) painter.draw(Canvas(picture), page, along, look) { tiles[it] }
                along += 250
            }
        }
    }

    @Test fun aKeptWatchfaceGetsTheForecastOfToday() {
        val route = RouteBuilder.build(gpx, nothing)
        val face = FaceBuilder(app.faceFiles.all, AndroidRasteriser).build("167220001", "x", route, nothing, Schemes.dark, Layers())
        val file = File(app.filesDir, "in.gpx").apply {
            writeText("<gpx><trk><trkseg>" + gpx.points.joinToString("") { "<trkpt lat=\"${it.lat}\" lon=\"${it.lon}\"/>" } + "</trkseg></trk></gpx>")
        }
        var saved = app.routes.save(route, file, 167220001, "Made up", Look(), face, ByteArray(1), 4.0)
        assertTrue(saved.takesForecast && !saved.hasForecast)
        fun has(part: String) = String(app.routes.face(saved).readBytes(), Charsets.ISO_8859_1).contains(part)

        serve(1)
        assertEquals("Sent without the forecast: no weather now.", runBlocking { app.freshForecast(saved, "Sent") })
        assertArrayEquals("the file stays as it was", face.copyOfRange(0x110, face.size), app.routes.face(saved).readBytes().copyOfRange(0x110, face.size))
        serve()
        answer = good()
        assertNull(runBlocking { app.freshForecast(saved, "Sent") })
        saved = app.routes.find(167220001)!!
        assertTrue(saved.hasForecast && has("lua/forecast.lua") && has("lua/setup.lua"))
        assertNull(FaceRules.problem(app.routes.face(saved).readBytes()))
        assertEquals(app.routes.face(saved).length(), saved.bytes)
        serve(1)
        assertEquals("Saved with the earlier forecast: no weather now.", runBlocking { app.freshForecast(saved, "Saved") })
        assertNull("not wanted", runBlocking { app.freshForecast(saved.copy(takesForecast = false), "Sent") })
    }
}
