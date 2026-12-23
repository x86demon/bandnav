package dev.bandnav.phone

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt

/** A place found by its name. area tells places of one name apart. */
data class Found(val name: String, val area: String, val lat: Double, val lon: Double)

/** The geocoding service of Open-Meteo. It sees the words the user typed. */
class PlaceSearch(private val base: String = "https://geocoding-api.open-meteo.com", private val allowed: (URL) -> Boolean = ::weatherHost) {
    /** IOException when there is no answer to read. */
    suspend fun find(name: String): List<Found> = coroutineScope {
        val net = Downloader(allowed)
        val watch = launch { try { awaitCancellation() } finally { net.abort() } }
        try {
            withContext(Dispatchers.IO) { read(net.text("$base/v1/search?name=${URLEncoder.encode(name.trim(), "UTF-8")}&count=8&language=en&format=json", 500_000)) }
        } finally {
            watch.cancel()
        }
    }

    companion object {
        fun read(answer: String): List<Found> {
            val all = runCatching { json.parseToJsonElement(answer) }.getOrNull().obj() ?: throw IOException("not an answer")
            return (all["results"] as? JsonArray).orEmpty().mapNotNull { it.obj() }.mapNotNull { r ->
                fun text(key: String) = (r[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                val name = text("name") ?: return@mapNotNull null
                val lat = r.number("latitude") ?: return@mapNotNull null
                val lon = r.number("longitude") ?: return@mapNotNull null
                Found(name, listOfNotNull(text("admin1")?.takeIf { it != name }, text("country")).joinToString(", "), (lat * 100).roundToInt() / 100.0, (lon * 100).roundToInt() / 100.0)
            }
        }
    }
}
