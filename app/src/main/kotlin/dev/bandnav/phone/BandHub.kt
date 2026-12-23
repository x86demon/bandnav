package dev.bandnav.phone

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import dev.bandnav.core.Follower
import dev.bandnav.core.GpxException
import dev.bandnav.core.GpxReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as Work
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.io.Closeable
import java.io.IOException
import java.security.GeneralSecurityException

/** What the band said last, kept for the time without a link. at and weather are in milliseconds. on: routes with a watchface there; sent: when BandNav sent them itself. */
@Serializable data class BandFacts(
    val name: String, val address: String, val battery: Int? = null, val charging: Boolean = false, val free: Long? = null, val total: Long? = null,
    val faces: Int? = null, val ours: Int? = null, val at: Long = 0, val weather: Long? = null,
    val on: List<Int>? = null, val sent: Map<Int, Long> = emptyMap(),
)

/** AWAY: the link broke, and BandNav tries again. */
enum class Connection { OFF, CONNECTING, ON, AWAY }

/** choose: the bands to choose from before anything can start. route: the one the band shows now. next: where it goes, in words. */
data class BandState(
    val connection: Connection = Connection.OFF, val facts: BandFacts? = null, val problem: String? = null, val choose: List<Band> = emptyList(),
    val alerts: Boolean = false, val route: Int? = null, val next: String? = null,
)

/** There is no link to the band, or not any more. */
class BandGone(val why: Why) : IOException(why.name) { enum class Why { NO_LINK, SILENT, BROKE } }

/**
 * The one link to the band. A watchface is sent over it, and for a hike it stays open: then BandNav wakes the band at turns and sends the weather.
 * It never connects by itself; only a link that the user asked for is tried again. The watchface needs none of this.
 */
class BandHub(private val app: BandNavApp) {
    private class Open(val band: Band, val socket: Closeable, val link: BandLink)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = app.getSharedPreferences("band", Context.MODE_PRIVATE)
    private val shown = MutableStateFlow(BandState(facts = store.getString("facts", null)?.let { runCatching { json.decodeFromString<BandFacts>(it) }.getOrNull() }))
    val state: StateFlow<BandState> = shown

    private val one = Mutex()
    private val pulse = Channel<Unit>(Channel.CONFLATED)
    private val guide = Guide(app, ::step) { pulse.trySend(Unit) }
    private var hike: Work? = null
    private var band: Band? = null
    private var late = 0L
    @Volatile private var open: Open? = null
    @Volatile private var trying: Closeable? = null
    @Volatile private var heard = 0L

    /** The band of the present connection. */
    val current: Band? get() = band.takeIf { hike?.isActive == true }

    /** Does something with the band, over the open link or a new one, which stays open. Throws BandGone or BandRefused. */
    suspend fun <T> use(band: Band, work: (BandLink) -> T): T = one.withLock {
        coroutineScope {
            var quiet = false
            heard = SystemClock.uptimeMillis()
            // The phone may sleep meanwhile; that time does not count.
            val watch = launch { while (true) { delay(1000); if (SystemClock.uptimeMillis() - heard > QUIET) { quiet = true; cut() } } }
            var linked = false
            try {
                withContext(Dispatchers.IO) {
                    if (open?.band?.address != band.address) cut()
                    val now = open ?: run {
                        val secret = app.bandKey.read() ?: throw BandRefused("The key of the band cannot be read. Enter it again in Settings.")
                        val (socket, connect) = app.bands.socket(band)
                        trying = socket
                        try {
                            ensureActive()
                            connect()
                            linked = true
                            heard = SystemClock.uptimeMillis()
                            val link = BandLink(socket.input, socket.output, secret, { scope.launch { if (open?.socket === socket) cut() } }) { heard = SystemClock.uptimeMillis() }
                            link.login()
                            ensureActive()
                            Open(band, socket, link).also { open = it }
                        } catch (e: Exception) {
                            runCatching { socket.close() }
                            throw e
                        } finally {
                            trying = null
                        }
                    }
                    linked = true
                    work(now.link)
                }
            } catch (e: BandRefused) {
                throw e
            } catch (e: SecurityException) {
                throw BandRefused(NO_PERMISSION)
            } catch (e: GeneralSecurityException) {
                throw BandRefused("This phone lacks a cipher the band needs. Send with Gadgetbridge instead.")
            } catch (e: IOException) {
                cut()
                throw BandGone(if (!linked) BandGone.Why.NO_LINK else if (quiet) BandGone.Why.SILENT else BandGone.Why.BROKE)
            } finally {
                watch.cancel()
            }
        }
    }

