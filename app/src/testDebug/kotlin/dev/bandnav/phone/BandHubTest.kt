package dev.bandnav.phone

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import dev.bandnav.core.Company
import dev.bandnav.core.FacePacker
import dev.bandnav.core.Invites
import dev.bandnav.core.Shared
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
import kotlinx.coroutines.launch
import kotlin.concurrent.thread

/** The connection for a hike, with the pretend band and a walk along the real route. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class BandHubTest {
    private val app get() = ApplicationProvider.getApplicationContext<BandNavApp>().also { it.air = null } // no real service in a test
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

    /** One device is let go before the next one is connected, and the hike stays. */
    @Test fun changesTheDevice() {
        val watch = Band("Redmi Watch 4 6A4E", "w")
        app.bandKey.save(key, watch)
        app.hub.start(number, broadcast = true)
        app.hub.connect(app.bands.paired().single())
        wait("the band") { state.connection == Connection.ON && state.route == number }
        assertEquals("a", state.to?.address)
        at(100.0); wait("a place") { state.placed != null }
        mode = "old-walk"
        var free = false
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate).launch { app.hub.free(); free = true }
        wait("let go") { free }
        assertTrue("$state", state.to == null && state.walk != null && app.hub.current == null)
        app.hub.connect(watch)
        wait("the watch, with the old protocol") { state.connection == Connection.ON }
        assertEquals("w" to "Redmi Watch 4 6A4E", state.to?.address to state.facts?.name)
        app.hub.finish()
        wait("the end") { state.connection == Connection.OFF && !processes[1].isAlive }
        val (first, second) = said(0) to said(1)
        assertTrue(first, first.split("; ").last { it.startsWith("place") }.startsWith("place 0/"))
        assertTrue(second, second.startsWith("login") && "Error" !in second)
    }

    @Test fun aHikeWithABrokenLink() {
        app.hub.connect()
        assertEquals(Connection.CONNECTING, state.connection)
        wait("connected") { state.connection == Connection.ON && state.route == number && state.facts?.weather != null }
        val facts = state.facts!!
        assertEquals(listOf<Any?>(81, false, 9_500_000L, 15_000_000L, 2, 1), listOf(facts.battery, facts.charging, facts.free, facts.total, facts.faces, facts.ours))
        assertTrue(state.alerts)
        assertEquals("the card can show it", "Three trails" to "Open-Meteo", app.hub.told.value!!.let { it.place to it.source })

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

    /** Every hour the band gets the weather of the route, of the chosen place, or of the last known own place. */
    @Test fun whereTheHourlyWeatherIsFor() = kotlinx.coroutines.runBlocking {
        val kept = app.getSharedPreferences("weather", android.content.Context.MODE_PRIVATE)
        fun keep(name: String, s: Spot) = kept.edit().putString(name, json.encodeToString(s)).commit()
        assertNull("nothing was chosen", app.hub.weatherSpot(null))
        keep("spot", Spot("Praha", 50.09, 14.42))
        assertEquals("Praha", app.hub.weatherSpot(null)!!.name)
        assertEquals("Three trails", app.hub.weatherSpot(app.routes.find(number))!!.name)
        keep("spot", Spot.HERE)
        assertNull("no place is known", app.hub.weatherSpot(null))
        keep("here", Spot("My location", 50.1, 14.4))
        assertEquals(50.1, app.hub.weatherSpot(null)!!.lat!!, 0.0)
        shadowOf(manager).setLastKnownLocation(LocationManager.GPS_PROVIDER, android.location.Location(LocationManager.GPS_PROVIDER).apply { latitude = 49.12345; longitude = 15.98765; time = System.currentTimeMillis() })
        assertEquals("newer, and only to a kilometre", Spot("My location", 49.12, 15.99), app.hub.weatherSpot(null))
    }

    @Test fun aHikeSendsThePlaceOnlyWhenAsked() {
        app.settings.refresh = 10
        app.hub.connect()
        wait("connected") { state.connection == Connection.ON && state.route == number && state.facts?.weather != null }
        at(100.0); at(112.0)
        app.hub.start(number, broadcast = false)
        settle()
        at(124.0); at(136.0)
        assertNull("not asked for", state.placed)
        assertTrue("" + state.walk, state.walk!!.step!!.along in 130.0..142.0 && state.walk!!.place!!.course != null)
        app.hub.broadcast(true)
        for (i in 0 until 8) at(148.0 + 12 * i)
        wait("a place was sent") { state.placed != null }
        assertTrue("the phone looks often", shadowOf(manager).getLocationRequests(LocationManager.GPS_PROVIDER).all { it.intervalMillis <= 5000 })
        // Past the finish the hike goes on until the user ends it.
        repeat(3) { at(Hike.route.metres.toDouble()) }
        assertTrue(shadowOf(manager).getLocationRequests(LocationManager.GPS_PROVIDER).isNotEmpty())
        app.hub.finish()
        assertNull(state.walk)
        wait("the end") { state.connection == Connection.OFF && !processes[0].isAlive }
        assertNull(state.placed)
        assertTrue("no GPS any more", shadowOf(manager).getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
        val log = said(0).split("; ")
        val places = log.filter { it.startsWith("place") }
        assertTrue("$log", places.size in 3..12 && places.distinct().size == places.size)
        // The real weather comes first, never between the places, and again at the end.
        val end = log.indexOfLast { it.startsWith("place") }
        assertEquals("$log", "weather -8", log[end + 1])
        assertEquals("$log", 2, log.count { it.startsWith("weather") })
        assertEquals("place 0/", log[end].take(8))
    }

    /** How often places go to the band: the time the user chose, a minute when nobody moves, and more near a turn. */
    @Test fun asSeldomAsChosen() {
        app.settings.refresh = 60
        app.hub.start(number, broadcast = true)
        app.hub.connect()
        wait("connected") { state.connection == Connection.ON && state.route == number }
        val turns = Hike.route.turns.map { it.at } + Hike.route.sections.map { it.to } + Hike.route.metres
        val quiet = (0..Hike.route.metres step 10).first { s -> turns.none { it in s - 20..s + 420 } }.toDouble()
        at(quiet); wait("the first place") { state.placed != null }
        fun sent(work: () -> Unit): Int { var n = 0; var last = state.placed; fun look() { if (state.placed != last) { n++; last = state.placed } }; repeat(20) { work(); look() }; return n }
        var s = quiet
        val far = sent { s += 12; at(s) } // 3 minutes
        assertTrue("$far in 3 minutes", far in 2..4)
        val still = sent { at(s) }
        assertTrue("$still while standing", still in 2..4)
        app.settings.refresh = 10
        s = quiet
        val often = sent { s += 12; at(s) }
        assertTrue("$often with 10 s", often in 7..20)
        app.hub.finish()
        wait("the end") { state.connection == Connection.OFF }
    }

    @Test fun aHikeWithoutTheBand() {
        mode = "none"
        app.hub.start(number, broadcast = true)
        app.hub.connect()
        wait("no link") { state.connection == Connection.OFF && state.problem != null }
        val service = Robolectric.buildService(HikeService::class.java, Intent()).create().startCommand(0, 1)
        val vibrator = shadowOf(app.getSystemService(android.os.VibratorManager::class.java).defaultVibrator)
        val first = Hike.route.turns[0].at
        var s = 0.0
        while (s < first - 60) { at(s); s += 12 }
        assertTrue("the hike goes on: $state", state.next != null && state.walk?.step != null && processes.isEmpty())
        assertFalse(vibrator.isVibrating || vibrator.pattern != null)
        while (s < first) { at(s); s += 12 }
        assertNotNull("the phone vibrates at the turn", vibrator.pattern)
        fun title() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.last().extras.getString("android.title")
        wait("the turn in the notification") { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); title() == state.next }
        // The band turns up during the hike, and goes again.
        mode = "walk"
        app.hub.connect()
        wait("connected") { state.connection == Connection.ON && state.route == number }
        at(s); at(s + 12); wait("a place") { state.placed != null }
        app.hub.disconnect()
        wait("let go") { state.connection == Connection.OFF }
        assertTrue("$state", state.walk != null && state.next != null && !shadowOf(service.get()).isStoppedBySelf)
        at(s + 24); assertTrue(state.walk!!.step!!.along > s + 15)
        app.hub.finish()
        wait("the service ends") { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); shadowOf(service.get()).isStoppedBySelf }
        assertTrue(shadowOf(manager).getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
    }

    @Test fun aDemoWalk() {
        app.settings.refresh = 10
        app.hub.start(number, broadcast = true, demo = true)
        app.hub.connect()
        wait("connected") { state.connection == Connection.ON && state.route == number && state.walk?.demo != null }
        app.hub.demoSpeed(60)
        fun demo() = state.walk!!.demo!!
        fun pass(seconds: Int) = repeat(seconds) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); Thread.sleep(15) }
        val from = demo().metres
        pass(30)
        assertTrue("half a minute at 60 km/h: ${demo()}", demo().playing && demo().metres - from in 450..560)
        assertTrue("no GPS for a demo", shadowOf(manager).getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
        app.hub.pause()
        val there = demo().metres
        pass(20)
        assertEquals(there, demo().metres)
        assertFalse(demo().playing)
        assertEquals(there.toDouble(), state.walk!!.step!!.along, 20.0)
        app.hub.skip(100)
        assertEquals(there + 100, demo().metres)
        wait("still sent while it pauses") { state.placed != null }
        app.hub.skip(700); pass(2)
        val way = Hike.route.path.bearing(demo().metres - 8.0, demo().metres + 8.0).toFloat()
        assertEquals("the direction after a jump", 0f, turnBetween(way, state.walk!!.place!!.course!!), 12f)
        app.hub.skip(1_000_000); app.hub.play(); pass(7)
        assertTrue("from the start again: ${demo()}", demo().metres < 200)
        app.hub.skip(demo().total - demo().metres - 40); pass(9)
        assertEquals("it ends at the finish", DemoWalk(demo().total, demo().total, false), demo())
        // Forgotten, it does not send places for hours.
        app.hub.demoSpeed(5); app.hub.play(); assertTrue(demo().playing)
        pass(615)
        assertFalse("$state", demo().playing)
        assertTrue(demo().metres < demo().total)
        app.hub.finish()
        wait("the end") { state.connection == Connection.OFF && !processes[0].isAlive }
        val log = said(0)
        assertTrue(log, "place" in log && "wake" in log && "Error" !in log)
    }

    @Test fun switchedOffDuringTheHike() {
        app.settings.refresh = 10
        app.hub.start(number, broadcast = true)
        app.hub.connect()
        wait("connected") { state.connection == Connection.ON && state.route == number }
        at(100.0); at(112.0); at(124.0)
        wait("a place was sent") { state.placed != null }
        app.hub.broadcast(false)
        wait("no more places") { state.placed == null }
        at(136.0); at(148.0)
        assertNull(state.placed)
        app.hub.finish()
        wait("the end") { state.connection == Connection.OFF && !processes[0].isAlive }
        val log = said(0).split("; ")
        assertTrue("$log", "place 0/" in log.last { it.startsWith("place") } && log.count { it == "weather -8" } == 1)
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
        assertEquals(BandHub.NO_LINK, state.problem)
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

    /** Only who is out of reach goes to the band, with either GPS. */
    @Test fun aLostFriend() {
        var heard: ((ByteArray) -> Unit)? = null
        app.radio = { object : Radio {
            override fun start(tags: List<ByteArray>, heard2: (ByteArray) -> Unit): String? { heard = heard2; return null }
            override fun say(next: ByteArray, all: List<ByteArray>) {}
            override val ready get() = heard != null
            override fun stop() { heard = null }
        } }
        app.settings.refresh = 10
        for ((i, broadcast) in listOf(false, true).withIndex()) {
            app.hub.start(number, broadcast, together = Together(ByteArray(16) { 5 }, "Marek"))
            app.hub.connect()
            wait("connected") { state.connection == Connection.ON && state.route == number && state.facts?.weather != null && state.walk?.party != null && heard != null }
            val invite = Invites.read(state.walk!!.party!!.code)!!
            val group = Company(invite.key, invite.points[0].lat, invite.points[0].lon)
            var time = System.currentTimeMillis() / 1000
            fun anna(s: Double) { val p = Hike.route.path.at(s); val g = Hike.route.ground; heard!!(group.place(1, ++time, Shared(g.lat0 + p.y / 111320.0, g.lon0 + p.x / g.kx, s / Hike.route.metres, false, false))) }
            heard!!(group.name(1, time, "Anna"))
            for (k in 0..8) { anna(300.0 + 12 * k); at(300.0 + 12 * k) }
            for (k in 9..36) at(300.0 + 12 * k) // more than four minutes without her
            settle(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8)); settle()
            for (k in 37..40) at(300.0 + 12 * k)
            anna(780.0); at(792.0); settle(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8)); settle()
            for (k in 42..45) { anna(300.0 + 12 * k); at(300.0 + 12 * k) }
            app.hub.finish()
            wait("the end") { state.connection == Connection.OFF && !processes[i].isAlive }
            val log = said(i).split("; ")
            assertEquals("the band has its weather at the end: $log", "hours -9", log.last())
            println("broadcast $broadcast: $log")
            fun friend(l: String): Boolean { if (!l.startsWith("place")) return false; val (a, u, t, h) = l.drop(6).split("/").map { it.toInt() }; return h % 100 == (3 * a + 7 * u + 11 * t + 13 * (h / 100) + 89) % 97 }
            val about = log.indices.filter { friend(log[it]) }
            if (broadcast) {
                assertEquals("lost and back: $log", 2, about.size)
                assertTrue("$log", about.all { log[it + 1] == "wake" } && log.count { it.startsWith("place") } > 10)
            } else {
                assertEquals("lost and back: $log", 2, about.size)
                assertTrue("$log", about.all { log[it + 1] == "wake" })
                assertTrue("the weather is back with her: $log", log.drop(about[1]).any { it.startsWith("weather") })
                assertEquals("no other place: $log", 2, log.count { it.startsWith("place") })
            }
        }
    }

    /** The band is free of the hike before when the next one starts, also when nobody ended it. */
    @Test fun theNextHikeStartsClean() {
        app.settings.refresh = 10
        app.hub.start(number, broadcast = true)
        app.hub.connect()
        wait("connected") { state.connection == Connection.ON && state.route == number && state.facts?.weather != null }
        for (k in 0..3) at(300.0 + 12 * k)
        wait("a place") { state.placed != null }
        app.hub.start(number, broadcast = false)
        wait("no place") { state.placed == null }
        settle()
        app.hub.finish()
        wait("the end") { state.connection == Connection.OFF && !processes[0].isAlive }
        val log = said(0).split("; ")
        val last = log.indexOfLast { it.startsWith("place") }
        assertTrue("the hike before is over, then comes the weather: $log", log.take(last).any { it.startsWith("place") } && log.drop(last).any { it.startsWith("weather") })
    }

    @Test fun anotherAppTakesTheBand() {
        mode = "cut"
        app.hub.connect()
        wait("seen") { state.taken }
        val tries = processes.size
        assertTrue("$tries", tries in 2..4)
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); Thread.sleep(20) }
        assertTrue("BandNav does not fight for it: ${processes.size - tries} more in 20 s", processes.size - tries <= 2)
        mode = "walk"
        wait("a link that stays") { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); state.connection == Connection.ON && !state.taken }
    }

    @Test fun withoutTheLocation() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        app.hub.connect()
        wait("connected") { state.connection == Connection.ON && state.route == number }
        assertFalse(state.alerts)
        assertNull(state.next)
    }
}
