package dev.bandnav.phone

import android.content.Context
import android.location.Location
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.bandnav.core.GpxException
import dev.bandnav.core.GpxReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as Work
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.IOException
import java.time.ZoneId
import kotlin.math.roundToInt

/** Where the weather is for. Without a position it is the phone's own place at that moment. */
@Serializable data class Spot(val name: String, val lat: Double? = null, val lon: Double? = null) {
    companion object {
        val HERE = Spot("My location")
    }
}

/** What the card shows: the weather as it was handed on. time is of the weather in seconds, sent in milliseconds or null when nobody took it. direct: without Gadgetbridge. */
@Serializable data class Report(
    val place: String, val temp: Double, val code: Int?, val night: Boolean, val low: Double, val high: Double, val time: Long, val sent: Long?, val credit: String, val direct: Boolean = false, val source: String = "",
)

fun reportOf(w: Weather, place: String, sent: Long?, direct: Boolean) =
    Report(place, w.now.temp, w.now.code, w.night(w.now.time), w.today.low, w.today.high, w.now.time, sent, w.provider.credit, direct, w.provider.title)

/** To about a kilometre: enough for the weather. */
fun Location.nearly(): Pair<Double, Double> = (latitude * 100).roundToInt() / 100.0 to (longitude * 100).roundToInt() / 100.0

/** The weather card: asks for the weather of one place and hands it to the band or to Gadgetbridge. */
class WeatherModel(private val app: BandNavApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = app.getSharedPreferences("weather", Context.MODE_PRIVATE)
    private var work: Work? = null
    private var asked: Any? = null

    var spot by mutableStateOf(read<Spot>("spot")); private set
    var report by mutableStateOf(read<Report>("report")); private set
    var busy by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null)

    init {
        // What the band gets every hour is on the card too.
        scope.launch { app.hub.told.collect { r -> if (r != null && (r.sent ?: 0) > (report?.sent ?: 0)) { report = r; keep("report", r) } } }
    }

    fun close() = scope.cancel()

    fun update(place: Spot) = start(place) {
        spot = place
        keep("spot", place)
        place
    }

    /** One place of the route goes out, see weatherPlace. The own place stays the one for the next "At my place". */
    fun update(route: Saved) = start(route.number) {
        app.weatherSpot(route)
    }

    /** A second tap while the answer is not there changes nothing; another place replaces the request. */
    private fun start(what: Any, place: suspend () -> Spot) {
        if (busy && asked == what) return
        work?.cancel()
        asked = what
        busy = true
        problem = null
        val choice = app.settings.weather
        work = scope.launch {
            try {
                fetch(place(), choice)
            } catch (e: Place.Unknown) {
                problem = e.message
            } catch (e: GpxException) {
                problem = "The route could not be read."
            } catch (e: IOException) {
                problem = "The route could not be read."
            } catch (e: WeatherFailure) {
                problem = words(choice, e.reason)
            } finally {
                if (isActive) busy = false
            }
        }
    }

    private suspend fun fetch(target: Spot, choice: WeatherChoice) {
        val (lat, lon) = if (target.lat != null && target.lon != null) target.lat to target.lon else {
            // Weather of now needs the place of now.
            // Kept for the hourly weather, when the phone does not tell its place in the background.
            Place.find(app, 30 * 60_000L, "choose a place").nearly().also { (lat, lon) -> keep("here", Spot(target.name, lat, lon)) }
        }
        val now = System.currentTimeMillis() / 1000
        val w = app.askFullWeather(lat, lon, now, choice)
        val direct = app.settings.direct
        val sent = if (direct) app.hub.weather(w, target.name) else if (Sender.weather(app, gadgetbridgeJson(w, now, target.name).toString())) System.currentTimeMillis() else null
        val next = reportOf(w, target.name, sent, direct)
        report = next
        keep("report", next)
    }

    private inline fun <reified T> read(name: String): T? = store.getString(name, null)?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() }
    private inline fun <reified T> keep(name: String, value: T) = store.edit { putString(name, json.encodeToString(value)) }

    companion object {
        fun words(choice: WeatherChoice, reason: WeatherFailure.Reason): String {
            val service = choice.keyed?.title
            return when (reason) {
                WeatherFailure.Reason.NETWORK -> "No weather now. Check the network and try again."
                WeatherFailure.Reason.NO_KEY -> "Add your $service key in Settings."
                WeatherFailure.Reason.KEY_REFUSED -> "$service refused your key. Check it in Settings."
                WeatherFailure.Reason.LIMIT -> if (service != null) "The limit of your $service key is reached. Try again later." else "The weather service has had too many requests. Try again later."
                WeatherFailure.Reason.ANSWER -> "${service ?: "The weather service"} gave no weather. Try again later."
            }
        }

        /** One real request for the centre of Warsaw, and the result in words. */
        suspend fun testKey(client: WeatherClient, provider: Provider, key: String): String {
            val choice = WeatherChoice.entries.first { it.keyed == provider }
            return try {
                client.fetch(52.23, 21.01, choice, System.currentTimeMillis() / 1000, ZoneId.systemDefault(), key)
                "The key works."
            } catch (e: WeatherFailure) {
                when (e.reason) {
                    WeatherFailure.Reason.NO_KEY -> "Type or paste your key first."
                    WeatherFailure.Reason.KEY_REFUSED ->
                        "The key was refused." + if (provider == Provider.OPENWEATHER) " A new key can take up to two hours to start working." else ""
                    WeatherFailure.Reason.NETWORK -> "No network. Try again."
                    WeatherFailure.Reason.LIMIT -> "The limit of this key is reached."
                    WeatherFailure.Reason.ANSWER -> "${provider.title} gave an answer BandNav cannot use."
                }
            }
        }
    }
}
