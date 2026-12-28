package dev.bandnav.phone

import android.util.Log
import dev.bandnav.core.Company
import dev.bandnav.core.FaceRoute
import dev.bandnav.core.Follower
import dev.bandnav.core.Heard
import dev.bandnav.core.PhonePlace
import dev.bandnav.core.Shared
import dev.bandnav.core.along
import kotlin.math.cos
import kotlin.math.hypot

/** Sends short messages to every phone around, and hears theirs. */
interface Radio {
    /** Begins to listen for messages that start with one of these tags, from new. Returns null, or why it does not work. */
    fun start(tags: List<ByteArray>, heard: (ByteArray) -> Unit): String?
    /** Repeats these until the next call: one message where only one fits, else all of them. */
    fun say(next: ByteArray, all: List<ByteArray>)
    val ready: Boolean
    fun stop()
}

/** What a hike together starts with: the secret of the group, and how the others see you. */
class Together(val key: ByteArray, val name: String)

/** Somebody of the group. number: from 1, the same for the whole hike, on this phone and on its band. The place is null until their phone knows it. at: when the last news was true, in milliseconds since the phone started. */
data class Friend(val id: Int, val number: Int, val name: String?, val lat: Double?, val lon: Double?, val along: Double?, val offRoute: Boolean, val finished: Boolean, val at: Long) {
    val title get() = name ?: "Somebody"
    /** They have walked on since. */
    fun old(now: Long) = now - at > OLD && !finished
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
        const val OLD = 60_000L
        const val SILENT = 180_000L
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
    /** placeSaid, nameSaid: when this phone passed it on last, as a number that grows. */
    private class Known(var friend: Friend, val first: Long, var place: Heard.Place? = null, var name: Heard.Name? = null, var placeSaid: Int = 0, var nameSaid: Int = 0)

    private val company = Company(together.key, first.first, first.second)
    private val myName = together.name
    private var myPlace: Pair<Long, Shared>? = null
    private val known = LinkedHashMap<Int, Known>()
    private var problem: String? = null
    private var tried: Long? = null
    private var spoke: Long? = null
    private var turn = 0
    private var other = 0
    private var said = 0
    private var met = false
    private var quarter: Long? = null
    private var over = false
    private var ownSaid: Long? = null
    /** Messages about this phone in a row. */
    private var own = 0
    private val began = since()
    /** Entries that a new one of the same person replaced, and the time of their last news. */
    private val gone = HashMap<Int, Long>()

    /** A new place of this phone. */
    fun at(lat: Double, lon: Double, s: Follower.Step) {
        myPlace = time() / 1000 to Shared(lat, lon, s.along / route.total, s.offRoute, !s.offRoute && route.total - s.along <= FINISH)
        // The clock of a waiting app stands still while the phone sleeps, but the GPS wakes it.
        if (spoke.let { it == null || since() - it >= EVERY - 500 }) tick()
    }

    /** The next message. Called every few seconds. */
    fun tick() {
        if (over) return
        val now = since()
        val clock = time() / 1000
        // New marks every quarter of an hour: listen for them, and begin to send anew.
        val turned = radio.ready && quarter != Company.quarter(clock)
        if (turned || !radio.ready && tried.let { it == null || now - it >= AGAIN }) {
            tried = now
            quarter = Company.quarter(clock)
            val before = problem
            problem = radio.start(company.tags(clock), ::heard)
            if (problem != before) tell()
        }
        twins(now)
        if (!radio.ready) return
        spoke = now
        val near = known.values.filter { now - it.friend.at < PASS }
        val place = myPlace?.let { (at, p) -> company.place(me, at, p, clock) }
        val name = company.name(me, clock, myName)
        // By turns: my place, then something else. With the screen off there is a turn only with each place of the GPS: then mine goes first,
        // and the others wait for up to three, or for one when there are places to pass on. A new face hears my name at once, and a new name is passed on at once.
        val places = near.filter { it.place != null }.sortedBy { it.placeSaid }
        val names = near.filter { it.name != null }.sortedBy { it.nameSaid }
        fun placeOf(k: Known) = company.again(k.place!!, clock)
        fun nameOf(k: Known) = company.again(k.name!!, clock)
        val late = ownSaid.let { it == null || now - it >= OWN }
        val mine = place != null && !met && if (late) (if (places.size > 1) 1 else 3) > own else turn++ % 2 == 0
        val next = if (mine) place!!.also { ownSaid = now; own++; Log.i("BandNav", "group: own place said, ${clock - myPlace!!.first} s old") } else {
            own = 0
            val n = other++
            val k = names.firstOrNull()
            when {
                met -> name.also { met = false }
                k?.nameSaid == 0 -> nameOf(k.also { it.nameSaid = ++said })
                n % 4 != 0 && places.isNotEmpty() -> placeOf(places[0].also { it.placeSaid = ++said })
                k != null && n / 4 % 2 == 1 -> nameOf(k.also { it.nameSaid = ++said })
                else -> name
            }
        }
        // All of a large group do not fit at once; then the others take turns.
        val others = places.map { { placeOf(it) } } + names.map { { nameOf(it) } }
        val shift = if (others.isEmpty()) 0 else other % others.size
        val self = listOfNotNull(place, name)
        radio.say(next, self + (others.drop(shift) + others.take(shift)).take(AT_ONCE - self.size).map { it() })
    }

