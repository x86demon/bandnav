package dev.bandnav.phone

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.bandnav.core.Device
import dev.bandnav.core.RouteModel
import java.io.File

enum class Appearance(val title: String) { PHONE("As phone"), LIGHT("Light"), DARK("Dark") }

/** What the user prefers. Screens follow every change at once. */
class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private var lookNow by mutableStateOf(store.getString("look", null)?.let { runCatching { json.decodeFromString<Look>(it) }.getOrNull() } ?: Look())
    private var appearanceNow by mutableStateOf(Appearance.entries.find { it.name == store.getString("appearance", null) } ?: Appearance.PHONE)
    private var kmhNow by mutableStateOf(store.getFloat("kmh", RouteModel.KMH.toFloat()).toDouble().takeIf { it in SPEEDS } ?: RouteModel.KMH)
    private var weatherNow by mutableStateOf(WeatherChoice.entries.find { it.name == store.getString("weather", null) } ?: WeatherChoice.OPEN_METEO)
    // Who used BandNav before it could connect by itself has Gadgetbridge, and keeps it.
    private var directNow by mutableStateOf(if (store.contains("direct")) store.getBoolean("direct", false) else (store.all.isEmpty() && !File(context.filesDir, "numbers.json").exists()).also { new -> store.edit { putBoolean("direct", new) } })

    private var northNow by mutableStateOf(store.getBoolean("north", false))
    private var refreshNow by mutableStateOf(store.getInt("refresh", 30).takeIf { s -> REFRESH.any { it.first == s } } ?: 30)

    private var togetherNow by mutableStateOf(store.getBoolean("together", false))
    private var myNameNow by mutableStateOf(store.getString("name", null).orEmpty())
    private var mapLookNow by mutableStateOf(store.getString("mapLook", null)?.let { runCatching { json.decodeFromString<Look>(it) }.getOrNull() })

    // Whoever used BandNav before had a Band 9 Pro.
    private var chosenNow by mutableStateOf(if (store.contains("chosen")) store.getBoolean("chosen", false) else store.contains("look").also { old -> store.edit { putBoolean("chosen", old) } })
    private var forgottenNow by mutableStateOf(store.getStringSet("forgotten", null).orEmpty().toSet())
    private var sureNow by mutableStateOf(store.getStringSet("sure", null).orEmpty().toSet())

    /** The device chosen last, or null. */
    var device: Device?
        get() = lookNow.device.takeIf { chosenNow }
        set(value) { if (value != null) { look = look.on(value); chosenNow = true; store.edit { putBoolean("chosen", true) } } }

    /** Addresses of paired devices the user does not want to see here. */
    var forgotten: Set<String>
        get() = forgottenNow
        set(value) { forgottenNow = value; store.edit { putStringSet("forgotten", value) } }

    /** Gadgetbridge is connected to this device: the user does not want to be asked again. */
    fun sure(device: Device) = device.name in sureNow
    fun trust(device: Device) { sureNow = sureNow + device.name; store.edit { putStringSet("sure", sureNow) } }

    /** Colours and layers a new route starts with. */
    var look: Look
        get() = lookNow
        set(value) { lookNow = value; store.edit { putString("look", json.encodeToString(value)) } }
    var appearance: Appearance
        get() = appearanceNow
        set(value) { appearanceNow = value; store.edit { putString("appearance", value.name) } }
    /** Walking speed on the flat. */
    var kmh: Double
        get() = kmhNow
        set(value) { kmhNow = value; store.edit { putFloat("kmh", value.toFloat()) } }
    var weather: WeatherChoice
        get() = weatherNow
        set(value) { weatherNow = value; store.edit { putString("weather", value.name) } }

    /** BandNav talks to the band itself, without Gadgetbridge. */
    var direct: Boolean
        get() = directNow
        set(value) { directNow = value; store.edit { putBoolean("direct", value) } }

    /** The map of a hike has north up, not the direction of walking. */
    var northUp: Boolean
        get() = northNow
        set(value) { northNow = value; store.edit { putBoolean("north", value) } }

    /** Friends on the same hike see each other. */
    var together: Boolean
        get() = togetherNow
        set(value) { togetherNow = value; store.edit { putBoolean("together", value) } }

    /** How the friends see you. */
    var myName: String
        get() = myNameNow
        set(value) { myNameNow = value; store.edit { putString("name", value) } }

    /** Colours and layers of the map of a hike on the phone. Null: those of the route. */
    var mapLook: Look?
        get() = mapLookNow
        set(value) { mapLookNow = value; store.edit { if (value == null) remove("mapLook") else putString("mapLook", json.encodeToString(value)) } }

    /** Seconds between two places for the band. */
    var refresh: Int
        get() = refreshNow
        set(value) { refreshNow = value; store.edit { putInt("refresh", value) } }

    companion object {
        val REFRESH = listOf(10 to "10 s", 30 to "30 s", 60 to "1 min")
        val SPEEDS = List(7) { 3 + it * 0.5 }
    }
}
