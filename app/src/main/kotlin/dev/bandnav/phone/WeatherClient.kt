package dev.bandnav.phone

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import java.time.ZoneId

enum class WeatherChoice(val title: String, val text: String, val keyed: Provider? = null) {
    OPEN_METEO("Open-Meteo", "Works everywhere, no key needed"),
    OPENWEATHER("OpenWeather", "Needs your own key", Provider.OPENWEATHER),
    WEATHERAPI("WeatherAPI.com", "Needs your own key", Provider.WEATHERAPI),
}

/** Why there is no weather. It carries no cause, so that no address with a key can travel with it. */
class WeatherFailure(val reason: Reason) : Exception(reason.name) {
    enum class Reason { NETWORK, NO_KEY, KEY_REFUSED, LIMIT, ANSWER }
}

/**
 * Asks a weather service about one place.
 * The keys of the user stay in the private storage of the app, and no address with them goes into a log or a message.
 */
class WeatherClient(
    private val openMeteo: String = "https://api.open-meteo.com",
    private val openWeather: String = "https://api.openweathermap.org", private val weatherApi: String = "https://api.weatherapi.com",
    private val allowed: (URL) -> Boolean = ::weatherHost,
) {
    /** key is the one of the chosen service; with it nothing else is asked instead. */
    suspend fun fetch(lat: Double, lon: Double, choice: WeatherChoice, now: Long, zone: ZoneId, key: String = ""): Weather {
        val keyed = choice.keyed
        if (keyed != null) {
            if (key.isEmpty()) throw WeatherFailure(WeatherFailure.Reason.NO_KEY)
            val secret = URLEncoder.encode(key, "UTF-8")
            return attempt { net ->
                if (keyed == Provider.OPENWEATHER) {
                    fun ask(what: String) = net.text(openWeather + OpenWeather.query(what, lat, lon, secret), LIMIT)
                    OpenWeather.weather(ask("weather"), ask("forecast"), now)
                } else WeatherApiCom.weather(net.text(weatherApi + WeatherApiCom.query(lat, lon, secret), LIMIT), now, zone)
            }
        }
        return attempt { OpenMeteo.weather(it.text(openMeteo + OpenMeteo.query(lat, lon), LIMIT), now) }
    }

    /** Ends with WeatherFailure after an error or half a minute. Leaving the screen ends the request. */
    private suspend fun attempt(work: suspend (Downloader) -> Weather): Weather = withTimeoutOrNull(30_000) {
        val net = Downloader(allowed)
        coroutineScope {
            val watch = launch { try { awaitCancellation() } finally { net.abort() } }
            // The outcome is carried out of the scope, so that a failure does not cancel it.
            try {
                Result.success(withContext(Dispatchers.IO) { work(net) })
            } catch (e: HttpException) {
                Result.failure(WeatherFailure(reason(e)))
            } catch (e: IOException) {
                Result.failure(WeatherFailure(WeatherFailure.Reason.NETWORK))
            } catch (e: WeatherException) {
                Result.failure(WeatherFailure(WeatherFailure.Reason.ANSWER))
            } finally {
                watch.cancel()
            }
        }
    }?.getOrThrow() ?: throw WeatherFailure(WeatherFailure.Reason.NETWORK)

    /** As the documentation of OpenWeather and of WeatherAPI.com give their errors. */
    private fun reason(e: HttpException): WeatherFailure.Reason {
        val own = Regex("\"code\"\\s*:\\s*(\\d{4})").find(e.body)?.groupValues?.get(1)?.toInt()
        return when {
            e.code == 429 || own == 2007 || own == 2011 -> WeatherFailure.Reason.LIMIT
            e.code == 401 || e.code == 403 -> WeatherFailure.Reason.KEY_REFUSED
            else -> WeatherFailure.Reason.ANSWER
        }
    }

    companion object {
        private const val LIMIT = 3_000_000
    }
}

private val HOSTS = setOf("api.open-meteo.com", "geocoding-api.open-meteo.com", "api.openweathermap.org", "api.weatherapi.com")

/** The only places weather and place names come from, over HTTPS. */
fun weatherHost(url: URL): Boolean = url.protocol == "https" && url.host in HOSTS && url.port in setOf(-1, 443)
