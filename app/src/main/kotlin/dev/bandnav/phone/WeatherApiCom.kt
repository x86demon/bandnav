package dev.bandnav.phone

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Parser of v1/forecast.json of WeatherAPI.com. */
object WeatherApiCom {
    fun query(lat: Double, lon: Double, key: String) = "/v1/forecast.json?key=$key&q=${degrees(lat)},${degrees(lon)}&days=7&aqi=no&alerts=no"

    private val CLOCK = DateTimeFormatter.ofPattern("hh:mm a", Locale.US)

    fun weather(answer: String, now: Long, zone: ZoneId): Weather {
        val all = runCatching { json.parseToJsonElement(answer) }.getOrNull().obj() ?: throw WeatherException("not an answer")
        val place = all["location"].obj()?.text("tz_id")?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: zone
        val current = all["current"].obj() ?: throw WeatherException("no weather")
        val here = moment(current, "last_updated_epoch")?.takeIf { it.code != null } ?: throw WeatherException("no weather")
        if (kotlin.math.abs(here.time - now) > 2 * 3600) throw WeatherException("too old")
        val forecast = (all["forecast"].obj()?.get("forecastday") as? JsonArray).orEmpty().mapNotNull { it.obj() }
        val today = Instant.ofEpochSecond(now).atZone(place).toLocalDate()
        fun date(d: JsonObject) = d.text("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val first = forecast.find { date(it) == today } ?: throw WeatherException("no range of today")
        val day = day(first, today, place) ?: throw WeatherException("no range of today")
        val hours = forecast.flatMap { (it["hour"] as? JsonArray).orEmpty() }.mapNotNull { it.obj()?.let { h -> moment(h, "time_epoch") } }.sortedBy { it.time }
        val rain = hours.lastOrNull { it.time <= now }?.rain
        return Weather(
            Provider.WEATHERAPI, here.run { Moment(time, temp, feels, code, humidity, wind, direction, rain, uv, dew, pressure, cloud) },
            day, hours.filter { it.time > now }.take(Weather.HOURS),
            forecast.mapNotNull { d -> date(d)?.takeIf { it > today }?.let { day(d, it, place) } }.take(6),
        )
    }

    private fun moment(r: JsonObject, time: String): Moment? {
        fun whole(key: String) = r.number(key)?.roundToInt()
        return Moment(
            r.number(time)?.toLong() ?: return null, r.number("temp_c") ?: return null, r.number("feelslike_c"), r["condition"].obj()?.number("code")?.toInt()?.let(::code),
            whole("humidity"), r.number("wind_kph"), whole("wind_degree"), chance(r, "chance_of_rain", "chance_of_snow"), r.number("uv"), r.number("dewpoint_c"),
            r.number("pressure_mb"), whole("cloud"),
        )
    }

    private fun day(d: JsonObject, date: LocalDate, zone: ZoneId): Day? {
        val day = d["day"].obj() ?: return null
        val astro = d["astro"].obj()
        // Written as "07:42 AM", or in words when the sun does not rise.
        fun sun(key: String) = astro?.text(key)?.let { runCatching { LocalTime.parse(it, CLOCK).atDate(date).atZone(zone).toEpochSecond() }.getOrNull() }
        return Day(
            day.number("mintemp_c") ?: return null, day.number("maxtemp_c") ?: return null, day["condition"].obj()?.number("code")?.toInt()?.let(::code),
            chance(day, "daily_chance_of_rain", "daily_chance_of_snow"), day.number("maxwind_kph"), uv = day.number("uv"), sunrise = sun("sunrise"), sunset = sun("sunset"),
        )
    }

    private fun chance(r: JsonObject, rain: String, snow: String) = listOfNotNull(r.number(rain), r.number(snow)).maxOrNull()?.roundToInt()

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    /** From the codes of weatherapi.com/docs/weather_conditions.json to those of OpenWeatherMap. */
    private fun code(own: Int): Int? = when (own) {
        1000 -> 800
        1003 -> 802
        1006 -> 803
        1009 -> 804
        1012, 1015, 1018, 1045, 1048 -> 761
        1021, 1024, 1027 -> 751
        1030 -> 701
        1033, 1036, 1039, 1042 -> 711
        1063 -> 500
        1066, 1210, 1213 -> 600
        1069, 1204, 1207, 1237 -> 611
        1072, 1168, 1171, 1198, 1201 -> 511
        1087 -> 211
        1114, 1216, 1219 -> 601
        1117, 1222, 1225 -> 602
        1135, 1147 -> 741
        1150, 1153 -> 300
        1180, 1183 -> 500
        1186, 1189 -> 501
        1192, 1195 -> 502
        1240 -> 520
        1243 -> 521
        1246 -> 522
        1249, 1261 -> 612
        1252, 1264 -> 613
        1255 -> 620
        1258 -> 621
        1273, 1279 -> 200
        1276, 1282 -> 201
        else -> null
    }
}
