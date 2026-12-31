package dev.bandnav.core

/** Which set of screen icons fits: white ones on DARK, black ones on LIGHT. */
public enum class Base { DARK, LIGHT }

public data class Layers(val streams: Boolean = true, val otherTrails: Boolean = false, val forest: Boolean = false, val buildings: Boolean = false)

/** A road or path on the map. The casing is a thin line on both sides, for pale roads on a pale map. */
public data class Stroke(val colour: Int, val width: Float, val casing: Int? = null)

/** Colours of the watchface itself, written to theme.lua. */
public data class Theme(
    val bg: Int, val text: Int, val muted: Int, val alert: Int, val soft: Int, val day: Int,
    val steep: Int, val medium: Int, val gentle: Int, val trails: Map<Trail, Int>,
    /** Panels and buttons of the watchface, and the small units beside numbers. */
    val card: Int, val unit: Int,
) {
    /** A button without a choice, and the words on it. */
    val pale: Int get() = mix(card, bg, 0.45f)
    val faint: Int get() = mix(muted, bg, 0.5f)

    private fun mix(a: Int, b: Int, k: Float): Int {
        fun part(shift: Int) = Math.round((a shr shift and 0xFF) * k + (b shr shift and 0xFF) * (1 - k)) shl shift
        return 0xFF000000.toInt() or part(16) or part(8) or part(0)
    }

    public fun toLua(): String {
        val plain = listOf(
            "bg" to bg, "text" to text, "muted" to muted, "alert" to alert, "soft" to soft, "day" to day, "card" to card, "unit" to unit, "pale" to pale, "faint" to faint,
            "steep" to steep, "medium" to medium, "gentle" to gentle,
        )
        fun fields(all: List<Pair<String, Int>>) = all.joinToString { (k, v) -> "$k = \"${hex(v)}\"" }
        return "return { ${fields(plain)},\n  trail = { ${fields(trails.map { it.key.key to it.value })} } }\n"
    }
}

/** A look of the map and the watchface. Colours are ARGB, widths are pixels of the band. */
public data class Scheme(
    val id: String,
    val title: String,
    /** Where the map colours come from, for the About screen. */
    val source: String,
    val base: Base,
    val background: Int,
    val forest: Int,
    val building: Int,
    val water: Stroke,
    val path: Stroke,
    val track: Stroke,
    val road: Stroke,
    val mainRoad: Stroke,
    /** Trails in the colours of their painted signs. */
    val trails: Map<Trail, Int>,
    /** Around the route: a dark edge keeps yellow strong, a white one made it pale. */
    val edge: Int,
    /** The black trail is grey on a dark map; a white edge tells it from a road. */
    val blackEdge: Int?,
    val edgeWidth: Float,
    val dot: Int,
    val theme: Theme,
    /** Makes all lines of the map thicker. */
    val thickness: Float = 1f,
    /** Layers to switch on when the scheme is chosen. */
    val layers: Layers = Layers(),
)

internal fun rgb(hex: String): Int = 0xFF000000.toInt() or hex.removePrefix("#").toInt(16)
internal fun hex(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)
