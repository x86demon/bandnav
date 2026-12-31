package dev.bandnav.phone

import dev.bandnav.core.GpxPoint
import dev.bandnav.core.GpxReader
import dev.bandnav.core.Near
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.io.IOException
import java.net.URL
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Air quality by the index of the USA, now and by the hour, and UV now. The weather services do not all have them, so they come from Open-Meteo. */
class Air(val now: Int?, val uv: Double?, val hours: Map<Long, Int>) {
    companion object {
        fun query(lat: Double, lon: Double) = "/v1/air-quality?latitude=${degrees(lat)}&longitude=${degrees(lon)}&current=us_aqi,uv_index&hourly=us_aqi&timeformat=unixtime&timezone=auto&forecast_days=7"

        fun read(answer: String): Air? {
            val all = runCatching { json.parseToJsonElement(answer) }.getOrNull().obj() ?: return null
            fun index(v: Double?) = v?.roundToInt()?.takeIf { it in 0..500 }
            val hourly = all["hourly"].obj()
            fun column(key: String) = (hourly?.get(key) as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.doubleOrNull }
            val hours = column("time").zip(column("us_aqi")).mapNotNull { (time, v) -> index(v)?.let { time?.toLong()?.to(it) } }.toMap()
            val now = all["current"].obj()
            return Air(index(now?.number("us_aqi")), now?.number("uv_index")?.takeIf { it in 0.0..20.0 }, hours)
        }

        /** The names of the index. */
        fun name(index: Int) = when {
            index <= 50 -> "Good"
            index <= 100 -> "Moderate"
            index <= 150 -> "Unhealthy for Sensitive Groups"
            index <= 200 -> "Unhealthy"
            index <= 300 -> "Very Unhealthy"
            else -> "Hazardous"
        }
    }
}

/** Asks for the air. Whatever goes wrong gives null: the weather goes out without it. */
class AirClient(private val base: String = "https://air-quality-api.open-meteo.com", private val allowed: (URL) -> Boolean = { it.protocol == "https" && it.host == "air-quality-api.open-meteo.com" && it.port in setOf(-1, 443) }) {
    suspend fun fetch(lat: Double, lon: Double): Air? = withTimeoutOrNull(8_000) {
        val net = Downloader(allowed)
        coroutineScope {
            val watch = launch { try { awaitCancellation() } finally { net.abort() } }
            try {
                withContext(Dispatchers.IO) { Air.read(net.text(base + Air.query(lat, lon), 1_000_000)) }
            } catch (e: IOException) { null } finally { watch.cancel() }
        }
    }
}

/** The weather with what the weather screen of a watch has room for: air, UV, and the sun of every day. */
suspend fun BandNavApp.askFullWeather(lat: Double, lon: Double, now: Long = System.currentTimeMillis() / 1000, choice: WeatherChoice = settings.weather): Weather = coroutineScope {
    val extra = async { air?.invoke()?.fetch(lat, lon) }
    val w = try { askWeather(lat, lon, now, choice) } catch (e: WeatherFailure) { extra.cancel(); throw e }
    w.with(extra.await(), lat, lon, now)
}

fun Weather.with(air: Air?, lat: Double, lon: Double, now: Long): Weather {
    fun day(d: Day, i: Int): Day {
        val sun = BandText.sun(now + i * 86400L, lat, lon)
        val worst = air?.hours?.filterKeys { Math.floorDiv(it + (lon * 240).toLong(), 86400L) == Math.floorDiv(now + (lon * 240).toLong(), 86400L) + i }?.values?.maxOrNull()
        return Day(d.low, d.high, d.code, d.rain, d.wind, d.direction, d.uv, d.sunrise ?: sun.rise, d.sunset ?: sun.set, worst)
    }
    fun moment(m: Moment, aqi: Int?, uv: Double?) = Moment(m.time, m.temp, m.feels, m.code, m.humidity, m.wind, m.direction, m.rain, uv, m.dew, m.pressure, m.cloud, aqi)
    return Weather(
        provider, moment(this.now, air?.now, this.now.uv ?: air?.uv), day(today, 0),
        hours.map { moment(it, air?.hours?.get(it.time), it.uv) }, days.mapIndexed { i, d -> day(d, i + 1) },
    )
}

/** What to call the place of the weather: the nearest peak, hut or station with a name within 5 km, or null. */
fun placeName(near: Near, lat: Double, lon: Double): String? {
    fun far(la: Double, lo: Double) = hypot((la - lat) * 111.32, (lo - lon) * 111.32 * cos(Math.toRadians(lat)))
    return near.pois.filter { it.kind in NAMED && !it.name.isNullOrBlank() }.minByOrNull { far(it.lat, it.lon) }?.takeIf { far(it.lat, it.lon) <= 5 }?.name
}

/** The place of the weather of a route, with its name on the map. A route from an earlier version learns the name once; without a map or a name it is the one of the route. */
suspend fun BandNavApp.weatherSpot(route: Saved): Spot {
    val gpx = withContext(Dispatchers.IO) { routes.gpx(route.number).inputStream().use(GpxReader::read) }
    val (lat, lon) = weatherPlace(gpx)
    val name = route.place ?: try {
        val ids = regions.installed.value.map { it.id }
        if (ids.isEmpty()) null else placeName(regions.near(listOf(GpxPoint(lat, lon, null)), ids), lat, lon).orEmpty().also { routes.place(route.number, it) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) { // the weather goes out without a name too
        null
    }
    return Spot(name?.ifEmpty { null } ?: route.name, lat, lon)
}

private val NAMED = setOf("peak", "alpine_hut", "wilderness_hut", "station")
