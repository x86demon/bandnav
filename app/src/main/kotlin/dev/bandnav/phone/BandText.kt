package dev.bandnav.phone

import dev.bandnav.core.Forecast
import dev.bandnav.core.Sky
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

    /** Sunset of the day of now, both in seconds since 1970; null when the sun does not set. */
    fun sunset(now: Long, lat: Double, lon: Double): Long? {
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
        if (c < -1 || c > 1) return null
        val noon = day * 86400 + 43200 - lon * 240 - eot * 43200 / PI
        return floor(noon + acos(c) * 43200 / PI).toLong()
    }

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
