package dev.bandnav.core

/** Scripts and screen icons of the watchface by file name, from the assets of the app: face/lua and face/icons/dark and light. */
public class FaceAssets(public val lua: Map<String, ByteArray>, public val icons: Map<Base, Map<String, ByteArray>>) {
    /** Files a watchface of this route can have at most. See FaceSize.FILES. */
    public fun files(route: RouteModel, choice: MapChoice): Int = lua.size + icons.values.maxOf { it.size } + OTHERS + route.maps(choice).pictures

    /** For each choice of maps the band can open, the route with the closest map that fits. */
    public fun fit(route: RouteModel): Map<MapChoice, RouteModel> {
        val found = HashMap<MapChoice, RouteModel>()
        for (mpp in TileGrid.ZOOMS) {
            val zoomed = RouteBuilder.zoom(route, mpp)
            for (choice in MapChoice.entries) if (choice !in found && files(zoomed, choice) <= FaceSize.FILES) found[choice] = zoomed
            if (found.size == MapChoice.entries.size) break
        }
        return found
    }

    private companion object {
        /** theme, trailmap, streets, setup, marks, forecast and the overview. */
        const val OTHERS = 7
    }
}

/** A watchface with its pictures drawn, but not yet packed: choices and weather can still change. */
public class Drawn internal constructor(
    public val map: MapChoice,
    internal val files: Map<String, ByteArray>,
    internal val preview: ByteArray,
    /** How many tiles the watchface holds and their bytes together, to guess the size of other choices. */
    public val tiles: Int,
    public val tileBytes: Long,
)

/** Puts a whole watchface file together. */
public class FaceBuilder(private val assets: FaceAssets, private val rasteriser: Rasteriser) {
    /** progress goes from 0 to 1 and may throw to stop the work. id has nine digits; see FacePacker.trimName for the name. */
    public fun build(
        id: String, name: String, route: RouteModel, near: Near, scheme: Scheme, layers: Layers, kmh: Double = RouteModel.KMH,
        setup: Setup = Setup(), map: MapChoice = MapChoice.BOTH, forecast: Forecast? = null, stamp: Long = System.currentTimeMillis(),
        progress: (Float) -> Unit = {},
    ): ByteArray = pack(id, name, draw(route, near, scheme, layers, kmh, map, progress), setup, forecast, stamp, Marks.find(route, near.pois))

    public fun draw(
        route: RouteModel, near: Near, scheme: Scheme, layers: Layers, kmh: Double = RouteModel.KMH, choice: MapChoice = MapChoice.BOTH,
        progress: (Float) -> Unit = {},
    ): Drawn {
        val overview = MapDrawing.overview(route, near, scheme, layers)
        val files = LinkedHashMap<String, ByteArray>()
        files += assets.lua
        files += assets.icons.getValue(scheme.base)
        files["theme.lua"] = scheme.theme.toLua().toByteArray()
        files["trailmap.lua"] = TrailmapLua.write(route, kmh, choice).toByteArray()
        route.streetsLua()?.let { files["streets.lua"] = it.toByteArray() }
        files["over.png"] = png(overview, 0, 0, Overview.W, Overview.H, 128)

        val map = MapDrawing.map(route, near, scheme, layers)
        val size = TileGrid.TILE
        val maps = route.maps(choice)
        // The side that is up for each picture of a tile: each tile is drawn once and then turned.
        val wanted = sortedMapOf<Int, MutableList<Int>>()
        for (t in maps.tiles) wanted.getOrPut(t) { ArrayList() } += 0
        for ((up, ids) in maps.turned) for (t in ids) wanted.getOrPut(t) { ArrayList() } += up
        val count = wanted.values.sumOf { it.size }
        var done = 0
        var bytes = 0L
        for ((t, sides) in wanted) {
            val pixels = rasteriser.draw(map, t % route.tiles.cols * size, t / route.tiles.cols * size, size, size)
            for (up in sides) {
                // The colours of a turned tile are those of the tile itself, so the palette comes out the same.
                val tile = IndexedPng.encode(turn(pixels, size, up), size, size, 64)
                files["${LETTERS[up / 90]}$t.png"] = tile
                bytes += tile.size
                progress(++done / count.toFloat())
            }
        }
        return Drawn(choice, files, previewBgra(MapDrawing.preview(overview)), count, bytes)
    }

    public fun pack(id: String, name: String, drawn: Drawn, setup: Setup = Setup(), forecast: Forecast? = null, stamp: Long = System.currentTimeMillis(), marks: List<Mark> = emptyList()): ByteArray {
        val files = LinkedHashMap(drawn.files)
        files["setup.lua"] = setup.toLua(stamp, drawn.map).toByteArray()
        Marks.toLua(marks)?.let { files["marks.lua"] = it.toByteArray() }
        forecast?.toLua()?.let { files["forecast.lua"] = it.toByteArray() }
        return FacePacker.pack(id, name, files.mapKeys { "lua/${it.key}" }, drawn.preview)
    }

    /** A square picture turned counter-clockwise by 0, 90, 180 or 270 degrees. */
    private fun turn(pixels: IntArray, size: Int, angle: Int): IntArray = if (angle == 0) pixels else IntArray(pixels.size) {
        val x = it % size
        val y = it / size
        val last = size - 1
        pixels[when (angle) { 90 -> x * size + last - y; 180 -> (last - y) * size + last - x; else -> (last - x) * size + y }]
    }
    private fun png(d: Drawing, x: Int, y: Int, w: Int, h: Int, colours: Int) = IndexedPng.encode(rasteriser.draw(d, x, y, w, h), w, h, colours)

    private fun previewBgra(d: Drawing): ByteArray {
        val argb = rasteriser.draw(d, 0, 0, d.width, d.height)
        return ByteArray(argb.size * 4) { (argb[it / 4] ushr (8 * (it % 4))).toByte() }
    }

    public companion object {
        private const val LETTERS = "tuvw"

        /** A finished watchface with this content of forecast.lua. Throws FaceException unless the file is whole. */
        public fun withForecast(face: ByteArray, lua: String): ByteArray = FacePacker.put(face, "lua/forecast.lua", lua.toByteArray())
    }
}
