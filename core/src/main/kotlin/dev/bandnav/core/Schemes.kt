package dev.bandnav.core

import dev.bandnav.core.Trail.*

/**
 * Colour schemes. Map colours of the known ones are taken from the style files named in source; every value that had to be
 * changed for a wrist screen in sunlight is marked with "was". Trail colours are always our own: they stand for painted signs.
 */
public object Schemes {
    private val darkTrails = trails("#FF3B30", "#3B82F6", "#22C55E", "#FFD500", "#9CA3AF", "#22D3EE")
    private val lightTrails = trails("#E02418", "#1D5FD6", "#15913F", "#FFC800", "#4A4F59", "#0A8CAB")
    private val brightTrails = trails("#FF4D42", "#4C9BFF", "#2BE070", "#FFE000", "#C4CAD4", "#35E6FF")

    private val darkTheme = Theme(
        bg = rgb("#000000"), text = rgb("#FFFFFF"), muted = rgb("#9AA0AA"), alert = rgb("#FFB300"), soft = rgb("#2A2F3A"), day = rgb("#FACC15"),
        steep = rgb("#FFFFFF"), medium = rgb("#B4BAC5"), gentle = rgb("#6B7280"), trails = darkTrails,
        card = rgb("#1B1F27"), unit = rgb("#7D8490"),
    )
    private val lightTheme = Theme(
        bg = rgb("#F6F4EE"), text = rgb("#15181D"), muted = rgb("#5B626E"), alert = rgb("#B84A00"), soft = rgb("#D9DDE4"), day = rgb("#F2B705"),
        steep = rgb("#15181D"), medium = rgb("#5F6774"), gentle = rgb("#A3A9B4"), trails = lightTrails + (YELLOW to rgb("#F0B400")),
        card = rgb("#E2DFD6"), unit = rgb("#6B7280"),
    )

    public val dark: Scheme = Scheme(
        id = "dark", title = "Dark", source = "BandNav", base = Base.DARK,
        background = rgb("#000000"), forest = rgb("#0E2415"), building = rgb("#4A5160"), // was #262A32
        water = Stroke(rgb("#1E4E79"), 3.5f), path = Stroke(rgb("#8A7A55"), 3.5f), track = Stroke(rgb("#8A7A55"), 3.5f),
        road = Stroke(rgb("#5A6272"), 5f), // was #454B57
         mainRoad = Stroke(rgb("#6B7280"), 7f),
        trails = darkTrails, edge = rgb("#000000"), blackEdge = rgb("#FFFFFF"), edgeWidth = 15f, dot = rgb("#FFFFFF"), theme = darkTheme,
    )

    public val light: Scheme = Scheme(
        id = "light", title = "Light", source = "BandNav", base = Base.LIGHT,
        background = rgb("#F6F4EE"), forest = rgb("#D5E6C8"), building = rgb("#DCD6C9"),
        water = Stroke(rgb("#8DBBE0"), 3.5f), path = Stroke(rgb("#C79A5B"), 3.5f), track = Stroke(rgb("#C79A5B"), 3.5f),
        road = Stroke(rgb("#A9B0BC"), 5f), mainRoad = Stroke(rgb("#8E96A4"), 7f),
        trails = lightTrails, edge = rgb("#15181D"), blackEdge = null, edgeWidth = 13f, dot = rgb("#FFFFFF"), theme = lightTheme,
    )

    private val contrast = dark.copy(
        id = "contrast", title = "High contrast", forest = rgb("#0A2E16"), building = rgb("#565E6D"), // was #2E333D
        water = Stroke(rgb("#2F7FC0"), 3.5f), path = Stroke(rgb("#C2AC78"), 3.5f), track = Stroke(rgb("#C2AC78"), 3.5f),
        road = Stroke(rgb("#7C8595"), 5f), // was #6B7483
         mainRoad = Stroke(rgb("#868F9E"), 7f), trails = brightTrails,
        theme = darkTheme.copy(muted = rgb("#D0D5DD"), alert = rgb("#FFC233"), gentle = rgb("#868E9C"), medium = rgb("#C4CAD4"), trails = brightTrails),
        thickness = 1.25f, layers = Layers(streams = false),
    )

    private val osm = light(
        "osm", "Classic", "openstreetmap-carto: style.mss, roads.mss, road-colors-generated.mss, landcover.mss, buildings.mss", "#F2EFE9", "#ADD19E", building = "#D9D0C9",
        water = Stroke(rgb("#7FBCD0"), 3.5f), // was #AAD3DF
        path = Stroke(rgb("#FA8072"), 3.5f), track = Stroke(rgb("#996600"), 3.5f),
        road = Stroke(rgb("#FFFFFF"), 5f, rgb("#8F8F8F")), mainRoad = Stroke(rgb("#FCD6A4"), 7f, rgb("#A06B00")),
    )

    private val cyclosm = light(
        "cyclosm", "Cycling", "cyclosm-cartocss-style: palette.mss, road-colors.mss", "#EEE5DC", "#95BD84", building = "#D3CBC4", // was #E4DFDB
        water = Stroke(rgb("#8ECBEB"), 3.5f), path = Stroke(rgb("#007360"), 3.5f), track = Stroke(rgb("#217D3F"), 3.5f), // was #114021
        road = Stroke(rgb("#F6F6F6"), 5f, rgb("#888888")), mainRoad = Stroke(rgb("#F4DFC3"), 7f, rgb("#D8B267")),
    )

