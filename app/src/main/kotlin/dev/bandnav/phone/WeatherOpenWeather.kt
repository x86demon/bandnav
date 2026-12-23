package dev.bandnav.phone

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate
import kotlin.math.roundToInt

/** Parser of the free answers data/2.5/weather and data/2.5/forecast with units=metric. Its codes are the ones used here. */
object OpenWeather {
    fun query(what: String, lat: Double, lon: Double, key: String) = "/data/2.5/$what?lat=${degrees(lat)}&lon=${degrees(lon)}&units=metric&appid=$key"

    /** One row of an answer; current and the list of the forecast have the same parts. */
    private class Row(val moment: Moment, val low: Double, val high: Double)

    private fun row(r: JsonObject): Row? {
        val main = r["main"].obj() ?: return null
        val temp = main.number("temp") ?: return null
        val wind = r["wind"].obj()
        return Row(
            Moment(
                r.number("dt")?.toLong() ?: return null, temp, main.number("feels_like"),
                (r["weather"] as? JsonArray)?.firstOrNull().obj()?.number("id")?.toInt()?.takeIf { it in 200..899 },
                main.number("humidity")?.roundToInt(), wind?.number("speed")?.times(3.6), wind?.number("deg")?.roundToInt(),
                r.number("pop")?.times(100)?.roundToInt(), pressure = main.number("pressure"), cloud = r["clouds"].obj()?.number("all")?.roundToInt(),
            ),
            main.number("temp_min") ?: temp, main.number("temp_max") ?: temp,
        )
    }

    fun weather(current: String, forecast: String, now: Long): Weather {
        fun read(answer: String) = runCatching { json.parseToJsonElement(answer) }.getOrNull().obj() ?: throw WeatherException("not an answer")
        val here = read(current)
        val ahead = read(forecast)
        val own = row(here)?.takeIf { it.moment.code != null } ?: throw WeatherException("no weather")
        if (kotlin.math.abs(own.moment.time - now) > 2 * 3600) throw WeatherException("too old")
        val steps = (ahead["list"] as? JsonArray).orEmpty().mapNotNull { it.obj()?.let(::row) }.sortedBy { it.moment.time }
        val later = steps.filter { it.moment.time > now }
        if (later.isEmpty()) throw WeatherException("no forecast")
        val offset = ahead["city"].obj()?.number("timezone")?.toLong() ?: here.number("timezone")?.toLong() ?: 0
        fun date(time: Long) = LocalDate.ofEpochDay(Math.floorDiv(time + offset, 86400L))
        val today = date(now)
        // The forecast begins now, so a morning that is over is not in the range of today.
        val rest = listOf(own) + later.filter { date(it.moment.time) == today }
        val sys = here["sys"].obj()
        val days = later.groupBy { date(it.moment.time) }
        return Weather(
            Provider.OPENWEATHER,
            own.moment.run { Moment(time, temp, feels, code, humidity, wind, direction, later[0].moment.rain, pressure = pressure, cloud = cloud) },
            Day(rest.minOf { it.low }, rest.maxOf { it.high }, sunrise = sys?.number("sunrise")?.toLong(), sunset = sys?.number("sunset")?.toLong()),
            hourly(listOf(own.moment) + later.map { it.moment }, now),
            generateSequence(today.plusDays(1)) { it.plusDays(1) }.take(6).map { days[it].orEmpty() }
                // The last day can end in the morning; its highest temperature would be wrong.
                .takeWhile { it.isNotEmpty() && Math.floorMod(it.last().moment.time + offset, 86400L) >= 18 * 3600 }
                .map { day(it, offset) }.toList(),
        )
    }

    /** The forecast has a row for three hours; the temperature between two is drawn as a straight line. */
    private fun hourly(known: List<Moment>, now: Long): List<Moment> {
        val first = (Math.floorDiv(now, 3600L) + 1) * 3600
        return (0 until Weather.HOURS).map { first + it * 3600L }.takeWhile { it <= known.last().time }.map { time ->
            val after = known.indexOfFirst { it.time >= time }
            val b = known[after]
            val a = known[maxOf(0, after - 1)]
            val share = if (b.time > a.time) (time - a.time).toDouble() / (b.time - a.time) else 1.0
            val near = if (share < 0.5) a else b
            Moment(time, a.temp + (b.temp - a.temp) * share, code = near.code ?: b.code, humidity = near.humidity, wind = near.wind, direction = near.direction, rain = b.rain)
        }
    }

    private fun day(rows: List<Row>, offset: Long): Day {
        val noon = rows.minBy { kotlin.math.abs(Math.floorMod(it.moment.time + offset, 86400L) - 13 * 3600) }
        val codes = rows.mapNotNull { it.moment.code }
        // Thunder before snow, snow before rain, rain before drizzle; a dry day is as at noon.
        val wet = listOf(2, 6, 5, 3).firstNotNullOfOrNull { group -> codes.filter { it / 100 == group }.takeIf { it.isNotEmpty() } }
        val windiest = rows.maxBy { it.moment.wind ?: 0.0 }.moment
        return Day(
            rows.minOf { it.low }, rows.maxOf { it.high }, wet?.groupingBy { it }?.eachCount()?.maxBy { it.value }?.key ?: noon.moment.code,
            rows.mapNotNull { it.moment.rain }.maxOrNull(), windiest.wind, windiest.direction,
        )
    }
}
