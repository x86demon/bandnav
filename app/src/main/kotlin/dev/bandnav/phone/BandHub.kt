package dev.bandnav.phone

import android.content.Context
import android.location.Location
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import androidx.core.content.edit
import dev.bandnav.core.Device
import dev.bandnav.core.Follower
import dev.bandnav.core.GpxException
import dev.bandnav.core.GpxReader
import dev.bandnav.core.Invites
import dev.bandnav.core.Near
import dev.bandnav.core.PhonePlace
import dev.bandnav.core.RouteBuilder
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
import kotlin.random.Random

/** What the band said last, kept for the time without a link. at and weather are in milliseconds. on: routes with a watchface there; sent: when BandNav sent them itself. */
@Serializable data class BandFacts(
    val name: String, val address: String, val battery: Int? = null, val charging: Boolean = false, val free: Long? = null, val total: Long? = null,
    val faces: Int? = null, val ours: Int? = null, val at: Long = 0, val weather: Long? = null,
    val on: List<Int>? = null, val sent: Map<Int, Long> = emptyMap(),
)

/** AWAY: the link broke, and BandNav tries again. */
enum class Connection { OFF, CONNECTING, ON, AWAY }

/**
 * choose: the bands to choose from before anything can start. route: the one the band shows now. next: where it goes, in words.
 * taken: another app pulls the band away each time.
 * to: the device of the present connection, also while it is only tried.
 * walk: the hike that was started, with or without the band. placed: when the band got a place last, in milliseconds.
 */
data class BandState(
    val connection: Connection = Connection.OFF, val facts: BandFacts? = null, val problem: String? = null, val choose: List<Band> = emptyList(),
    val alerts: Boolean = false, val route: Int? = null, val next: String? = null, val placed: Long? = null, val walk: Walk? = null, val taken: Boolean = false, val to: Band? = null,
    val help: Help? = null,
)

/** What became of the place that helps the GPS of a watch. */
enum class Help(val text: String) { BUSY("Sending…"), DONE("The watch has your position"), NO_PLACE("The phone has no exact position. Try outside."), FAILED("Not sent. Try again.") }

/** Its GPS starts sooner when the phone tells where it is. */
val Device.takesHelp get() = this == Device.WATCH_4

/** A hike on one of the routes. broadcast: the band gets the place of the phone. party: the friends on the same hike. */
data class Walk(val number: Int, val broadcast: Boolean, val place: Spotted? = null, val step: Follower.Step? = null, val demo: DemoWalk? = null, val kmh: Int = DemoWalk.SPEEDS[1], val party: Party? = null)

