package dev.bandnav.phone

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.bandnav.core.Mark
import dev.bandnav.core.RouteModel
import dev.bandnav.core.Street
import dev.bandnav.core.Trail
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.floor

/** What the watchface shows at a place of the route: the same answers as trail.lua and ahead.lua give on the band. */
class BandRoute(val route: RouteModel, private val kmh: Double = RouteModel.KMH, private val streets: List<Street> = route.streets) {
    enum class Kind { TURN, COLOUR, TOP, HUT, PEAK, SADDLE, VIEWPOINT, WATERFALL, SPRING, SHELTER, PICK, FINISH }

    class Next(val kind: Kind, val at: Double, val action: Int = 0, val trail: Trail? = null, val height: Double = 0.0, val name: String? = null, val mark: Mark.Kind? = null)
    class Heights(val now: Int, val up: Int)

    /** The next thing to do, metres to it, and the new trail when it changes there. */
    class Manoeuvre(val action: Int, val metres: Double, val change: Trail?)

    class Here(val trail: Trail, val nextTrail: Trail?, val nextIn: Double, val turn: Int, val turnIn: Double)

    /** One climb or descent. */
    class Leg(val from: Int, val to: Int, val h1: Double, val h2: Double) { val up get() = h2 > h1 }

    private val total = route.metres
    private val h = route.heights
    private var shown by mutableStateOf(emptyList<Mark>())
    private var points by mutableStateOf(points())

    /** The places on the map; those with a name are also told by name. */
    var marks: List<Mark>
        get() = shown
        set(value) { shown = value; points = points() }

    fun here(along: Double): Here {
        val s = route.sections
        val i = s.indexOfFirst { along < it.to }.let { if (it < 0) s.lastIndex else it }
        val next = s.getOrNull(i + 1)
        val turn = route.turns.find { it.at >= along - 8 }
        return Here(s[i].trail, next?.trail, s[i].to - along, turn?.action ?: 14, turn?.let { maxOf(0.0, it.at - along) } ?: (total - along))
    }

    fun manoeuvre(along: Double): Manoeuvre {
        val r = here(along)
        val turn = Manoeuvre(r.turn, r.turnIn, null)
        if (r.nextTrail == null) return turn
        val gap = abs(r.nextIn - r.turnIn)
        if (gap <= 40) {
            val change = along + r.nextIn
            val nearest = route.turns.none { it.at > along + r.turnIn + 1 && abs(it.at - change) < gap }
            return if (nearest) Manoeuvre(r.turn, r.turnIn, r.nextTrail) else turn
        }
        return if (r.nextIn < r.turnIn && r.nextIn <= 300) Manoeuvre(1, r.nextIn, r.nextTrail) else turn
    }

    fun heights(along: Double): Heights? {
        if (h.size < 2) return null
        var lo = 1
        var hi = h.lastIndex
        while (lo < hi) { val m = (lo + hi) / 2; if (h[m].at < along) lo = m + 1 else hi = m }
        val a = h[lo - 1]
        val b = h[lo]
        val k = if (b.at > a.at) ((along - a.at) / (b.at - a.at)).coerceIn(0.0, 1.0) else 1.0
        return Heights(round(a.metres + (b.metres - a.metres) * k), round(h.last().up - (a.up + (b.up - a.up) * k)))
    }

    fun seconds(from: Double, to: Double): Int {
        if (to <= from) return 0
        val p = heights(from)
        val q = heights(to)
        return round((to - from) / kmh * 3.6 + (if (p != null && q != null) maxOf(0, p.up - q.up) else 0) * 6)
    }

    /** The next turn, then the next points of other kinds, nearest first. */
    fun ahead(along: Double, count: Int): List<Next> {
        val r = here(along)
        val out = ArrayList<Next>()
        if (r.turn != 14) out += Next(Kind.TURN, along + r.turnIn, action = r.turn)
        out += points.filter { it.at > along + 5 || it.kind == Kind.FINISH }.take(count - out.size)
        return out.sortedBy { floor(it.at + 0.5) }
    }

    /** The next place to look for; turns and new colours are at the top of the map. */
    fun place(along: Double): Next? = points.find { it.at > along + 5 && it.kind != Kind.COLOUR && it.kind != Kind.FINISH }

    fun trailAfter(at: Double): Trail = (route.sections.find { at + 6 < it.to } ?: route.sections.last()).trail

    /** A place that shows what the watchface can do: shortly before the first change of trail, or the first turn. */
    val showcase: Double get() {
        val change = route.sections.dropLast(1).find { it.trail != Trail.NONE } ?: route.sections.first()
        val at = if (route.sections.size > 1) change.to else route.turns.firstOrNull()?.at ?: (total / 3)
        return (at - 45.0).coerceIn(0.0, total.toDouble())
    }

