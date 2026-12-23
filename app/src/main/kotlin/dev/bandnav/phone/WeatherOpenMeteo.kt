package dev.bandnav.phone

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate
import kotlin.math.roundToInt

object OpenMeteo {
    private const val NOW = "temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,wind_direction_10m,uv_index,dew_point_2m,pressure_msl,cloud_cover"
    private const val DAILY = "temperature_2m_min,temperature_2m_max,weather_code,precipitation_probability_max,wind_speed_10m_max,wind_direction_10m_dominant,uv_index_max,sunrise,sunset"

    fun query(lat: Double, lon: Double) =
        "/v1/forecast?latitude=${degrees(lat)}&longitude=${degrees(lon)}&current=$NOW&hourly=$NOW,precipitation_probability&daily=$DAILY&timeformat=unixtime&timezone=auto&forecast_days=7"

    fun weather(answer: String, now: Long): Weather {
        val all = runCatching { json.parseToJsonElement(answer) }.getOrNull().obj() ?: throw WeatherException("not an answer")
        val current = all["current"].obj() ?: throw WeatherException("no weather")
        val hourly = columns(all["hourly"])
        val daily = columns(all["daily"])
        val hours = hourly.mapNotNull(::moment)
        val here = moment(current)?.takeIf { it.code != null } ?: throw WeatherException("no temperature")
        if (kotlin.math.abs(here.time - now) > 2 * 3600) throw WeatherException("too old")
        // The service gives the chance of rain only by the hour.
        val rain = hours.lastOrNull { it.time <= now }?.rain
        val offset = all.number("utc_offset_seconds")?.toLong() ?: 0
        val today = LocalDate.ofEpochDay(Math.floorDiv(now + offset, 86400L))
        fun date(row: JsonObject) = row.number("time")?.let { LocalDate.ofEpochDay(Math.floorDiv(it.toLong() + offset, 86400L)) }
        val day = daily.find { date(it) == today }?.let(::day) ?: throw WeatherException("no range of today")
        return Weather(
            Provider.OPEN_METEO, here.run { Moment(time, temp, feels, code, humidity, wind, direction, rain, uv, dew, pressure, cloud) },
            day, hours.filter { it.time > now }.take(Weather.HOURS), daily.filter { r -> date(r)?.let { it > today } == true }.mapNotNull(::day),
        )
    }

    /** From lists side by side to one object for each time. */
    private fun columns(table: JsonElement?): List<JsonObject> {
        val lists = table.obj()?.mapNotNull { (k, v) -> (v as? JsonArray)?.let { k to it } }.orEmpty()
        val n = lists.find { it.first == "time" }?.second?.size ?: 0
        return List(n) { i -> JsonObject(lists.mapNotNull { (k, v) -> v.getOrNull(i)?.let { k to it } }.toMap()) }
    }

    private fun moment(r: JsonObject): Moment? {
        fun whole(key: String) = r.number(key)?.roundToInt()
        return Moment(
            r.number("time")?.toLong() ?: return null, r.number("temperature_2m") ?: return null, r.number("apparent_temperature"), whole("weather_code")?.let(::code),
            whole("relative_humidity_2m"), r.number("wind_speed_10m"), whole("wind_direction_10m"), whole("precipitation_probability"), r.number("uv_index"),
            r.number("dew_point_2m"), r.number("pressure_msl"), whole("cloud_cover"),
        )
    }

    private fun day(r: JsonObject): Day? {
        return Day(
            r.number("temperature_2m_min") ?: return null, r.number("temperature_2m_max") ?: return null, r.number("weather_code")?.roundToInt()?.let(::code),
            r.number("precipitation_probability_max")?.roundToInt(), r.number("wind_speed_10m_max"), r.number("wind_direction_10m_dominant")?.roundToInt(),
            r.number("uv_index_max"), r.number("sunrise")?.toLong(), r.number("sunset")?.toLong(),
        )
    }

    /** From the codes of the WMO to those of OpenWeatherMap. */
    private fun code(wmo: Int): Int? = when (wmo) {
        0 -> 800
        1 -> 801
        2 -> 802
        3 -> 804
        45, 48 -> 741
        51 -> 300
        53 -> 301
        55 -> 302
        56, 57, 66, 67 -> 511
        61 -> 500
        63 -> 501
        65 -> 502
        71, 77 -> 600
        73 -> 601
        75 -> 602
        80 -> 520
        81 -> 521
        82 -> 522
        85 -> 620
        86 -> 622
        95 -> 211
        96, 99 -> 202
        else -> null
    }
}