    private val liberty = light(
        "liberty", "Pastel", "maputnik/osm-liberty: style.json", "#EFEFEF", "#C0E7AA", // the forest was #DCECD3 with its transparency
        building = "#D2CEC9", // was #DCD9D6
        water = Stroke(rgb("#A0C8F0"), 3.5f),
        path = Stroke(rgb("#FFFFFF"), 3.5f, rgb("#8F8B86")), track = Stroke(rgb("#FFFFFF"), 3.5f, rgb("#8F8B86")), // was #CFCDCA
        road = Stroke(rgb("#FFFFFF"), 5f, rgb("#ABA8A4")), // was #CFCDCA
        mainRoad = Stroke(rgb("#FFEEAA"), 7f, rgb("#E9AC77")),
    )

    private val topo = light(
        "topo", "Topographic", "OpenTopoMap: mapnik/opentopomap.xml, inc/entities.xml.inc, styles-otm/*.xml", "#E0E0E0", "#B9D984", building = "#C2BDB8", // ours: the original is a pattern of dots
        water = Stroke(rgb("#1D4DFF"), 2f), path = Stroke(rgb("#000000"), 2f), track = Stroke(rgb("#000000"), 2.8f),
        road = Stroke(rgb("#FFFFFF"), 4.5f, rgb("#000000")), mainRoad = Stroke(rgb("#F59729"), 6.5f, rgb("#000000")),
    )

    private val osmand = light(
        "osmand", "Outdoor", "OsmAnd-resources: rendering_styles/default.render.xml", "#EBE7E4", "#91DA80", building = "#C7C5C3",
        water = Stroke(rgb("#5CC3E5"), 3.5f), path = Stroke(rgb("#7D7B7A"), 3.5f), track = Stroke(rgb("#628F59"), 3.5f),
        road = Stroke(rgb("#FFFFFF"), 5f, rgb("#969696")), mainRoad = Stroke(rgb("#FFA347"), 7f, rgb("#AF9378")),
    )

    private val darkMatter = night(
        "darkmatter", "Charcoal", "CartoDB/basemap-styles: mapboxgl/dark-matter.json", "#0E0E0E",
        forest = "#16211A", // was #0E0E0E, the same as the background
        building = "#2C2C2E", // was #393939
        water = Stroke(rgb("#3F5A6D"), 3.5f),
        path = Stroke(rgb("#737687"), 3.5f), track = Stroke(rgb("#737687"), 3.5f), // was #262626
        road = Stroke(rgb("#535666"), 5f), mainRoad = Stroke(rgb("#696C80"), 7f), // were #414758 and #535666
        soft = "#2A2D38",
    )

    private val googleNight = night(
        "googlenight", "Night blue", "Google Maps Platform: night mode styling example", "#242F3E", "#263C3F", building = "#334154", // ours: the example has no buildings
        water = Stroke(rgb("#17263C"), 3.5f),
        path = Stroke(rgb("#8F816A"), 3.5f), track = Stroke(rgb("#8F816A"), 3.5f), // the highway colour #746855, lighter; the example has no paths
        road = Stroke(rgb("#515E70"), 5f, rgb("#212A37")), // was #38414E
        mainRoad = Stroke(rgb("#746855"), 7f, rgb("#212A37")),
        soft = "#38414E",
    )

    public val all: List<Scheme> = listOf(dark, light, contrast, osm, cyclosm, liberty, topo, osmand, darkMatter, googleNight)

    /** The scheme with this id, or Dark when a stored id is no longer known. */
    public fun byId(id: String?): Scheme = all.find { it.id == id } ?: dark

    private fun light(id: String, title: String, source: String, background: String, forest: String, building: String, water: Stroke, path: Stroke, track: Stroke, road: Stroke, mainRoad: Stroke) =
        light.copy(
            id = id, title = title, source = source, background = rgb(background), forest = rgb(forest), building = rgb(building),
            water = water, path = path, track = track, road = road, mainRoad = mainRoad,
            theme = lightTheme.copy(bg = rgb(background), muted = rgb("#4F5661"), alert = rgb("#A03C00"), soft = rgb("#CDD1D8"), card = shade(background, 0x000000)),
        )

    private fun night(id: String, title: String, source: String, background: String, forest: String, building: String, water: Stroke, path: Stroke, track: Stroke, road: Stroke, mainRoad: Stroke, soft: String) =
        dark.copy(
            id = id, title = title, source = source, background = rgb(background), forest = rgb(forest), building = rgb(building),
            water = water, path = path, track = track, road = road, mainRoad = mainRoad,
            theme = darkTheme.copy(bg = rgb(background), soft = rgb(soft), muted = rgb("#A9AFB9"), gentle = rgb("#7C8493"), card = shade(background, 0xFFFFFF)),
        )

    /** A card a little darker or lighter than the background. */
    private fun shade(background: String, towards: Int): Int {
        fun channel(c: Int, s: Int) = c shr s and 255
        val from = rgb(background)
        return listOf(16, 8, 0).fold(0) { c, s -> c or (channel(from, s) + Math.round((channel(towards, s) - channel(from, s)) * 0.07f) shl s) } or (0xFF shl 24)
    }

    private fun trails(vararg colours: String): Map<Trail, Int> = Trail.entries.zip(colours) { t, c -> t to rgb(c) }.toMap()
}
