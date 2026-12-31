package dev.bandnav.phone

import dev.bandnav.core.Forecast
import dev.bandnav.core.Sky
import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** The sums of trip.lua and weather.lua, so that the drawn band says what the band says. */
object BandText {
    /** About how wide a text is on the band, in pixels. */
    fun width(text: String, size: Int): Int = ceil(text.codePoints().toArray().sumOf { c ->
        when {
            c in '0'.code..'9'.code -> 0.6
            c < 128 && c.toChar() in " .,:il" -> 0.3
            c == '°'.code -> 0.42
            c == '-'.code -> 0.45
            c < 128 && c.toChar() in "mwMW" -> 0.9
            else -> 0.58
        }
    } * size).toInt()

    fun cut(text: String, size: Int, width: Int): String {
        if (width(text, size) <= width) return text
        fun start(n: Int) = text.substring(0, text.offsetByCodePoints(0, n))
        var n = text.codePointCount(0, text.length)
        while (n > 1 && width(start(n) + ".", size) > width) n--
        return start(n).trimEnd() + "."
    }

    fun span(seconds: Long): String {
        val m = maxOf(1L, floor(seconds / 60.0 + 0.5).toLong())
        return if (m < 60) "$m min" else "%d h %02d".format(m / 60, m % 60)
    }

    /** rise and set are null when the sun is up, or down, all day. */
    class Sun(val rise: Long?, val set: Long?, val up: Boolean = false)

    /** Sunrise and sunset of the day of now, all in seconds since 1970. */
    fun sun(now: Long, lat: Double, lon: Double): Sun {
        fun rad(d: Double) = d * PI / 180
        val day = floor((now + lon * 240) / 86400)
        val n = day - 10957 + 0.5 - lon / 360
        val g = rad((357.529 + 0.98560028 * (n - 0.5)).mod(360.0))
        val mean = rad((280.459 + 0.98564736 * (n - 0.5)).mod(360.0))
        val l = mean + rad(1.915) * sin(g) + rad(0.020) * sin(2 * g)
        val e = rad(23.439)
        val decl = asin(sin(e) * sin(l))
        val eot = (mean - atan2(cos(e) * sin(l), cos(l)) + PI).mod(2 * PI) - PI
        val c = (sin(rad(-0.833)) - sin(rad(lat)) * sin(decl)) / (cos(rad(lat)) * cos(decl))
        if (c < -1 || c > 1) return Sun(null, null, c < -1)
        val noon = day * 86400 + 43200 - lon * 240 - eot * 43200 / PI
        val half = acos(c) * 43200 / PI
        return Sun(floor(noon - half).toLong(), floor(noon + half).toLong())
    }

    /** The times with daylight between two times. */
    fun light(from: Long, to: Long, lat: Double, lon: Double): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        for (d in -1..ceil((to - from) / 86400.0).toInt() + 1) {
            val t = from + d * 86400L
            val s = sun(t, lat, lon)
            val rise = maxOf(from, if (s.up) t - 43200 else s.rise ?: continue)
            val set = minOf(to, if (s.up) t + 43200 else s.set!!)
            if (rise >= set) continue
            val last = out.lastOrNull()
            if (last != null && rise <= last.second) out[out.lastIndex] = last.first to maxOf(set, last.second) else out += rise to set
        }
        return out
    }

    fun night(t: Long, lat: Double, lon: Double): Boolean = (-1..1).none { d ->
        sun(t + d * 86400L, lat, lon).let { s -> s.up || s.rise != null && t >= s.rise && t < s.set!! }
    }

    /** The arrival against daylight: words, a short form, whether it is a warning, and what follows the arrival for the end of the line. */
    class Arrival(val words: String, val short: String, val warning: Boolean, val end: Long)

    fun arrival(now: Long, arrive: Long, lat: Double, lon: Double): Arrival {
        val today = sun(arrive, lat, lon)
        if (today.rise == null) return Arrival(if (today.up) "no sunset today" else "no sunrise today", if (today.up) "No sunset" else "No sunrise", !today.up, arrive)
        val near = (-1..1).map { sun(arrive + it * 86400L, lat, lon) }.filter { it.rise != null }
        val before = near.mapNotNull { it.set }.lastOrNull { it <= arrive }
        val after = near.mapNotNull { it.set }.firstOrNull { it > arrive }
        val morning = near.mapNotNull { it.rise }.firstOrNull { it > arrive }
        if (!night(arrive, lat, lon) && after != null) return Arrival(span(after - arrive) + " before sunset", "Sunset " + time(after), after - arrive < 3600, after)
        if (before != null && before >= now || morning == null) return Arrival(span(arrive - (before ?: arrive)) + " after sunset", "Sunset " + time(before ?: arrive), true, arrive)
        return Arrival(span(morning - arrive) + " before sunrise", "Sunrise " + time(morning), true, morning)
    }

    fun time(t: Long): String = Instant.ofEpochSecond(t).atZone(ZoneId.systemDefault()).let { "%02d:%02d".format(it.hour, it.minute) }

    class Wet(val from: Long, var to: Long, var kind: Char)

    /** The hours with rain, snow or a storm on the way, joined where they touch. */
    fun wet(forecast: Forecast, from: Long, to: Long): List<Wet> {
        val out = ArrayList<Wet>()
        for ((i, s) in forecast.hours.withIndex()) {
            val kind = s?.kind?.takeIf { it in WET } ?: continue
            val a = forecast.from + i * 3600L
            val last = out.lastOrNull()
            if (last?.to == a) { last.to = a + 3600; if (kind == 't') last.kind = 't' } else out += Wet(a, a + 3600, kind)
        }
        return out.filter { it.to > from && it.from < to }
    }

    fun words(wet: List<Wet>, now: Long, arrive: Long): String? {
        val s = wet.firstOrNull() ?: return null
        val name = WET.getValue(s.kind)
        return when {
            s.from <= now -> name + if (s.to >= arrive) " all the way" else " until " + time(s.to)
            s.to > arrive -> name + " from " + time(s.from)
            else -> name + " " + time(s.from) + " - " + time(s.to)
        }
    }

    private val WET = mapOf('r' to "Rain", 's' to "Snow", 'l' to "Sleet", 't' to "Storm")

    fun at(forecast: Forecast, time: Long): Sky? = forecast.hours.getOrNull(floor((time - forecast.from) / 3600.0 + 0.5).toInt())

    /** An entry only where the sky changes, or the temperature by 2 degrees or more. */
    fun changes(forecast: Forecast, times: List<Long>): List<Sky?> {
        var last: Sky? = null
        return times.map { time ->
            val s = at(forecast, time)
            val before = last
            if (s != null && (before == null || s.kind != before.kind || abs(s.temp - before.temp) >= 2)) { last = s; s } else null
        }
    }

    /** Weather made up for the drawn band, for a hike that starts at the given time. */
    fun example(start: Long) = Forecast(start, List(Forecast.HOURS) { i ->
        Sky((8 + 5 * sin(i * PI / 12)).roundToInt(), "rropccp"[i % 7])
    })
}
