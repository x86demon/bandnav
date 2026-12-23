package dev.bandnav.phone

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.bandnav.core.RouteModel

enum class Appearance(val title: String) { PHONE("As phone"), LIGHT("Light"), DARK("Dark") }

/** What the user prefers. Screens follow every change at once. */
class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private var lookNow by mutableStateOf(store.getString("look", null)?.let { runCatching { json.decodeFromString<Look>(it) }.getOrNull() } ?: Look())
    private var appearanceNow by mutableStateOf(Appearance.entries.find { it.name == store.getString("appearance", null) } ?: Appearance.PHONE)
    private var kmhNow by mutableStateOf(store.getFloat("kmh", RouteModel.KMH.toFloat()).toDouble().takeIf { it in SPEEDS } ?: RouteModel.KMH)
    private var weatherNow by mutableStateOf(WeatherChoice.entries.find { it.name == store.getString("weather", null) } ?: WeatherChoice.OPEN_METEO)
    private var directNow by mutableStateOf(store.getBoolean("direct", false))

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

    /** An experiment: BandNav talks to the band itself. */
    var direct: Boolean
        get() = directNow
        set(value) { directNow = value; store.edit { putBoolean("direct", value) } }

    companion object {
        val SPEEDS = List(7) { 3 + it * 0.5 }
    }
}