    /** Small ups and downs belong to the climb around them. */
    private fun legs(): List<Leg> {
        if (h.size < 2) return emptyList()
        val ends = arrayListOf(h[0])
        var hi = h[0]
        var lo = h[0]
        var dir = 0
        for (p in h.drop(1)) {
            if (p.metres > hi.metres) hi = p
            if (p.metres < lo.metres) lo = p
            if (dir >= 0 && hi.metres - p.metres >= SWING) {
                if (hi !== ends.last()) ends += hi
                dir = -1; lo = p; hi = p
            } else if (dir <= 0 && p.metres - lo.metres >= SWING) {
                if (lo !== ends.last()) ends += lo
                dir = 1; hi = p; lo = p
            }
        }
        if (ends.last() !== h.last()) ends += h.last()
        if (ends.size > 2 && abs(ends[1].metres - ends[0].metres) < SWING / 2) ends.removeAt(1)
        if (ends.size > 2 && abs(ends[ends.lastIndex].metres - ends[ends.lastIndex - 1].metres) < SWING / 2) ends.removeAt(ends.lastIndex - 1)
        return ends.zipWithNext { a, b -> Leg(a.at, b.at, a.metres, b.metres) }
    }

    private val climbs by lazy(::legs)

    /** The climb or descent at this place. Only for a route with heights. */
    fun leg(along: Double): Leg = climbs.find { along < it.to } ?: climbs.last()

    private fun points(): List<Next> {
        val changes = route.sections.zipWithNext { a, b -> Next(Kind.COLOUR, a.to.toDouble(), trail = b.trail) }
        val tops = legs().dropLast(1).filter { it.h2 > it.h1 }.map { Next(Kind.TOP, it.to.toDouble(), height = it.h2) }
        val places = route.points.map { Next(Kind.valueOf(it.kind.uppercase()), it.at.toDouble(), name = it.name) }
        val picks = shown.filter { it.listed }.flatMap { m -> m.passes.map { Next(Kind.PICK, it.toDouble(), name = m.name, mark = m.kind) } }
        return (changes + tops + places + picks + Next(Kind.FINISH, total.toDouble())).sortedBy { floor(it.at + 0.5) }
    }

    /** The favourite or chosen place the route passes next, from 150 m before it until just behind it. */
    fun near(along: Double): Mark? = shown.flatMap { m -> m.passes.map { m to it - along } }.filter { it.second in -15.0..150.0 }.minByOrNull { abs(it.second) }?.first

    /** The street under your feet, or from 80 m before it the next one with the action of the turn that leads there. */
    fun street(along: Double): Pair<String, Int?>? {
        val i = streets.indexOfLast { it.from <= along }
        val next = streets.getOrNull(i + 1)
        if (next?.name != null && next.from - along <= 80) {
            val turn = route.turns.filter { it.at >= along - 8 && abs(it.at - next.from) <= 30 }.minByOrNull { abs(it.at - next.from) }
            return next.name!! to (turn?.action ?: 1)
        }
        return streets.getOrNull(i)?.name?.let { it to null }
    }

    /** The way after a manoeuvre: its trail and street, metres on it, and what to do at its end. */
    class After(val trail: Trail, val street: String?, val metres: Double, val action: Int, val nextTrail: Trail?, val nextStreet: String?)

    /** The same answer as M.after of ahead.lua. change: the trail the manoeuvre leads to, when it is another. */
    fun after(at: Double, change: Trail?): After? {
        if (at >= total - 1) return null
        fun street(s: Double) = streets.lastOrNull { it.from <= s + 30 }?.name
        val turn = route.turns.find { it.at > at + 1 }
        var to = turn?.at?.toDouble() ?: total.toDouble()
        var action = turn?.action ?: 14
        val i = route.sections.indexOfFirst { it.to > at + if (change != null) 40 else 6 }
        val s = route.sections.getOrNull(i)
        val new = route.sections.getOrNull(i + 1).takeIf { s != null }
        if (new != null && s!!.to < to - 40) { to = s.to.toDouble(); action = 1 }
        return After(
            change ?: s?.trail ?: Trail.NONE, street(at), to - at, action,
            new?.trail?.takeIf { abs(s!!.to - to) <= 40 }, if (action == 14) null else street(to),
        )
    }

    companion object {
        private const val SWING = 40.0
        private fun round(v: Double) = floor(v + 0.5).toInt()

        /** Rounds the exact binary value, as string.format does in Lua: 5.55 is a little less than that and becomes 5.5. */
        fun oneDigit(v: Double): String = BigDecimal(v).setScale(1, RoundingMode.HALF_EVEN).toPlainString()

        fun metres(m: Double): String = when {
            m >= 9950 -> "${round(m / 1000)} km" // a digit more does not fit on the band
            m >= 1000 -> "${oneDigit(m / 1000)} km"
            m >= 100 -> "${round(m / 10) * 10} m"
            else -> "${round(m)} m"
        }
    }
}