    /** Somebody who starts BandNav again comes back as somebody new. They get their old number, and nobody is missing. My own old entry goes too. */
    private fun twins(now: Long) {
        for (old in known.values.filter { it.name != null && it.friend.old(now) }) {
            val name = old.name!!.name
            val again = known.values.find { it !== old && it.name?.name.equals(name, ignoreCase = true) && !it.friend.old(now) && it.first > old.friend.at } // two at one time are two people
            if (again == null && !(name.equals(myName, ignoreCase = true) && old.friend.at < began)) continue
            again?.let { it.friend = it.friend.copy(number = old.friend.number) }
            known.remove(old.friend.id)
            gone[old.friend.id] = maxOf(old.place?.time ?: 0, old.name!!.time)
            tell()
        }
    }

    private fun heard(bytes: ByteArray) {
        if (over) return
        val clock = time() / 1000
        for (from in 0..bytes.size - Company.SIZE step Company.SIZE) {
            val m = company.read(bytes.copyOfRange(from, from + Company.SIZE), clock) ?: continue
            if (m.id == me || m.time <= (gone[m.id] ?: 0)) continue
            // The age comes from the message, not from its arrival: others may have carried it for a while.
            val at = since() - maxOf(0, time() - m.time * 1000)
            val k = known[m.id] ?: if (known.size >= MOST) continue else Known(Friend(m.id, (known.values.maxOfOrNull { it.friend.number } ?: 0) + 1, null, null, null, null, false, false, at), since()).also { known[m.id] = it; met = true }
            when (m) {
                is Heard.Place -> {
                    if (m.time <= (k.place?.time ?: 0)) continue
                    k.place = m
                    Log.i("BandNav", "group: place of ${k.friend.number} heard, ${clock - m.time} s old")
                    k.friend = k.friend.copy(lat = m.place.lat, lon = m.place.lon, along = route.along(m.place), offRoute = m.place.offRoute, finished = m.place.finished, at = at)
                }
                is Heard.Name -> {
                    if (m.time <= (k.name?.time ?: 0)) continue
                    k.name = m
                    // Without a place the name is the only sign of life.
                    val next = k.friend.copy(name = m.name, at = if (k.place == null) at else k.friend.at)
                    if (next == k.friend) continue
                    k.friend = next
                }
            }
            tell()
        }
    }

    private fun tell() = news(known.values.map { it.friend }, problem)

    fun stop() { over = true; radio.stop() }

    companion object {
        const val EVERY = 5000L
        /** My place is never said more seldom than the GPS gives it with the screen off. */
        private const val OWN = 15_000L
        private const val AGAIN = 20_000L
        /** Older news are not passed on. Everybody sees how old they are. */
        private const val PASS = 900_000L
        private const val MOST = 30
        private const val AT_ONCE = 7
        private const val FINISH = 20
    }
}

/** Who is out of reach, and what the band knows of it: it hears only of those. at, now: milliseconds since the phone started. */
class Absent {
    /** lat is null when the friend is back. */
    class News(val number: Int, val lat: Double?, val lon: Double?, val at: Long)

    private val lost = HashSet<Int>()
    private val told = HashMap<Int, Pair<News, Long>>()
    /** Told, but the band may have lost it. */
    private val unsure = HashSet<Int>()
    /** The band shows somebody. */
    val any get() = told.isNotEmpty()

    /** What the band has to be told next, or null. ready: since when this phone hears others; silence before that says nothing. */
    fun next(friends: List<Friend>, now: Long, ready: Long = 0): News? {
        // The band can tell only so many apart. Somebody at the edge of the reach is not back with every old message.
        val all = friends.filter { it.number <= PhonePlace.FRIENDS && it.lat != null && it.lon != null && it.name != null }.associateBy { it.number }
        for (f in all.values) if (f.finished || !f.old(now)) lost -= f.number else if (f.silent(now) && now - ready > Friend.SILENT) lost += f.number
        lost.retainAll(all.keys)
        fun news(f: Friend) = News(f.number, f.lat, f.lon, f.at)
        lost.filter { it !in told }.minOrNull()?.let { return news(all.getValue(it)) }
        told.keys.filter { it !in lost }.minOrNull()?.let { return News(it, null, null, now) }
        // A place that others passed on. Each message opens the watchface anew, so only a real change counts.
        return lost.find { n -> n in unsure || told.getValue(n).let { (last, at) -> now - at > AGAIN && far(last, all.getValue(n)) } }?.let { news(all.getValue(it)) }
    }

    fun told(n: News, now: Long) { unsure -= n.number; if (n.lat == null) told -= n.number else told[n.number] = n to now }
    /** The link broke. The band may still show them, so who is back has to be taken back too. */
    fun doubt() { unsure += told.keys }
    /** The band shows nobody any more. */
    fun cleared() { told.clear(); unsure.clear() }

    private fun far(a: News, b: Friend) = hypot((a.lat!! - b.lat!!) * 111_320, (a.lon!! - b.lon!!) * 111_320 * cos(Math.toRadians(b.lat))) >= FAR

    private companion object { const val AGAIN = 600_000L; const val FAR = 200 }
}

/** How many of the group, you included, are past a place on the route. Those who are silent count with their last place. */
fun passed(friends: List<Friend>, metres: Int): Int = 1 + friends.count { it.finished || (it.along ?: -1.0) >= metres }
