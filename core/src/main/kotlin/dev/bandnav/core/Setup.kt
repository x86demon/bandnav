package dev.bandnav.core

/** Where the place comes from: the GPS of the band all the time, or only while the screen is on, or the phone. */
public enum class Gps { ALWAYS, SCREEN, PHONE }

/** The screens beside the map. */
public data class Screens(val overview: Boolean = true, val turn: Boolean = true, val ahead: Boolean = true, val trip: Boolean = true, val settings: Boolean = true)

/** Choices of the app that the watchface starts with. */
public data class Setup(val gps: Gps = Gps.ALWAYS, val vibration: Boolean = true, val screens: Screens = Screens()) {
    /** stamp tells one built file from another, so that choices made on the band for an older one are dropped. */
    public fun toLua(stamp: Long, map: MapChoice): String = with(screens) {
        require(stamp >= 0) { "the stamp is digits only" }
        "return { stamp = ${TrailmapLua.quoted(stamp.toString())}, map = \"${if (map == MapChoice.NORTH) "north" else "route"}\", " +
            "gps = \"${gps.name.lowercase()}\", vibration = $vibration, " +
            "screens = { overview = $overview, turn = $turn, ahead = $ahead, trip = $trip, settings = $settings } }\n"
    }
}

/** Weather of one hour in whole degrees. kind: c sun, p partly cloudy, o cloudy, r rain, s snow, l sleet, t storm, f fog, w wind. */
public data class Sky(val temp: Int, val kind: Char?)

/** One entry an hour from the given time in unix seconds; null where nothing is known. */
public data class Forecast(val from: Long, val hours: List<Sky?>) {
    /** The content of forecast.lua, or null when not one hour is known. */
    public fun toLua(): String? {
        val kept = hours.take(HOURS)
        if (kept.all { it == null }) return null
        val entries = kept.joinToString(", ") { sky ->
            if (sky == null) "false" else "{ ${sky.temp}${sky.kind?.takeIf { it in KINDS }?.let { ", " + TrailmapLua.quoted(it.toString()) }.orEmpty()} }"
        }
        return "return { from = $from, $entries }\n"
    }

    public companion object {
        public const val HOURS: Int = 72
        public const val KINDS: String = "cposrltfw"
    }
}
