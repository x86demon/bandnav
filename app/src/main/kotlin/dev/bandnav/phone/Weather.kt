package dev.bandnav.phone

import dev.bandnav.core.Gpx
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.util.Locale
import kotlin.math.roundToInt

enum class Provider(val title: String, val credit: String) {
    OPEN_METEO("Open-Meteo", "Weather data by Open-Meteo.com (CC BY 4.0)"),
    OPENWEATHER("OpenWeather", "Weather data provided by OpenWeather"),
    WEATHERAPI("WeatherAPI.com", "Powered by WeatherAPI.com");

    val needsKey get() = this == OPENWEATHER || this == WEATHERAPI
}

/** Weather at one time, in seconds. Degrees Celsius, km/h, percent. What the source does not give is null. code is one of OpenWeatherMap. */
class Moment(
    val time: Long, val temp: Double, val feels: Double? = null, val code: Int? = null, val humidity: Int? = null, val wind: Double? = null, val direction: Int? = null,
    val rain: Int? = null, val uv: Double? = null, val dew: Double? = null, val pressure: Double? = null, val cloud: Int? = null, val aqi: Int? = null,
)

class Day(
    val low: Double, val high: Double, val code: Int? = null, val rain: Int? = null, val wind: Double? = null, val direction: Int? = null,
    val uv: Double? = null, val sunrise: Long? = null, val sunset: Long? = null, val aqi: Int? = null,
)

/** hours are one for each hour, from the next full one, because the band tells their time by their place in the list. days begin with tomorrow. */
class Weather(val provider: Provider, val now: Moment, val today: Day, val hours: List<Moment>, val days: List<Day>) {
    companion object {
        /** As far as the forecast of the watchface goes. Gadgetbridge gets the first day of them. */
        const val HOURS = 72
    }

    /** By the sun of today, which is good enough for the hours of the next day. */
    fun night(time: Long): Boolean {
        val rise = today.sunrise ?: return false
        val set = today.sunset ?: return false
        return Math.floorMod(time - rise, 86400L) > set - rise
    }
}

/** The answer of a service cannot be used. Never shown as it is. */
class WeatherException(message: String) : Exception(message)

/** The highest place of a route, or its start without heights, to about one kilometre. Nothing else about the route goes to a weather service. */
fun weatherPlace(gpx: Gpx): Pair<Double, Double> {
    val p = if (gpx.points.all { it.ele != null }) gpx.points.maxBy { it.ele!! } else gpx.points[0]
    return (p.lat * 100).roundToInt() / 100.0 to (p.lon * 100).roundToInt() / 100.0
}

/** A name the band has room for, never cutting a character in two. */
fun shortName(name: String): String = name.substring(0, name.offsetByCodePoints(0, minOf(24, name.codePointCount(0, name.length)))).trim()

/** Two digits, always with a point. */
internal fun degrees(v: Double) = "%.2f".format(Locale.ROOT, v)

/** What a code means, in words for the user. */
fun sky(code: Int): String = when (code) {
    in 200..299 -> "Thunderstorm"
    in 300..399 -> "Drizzle"
    511 -> "Freezing rain"
    500, 520 -> "Light rain"
    501, 521 -> "Rain"
    in 502..599 -> "Heavy rain"
    in 611..616 -> "Rain and snow"
    600, 620 -> "Light snow"
    601, 621 -> "Snow"
    in 602..699 -> "Heavy snow"
    in 700..799 -> "Fog"
    800 -> "Clear"
    801 -> "Mostly clear"
    802, 803 -> "Partly cloudy"
    else -> "Cloudy"
}

/** The message Gadgetbridge takes as WeatherJson; see its GenericWeatherReceiver. Whole kelvin, because it takes off 273 again. */
fun gadgetbridgeJson(w: Weather, sent: Long, place: String): JsonObject = buildJsonObject {
    fun JsonObjectBuilder.kelvin(key: String, celsius: Double?) { if (celsius != null) put(key, celsius.roundToInt() + 273) }
    fun JsonObjectBuilder.number(key: String, v: Double?) { if (v != null) put(key, v) }
    fun JsonObjectBuilder.whole(key: String, v: Number?) { if (v != null) put(key, v.toInt()) }
    fun JsonObjectBuilder.air(m: Moment) {
        whole("humidity", m.humidity)
        whole("conditionCode", m.code)
    }
    fun JsonObjectBuilder.common(m: Moment) {
        number("windSpeed", m.wind)
        whole("windDirection", m.direction)
        whole("precipProbability", m.rain)
        number("uvIndex", m.uv)
        kelvin("dewPoint", m.dew)
        number("pressure", m.pressure)
        whole("cloudCover", m.cloud)
    }
    put("timestamp", sent.toInt())
    put("location", shortName(place))
    kelvin("currentTemp", w.now.temp)
    kelvin("feelsLikeTemp", w.now.feels)
    whole("currentConditionCode", w.now.code)
    w.now.code?.let { put("currentCondition", sky(it)) }
    whole("currentHumidity", w.now.humidity)
    common(w.now)
    kelvin("todayMinTemp", w.today.low)
    kelvin("todayMaxTemp", w.today.high)
    whole("sunRise", w.today.sunrise)
    whole("sunSet", w.today.sunset)
    put("hourly", buildJsonArray {
        // Gadgetbridge counts the entries and turns a missing code into "clear", so the list ends there.
        for (h in w.hours.take(24).takeWhile { it.code != null }) add(buildJsonObject { put("timestamp", h.time.toInt()); kelvin("temp", h.temp); air(h); common(h) })
    })
    put("forecasts", buildJsonArray {
        for (d in w.days.take(6).takeWhile { it.code != null }) add(buildJsonObject {
            kelvin("minTemp", d.low)
            kelvin("maxTemp", d.high)
            whole("conditionCode", d.code)
            whole("precipProbability", d.rain)
            number("windSpeed", d.wind)
            whole("windDirection", d.direction)
            number("uvIndex", d.uv)
            whole("sunRise", d.sunrise)
            whole("sunSet", d.sunset)
        })
    })
}

internal fun JsonElement?.obj() = this as? JsonObject
internal fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() }