    /** Asks the band about itself. Called inside use. sent: the watchface on the band may be a new one of the same route. */
    fun ask(band: Band, link: BandLink, sent: Boolean = false): BandInfo {
        val info = link.info()
        val faces = link.faces()
        val mine = app.routes.all.value.map { "${it.number}" }.toSet()
        val on = faces.find { it.on }?.id?.takeIf { it in mine }?.toInt()
        val there = faces.mapNotNull { f -> f.id.takeIf { it in mine }?.toInt() }
        scope.launch {
            fact { old ->
                val known = old?.takeIf { it.address == band.address }
                BandFacts(band.name, band.address, info.battery, info.charging, info.free, info.total, faces.size, there.size, System.currentTimeMillis(), known?.weather, there, known?.sent.orEmpty().filterKeys { it in there })
            }
            if (current != null) follow(on, sent)
        }
        return info
    }

    /** A watchface just arrived there. made: when it was made on the phone. */
    fun arrived(number: Int, made: Long) { scope.launch { fact { it?.copy(on = (it.on.orEmpty() + number).distinct(), sent = it.sent + (number to made)) } } }

    /** Stays connected until disconnect(). Without a band the one from last time is meant, or the only one. */
    fun connect(to: Band? = null) {
        if (hike?.isActive == true) return
        val band = to ?: try {
            val all = app.bands.paired()
            all.find { it.address == state.value.facts?.address } ?: all.singleOrNull() ?: return shown.update { it.copy(choose = all, problem = if (all.isEmpty()) NO_BAND else null) }
        } catch (e: SecurityException) {
            return shown.update { it.copy(problem = NO_PERMISSION) }
        }
        this.band = band
        shown.update { it.copy(connection = Connection.CONNECTING, problem = null, choose = emptyList(), alerts = guide.allowed()) }
        hike = scope.launch {
            var once = false
            var tries = 0
            var away = 0L
            while (true) {
                try {
                    awake { use(band) { ask(band, it) } }
                    once = true
                    tries = 0
                    away = 0
                    shown.update { it.copy(connection = Connection.ON) }
                    if (late != 0L && SystemClock.elapsedRealtime() - late < LATE) state.value.route?.let { wake(it) }
                    stay(band)
                } catch (e: BandRefused) {
                    return@launch end(e.message)
                } catch (e: BandGone) {
                    if (!once) return@launch end(if (e.why == BandGone.Why.NO_LINK) "No link to the band. It takes only one app at a time: disconnect it in Gadgetbridge, or pause Mi Fitness." else "The band stopped answering. Keep it near the phone and try again.")
                }
                val now = SystemClock.elapsedRealtime()
                if (away == 0L) away = now
                if (now - away > GIVE_UP) return@launch end("The band was out of reach for an hour.")
                shown.update { it.copy(connection = Connection.AWAY) }
                rest(minOf(60_000L, 3_000L shl minOf(tries++, 5))) { open != null }
            }
        }
    }

    fun disconnect() {
        if (hike?.isActive != true) return shown.update { it.copy(choose = emptyList(), problem = null) }
        hike?.cancel()
        end(null)
    }

    /** Closes a link that nobody asked to keep. */
    fun release() { if (current == null) cut() }

    /** Closes the link in any case. A connection for a hike comes back. */
    fun cut() {
        val sockets = listOfNotNull(open?.socket, trying)
        open = null
        trying = null
        if (sockets.isNotEmpty()) scope.launch(Dispatchers.IO) { for (s in sockets) runCatching { s.close() } }
        pulse.trySend(Unit)
    }

    /** Hands the weather to the band when it is connected. Returns when that was, or null. */
    suspend fun weather(w: Weather, place: String): Long? {
        val band = current?.takeIf { state.value.connection == Connection.ON } ?: return null
        return try {
            use(band) { it.weather(w, place, System.currentTimeMillis() / 1000) }
            System.currentTimeMillis().also { time -> fact { it?.copy(weather = time) } }
        } catch (e: IOException) {
            null
        }
    }

    private fun end(problem: String?) {
        guide.stop()
        band = null
        late = 0
        hike = null
        cut()
        shown.update { it.copy(connection = Connection.OFF, problem = problem, route = null, next = null) }
    }

