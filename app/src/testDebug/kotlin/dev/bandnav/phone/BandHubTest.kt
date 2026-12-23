package dev.bandnav.phone

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import dev.bandnav.core.FacePacker
import dev.bandnav.core.TrailmapLua
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.time.Duration
import kotlin.concurrent.thread

/** The connection for a hike, with the pretend band and a walk along the real route. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class BandHubTest {
    private val app get() = ApplicationProvider.getApplicationContext<BandNavApp>()
    private val key = ByteArray(16) { it.toByte() }.joinToString("") { "%02x".format(it) }
    private val number = 167220001
    private val processes = ArrayList<Process>()
    private val logs = ArrayList<BufferedReader>()
    private var mode = "walk"
    private val web = ServerSocket(0)

    init {
        thread(isDaemon = true) {
            while (!web.isClosed) runCatching {
                web.accept().use { s ->
                    s.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.count() }
                    val hour = System.currentTimeMillis() / 3_600_000 * 3600
                    s.getOutputStream().run { write(("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n" + """{"utc_offset_seconds":0,"current":{"time":$hour,"temperature_2m":-8.4,"weather_code":73},"hourly":{"time":[${hour + 3600}],"temperature_2m":[-9],"weather_code":[3]},"daily":{"time":[${hour / 86400 * 86400}],"temperature_2m_min":[-12],"temperature_2m_max":[-3]}}""").toByteArray()); flush() }
                }
            }
        }
    }

    @Before fun prepare() {
        app.box = object : SecretBox { override fun lock(content: ByteArray) = content; override fun open(locked: ByteArray) = locked }
        app.bands = object : Bands(app) {
            override fun paired() = listOf(Band("Xiaomi Smart Band 9 Pro A1B2", "a"))
            override fun socket(band: Band): Pair<BandSocket, () -> Unit> {
                if (mode == "none") return object : BandSocket { override val input get() = TODO(); override val output get() = TODO(); override fun close() {} } to { throw java.io.IOException("refused") }
                val process = ProcessBuilder("python3", "-I", File(System.getProperty("bandnav.root")!!, "app/src/test/python/fake_band.py").path, mode, "$number").redirectErrorStream(true).start()
                processes += process
                val lines = process.inputStream.bufferedReader().also { logs += it }
                val s = Socket("127.0.0.1", lines.readLine().toInt())
                return object : BandSocket { override val input get() = s.getInputStream(); override val output get() = s.getOutputStream(); override fun close() = s.close() } to {}
            }
        }
        app.bandKey.save(key)
        app.settings.direct = true
        app.settings.weather = WeatherChoice.OPEN_METEO
        app.weather = { WeatherClient("http://localhost:${web.localPort}", "http://localhost:1", "http://localhost:1") { url -> url.host == "localhost" } }
        val gpx = File(app.cacheDir, "in.gpx").apply { writeText("""<gpx version="1.1"><trk><trkseg><trkpt lat="50.09" lon="14.42"/><trkpt lat="50.10" lon="14.42"/></trkseg></trk></gpx>""") }
        val face = FacePacker.pack("$number", "x", mapOf("lua/main.lua" to ByteArray(3), "lua/trailmap.lua" to TrailmapLua.write(Hike.route).toByteArray()), ByteArray(230 * 328 * 4))
        app.routes.save(Hike.route, gpx, number, "Three trails", Look(), face, ByteArray(1), 4.0)
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(manager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
    }

    @After fun end() { app.hub.disconnect(); for (p in processes) p.destroy(); web.close() }

    private val manager get() = app.getSystemService(LocationManager::class.java)
    private val state get() = app.hub.state.value

    private fun wait(what: String, ready: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!ready()) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
            assertTrue("$what: $state", System.currentTimeMillis() < end)
        }
    }

    /** The band answers in real time, the clock of the app is made up. */
    private fun settle() = repeat(12) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)); Thread.sleep(4) }

    private fun at(s: Double, aside: Double = 0.0) {
        val p = Hike.route.path.at(s)
        val g = Hike.route.ground
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(9)) // 12 m on foot
        shadowOf(manager).simulateLocation(Location(LocationManager.GPS_PROVIDER).apply {
            latitude = g.lat0 + (p.y + aside) / 111320.0; longitude = g.lon0 + p.x / g.kx; accuracy = 8f; time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        })
        settle()
    }

    private fun said(i: Int): String { processes[i].waitFor(); return logs[i].readText().trim() }

    @Test fun aHikeWithABrokenLink() {
        app.hub.connect()
        assertEquals(Connection.CONNECTING, state.connection)
        wait("connected") { state.connection == Connection.ON && state.route == number && state.facts?.weather != null }
        val facts = state.facts!!
        assertEquals(listOf<Any?>(81, false, 9_500_000L, 15_000_000L, 2, 1), listOf(facts.battery, facts.charging, facts.free, facts.total, facts.faces, facts.ours))
        assertTrue(state.alerts)

        val service = Robolectric.buildService(HikeService::class.java, Intent()).create().startCommand(0, 1)
        val shadow = shadowOf(service.get())
        fun title() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.last().extras.getString("android.title")
        assertNotNull(shadow.lastForegroundNotification)

        val turns = Hike.route.turns
        val first = turns[0].at
        var s = 0.0
        while (s < first + 30) { at(s); s += 12 }
        wait("the next turn in the notification") { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); title() == state.next && " in " in state.next!! }

        // The band is gone just before the second turn, and there again after some seconds.
        while (s < turns[1].at - 60) { at(s); s += 12 }
        mode = "none"
        processes[0].destroy()
        wait("out of reach") { state.connection == Connection.AWAY }
        wait("the notification says so") { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); title() == "Band out of reach" }
        while (s < turns[1].at - 20) { at(s); s += 12 }
        mode = "walk"
        wait("connected again") { state.connection == Connection.ON }
        settle()
        val total = Hike.route.metres
        while (s < total + 10) { at(s); s += 12 }
        settle()
        app.hub.disconnect()
        wait("the service ends") { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); shadow.isStoppedBySelf }
        assertEquals(Connection.OFF, state.connection)
        assertNull(state.route)
        assertEquals("the last values stay", 81, state.facts!!.battery)
        val rest = processes.indices.drop(1).joinToString("; ") { said(it) }
        println("after the break: $rest")
        assertTrue(rest, "Error" !in rest && "unknown" !in rest)
        val wakes = Regex("wake").findAll(rest).count()
        assertTrue("$wakes wakes for ${turns.size - 1} turns and the finish: $rest", wakes in turns.size..turns.size + Hike.route.sections.size)
        assertTrue(rest, "weather -8" in rest)
    }

    @Test fun anotherWatchfaceIsLeftAlone() {
        mode = "normal" // the band shows a watchface of its own
        app.hub.connect()
        wait("connected") { state.connection == Connection.ON }
        settle()
        assertNull(state.route)
        assertTrue("no GPS without a route", shadowOf(manager).getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
        app.hub.disconnect()
        wait("the end") { !processes[0].isAlive }
        assertFalse(said(0), "wake" in said(0) || "set" in said(0))
    }

    @Test fun neverByItself() {
        mode = "none"
        app.hub.connect()
        wait("no link") { state.connection == Connection.OFF && state.problem != null }
        assertTrue(state.problem!!, "No link to the band" in state.problem!!)
        mode = "walk"
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(30))
        assertTrue("not tried again", processes.isEmpty())
        // A link that comes and goes, then the user has enough of it while it is away.
        app.hub.connect()
        wait("connected") { state.connection == Connection.ON }
        mode = "none"
        processes[0].destroy()
        wait("away") { state.connection == Connection.AWAY }
        app.hub.disconnect()
        mode = "walk"
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(30))
        Thread.sleep(200)
        assertEquals(1, processes.size)
        assertEquals(Connection.OFF, state.connection)
        assertTrue("no GPS any more", shadowOf(manager).getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
    }

    @Test fun withoutTheLocation() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        app.hub.connect()
        wait("connected") { state.connection == Connection.ON && state.route == number }
        assertFalse(state.alerts)
        assertNull(state.next)
    }
}
