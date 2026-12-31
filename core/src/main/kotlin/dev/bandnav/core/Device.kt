package dev.bandnav.core

/** How the watchface is laid out. LARGE: hike.lua, NARROW and WIDE: compact.lua. */
public enum class Layout { LARGE, NARROW, WIDE }

/** A part of the screen in pixels. */
public data class Area(val x: Int, val y: Int, val w: Int, val h: Int)

/**
 * A band or a watch that BandNav makes watchfaces for. title is without the brand. radius: of the corners. gps: it has its own, and a watchface can read it.
 * tested: somebody has walked with it. mid and low: where you are on the screen, on the map with north up and on the one that follows the route.
 * over: the place of the picture of the whole route. letters: it cannot write text, so letters are pictures too.
 */
public enum class Device(
    public val title: String, public val w: Int, public val h: Int, public val radius: Int, public val previewW: Int, public val previewH: Int,
    public val layout: Layout, public val gps: Boolean, public val tested: Boolean, private val names: Regex,
    public val mid: Int, public val low: Int, public val over: Area, public val letters: Boolean = false,
) {
    BAND_9_PRO("Smart Band 9 Pro", 336, 480, 48, 230, 328, Layout.LARGE, true, true, called("Xiaomi Smart Band 9 Pro"), 236, 290, Area(0, 44, 336, 372)),
    // The size of its preview is not known; it has the screen of the 9 Pro.
    BAND_10_PRO("Smart Band 10 Pro", 336, 480, 48, 230, 328, Layout.LARGE, true, false, called("Xiaomi Smart Band 10 Pro"), 236, 290, Area(0, 44, 336, 372)),
    WATCH_6("Redmi Watch 6", 432, 514, 103, 432, 514, Layout.WIDE, false, false, called("Redmi Watch 6( NFC)?"), 257, 364, Area(50, 60, 332, 386)),
    BAND_10("Smart Band 10 or 11", 212, 520, 106, 212, 520, Layout.NARROW, false, false, called("Xiaomi Smart Band 1[01]"), 260, 366, Area(0, 66, 212, 388)),
    BAND_9("Smart Band 9", 192, 490, 96, 122, 310, Layout.NARROW, false, false, called("Xiaomi Smart Band 9"), 245, 345, Area(0, 66, 192, 358)),
    // Its GPS needs a command to start, see gps.lua.
    WATCH_4("Redmi Watch 4", 390, 450, 90, 234, 270, Layout.WIDE, true, false, called("Redmi Watch 4"), 225, 330, Area(45, 58, 300, 332), letters = true);

    /** The id of the watchface of a route. The Redmi Watch 4 takes only ids that end in 000. */
    public fun id(number: Int): String = if (this == WATCH_4) "${(number - 167_052_700) * 1000L}" else "$number"

    /** The screen has room for larger icons and letters. */
    public val big: Boolean get() = layout == Layout.WIDE && w > 400

    /** A name as the device shows it. */
    public fun shown(text: String): String = if (letters) Letters.plain(text) else text

    /** The content of screen.lua: what the scripts must know of the device. */
    internal fun toLua(): String = "return { script = \"${if (layout == Layout.LARGE) "hike" else "compact"}\", w = $w, h = $h, narrow = ${layout == Layout.NARROW}, " +
        "mid = $mid, low = $low, over = { x = ${over.x}, y = ${over.y}, w = ${over.w}, h = ${over.h} }, careful = ${!tested}, gps = $gps }\n"

    public companion object {
        /** The device a finished file is made for, as its own scripts say. Null: none of these. */
        public fun madeFor(face: ByteArray): Device? {
            val lua = FacePacker.files(face)["lua/screen.lua"]?.decodeToString() ?: return BAND_9_PRO
            return entries.find { it != BAND_9_PRO && lua.startsWith(it.toLua().substringBefore(", narrow")) }
        }

        /** The device with this Bluetooth name, or null. The whole name must fit: a Smart Band 9 Active is no Smart Band 9. */
        public fun of(bluetooth: String): Device? = entries.find { it.names.matches(bluetooth.trim()) }
    }
}

private fun called(model: String) = Regex("$model [0-9A-F]{4}", RegexOption.IGNORE_CASE)
