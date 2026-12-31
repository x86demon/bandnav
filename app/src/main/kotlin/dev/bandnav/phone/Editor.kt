package dev.bandnav.phone

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.bandnav.core.Device
import dev.bandnav.core.Drawn
import dev.bandnav.core.Eating
import dev.bandnav.core.FaceBuilder
import dev.bandnav.core.FaceException
import dev.bandnav.core.FacePacker
import dev.bandnav.core.FaceSize
import dev.bandnav.core.Forecast
import dev.bandnav.core.Gpx
import dev.bandnav.core.GpxException
import dev.bandnav.core.GpxReader
import dev.bandnav.core.MapDrawing
import dev.bandnav.core.MapChoice
import dev.bandnav.core.Marks
import dev.bandnav.core.Near
import dev.bandnav.core.Places
import dev.bandnav.core.RegionException
import dev.bandnav.core.RouteBuilder
import dev.bandnav.core.RouteModel
import dev.bandnav.core.Scheme
import dev.bandnav.core.Schemes
import dev.bandnav.core.TileGrid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as Work
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** Where a GPX comes from. */
sealed interface Source {
    class Shared(val uri: Uri) : Source
    class Made(val number: Int) : Source
    /** The one that was open before the system closed the app. */
    data object Draft : Source
}

/** Regions to download, with their size once the server has told it. */
class Missing(val regions: List<Region>, val remotes: Map<String, Remote> = emptyMap(), val problem: String? = null) {
    val bytes get() = if (remotes.size == regions.size) remotes.values.sumOf { it.bytes } else null
}

/** A route that has its file. noWeather: the forecast was wanted and there was none. */
class Finished(val route: Saved, val noWeather: Boolean)

/** What is going on after "Send to band". */
enum class Making { MAP, FORECAST, FILE }

