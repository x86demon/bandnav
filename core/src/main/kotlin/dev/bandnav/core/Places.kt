package dev.bandnav.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Where a route passes a place: metres from the start, each time it comes by, and how far aside the place is at the nearest one. */
internal class Passes(val at: List<Int>, val aside: Double) {
    companion object {
        private const val STEP = 4

        fun of(route: RouteModel, place: Pos): Passes {
            val far = (0..route.metres step STEP).map { route.path.at(it.toDouble()).to(place) }
            val least = far.min()
            val limit = maxOf(150.0, least + 50)
            val at = ArrayList<Int>()
            var best = -1
            for (i in 0..far.size) {
                if (i < far.size && far[i] <= limit) { if (best < 0 || far[i] < far[best]) best = i }
                else if (best >= 0) { at += best * STEP; best = -1 }
            }
            return Passes(at, least)
        }
    }
}

/** A place to eat beside a route: at is where the route comes nearest, aside how far the place is from there, in metres. */
public class Eating(public val poi: Poi, public val at: Int, public val aside: Int) {
    public val kind: String get() = poi.kind
    /** One where a dinner is long and dear. */
    public val fine: Boolean get() = "fine_dining" in poi.cuisine.orEmpty()
    public val chain: Boolean get() = poi.brand != null
}

public object Places {
    /** The simple ones first. */
    public val FOOD: List<String> = listOf("milk_bar", "fast_food", "bakery", "cafe", "restaurant")

    /** All within this distance, in the order of the route. */
    public fun toEat(route: RouteModel, pois: List<Poi>, reach: Int = 200): List<Eating> {
        val line = (0..route.metres step 20).map { route.path.at(it.toDouble()) }
        return pois.filter { it.kind in FOOD && !it.name.isNullOrBlank() }.mapNotNull { p ->
            val place = route.ground.pos(p.lat, p.lon)
            if (line.none { it.to(place) <= reach + 20 }) return@mapNotNull null
            val way = Passes.of(route, place)
            if (way.aside > reach) null else Eating(p, way.at.first(), roundEven(way.aside))
        }.sortedWith(compareBy({ it.at }, { it.aside }, { it.poi.id }))
    }
}

/**
 * The common part of opening_hours of OpenStreetMap: days of the week with times, "off" and "24/7".
 * Anything else, such as seasons, gives null: no hours are better than wrong ones. Public holidays are not known here.
 */
public class OpeningHours private constructor(private val days: Map<DayOfWeek, List<IntRange>>) {
    /** Minutes from midnight; an end after 24:00 belongs to the next day. Empty when closed. */
    public fun on(day: LocalDate): List<IntRange> = days[day.dayOfWeek].orEmpty()

    public fun isOpen(t: LocalDateTime): Boolean {
        val m = t.hour * 60 + t.minute
        return on(t.toLocalDate()).any { m >= it.first && m < it.last } || on(t.toLocalDate().minusDays(1)).any { m + DAY < it.last }
    }

    public companion object {
        private const val DAY = 24 * 60
        private val NAMES = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
        private const val ONE = "(?:Mo|Tu|We|Th|Fr|Sa|Su|PH|SH)"
        private val DAYS = Regex("^($ONE(?:\\s*[-,]\\s*$ONE)*)\\s*:?\\s*(.*)$")
        private val TIME = Regex("(\\d{1,2}):(\\d{2})\\s*-\\s*(\\d{1,2}):(\\d{2})")
        /** A comma before days begins a rule that adds to the others; one between days or times does not. */
        private val MORE = Regex("(?<=\\d|off|closed)\\s*,\\s*(?=$ONE)")

        public fun parse(text: String): OpeningHours? {
            val week = HashMap<DayOfWeek, List<IntRange>>()
            for (part in text.split(';').map { it.trim() }.filter { it.isNotEmpty() }) {
                for ((i, rule) in part.split(MORE).withIndex()) {
                    val match = DAYS.find(rule.trim())
                    val on = if (match == null) DayOfWeek.entries.toSet() else days(match.groupValues[1]) ?: return null
                    val times = times((match?.groupValues?.get(2) ?: rule).trim()) ?: return null
                    for (d in on) week[d] = if (i > 0) week[d].orEmpty() + times else times
                }
            }
            return if (week.isEmpty()) null else OpeningHours(week.mapValues { (_, all) -> all.sortedBy { it.first } })
        }

        private fun days(text: String): Set<DayOfWeek>? {
            val out = HashSet<DayOfWeek>()
            for (part in text.split(',').map { it.trim() }) {
                val ends = part.split('-').map { it.trim() }
                if (ends.any { it == "PH" || it == "SH" }) { if (ends.size > 1) return null; continue }
                val a = NAMES.indexOf(ends.first())
                val b = NAMES.indexOf(ends.last())
                var d = a
                while (true) { out += DayOfWeek.of(d + 1); if (d == b) break; d = (d + 1) % 7 }
            }
            return out
        }

        private fun times(text: String): List<IntRange>? {
            if (text == "off" || text == "closed") return emptyList()
            if (text == "24/7") return listOf(0..DAY)
            return text.split(',').map { part ->
                val (h, m, h2, m2) = (TIME.matchEntire(part.trim()) ?: return null).destructured
                val from = h.toInt() * 60 + m.toInt()
                val to = h2.toInt() * 60 + m2.toInt()
                if (from >= DAY || to > 2 * DAY || m.toInt() > 59 || m2.toInt() > 59) return null
                from..if (to <= from) to + DAY else to
            }
        }

        /** 08:00-18:30 */
        public fun words(times: List<IntRange>): String = times.joinToString { (it.first to it.last).let { (a, b) -> if (a == 0 && b == DAY) "all day" else "${clock(a)}-${clock(b)}" } }
        private fun clock(m: Int) = if (m == DAY) "24:00" else LocalTime.of(m / 60 % 24, m % 60).toString()
    }
}
