package dev.bandnav.phone

import dev.bandnav.core.Company
import dev.bandnav.core.FaceRoute
import dev.bandnav.core.Follower
import dev.bandnav.core.Heard
import dev.bandnav.core.Shared
import dev.bandnav.core.along

/** Sends short messages to every phone around, and hears theirs. */
interface Radio {
    /** Begins to listen for messages that start with the tag. Returns null, or why it does not work. */
    fun start(tag: ByteArray, heard: (ByteArray) -> Unit): String?
    /** Repeats these until the next call: one message where only one fits, else all of them. */
    fun say(next: ByteArray, all: List<ByteArray>)
    val ready: Boolean
    fun stop()
}

/** What a hike together starts with: the secret of the group, and how the others see you. */
class Together(val key: ByteArray, val name: String)

/** Somebody of the group. The place is null until their phone knows it. at: when the last news came, in milliseconds since the phone started. */
data class Friend(val id: Int, val name: String?, val lat: Double?, val lon: Double?, val along: Double?, val offRoute: Boolean, val finished: Boolean, val at: Long) {
    val title get() = name ?: "Somebody"
    fun silent(now: Long) = now - at > SILENT

    /** Where they are for somebody at this distance from the start: "110 m ahead". */
    fun where(mine: Double?): String = when {
        finished -> "At the finish"
        along == null -> "Looking for the place"
        offRoute -> "Off the route"
        mine == null -> "At ${kilometres(along.toInt())} km"
        else -> (along - mine).let { if (it > NEAR) "${BandRoute.metres(it)} ahead" else if (it < -NEAR) "${BandRoute.metres(-it)} behind" else "With you" }
    }

    companion object {
        const val SILENT = 120_000L
        private const val NEAR = 15
    }
}

/** The group of a hike. code: the invitation for a picture on the screen; link: the same with a finer line, for a message. */
data class Party(val code: String, val link: String, val friends: List<Friend> = emptyList(), val problem: String? = null)

/**
 * Tells the group where this phone is, and passes on what it heard from the others: so a long group stays together as long as each hears the next one.
 * Only on the main thread. time: milliseconds since 1970; since: milliseconds since the phone started.
 */
class Team(
    private val radio: Radio, together: Together, first: Pair<Double, Double>, private val route: FaceRoute, private val me: Int,
    private val time: () -> Long, private val since: () -> Long, private val news: (List<Friend>, String?) -> Unit,
) {
    private class Known(var friend: Friend, var place: ByteArray? = null, var placed: Long = 0, var named: ByteArray? = null)

    private val company = Company(together.key, first.first, first.second)
    private val myName = company.name(me, time() / 1000, together.name)
    private var myPlace: ByteArray? = null
    private var written = 0L
    private val known = LinkedHashMap<Int, Known>()
    private var problem: String? = null
    private var tried: Long? = null
    private var spoke: Long? = null
    private var turn = 0
    private var other = 0
    private var over = false

    /** A new place of this phone. */
    fun at(lat: Double, lon: Double, s: Follower.Step) {
        val now = time() / 1000
        // Two messages of one second must not differ: Company explains why.
        if (now > written) {
            written = now
            myPlace = company.place(me, now, Shared(lat, lon, s.along / route.total, s.offRoute, !s.offRoute && route.total - s.along <= FINISH))
        }
        // The clock of a waiting app stands still while the phone sleeps, but the GPS wakes it.
        if (spoke.let { it == null || since() - it >= EVERY - 500 }) tick()
    }

    /** The next message. Called every few seconds. */
    fun tick() {
        if (over) return
        val now = since()
        if (!radio.ready && tried.let { it == null || now - it >= AGAIN }) {
            tried = now
            val before = problem
            problem = radio.start(company.tag, ::heard)
            if (problem != before) tell()
        }
        if (!radio.ready) return
        spoke = now
        val others = known.values.filter { now - it.friend.at < Friend.SILENT }.flatMap { listOfNotNull(it.place, it.named) }
        val rest = listOf(myName) + others
        val place = myPlace
        val next = if (place != null && turn++ % 2 == 0) place else rest[other++ % rest.size]
        // All of a large group do not fit at once; then the others take turns.
        val shift = if (others.isEmpty()) 0 else other % others.size
        radio.say(next, (listOfNotNull(place, myName) + others.drop(shift) + others.take(shift)).take(AT_ONCE))
    }

    private fun heard(bytes: ByteArray) {
        if (over) return
        for (from in 0..bytes.size - Company.SIZE step Company.SIZE) {
            val raw = bytes.copyOfRange(from, from + Company.SIZE)
            val m = company.read(raw) ?: continue
            if (m.id == me) continue
            val k = known[m.id] ?: if (known.size >= MOST) continue else Known(Friend(m.id, null, null, null, null, false, false, since())).also { known[m.id] = it }
            when (m) {
                is Heard.Place -> {
                    if (m.time <= k.placed) continue
                    k.placed = m.time
                    k.place = raw
                    k.friend = k.friend.copy(lat = m.place.lat, lon = m.place.lon, along = route.along(m.place), offRoute = m.place.offRoute, finished = m.place.finished, at = since())
                }
                is Heard.Name -> {
                    if (k.named?.contentEquals(raw) == true) {
                        // Without a place the name is the only sign of life.
                        if (k.place == null) k.friend = k.friend.copy(at = since())
                        continue
                    }
                    k.named = raw
                    k.friend = k.friend.copy(name = m.name, at = if (k.place == null) since() else k.friend.at)
                }
            }
            tell()
        }
    }

    private fun tell() = news(known.values.map { it.friend }, problem)

    fun stop() { over = true; radio.stop() }

    companion object {
        const val EVERY = 5000L
        private const val AGAIN = 20_000L
        private const val MOST = 30
        private const val AT_ONCE = 7
        private const val FINISH = 20
    }
}

/** How many of the group, you included, are past a place on the route. Those who are silent count with their last place. */
fun passed(friends: List<Friend>, metres: Int): Int = 1 + friends.count { it.finished || (it.along ?: -1.0) >= metres }
