package dev.bandnav.phone

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import dev.bandnav.core.FaceBuilder
import dev.bandnav.core.FaceException
import dev.bandnav.core.Forecast
import dev.bandnav.core.GpxReader
import dev.bandnav.core.Schemes
import dev.bandnav.core.Sky
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Sending does not wait longer for the weather. */
const val FORECAST_WAIT = 8_000L

/** One request to the service the user has chosen. Throws WeatherFailure. */
suspend fun BandNavApp.askWeather(lat: Double, lon: Double, now: Long = System.currentTimeMillis() / 1000, choice: WeatherChoice = settings.weather): Weather =
    weather().fetch(lat, lon, choice, now, ZoneId.systemDefault(), choice.keyed?.let { keys[it] }.orEmpty())

/** The hours from the present one; a source with steps of three hours gives each hour its nearest step. */
fun forecastOf(w: Weather, now: Long): Forecast {
    val known = (listOf(w.now) + w.hours).filter { it.temp.isFinite() && it.temp > -90 && it.temp < 60 }.sortedBy { it.time }
    val from = Math.floorDiv(now, 3600L) * 3600
    val hours = List(Forecast.HOURS) { i ->
        val time = from + i * 3600L
        known.lastOrNull()?.takeIf { time <= it.time }
            ?.let { known.minBy { m -> abs(m.time - time) } }?.takeIf { abs(it.time - time) <= 5400 }
            ?.let { Sky(it.temp.roundToInt(), it.code?.let(::skyKind)) }
    }
    return Forecast(from, hours.dropLastWhile { it == null })
}

/** The picture of the watchface for a code of OpenWeatherMap. */
fun skyKind(code: Int): Char? = when (code) {
    in 200..299 -> 't'
    511, in 611..616 -> 'l'
    in 300..599 -> 'r'
    in 600..699 -> 's'
    771, 781 -> 'w'
    in 700..799 -> 'f'
    800 -> 'c'
    in 801..803 -> 'p'
    804 -> 'o'
    else -> null
}

/** Null when there is no weather in time: nothing about the weather may stop a watchface. */
suspend fun BandNavApp.fetchForecast(lat: Double, lon: Double, wait: Long = FORECAST_WAIT): Forecast? {
    // Apart from the caller, so that a request which does not end cannot hold it longer than the limit.
    val asking = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val answer = asking.async {
        val now = System.currentTimeMillis() / 1000
        forecastOf(askWeather(lat, lon, now), now).takeIf { it.toLua() != null }
    }
    return try {
        withTimeoutOrNull(wait) { answer.await() }
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        null
    } catch (e: Exception) { // also what no parser expects in an answer
        null
    } finally {
        answer.cancel()
    }
}

/** A route that was built with an earlier version of the app gets the watchface of this one before it is sent or saved. One that cannot take it stays as it was. */
suspend fun BandNavApp.renew(route: Saved) = withContext(Dispatchers.IO) {
    try {
        val scheme = Schemes.all.find { it.id == route.look.scheme } ?: return@withContext
        val face = faceFiles.all.renewed(routes.face(route).readBytes(), scheme) ?: return@withContext
        if (FaceRules.problem(face, route.look.device) == null) { routes.renew(route.number, face); Log.i("BandNav", "watchface renewed, ${face.size} bytes") }
    } catch (e: IOException) { /* what is wrong with the file is told right after this */ } catch (e: FaceException) { /* the same */ }
}

/**
 * Puts today's forecast into a kept watchface before it is sent or saved again. Returns what to tell the user, or null.
 * A file that stays without a new one stays as it was.
 */
suspend fun BandNavApp.freshForecast(route: Saved, verb: String): String? {
    if (!route.takesForecast) return null
    val done = try {
        val (lat, lon) = withContext(Dispatchers.IO) { weatherPlace(routes.gpx(route.number).inputStream().use(GpxReader::read)) }
        fetchForecast(lat, lon)?.toLua()?.let { lua ->
            withContext(Dispatchers.IO) {
                val face = FaceBuilder.withForecast(routes.face(route).readBytes(), lua)
                (FaceRules.problem(face) == null).also { if (it) routes.forecast(route.number, face) }
            }
        } == true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }
    return if (done) null else if (route.hasForecast) "$verb with the earlier forecast: no weather now." else noWeather(verb)
}

fun noWeather(verb: String) = "$verb without the forecast: no weather now."