/** A walk along the route that the app makes up, to show or to test the watchface without going out. */
data class DemoWalk(val metres: Int, val total: Int, val playing: Boolean) {
    companion object { val SPEEDS = listOf(5, 15, 30, 60) }
}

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
    private val guide = Guide(app, { app.settings.refresh }, ::step, ::place) { pulse.trySend(Unit) }
    private var leaving: Work? = null
    private var placing: Work? = null
    private var helping: Work? = null
    private var lastPlace: Triple<PhonePlace, Location, Long>? = null
    private var placeSent = 0L
    private var sentFrom: Location? = null
    private var count = 0
    private var walking: Work? = null
    private var walked = 0.0
    private var starting: Work? = null
    private var picked = false
    private var sky: Pair<Weather, String>? = null
    /** The weather the band got by itself, for the card. */
    val told = MutableStateFlow<Report?>(null)
    private var team: Team? = null
    private var missing = Absent()
    private var telling: Work? = null
    /** The band is being told of a friend, and nothing else may be sent. */
    private var holding = false
    /** The band may still have the place of a friend, or one of a hike before. */
    private var stale = false
    /** No news of friends before this, and no places of mine. */
    private var quietUntil = 0L
    private var cleanUntil = 0L
    /** When the own Bluetooth did not work the last time. */
    private var deaf = 0L
    private var grid: PhonePlace? = null

    private var link: Work? = null
    private var band: Band? = null
    private var late = 0L
    @Volatile private var open: Open? = null
    @Volatile private var trying: Closeable? = null
    @Volatile private var heard = 0L

    /** The band of the present connection. */
    val current: Band? get() = band.takeIf { link?.isActive == true }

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
                        val secret = app.bandKey.read(band) ?: throw BandRefused(if (app.bandKey.has(band)) "The key of the band cannot be read. Enter it again in Devices." else "BandNav has no key for ${band.name}. Enter it in Devices.")
                        val (socket, connect) = app.bands.socket(band)
                        trying = socket
                        try {
                            ensureActive()
                            connect()
                            linked = true
                            heard = SystemClock.uptimeMillis()
                            val link = BandLink(socket.input, socket.output, secret, { scope.launch { if (open?.socket === socket) cut() } }) { heard = SystemClock.uptimeMillis() }
                            link.login()
                            Log.i("BandNav", "logged in, packets of version ${link.version}")
                            app.bandKey.adopt(band)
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
        val mine = app.routes.all.value.filter { it.look.device == band.device }.associate { it.id to it.number }
        val on = faces.find { it.on }?.let { mine[it.id] }
        val there = faces.mapNotNull { mine[it.id] }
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
        if (link?.isActive == true) return
        leaving?.cancel()
        val band = to ?: try {
            val paired = app.bands.paired()
            val route = state.value.walk?.let { app.routes.find(it.number) }?.look?.device
            // For a hike the device its watchface is made for, when there is one.
            val all = paired.filter { it.device == route }.ifEmpty { paired }
            all.find { it.address == state.value.facts?.address } ?: all.singleOrNull() ?: all.singleOrNull(app.bandKey::has) ?: return shown.update { it.copy(choose = all, problem = if (all.isEmpty()) NO_BAND else null) }
        } catch (e: SecurityException) {
            return shown.update { it.copy(problem = NO_PERMISSION) }
        }
        this.band = band
        shown.update { it.copy(connection = Connection.CONNECTING, problem = null, choose = emptyList(), alerts = guide.allowed(), taken = false, to = band) }
        link = scope.launch {
            var once = false
            var tries = 0
            var away = 0L
            var pulled = 0
            while (true) {
                var linked = 0L
                var calm: Work? = null
                try {
                    awake { use(band) { ask(band, it) } }
                    if (stale) awake { stopPlaces(band) }
                    once = true
                    linked = SystemClock.elapsedRealtime()
                    if (pulled == 0) tries = 0
                    away = 0
                    shown.update { it.copy(connection = Connection.ON) }
                    helpGps()
                    calm = launch { delay(CALM); tries = 0; pulled = 0; shown.update { it.copy(taken = false) } }
                    if (late != 0L && SystemClock.elapsedRealtime() - late < LATE) state.value.route?.let { wake(it) }
                    stay(band)
                } catch (e: BandRefused) {
                    return@launch end(e.message)
                } catch (e: BandGone) {
                    if (!once) return@launch end(if (e.why == BandGone.Why.NO_LINK) NO_LINK else STOPPED)
                }
                calm?.cancel()
                val now = SystemClock.elapsedRealtime()
                // The place of a friend may not have arrived, or another app has sent its weather meanwhile.
                missing.doubt()
                // Out of reach the link does not come at all. One that comes and breaks at once, again and again, is taken by another app; then BandNav asks more seldom.
                if (linked != 0L) { if (now - linked < CALM) pulled++ else pulled = 0 }
                if (pulled >= 2 && !state.value.taken) { Log.i("BandNav", "another app takes the band"); shown.update { it.copy(taken = true) } }
                if (away == 0L) away = now
                if (now - away > GIVE_UP) return@launch end("The band was out of reach for an hour.")
                shown.update { it.copy(connection = Connection.AWAY) }
                rest(minOf(60_000L, 3_000L shl minOf(tries++, 5))) { open != null }
            }
        }
    }

    /** Tells a watch where it is, so that its own GPS starts sooner. A wrong place would do harm, so it must be new and exact. */
    fun helpGps() {
        val band = current?.takeIf { it.device?.takesHelp == true && state.value.connection == Connection.ON } ?: return
        if (helping?.isActive == true) return
        shown.update { it.copy(help = Help.BUSY) }
        helping = link?.let { scope.launch(it) {
            val place = try { Place.find(app, HELP_AGE) } catch (e: Place.Unknown) { null }?.takeIf { l -> l.hasAccuracy() && l.accuracy <= HELP_M }
            val end = if (place == null) Help.NO_PLACE else try {
                awake { use(band) { link -> link.here(place.latitude, place.longitude, System.currentTimeMillis() / 1000) } }
                Help.DONE
            } catch (e: IOException) { Help.FAILED }
            Log.i("BandNav", "help for the GPS of the watch: $end")
            shown.update { s -> s.copy(help = end) }
        } }
    }

    /** Lets go of the band and returns when that is done, so that another one can be connected. */
    suspend fun free() { disconnect(); leaving?.join() }

    fun disconnect() {
        if (link?.isActive != true) return shown.update { it.copy(choose = emptyList(), problem = null) }
        val band = band
        if (touched()) stale = true
        val restore = band != null && stale && state.value.connection == Connection.ON
        link?.cancel()
        if (!restore) return end(null)
        if (state.value.walk == null) guide.stop()
        // The band would keep the place as its weather.
        leaving = scope.launch {
            withTimeoutOrNull(LEAVE) { runCatching { stopPlaces(band) } }
            ensureActive()
            end(null)
        }
    }

    /** Starts a hike on this route. It needs no band; one that is connected, or is connected later, shows the route and gets the places. */
    fun start(number: Int, broadcast: Boolean, demo: Boolean = false, together: Together? = null) {
        val route = app.routes.find(number) ?: return
        walking?.cancel()
        starting?.cancel()
        alone()
        guide.stop()
        // What the band has of the hike before means nothing on this one.
        if (touched()) stale = true
        telling?.cancel()
        missing = Absent()
        walked = 0.0
        picked = false
        guide.broadcast = broadcast
        shown.update { it.copy(walk = Walk(number, broadcast), next = null, alerts = guide.allowed()) }
        starting = scope.launch {
            guide.follow(number, withContext(Dispatchers.IO) { runCatching { app.routes.face(route).readBytes() }.getOrNull() }, hike = true)
            if (demo) play()
            if (state.value.connection == Connection.ON) {
                helpGps()
                if (stale) current?.let { try { awake { stopPlaces(it) } } catch (e: IOException) { /* done when the link is back */ } }
                pick(number)
            }
            if (together != null) gather(route, together)
        }
    }

    /** Begins to talk to the friends, until the end of the hike. Runs in starting. */
    private suspend fun gather(route: Saved, together: Together) {
        val line = guide.route ?: return
        val (first, code, link) = try {
            withContext(Dispatchers.Default) {
                val gpx = app.routes.gpx(route.number).inputStream().use(GpxReader::read)
                val plain = RouteBuilder.build(gpx, Near(emptyList(), emptyList(), emptyList()))
                val code = Invites.write(together.key, route.name, plain, CODE)
                // All phones count from the first place of the invitation.
                Triple(Invites.read(code)!!.points.first().let { it.lat to it.lon }, code, Invites.write(together.key, route.name, plain, LINK))
            }
        } catch (e: GpxException) { return } catch (e: IOException) { return }
        onWalk { it.copy(party = Party(code, link)) }
        missing = Absent()
        grid = PhonePlace(line)
        val team = Team(app.radio(), together, first, line, Random.nextInt(1, 0x10000), System::currentTimeMillis, SystemClock::elapsedRealtime) { friends, problem ->
            onWalk { w -> w.copy(party = w.party?.copy(friends = friends, problem = problem)) }
        }
        this.team = team
        state.value.walk?.let { w -> if (w.step != null && w.place != null) team.at(w.place.lat, w.place.lon, w.step) }
        while (true) { team.tick(); tellFriends(); delay(Team.EVERY) }
    }

    private fun alone() { team?.stop(); team = null }

    /** The band shows a friend who is out of reach. It works with the GPS of the band too, and nothing is sent while all walk together. */
    private fun tellFriends() {
        val walk = state.value.walk ?: return
        val party = walk.party ?: return
        // With the own Bluetooth off everybody would be missing.
        val now = SystemClock.elapsedRealtime()
        if (party.problem != null) deaf = now
        if (party.problem != null || telling?.isActive == true || now < quietUntil) return
        val band = current ?: return
        if (state.value.connection != Connection.ON || state.value.route != walk.number) return
        val news = missing.next(party.friends, now, deaf) ?: return
        val heard = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - news.at)
        val values = grid?.run { if (news.lat != null && news.lon != null) lost(news.number, news.lat, news.lon, heard / 1000) else PhonePlace.back(news.number) } ?: return
        val id = app.routes.find(walk.number)?.id ?: return
        telling = link?.let { scope.launch(it) {
            holding = true
            try {
                placing?.join()
                awake {
                    val there = use(band) { link ->
                        // On another watchface it would look like weather.
                        (link.faces().any { it.on && it.id == id }).also { if (it) link.place(values, System.currentTimeMillis() / 1000) }
                    }
                    if (!there) { quietUntil = SystemClock.elapsedRealtime() + PLACE_AGAIN; return@awake }
                    missing.told(news, SystemClock.elapsedRealtime())
                    Log.i("BandNav", "band: friend ${news.number} ${if (news.lat == null) "is back" else "is lost"}")
                    // The watchface reads the values when it opens, and only then can the band vibrate. The next message has to wait for that.
                    wake(walk.number)
                    delay(HOLD)
                    // With the GPS of the band nothing else would replace the message.
                    if (!missing.any && state.value.walk?.broadcast == false) {
                        val sky = sky
                        if (sky != null) use(band) { it.weather(sky.first, sky.second, System.currentTimeMillis() / 1000) } else stale = true
                    }
                }
            } catch (e: IOException) {
                // The connection comes back by itself, and then all of it is told again.
            } finally {
                holding = false
            }
            // The message took the place of the own one, and a turn may have come meanwhile.
            if (state.value.walk?.broadcast == true) {
                sendPlace()
                if (late > now) { placing?.join(); wake(walk.number) }
            }
        } }
    }

    /** The end of the hike: the band gets its weather back and is let go. */
    fun finish() {
        walking?.cancel()
        starting?.cancel()
        alone()
        guide.stop()
        guide.broadcast = false
        shown.update { it.copy(walk = null, next = null) }
        disconnect()
    }

    /** The map of the hike is on the screen of the phone. */
    fun watch(on: Boolean) { guide.watched = on }

    fun broadcast(on: Boolean) {
        if (state.value.walk == null) return
        guide.broadcast = on
        onWalk { it.copy(broadcast = on) }
        val band = current ?: return
        if (!on && touched()) link?.let { scope.launch(it) { try { awake { stopPlaces(band) } } catch (e: IOException) { /* the band is gone, and so is the place soon */ } } }
    }

    private fun onWalk(change: (Walk) -> Walk) = shown.update { it.copy(walk = it.walk?.let(change)) }

    /** Puts the watchface of the hike on the screen of the band. Once: after that the user may choose another. */
    private suspend fun pick(number: Int) {
        val band = current ?: return
        if (picked) return
        val route = app.routes.find(number) ?: return
        picked = true
        try {
            if (awake { use(band) { link -> route.look.device == band.device && link.faces().any { it.id == route.id } && link.choose(route.id) } }) shown.update { it.copy(route = number) }
        } catch (e: IOException) {
            picked = false
        }
    }

    /** Walks the route by itself from the start, or goes on after a pause. Used to show or to test a route at home. */
    fun play() {
        val walk = state.value.walk ?: return
        if (guide.total <= 0) return
        if (walked >= guide.total) walked = 0.0
        val began = SystemClock.elapsedRealtime()
        told(playing = true)
        walking?.cancel()
        walking = scope.launch {
            var before = began
            while (true) {
                val now = SystemClock.elapsedRealtime()
                val at = state.value.walk ?: break
                if (at.demo?.playing == true) {
                    walked = minOf(guide.total, walked + (now - before) / 1000.0 * at.kmh / 3.6)
                    // Every place may be written to the storage of the band, so a forgotten demo must end.
                    told(playing = walked < guide.total && !(at.broadcast && now - began >= DEMO_LONGEST))
                }
                before = now
                guide.demo(walked) // also while it pauses, or the band would say that the phone is lost
                awake { delay(1000) }
            }
        }
    }

    fun pause() { if (state.value.walk?.demo != null) told(playing = false) }
    fun demoSpeed(kmh: Int) = onWalk { it.copy(kmh = kmh) }

    fun skip(metres: Int) {
        val demo = state.value.walk?.demo ?: return
        walked = minOf(guide.total, walked + metres)
        told(demo.playing)
    }

    private fun told(playing: Boolean) = onWalk { it.copy(demo = DemoWalk(walked.toInt(), guide.total.toInt(), playing)) }

    private suspend fun stopPlaces(band: Band) {
        telling?.cancel()
        placing?.join()
        // The watchface reads first that the hike before is over.
        quietUntil = SystemClock.elapsedRealtime() + HOLD
        cleanUntil = quietUntil
        use(band) { link ->
            link.place(PhonePlace.ended(System.currentTimeMillis() / 1000), System.currentTimeMillis() / 1000)
            sky?.let { (w, name) -> link.weather(w, name, System.currentTimeMillis() / 1000) }
        }
        missing.cleared()
        stale = false
        shown.update { it.copy(placed = null) }
    }

    /** The band has, or gets at this moment, something of a hike instead of its weather. */
    private fun touched() = stale || state.value.placed != null || missing.any || placing?.isActive == true || holding

    /** As seldom as the user wants, because the band may write weather to its storage, which wears out. More often near a turn, and always where the band is woken. */
    private fun place(grid: PhonePlace, location: Location, s: Follower.Step) {
        lastPlace = Triple(grid, location, SystemClock.elapsedRealtime())
        if (SystemClock.elapsedRealtime() < cleanUntil) return
        val quiet = SystemClock.elapsedRealtime() - placeSent
        val every = app.settings.refresh.let { if (s.offRoute || s.metres < NEAR_M) minOf(it, NEAR_S) else it } * 1000L
        val moved = sentFrom?.distanceTo(location) ?: Float.MAX_VALUE
        if (quiet >= PLACE_EVERY && (state.value.placed == null || s.alert != null || quiet >= PLACE_AGAIN || quiet >= every - 1000 && moved >= MOVED_M)) sendPlace()
    }

    private fun sendPlace() {
        val band = current ?: return
        val (grid, l, at) = lastPlace ?: return
        val walk = state.value.walk ?: return
        // Another watchface would read the numbers in another way.
        if (!walk.broadcast || state.value.route != walk.number || state.value.connection != Connection.ON || placing?.isActive == true || holding || SystemClock.elapsedRealtime() - at > PLACE_OLD) return
        placeSent = SystemClock.elapsedRealtime()
        sentFrom = l
        count++
        val values = grid.values(l.latitude, l.longitude, System.currentTimeMillis() / 1000)
        placing = link?.let {
            scope.launch(it) {
                try {
                    awake { use(band) { link ->
                        val before = link.placesFound
                        link.place(values, System.currentTimeMillis() / 1000)
                        if (link.placesFound != before) Log.i("BandNav", "weather places: ${link.placesFound}")
                        if (count % 12 == 1) Log.i("BandNav", "place message $count sent")
                    } }
                    if (state.value.walk?.broadcast == true) shown.update { s -> s.copy(placed = System.currentTimeMillis()) }
                } catch (e: IOException) {
                    // The connection comes back by itself, and then the next place is sent.
                }
            }
        }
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
            sky = w to place
            use(band) { it.weather(w, place, System.currentTimeMillis() / 1000, current = state.value.walk?.broadcast != true && !missing.any) }
            System.currentTimeMillis().also { time -> fact { it?.copy(weather = time) } }
        } catch (e: IOException) {
            null
        }
    }

    /** The link is over; a hike goes on without the band. */
    private fun end(problem: String?) {
        val alone = state.value.walk == null
        if (alone) guide.stop()
        picked = false
        band = null
        late = 0
        link = null
        cut()
        lastPlace = null
        if (state.value.placed != null || alone && missing.any) stale = true
        if (alone) missing.cleared() else missing.doubt()
        shown.update { it.copy(connection = Connection.OFF, problem = problem, route = null, next = if (alone) null else it.next, placed = null, taken = false, to = null, help = null) }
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

    /** For the route on the band, or the place on the weather card. */
    private suspend fun freshWeather(): Boolean {
        val spot = weatherSpot(state.value.route?.let(app.routes::find)) ?: return true
        return try {
            val w = app.askFullWeather(spot.lat!!, spot.lon!!)
            val sent = weather(w, spot.name)
            if (sent != null) told.value = reportOf(w, spot.name, sent, true)
            sent != null
        } catch (e: WeatherFailure) {
            false
        }
    }

    /** Always with a position. The own place is the last one the phone knows: no search in the background. */
    internal suspend fun weatherSpot(route: Saved?): Spot? = try {
        val store = app.getSharedPreferences("weather", Context.MODE_PRIVATE)
        fun kept(name: String) = store.getString(name, null)?.let { json.decodeFromString<Spot>(it) }
        if (route != null) app.weatherSpot(route)
        else kept("spot")?.let { spot ->
            if (spot.lat != null) spot else Place.last(app)?.nearly()?.let { (lat, lon) -> Spot(spot.name, lat, lon) } ?: kept("here")
        }
    } catch (e: GpxException) { null } catch (e: IOException) { null } catch (e: IllegalArgumentException) { null }

    private suspend fun follow(number: Int?, again: Boolean) {
        state.value.walk?.let { walk ->
            shown.update { it.copy(route = number) }
            if (number == walk.number) picked = true else pick(walk.number)
            return
        }
        if (!again && number == state.value.route && (number == null || guide.follows(number))) return
        shown.update { it.copy(route = number, next = null) }
        val route = number?.let(app.routes::find)
        guide.follow(number, route?.let { withContext(Dispatchers.IO) { runCatching { app.routes.face(it).readBytes() }.getOrNull() } })
    }

    private fun step(number: Int, s: Follower.Step, at: Spotted) {
        if (current == null && state.value.walk == null) return
        shown.update { it.copy(next = words(s), walk = it.walk?.copy(step = s, place = at)) }
        if (state.value.walk != null) { team?.at(at.lat, at.lon, s); tellFriends() }
        if (s.alert == null) return
        Log.i("BandNav", "alert ${s.alert}")
        // The band vibrates itself when it is there.
        // A device on which vibration was never tried stays still, so the phone does it.
        val silent = app.routes.find(number)?.look?.let { !it.device.tested && !it.vibrates } == true
        if (state.value.walk != null && (state.value.connection != Connection.ON || state.value.route != number || silent)) buzz(s.alert!!)
        if (current == null) return
        late = SystemClock.elapsedRealtime()
        link?.let { scope.launch(it) { wake(number) } } // ends with the connection
    }

    /** Not when the user has chosen another watchface meanwhile. */
    private suspend fun wake(number: Int) {
        val band = current ?: return
        val id = app.routes.find(number)?.id ?: return
        try {
            awake { use(band) { link -> if (link.faces().any { it.on && it.id == id }) link.choose(id) } }
            late = 0
        } catch (e: IOException) {
            // The connection comes back by itself, and then this is tried once more.
        }
    }

    /** The patterns of the band: short for a turn, long for a wrong way. */
    private fun buzz(kind: Follower.Kind) {
        val times = when (kind) { Follower.Kind.OFF -> longArrayOf(0, 600, 200, 600); Follower.Kind.FINISH -> longArrayOf(0, 200, 150, 200, 150, 500); else -> longArrayOf(0, 200, 150, 200) }
        app.getSystemService(VibratorManager::class.java)?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(times, -1))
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
        /** A link that lasts so long is a good one. */
        private const val CALM = 30_000L
        /** The band opens the watchface in this time and shows a friend. */
        private const val HOLD = 6_000L
        const val NO_LINK = "Close Mi Fitness or Gadgetbridge, then try again"
        const val STOPPED = "The band does not answer. Try again."
        private const val HOUR = 3600_000L
        private const val ASK = HOUR / 6
        private const val GIVE_UP = HOUR
        private const val PLACE_EVERY = 3000L
        private const val PLACE_OLD = 12_000L // the phone looks at the GPS every 10 seconds, or more often
        private const val PLACE_AGAIN = 60_000L // standing still; phone.lua waits longer
        const val NEAR_M = 100
        private const val HELP_AGE = 600_000L
        private const val HELP_M = 100f
        private const val NEAR_S = 10
        private const val MOVED_M = 8
        private const val DEMO_LONGEST = 600_000L
        private const val LEAVE = 6000L
        /** Letters of an invitation that a camera still reads well from a screen, and that a message takes. */
        private const val CODE = 800
        private const val LINK = 3500
        const val NO_BAND = "No device yet, or Bluetooth is off. Add one in Devices."
        const val NO_PERMISSION = "BandNav may not use Bluetooth. Allow Nearby devices for BandNav in the settings of the phone."

        fun words(s: Follower.Step): String {
            if (s.off > 2000) return "The route is ${BandRoute.metres(s.off)} away"
            if (s.offRoute) return "Off the route, ${BandRoute.metres(s.off)}"
            return (listOf("${turn(s)} in ${BandRoute.metres(s.metres)}") + where(s)).joinToString(", ")
        }

        fun turn(s: Follower.Step) = when (s.action) { 1 -> "Straight on"; 2 -> "Left"; 3 -> "Right"; 4 -> "Slightly left"; 5 -> "Slightly right"; 14 -> "Finish"; else -> "Turn back" }
        /** The street and the trail that begin there. */
        fun where(s: Follower.Step) = listOfNotNull(s.street, s.change?.takeIf { it != dev.bandnav.core.Trail.NONE }?.let { "${it.key} trail" })
    }
}
