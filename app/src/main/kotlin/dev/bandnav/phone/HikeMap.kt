package dev.bandnav.phone

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.bandnav.core.Drawing
import dev.bandnav.core.GpxException
import dev.bandnav.core.GpxReader
import dev.bandnav.core.MapDrawing
import dev.bandnav.core.Near
import dev.bandnav.core.RouteBuilder
import dev.bandnav.core.RouteModel
import dev.bandnav.core.Schemes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln

/** The map of one route for the screen of the phone, drawn in squares when they are seen. Everything comes from the regions on the phone: a hike needs no network. */
class HikeMap(private val app: BandNavApp, val number: Int, private val density: Float, private val scope: CoroutineScope) {
    class Ready(val route: RouteModel, val near: Near, val area: MapDrawing.Area, val band: BandRoute)

    var ready by mutableStateOf<Ready?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    /** Goes up with each new square, so that the screen is drawn again. */
    var fresh by mutableIntStateOf(0); private set

    /** One look of the map with its drawings, so that work on an old look never ends up in a new one. */
    private class Style(val look: Look) { val scheme = Schemes.all.find { it.id == look.scheme } ?: Schemes.dark; val drawings = arrayOfNulls<Drawing>(SCALES.size) }

    /** The look of the watchface. */
    val own = app.routes.find(number)?.look ?: Look()
    private var style by mutableStateOf(Style(app.settings.mapLook ?: own))
    val look get() = style.look
    val scheme get() = style.scheme

    private val squares = object : LruCache<Long, Bitmap>(KEPT) {}
    private val asked = HashSet<Long>()
    private var wanted = emptySet<Long>()
    private val painter = Dispatchers.Default.limitedParallelism(3)

    init {
        scope.launch {
            try {
                ready = withContext(Dispatchers.Default) {
                    val gpx = app.routes.gpx(number).inputStream().use(GpxReader::read)
                    val near = app.regions.near(gpx.points, app.regions.installed.value.map { it.id })
                    val route = RouteBuilder.build(gpx, near)
                    Ready(route, near, MapDrawing.area(route), BandRoute(route, app.settings.kmh))
                }
            } catch (e: GpxException) {
                problem = e.message
            } catch (e: IOException) {
                problem = "The map could not be read from the phone."
            }
        }
    }

    /** Another look for this and all later hikes, only on the phone. Null: the look of each route. */
    fun choose(next: Look?) {
        app.settings.mapLook = next
        style = Style(next ?: own)
        squares.evictAll()
        asked.clear()
        fresh++
    }

    /** Metres in a pixel of the squares of this level. */
    fun mpp(level: Int) = SCALES[level] / density

    /** The level that is closest to a scale in metres for each dp. */
    fun level(scale: Double) = SCALES.indices.minBy { abs(ln(SCALES[it] / scale)) }

    /** The squares on the screen now; the others need not be drawn any more. */
    fun want(keys: Set<Long>) {
        wanted = keys
        val now = style
        for (key in keys) if (squares[key] == null && asked.add(key)) scope.launch {
            val made = withContext(painter) { if (key in wanted && now === style) draw(key, now) else null }
            if (now !== style) return@launch
            asked -= key
            if (made != null) { squares.put(key, made); fresh++ } else if (key in wanted) fresh++
        }
    }

    fun square(key: Long): Bitmap? = squares[key]

    private fun draw(key: Long, style: Style): Bitmap? {
        val now = ready ?: return null
        val level = (key shr 40).toInt()
        val drawing = synchronized(style) { style.drawings[level] ?: run {
            val far = SCALES[level] > FAR
            MapDrawing.phone(now.route, now.near, style.scheme, style.look.layers, mpp(level), density * if (far) 1f else if (SCALES[level] > 2) 0.55f else 0.75f, far).also { style.drawings[level] = it }
        } }
        return AndroidRasteriser.bitmap(drawing, (key shr 20 and MASK).toInt() * SIZE, (key and MASK).toInt() * SIZE, SIZE, SIZE)
    }

    companion object {
        const val SIZE = 512
        private const val KEPT = 64
        private const val MASK = (1L shl 20) - 1
        private const val FAR = 5.0
        /** Metres in a dp. */
        val SCALES = listOf(0.75, 1.5, 3.0, 6.0, 12.0, 24.0, 48.0)

        fun key(level: Int, col: Int, row: Int) = level.toLong() shl 40 or (col.toLong() shl 20) or row.toLong()

        /** How many squares cover so many metres. */
        fun count(metres: Double, mpp: Double) = ceil(metres / mpp / SIZE).toInt()
    }
}
