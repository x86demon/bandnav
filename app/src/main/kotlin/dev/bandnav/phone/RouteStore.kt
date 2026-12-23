package dev.bandnav.phone

import dev.bandnav.core.FacePacker
import dev.bandnav.core.Gps
import dev.bandnav.core.Gpx
import dev.bandnav.core.Layers
import dev.bandnav.core.MapChoice
import dev.bandnav.core.RouteModel
import dev.bandnav.core.Scheme
import dev.bandnav.core.Schemes
import dev.bandnav.core.Screens
import dev.bandnav.core.Setup
import dev.bandnav.core.Sight
import dev.bandnav.core.Trail
import dev.bandnav.core.Wish
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.roundToInt

@Serializable data class Part(val trail: Trail, val metres: Int)

/** The choices for one route: how the map looks, and what the watchface does on the band. */
@Serializable data class Look(
    val scheme: String = "dark", val streams: Boolean = true, val otherTrails: Boolean = false, val forest: Boolean = false, val buildings: Boolean = false,
    val map: MapChoice = MapChoice.BOTH, val overview: Boolean = true, val ahead: Boolean = true, val trip: Boolean = true, val settings: Boolean = true,
    val gps: Gps = Gps.ALWAYS, val vibration: Boolean = true, val forecast: Boolean = true,
    /** False in routes made before version 0.9 without places on the map. */
    val places: Boolean = true,
    /** Kinds of places on the map, names that come first, and the places to eat chosen for this route. */
    val sights: Set<Sight> = Sight.usual, val favourites: List<String> = emptyList(), val picked: Set<Long> = emptySet(),
) {
    val layers get() = Layers(streams, otherTrails, forest, buildings)
    val shown get() = if (places) sights else emptySet()
    val wish get() = Wish(shown, favourites, picked)
    val setup get() = Setup(gps, vibration, Screens(overview, ahead, trip, settings))

    /** These choices with the band part of another: the direction, the screens, the start and the weather. */
    fun withBandOf(o: Look) = copy(
        map = o.map, overview = o.overview, ahead = o.ahead, trip = o.trip, settings = o.settings, gps = o.gps, vibration = o.vibration, forecast = o.forecast,
    )

    /** A scheme can bring its own layers, such as High contrast without streams. Layers the user changed stay. */
    fun with(next: Scheme): Look {
        val before = Schemes.byId(scheme).layers
        fun pick(now: Boolean, layer: (Layers) -> Boolean) = if (now == layer(before)) layer(next.layers) else now
        return copy(
            scheme = next.id, streams = pick(streams, Layers::streams), otherTrails = pick(otherTrails, Layers::otherTrails),
            forest = pick(forest, Layers::forest), buildings = pick(buildings, Layers::buildings),
        )
    }
}

/** A finished watchface. The number is its id on the band. */
@Serializable data class Saved(
    val number: Int, val name: String, val metres: Int, val climb: Int?, val seconds: Int, val parts: List<Part>,
    val look: Look, val made: Long, val bytes: Long,
    /** The file can take a new forecast when it is sent again, and has one now. */
    val takesForecast: Boolean = false, val hasForecast: Boolean = false,
)

/** Watchfaces made so far. Each has a folder with its GPX, a picture and the facts; the files for the band are in faces/. */
class RouteStore(files: File) {
    private val routes = File(files, "routes")
    private val faces = File(files, "faces")
    private val numbers = File(files, "numbers.json")
    private val list = MutableStateFlow(load())
    val all: StateFlow<List<Saved>> = list

    fun find(number: Int): Saved? = list.value.find { it.number == number }
    fun gpx(number: Int) = File(folder(number), "route.gpx")
    fun picture(number: Int) = File(folder(number), "overview.png")
    /** The large picture; routes made before version 0.6 have none. */
    fun poster(number: Int) = File(folder(number), "poster.png")

    /** Has a folder of its own, so that two routes can have the same name. */
    fun face(route: Saved) = File(File(faces, "${route.number}"), fileName(route.name))

    /** The same line on the ground keeps its number, also after the route was deleted here: it replaces the old one on the band. */
    @Synchronized fun number(gpx: Gpx): Int {
        val known = if (numbers.exists()) json.decodeFromString<Map<String, Int>>(numbers.readText()) else emptyMap()
        val key = shape(gpx)
        return known[key] ?: ((known.values.maxOrNull() ?: (FIRST - 1)) + 1).also { write(numbers, json.encodeToString(known + (key to it)).toByteArray()) }
    }

    @Synchronized fun save(route: RouteModel, gpx: File, number: Int, name: String, look: Look, face: ByteArray, picture: ByteArray, kmh: Double, hasForecast: Boolean = false, poster: ByteArray? = null): Saved {
        val parts = route.sections.map { Part(it.trail, minOf(it.to, route.metres) - it.from) }
        val saved = Saved(number, name, route.metres, route.climb, route.plannedSeconds(kmh), parts, look, System.currentTimeMillis(), face.size.toLong(), look.forecast, hasForecast)
        if (gpx != gpx(number)) write(gpx(number), gpx.readBytes())
        write(picture(number), picture)
        if (poster != null) write(poster(number), poster)
        store(saved, face)
        return saved
    }

    /** The same watchface with a new forecast in it. */
    @Synchronized fun forecast(number: Int, face: ByteArray) {
        val old = find(number) ?: return
        store(old.copy(bytes = face.size.toLong(), hasForecast = true), FacePacker.rename(face, old.name))
    }

    @Synchronized fun rename(number: Int, name: String) {
        val old = find(number) ?: return
        store(old.copy(name = name), FacePacker.rename(face(old).readBytes(), name))
    }

    @Synchronized fun delete(number: Int) {
        File(faces, "$number").deleteRecursively()
        folder(number).deleteRecursively()
        list.value = list.value.filter { it.number != number }
    }

    private fun store(saved: Saved, face: ByteArray) {
        val file = face(saved)
        write(file, face)
        file.parentFile!!.listFiles()!!.filter { it != file }.forEach { it.delete() }
        write(File(folder(saved.number), "route.json"), json.encodeToString(saved).toByteArray())
        list.value = (list.value.filter { it.number != saved.number } + saved).sortedByDescending { it.made }
    }

    private fun load(): List<Saved> = routes.listFiles().orEmpty().mapNotNull { dir ->
        runCatching { json.decodeFromString<Saved>(File(dir, "route.json").readText()) }.getOrNull()?.takeIf { face(it).exists() }
    }.sortedByDescending { it.made }

    private fun folder(number: Int) = File(routes, "$number")

    private fun shape(gpx: Gpx): String {
        val bytes = ByteBuffer.allocate(gpx.points.size * 8)
        for (p in gpx.points) bytes.putInt((p.lat * 1e6).roundToInt()).putInt((p.lon * 1e6).roundToInt())
        return MessageDigest.getInstance("SHA-256").digest(bytes.array()).joinToString("") { "%02x".format(it) }
    }

    private companion object { const val FIRST = 167220001 }
}

/** The file is either the old one or complete. */
fun write(file: File, bytes: ByteArray) {
    file.parentFile!!.mkdirs()
    val part = File(file.path + ".part")
    part.writeBytes(bytes)
    if (!part.renameTo(file)) throw IOException("cannot write ${file.name}")
}