/** One route on its way to a watchface. All state is read by the screen and changed on the main thread. */
/** wish: the device the user has just chosen for this route. */
class Editor(private val app: BandNavApp, private val source: Source, private val settings: Settings, private val wish: Device? = null) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val folder = File(app.filesDir, "draft")
    private var file = File(folder, "route.gpx")

    var failure by mutableStateOf<String?>(null); private set
    var gpx by mutableStateOf<Gpx?>(null); private set
    var number by mutableStateOf(0); private set
    var known by mutableStateOf<Saved?>(null); private set
    var name by mutableStateOf("")
    /** Begins as the user prefers it; changes here belong to this route alone. */
    var look by mutableStateOf(settings.look); private set
    /** Why the device of a new route is this one. Null: it is not known, and the user has to choose. */
    var reason by mutableStateOf<Reason?>(null); private set
    /** The map is made again for another device. */
    var changing by mutableStateOf(false); private set
    val kmh = settings.kmh
    val direct = settings.direct // sent without Gadgetbridge

    var missing by mutableStateOf<Missing?>(null); private set
    /** The route leaves the regions of Geofabrik, or the user goes on without a part of the map. */
    var withoutMap by mutableStateOf(false); private set
    /** Why the regions are not known. */
    var problem by mutableStateOf<String?>(null); private set
    var hasMap by mutableStateOf(false); private set
    /** Regions of this route that were prepared before BandNav kept buildings, or names of streets and landmarks, or shops and places to eat. */
    var withoutStreets by mutableStateOf(emptyList<Region>()); private set
    var withoutBuildings by mutableStateOf(emptyList<Region>()); private set

    var withoutShops by mutableStateOf(emptyList<Region>()); private set

    /** Places to eat near the route, and names of chains there as an offer for the favourites. */
    var foods by mutableStateOf(emptyList<Eating>()); private set
    var chains by mutableStateOf(emptyList<String>()); private set
    val picked get() = foods.count { it.poi.id in look.picked }

    var band by mutableStateOf<BandRoute?>(null); private set
    var along by mutableDoubleStateOf(0.0)
    var painter by mutableStateOf<BandPainter?>(null); private set
    val tiles = mutableStateMapOf<Int, Bitmap>()
    val thumbs = mutableStateMapOf<String, Bitmap>()

    /** Progress of the file for the band, its content when it is ready, or a problem. */
    var building by mutableStateOf(0f); private set
    var face by mutableStateOf<ByteArray?>(null); private set
    var buildProblem by mutableStateOf<String?>(null); private set
    val tooLarge get() = (face?.size ?: 0) > FaceSize.MAX
    /** The route for each map direction the band can open, with the closest map that fits. */
    private var zooms by mutableStateOf(emptyMap<MapChoice, RouteModel>())
    /** The map direction was changed because the chosen one has too many pictures for the band. */
    var reduced by mutableStateOf(false); private set
    /** Both maps were wanted, and there is room for one. */
    var single by mutableStateOf(false); private set
    /** The pictures of the watchface for the chosen look, from which the file is packed. */
    private var drawn: Drawn? = null
    private var waiting: CompletableDeferred<Drawn>? = null
    /** Bytes of the file without its tiles, and of one tile: to guess the size of a choice that is not built. */
    private var parts by mutableStateOf<Pair<Long, Long>?>(null)
    var making by mutableStateOf(Making.MAP); private set
    /** The weather service that will be asked for this route. */
    var service by mutableStateOf<String?>(null); private set

    private var near: Near? = null
    private var mapWork: Work? = null
    private var pictureWork: Work? = null
    private var thumbWork: Work? = null
    private var buildWork: Work? = null
    private var markWork: Work? = null

    val scheme: Scheme get() = Schemes.all.find { it.id == look.scheme } ?: Schemes.dark

    init {
        val paired = try { app.bands.paired().mapNotNull { it.device } } catch (e: SecurityException) { emptyList() }
        deviceFor(app.hub.current?.device, settings.device, paired)?.let { (device, why) -> look = look.on(device); reason = why }
        scope.launch { open() }
        scope.launch { app.regions.installed.map { all -> all.map { it.id to it.made } }.distinctUntilChanged().drop(1).collect { if (gpx != null) loadMap() } }
    }

    fun close() = scope.cancel()

    /** A watchface could be kept, and the one in Routes is not this one. */
    val unsaved get() = band != null && failure == null && (hasMap || withoutMap) && buildProblem == null && !tooLarge && known.let { it == null || it.name != title || it.look != look }
    private val title get() = cleanName(name.trim()).ifBlank { "Hike" }

    private suspend fun open() {
        try {
            val read = withContext(Dispatchers.IO) {
                when (source) {
                    is Source.Shared -> copy(source.uri)
                    is Source.Made -> file = app.routes.gpx(source.number)
                    Source.Draft -> Unit
                }
                file.inputStream().use(GpxReader::read)
            }
            val made = (source as? Source.Made)?.let { app.routes.find(it.number) }
            made?.let { look = it.look; reason = Reason.CHOSEN }
            wish?.let { look = look.on(it); reason = Reason.CHOSEN }
            identify(read)
            name = known?.name ?: made?.name ?: withContext(Dispatchers.IO) { app.routes.same(read) }.firstOrNull()?.name ?: cleanName(read.name?.trim().orEmpty()).ifBlank { "Hike" }
            gpx = read
            service = app.settings.weather.title
            loadMap()
        } catch (e: GpxException) {
            failure = e.message
        } catch (e: IOException) {
            failure = "The file could not be read. Share it to BandNav again."
        } catch (e: SecurityException) {
            failure = "The other app does not let BandNav read this file. Save it to the phone and open it from there."
        }
    }

    /** The number of this route on this device. The choices of a watchface that is there already are used again, unless the user is choosing now. */
    private suspend fun identify(route: Gpx) {
        val device = look.device
        number = withContext(Dispatchers.IO) { app.routes.number(route, device) }
        known = app.routes.find(number)
        if (gpx == null) known?.let { look = it.look }
    }

    /** Other apps may take the file back at any time, so it is copied first. Only files offered by an app are read, never a path. */
    private fun copy(uri: Uri) {
        if (uri.scheme != "content" || uri.authority == Sender.AUTHORITY) throw GpxException("BandNav can only open files that another app shares with it.")
        folder.mkdirs()
        val part = File(folder, "route.part")
        try {
            // Some apps answer a broken address with errors of all kinds.
            val input = try { app.contentResolver.openInputStream(uri) } catch (e: IllegalArgumentException) { null } catch (e: IllegalStateException) { null }
            (input ?: throw IOException("no content")).use { from ->
                part.outputStream().use { to ->
                    val buffer = ByteArray(1 shl 16)
                    var size = 0L
                    while (true) {
                        val n = from.read(buffer)
                        if (n < 0) break
                        size += n
                        if (size > 50_000_000) throw GpxException("This file is too large for a GPX route.")
                        to.write(buffer, 0, n)
                    }
                }
            }
            part.inputStream().use(GpxReader::read)
            if (!part.renameTo(file)) throw IOException("cannot keep the file")
        } finally {
            part.delete()
        }
    }

    fun retryMap() { problem = null; missing = null; loadMap() }
    fun goWithoutMap() { withoutMap = true; loadMap() }

    /** Finds the regions, reads the map and builds the route. Runs again when a region arrives. */
    private fun loadMap() {
        mapWork?.cancel()
        mapWork = scope.launch {
            val route = gpx ?: return@launch
            try {
                val cover = try {
                    val index = app.regions.index()
                    withContext(Dispatchers.Default) { index.cover(route.points, app.regions.installed.value.map { it.id }.toSet()) }
                } catch (e: DownloadException) {
                    problem = e.message
                    null
                }
                val open = cover?.missing.orEmpty()
                if (missing?.regions?.map { it.id } != open.map { it.id }) missing = if (open.isEmpty()) null else Missing(open)
                if (cover != null) problem = null
                val made = app.regions.installed.value.associateBy { it.id }
                withoutBuildings = cover?.installed.orEmpty().filter { made[it.id]?.buildings == null }
                withoutStreets = cover?.installed.orEmpty().filter { made[it.id]?.streets == null }
                withoutShops = cover?.installed.orEmpty().filter { made[it.id]?.shops == null }
                val map = app.regions.near(route.points, cover?.installed.orEmpty().map { it.id })
                val wanted = look.device
                if (changing) identify(route)
                val closest = withContext(Dispatchers.Default) { RouteBuilder.build(route, map, wanted) }
                val possible = withContext(Dispatchers.Default) { app.faceFiles.all.fit(closest) }
                // On a watch two maps must not cost details.
                val dear = !look.large && look.map == MapChoice.BOTH && possible[MapChoice.BOTH].let { b -> b == null || possible[MapChoice.ROUTE].let { it != null && it.tiles.mpp < b.tiles.mpp } }
                val choice = listOfNotNull(look.map.takeIf { !dear }, MapChoice.ROUTE.takeIf { !look.large }, MapChoice.NORTH).firstOrNull { it in possible } ?: look.map
                val model = possible[choice] ?: closest
                near = map
                val first = band == null || !hasMap
                hasMap = cover != null && open.isEmpty()
                band = withContext(Dispatchers.Default) { BandRoute(model, kmh) }.also { if (first) along = it.showcase }
                zooms = possible
                if (choice != look.map) { look = look.copy(map = choice); reduced = choice == MapChoice.NORTH; single = dear && choice == MapChoice.ROUTE }
                mark()
                foods = withContext(Dispatchers.Default) { Places.toEat(model, map.pois) }
                chains = withContext(Dispatchers.Default) { map.pois.mapNotNull { it.brand }.groupingBy { it }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key })).take(12).map { it.key } }
                redraw(model, map, newRoute = true)
                if (open.isNotEmpty()) findSizes()
            } catch (e: GpxException) {
                failure = e.message
            } catch (e: RegionException) {
                problem = e.message
            } catch (e: IOException) {
                problem = "The map could not be read from the phone."
            }
            if (changing && band?.route?.device != look.device) give(problem ?: "The map could not be read from the phone.")
            changing = false
        }
    }

    fun findSizes() {
        val now = missing ?: return
        if (now.bytes != null) return
        missing = Missing(now.regions, now.remotes)
        scope.launch {
            val found = HashMap(now.remotes)
            var trouble: String? = null
            for (r in now.regions) if (r.id !in found) try {
                found[r.id] = app.regions.find(r)
            } catch (e: IOException) {
                trouble = "No connection to the map server. Check the network."
            } catch (e: DownloadException) {
                trouble = e.message
            }
            if (missing?.regions === now.regions) missing = Missing(now.regions, found, trouble)
        }
    }

    fun download(mobileData: Boolean) {
        val now = missing ?: return
        scope.launch {
            val index = app.regions.index()
            for (r in now.regions) now.remotes[r.id]?.let { app.regions.start(r, it, index.place(r), mobileData) }
        }
    }

    /** What the pictures depend on; the other choices are only packed with them. */
    private val Look.pictures get() = listOf(scheme, layers, map)

    /** Another screen needs another map around the route. The device is also the one for the next new routes. */
    fun choose(device: Device) {
        settings.device = device
        reason = Reason.CHOSEN
        if (device == look.device) return
        look = look.on(device)
        if (gpx == null) return
        changing = true
        reduced = false
        single = false
        pictureWork?.cancel()
        thumbWork?.cancel()
        buildWork?.cancel()
        painter = null
        tiles.clear()
        face = null
        drawn = null
        parts = null
        building = 0f
        buildProblem = null
        zooms = emptyMap()
        loadMap()
    }

    fun choose(next: Look) {
        if (next == look) return
        val before = look
        look = next
        val zoomed = zooms[next.map]?.takeIf { it !== band?.route }
        if (next.map != before.map) {
            reduced = false
            single = false
            if (zoomed != null) band = BandRoute(zoomed, kmh)
        }
        // The choices for the band are those of the next new route.
        if (next.withBandOf(before) != next && next.device == settings.look.device) settings.look = settings.look.withBandOf(next)
        // The names are the same person's on every route.
        if (next.favourites != before.favourites) settings.look = settings.look.copy(favourites = next.favourites)
        if (!changing) if (next.wish != before.wish || zoomed != null) mark()
        // While another device is on its way, the old route must not be built for it.
        if (next.pictures != before.pictures && !changing) band?.let { b -> near?.let { redraw(b.route, it, newRoute = false) } }
    }

    /** The places on the drawn band; the file gets them when it is made. */
    private fun mark() {
        val band = band ?: return
        val pois = near?.pois ?: return
        val wish = look.wish
        markWork?.cancel()
        markWork = scope.launch { band.marks = withContext(Dispatchers.Default) { Marks.find(band.route, pois, wish) } }
    }

    /** The band can open a watchface with this map of the route. */
    fun fits(choice: MapChoice): Boolean = band == null || changing || choice in zooms

    /** The map is further away than on a short route, so that the band can open it. */
    val zoomedOut get() = band.let { it != null && it.route.tiles.mpp > TileGrid.MPP }
    /** Another map direction shows this route closer. */
    val closer get() = band.let { b -> b != null && zooms.values.any { it.tiles.mpp < b.route.tiles.mpp } }

    /** The size of the file with this map: the real one once it is built, else an estimate. */
    fun size(choice: MapChoice): Pair<Long, Boolean>? {
        val built = face
        if (built != null && choice == look.map) return built.size.toLong() to true
        val route = zooms[choice] ?: return null
        val (fixed, tile) = parts ?: return null
        val maps = route.maps(choice)
        return fixed + tile * maps.pictures to false
    }

    fun choose(scheme: Scheme) = choose(look.with(scheme))

    /** The old pictures stay until the new ones are complete, so nothing flickers. */
    private fun redraw(route: RouteModel, near: Near, newRoute: Boolean) {
        val wanted = look
        val scheme = scheme
        val band = band ?: return
        pictureWork?.cancel()
        pictureWork = scope.launch {
            val (next, first, size) = withContext(Dispatchers.Default) {
                val pictures = LookPictures(route, near, scheme, wanted)
                ensureActive()
                val p = BandPainter.of(app.faceFiles, pictures, band)
                val seen = p.placed(along).associate { ensureActive(); it.id to pictures.tile(it.id) }
                val assets = app.faceFiles.all.let { a -> (a.scripts(route.device).values + a.icons(route.device, scheme.base).values).sumOf { it.size.toLong() } }
                Triple(p, seen, (assets + OTHER_BYTES) to (pictures.tileSize ?: TILE_BYTES))
            }
            if (drawn == null) parts = size
            tiles.clear()
            tiles.putAll(first)
            painter = next
        }
        if (newRoute || thumbLayers != wanted.layers) drawThumbs(route, near, wanted)
        build(route, near, scheme, wanted)
    }

    private var thumbLayers: dev.bandnav.core.Layers? = null

    /** One after the other on a single thread, with the chosen look first: the screen stays smooth. */
    private fun drawThumbs(route: RouteModel, near: Near, wanted: Look) {
        thumbLayers = wanted.layers
        val at = BandRoute(route).showcase
        thumbWork?.cancel()
        thumbWork = scope.launch {
            pictureWork?.join()
            for (s in Schemes.all.sortedByDescending { it.id == wanted.scheme }) {
                thumbs[s.id] = withContext(slow) { LookPictures.cut(route, near, s, wanted.layers, at, 252, 324) }
            }
        }
    }

    /** Tiles around the place shown now; far ones are dropped. */
    suspend fun loadTiles(p: BandPainter, at: Double) {
        fun around(margin: Int) = p.placed(at, margin = margin).map { it.id }
        for (id in around(0) + around(120)) if (id !in tiles) {
            val tile = withContext(Dispatchers.Default) { p.pictures.tile(id) }
            currentCoroutineContext().ensureActive()
            if (painter === p) tiles[id] = tile
        }
        if (tiles.size > 60) (tiles.keys - around(400).toSet()).forEach(tiles::remove)
    }

    /** Builds the real file soon after the last change: its size is exact, and sending does not have to wait. */
    private fun build(route: RouteModel, near: Near, scheme: Scheme, wanted: Look) {
        buildWork?.cancel()
        face = null
        drawn = null
        building = 0f
        buildProblem = null
        // Before a map is loaded for it.
        if (!fits(wanted.map)) {
            buildProblem = FaceRules.TOO_LONG
            waiting?.completeExceptionally(IOException(FaceRules.TOO_LONG))
            return
        }
        if (!hasMap && !withoutMap) { waiting?.completeExceptionally(IOException("The map is missing.")); return }
        val id = look.device.id(number)
        buildWork = scope.launch {
            delay(400)
            pictureWork?.join()
            try {
                val began = System.nanoTime()
                val setup = look.setup
                val (pictures, done) = withContext(slow) {
                    val context = currentCoroutineContext()
                    val builder = FaceBuilder(app.faceFiles.all, AndroidRasteriser, AndroidPen)
                    val pictures = builder.draw(route, near, scheme, wanted.layers, kmh, wanted.map) { share ->
                        context.ensureActive()
                        if (((share * 100).toInt()) != (building * 100).toInt()) building = share
                    }
                    pictures to builder.pack(id, "Hike", pictures, setup, marks = Marks.find(route, near.pois, look.wish)).also(FacePacker::check)
                }
                Log.i("BandNav", "built ${done.size} bytes in ${(System.nanoTime() - began) / 1_000_000} ms")
                drawn = pictures
                face = done
                parts = (done.size - pictures.tileBytes) to (pictures.tileBytes / maxOf(1, pictures.tiles))
                waiting?.complete(pictures)
            } catch (e: FaceException) {
                buildProblem = FaceRules.DAMAGED
            } catch (e: IllegalArgumentException) {
                buildProblem = "This watchface could not be built."
            } catch (e: OutOfMemoryError) {
                buildProblem = "This route is too long for the memory of this phone."
            }
            if (buildProblem != null) waiting?.completeExceptionally(IOException(buildProblem))
        }
    }

    /** There will be no file now. */
    private fun give(text: String) { buildProblem = text; waiting?.completeExceptionally(IOException(text)) }

    /** Waits for the pictures, packs them, keeps the file with the route and gives back both. The weather is for a file that leaves the phone now. */
    suspend fun finish(weather: Boolean = true): Finished {
        buildProblem?.let { throw IOException(it) }
        making = Making.MAP
        val pictures = drawn ?: CompletableDeferred<Drawn>().also { waiting = it }.await()
        val used = look
        if (pictures.device != used.device || changing) throw IOException("The device was changed. Try again.")
        val id = used.device.id(number)
        val route = band!!.route
        val picture = painter!!.pictures.overview
        val title = title
        making = if (used.weather && weather) Making.FORECAST else Making.FILE
        val forecast = if (used.weather && weather) weatherPlace(gpx!!).let { (lat, lon) -> app.fetchForecast(lat, lon) } else null
        making = Making.FILE
        val around = near!!
        val colours = scheme
        val (bytes, stored) = withContext(Dispatchers.Default) {
            val builder = FaceBuilder(app.faceFiles.all, AndroidRasteriser, AndroidPen)
            val marks = Marks.find(route, around.pois, used.wish)
            fun pack(with: Forecast?) = builder.pack(id, "Hike", pictures, used.setup, with, marks = marks)
            var bytes = pack(forecast)
            var stored = forecast != null
            // The weather must not make a file too large.
            if (stored && bytes.size > FaceSize.MAX) { bytes = pack(null); stored = false }
            FaceRules.problem(bytes, used.device)?.let { throw IOException(it) }
            bytes to stored
        }
        val saved = withContext(Dispatchers.IO) {
            val png = ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            val poster = AndroidRasteriser.bitmap(MapDrawing.poster(route, around, colours, used.layers, POSTER_W, POSTER_H, 3f), 0, 0, POSTER_W, POSTER_H)
            val wide = ByteArrayOutputStream().also { poster.compress(Bitmap.CompressFormat.PNG, 100, it); poster.recycle() }.toByteArray()
            val called = if (hasMap) weatherPlace(gpx!!).let { (lat, lon) -> placeName(around, lat, lon).orEmpty() } else null
            app.routes.save(route, file, number, title, used, FacePacker.rename(bytes, title), png, kmh, stored, wide, called)
        }
        known = saved
        return Finished(saved, used.weather && weather && !stored)
    }

    private companion object {
        /** Long work on one thread, so that the pictures on the screen come first. */
        val slow = Dispatchers.Default.limitedParallelism(1)
        /** For the estimate before anything is built: the overview, the route data and the preview; a tile of an average map. */
        const val OTHER_BYTES = 60_000L
        const val TILE_BYTES = 1_500L
        const val POSTER_W = 1040
        const val POSTER_H = 700
    }
}