    /** Returns when the link is gone. */
    private suspend fun stay(band: Band) {
        var asked = SystemClock.elapsedRealtime()
        var sky = 0L
        while (open != null) {
            val now = SystemClock.elapsedRealtime()
            if (now >= sky) sky = now + if (freshWeather()) HOUR else HOUR / 6
            if (now - asked >= ASK) { awake { use(band) { ask(band, it) } }; asked = SystemClock.elapsedRealtime() }
            rest(minOf(sky, asked + ASK) - SystemClock.elapsedRealtime()) { open == null }
        }
    }

    /** Positions wake this too, because the clock of a waiting app stands still while the phone sleeps. */
    private suspend fun rest(time: Long, enough: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + time
        while (!enough()) {
            val left = end - SystemClock.elapsedRealtime()
            if (left <= 0) return
            withTimeoutOrNull(left) { pulse.receive() }
        }
    }

    /** For the route on the band, or the place on the weather card. The own place is not looked up in the background. */
    private suspend fun freshWeather(): Boolean {
        val route = state.value.route?.let(app.routes::find)
        val spot = try {
            if (route != null) withContext(Dispatchers.IO) { weatherPlace(app.routes.gpx(route.number).inputStream().use(GpxReader::read)) }.let { (lat, lon) -> Spot(route.name, lat, lon) }
            else app.getSharedPreferences("weather", Context.MODE_PRIVATE).getString("spot", null)?.let { json.decodeFromString<Spot>(it) }
        } catch (e: GpxException) { null } catch (e: IOException) { null } catch (e: IllegalArgumentException) { null }
        if (spot?.lat == null || spot.lon == null) return true
        return try {
            weather(app.askWeather(spot.lat, spot.lon), spot.name) != null
        } catch (e: WeatherFailure) {
            false
        }
    }

    private suspend fun follow(number: Int?, again: Boolean) {
        if (!again && number == state.value.route && (number == null || guide.follows(number))) return
        shown.update { it.copy(route = number, next = null) }
        val route = number?.let(app.routes::find)
        guide.follow(number, route?.let { withContext(Dispatchers.IO) { runCatching { app.routes.face(it).readBytes() }.getOrNull() } })
    }

    private fun step(number: Int, s: Follower.Step) {
        if (current == null) return
        shown.update { it.copy(next = words(s)) }
        if (s.alert == null) return
        Log.i("BandNav", "alert ${s.alert}")
        late = SystemClock.elapsedRealtime()
        hike?.let { scope.launch(it) { wake(number) } } // ends with the connection
    }

    /** Not when the user has chosen another watchface meanwhile. */
    private suspend fun wake(number: Int) {
        val band = current ?: return
        try {
            awake { use(band) { link -> if (link.faces().any { it.on && it.id == "$number" }) link.choose("$number") } }
            late = 0
        } catch (e: IOException) {
            // The connection comes back by itself, and then this is tried once more.
        }
    }

    private fun fact(change: (BandFacts?) -> BandFacts?) {
        val next = change(state.value.facts) ?: return
        shown.update { it.copy(facts = next) }
        store.edit { putString("facts", json.encodeToString(next)) }
    }

    /** The phone must not fall asleep between a position and the answer of the band. */
    private suspend fun <T> awake(work: suspend () -> T): T {
        val lock = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bandnav:band")
        lock.acquire(QUIET + 5000)
        try { return work() } finally { if (lock.isHeld) lock.release() }
    }

    companion object {
        const val QUIET = 30_000L
        private const val LATE = 20_000L
        private const val HOUR = 3600_000L
        private const val ASK = HOUR / 6
        private const val GIVE_UP = HOUR
        const val NO_BAND = "No Smart Band 9 Pro is paired with this phone, or Bluetooth is off."
        const val NO_PERMISSION = "BandNav may not use Bluetooth. Allow Nearby devices for BandNav in the settings of the phone."

        fun words(s: Follower.Step): String {
            if (s.off > 2000) return "The route is ${BandRoute.metres(s.off)} away"
            if (s.offRoute) return "Off the route, ${BandRoute.metres(s.off)}"
            val what = when (s.action) { 1 -> "Straight on"; 2 -> "Left"; 3 -> "Right"; 4 -> "Slightly left"; 5 -> "Slightly right"; 14 -> "Finish"; else -> "Turn back" }
            return listOfNotNull("$what in ${BandRoute.metres(s.metres)}", s.street, s.change?.takeIf { it != dev.bandnav.core.Trail.NONE }?.let { "${it.key} trail" }).joinToString(", ")
        }
    }
}
