package dev.bandnav.phone

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.withRotation
import dev.bandnav.core.Device
import dev.bandnav.core.Forecast
import dev.bandnav.core.Gps
import dev.bandnav.core.Layout
import dev.bandnav.core.MapChoice
import dev.bandnav.core.Mark
import dev.bandnav.core.Pos
import dev.bandnav.core.Overview
import dev.bandnav.core.TileGrid
import dev.bandnav.core.Trail
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot

/** The screens of the watchface. The map is always there, the others can be left out. */
enum class Page(val title: String) { MAP("Map"), OVERVIEW("Overview"), TURN("Next turn"), CLIMB("Climb"), AHEAD("Ahead"), TRIP("Trip"), SETTINGS("Settings") }

/** The screens this device can have. The climb is a page of its own only where the map has no room for it. */
val Device.pages: List<Page> get() = when (layout) {
    Layout.LARGE -> Page.entries - Page.CLIMB
    Layout.NARROW -> Page.entries - Page.OVERVIEW - Page.SETTINGS
    Layout.WIDE -> Page.entries - Page.CLIMB
}

fun Look.pages(): List<Page> = device.pages.filter {
    when (it) { Page.MAP, Page.CLIMB -> true; Page.OVERVIEW -> overview; Page.TURN -> turn; Page.AHEAD -> ahead; Page.TRIP -> trip; Page.SETTINGS -> settings }
}

/** A tile of the map and the place of its left top corner on the screen, before the turn of its picture. */
class Placed(val id: Int, val x: Int, val y: Int)

/** Draws the screens of the watchface in the pixels of the device. Places and sizes are those of hike.lua; CompactPainter has those of compact.lua. */
open class BandPainter(private val files: FaceFiles, val pictures: LookPictures, val band: BandRoute) {
    val device = pictures.route.device
    val W = device.w
    val H = device.h
    private val MX = W / 2
    protected val route = pictures.route
    protected val theme = pictures.scheme.theme
    private val base = pictures.scheme.base
    protected val total = route.metres
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
    protected val picture = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    protected val follow = pictures.look.map != MapChoice.NORTH
    private val maps = route.maps(pictures.look.map)
    protected val start = LocalDate.now().atTime(LocalTime.of(9, 0)).atZone(ZoneId.systemDefault()).toEpochSecond()
    var forecast: Forecast = BandText.example(start)

    /** The side of the world that is up, in degrees. */
    fun up(along: Double): Int = if (!follow) 0 else route.plan.lastOrNull { along + 5 >= it.from }?.up ?: 0

    /** Where you are on the screen: lower on the map that follows the route, unless a panel covers that part. */
    open fun markerY(panel: Boolean = false) = if (follow && !(panel && flat != null)) device.low else device.mid

    /** The tiles seen at a place of the route, as draw_map of hike.lua finds them. */
    fun placed(along: Double, panel: Boolean = false, margin: Int = 0): List<Placed> {
        val p = route.path.at(along)
        val g = route.tiles
        val up = up(along)
        val size = TileGrid.TILE
        val x = (p.x - g.left) / g.mpp
        val y = (g.top - p.y) / g.mpp
        val px = when (up) { 90 -> y; 180 -> g.cols * size - x; 270 -> g.rows * size - y; else -> x }
        val py = when (up) { 90 -> g.cols * size - x; 180 -> g.rows * size - y; 270 -> x; else -> y }
        val cols = if (up % 180 == 0) g.cols else g.rows
        val rows = if (up % 180 == 0) g.rows else g.cols
        val left = floor(px - MX + 0.5).toInt()
        val top = floor(py - markerY(panel) + 0.5).toInt()
        val have = (if (up == 0) maps.tiles else maps.turned[up].orEmpty()).toHashSet()
        return buildList {
            for (r in maxOf(0, (top - margin).floorDiv(size))..minOf(rows - 1, (top + H - 1 + margin).floorDiv(size)))
                for (c in maxOf(0, (left - margin).floorDiv(size))..minOf(cols - 1, (left + W - 1 + margin).floorDiv(size))) {
                    val row = when (up) { 90 -> c; 180 -> g.rows - 1 - r; 270 -> g.rows - 1 - c; else -> r }
                    val col = when (up) { 90 -> g.cols - 1 - r; 180 -> g.cols - 1 - c; 270 -> r; else -> c }
                    val id = row * g.cols + col
                    if (id in have) add(Placed(id, c * size - left, r * size - top))
                }
        }
    }

    protected var byPhone = false
    private var stored = pictures.look.weather
    protected fun shows(look: Look) { byPhone = look.source == Gps.PHONE; stored = look.weather }

    open fun draw(c: Canvas, page: Page, along: Double, look: Look, panel: Boolean = false, tile: (Int) -> Bitmap?) = when (page.also { shows(look) }) {
        Page.MAP -> map(c, along, panel, tile)
        Page.OVERVIEW -> overview(c, along)
        Page.TURN -> turn(c, along)
        Page.AHEAD -> ahead(c, along)
        Page.TRIP -> trip(c, along, look)
        Page.SETTINGS, Page.CLIMB -> settings(c, along, look)
    }

    /** The line that a tap on the bottom of the map opens on a route without a climb. */
    private val flat = when {
        route.heights.isNotEmpty() -> null
        route.flat == null -> "No heights in this route"
        route.flat == 0 -> "Flat route"
        else -> "Flat route, ${route.flat} m"
    }

    /** The weather on Ahead is left out: what the band will show is not known here. */
    open fun map(c: Canvas, along: Double, panel: Boolean = false, tile: (Int) -> Bitmap?) {
        box(c, 0, 0, W, H, theme.bg)
        val up = up(along)
        for (t in placed(along, panel)) tile(t.id)?.let {
            c.withRotation(-up.toFloat(), t.x + TileGrid.TILE / 2f, t.y + TileGrid.TILE / 2f) { drawBitmap(it, t.x.toFloat(), t.y.toFloat(), picture) }
        }
        marks(c, along, panel)
        icon(c, "m" + dir16(route.path.bearing(along - 8, along + 8) - up), MX - 24, markerY(panel) - 24)
        val m = band.manoeuvre(along)
        val far = BandRoute.metres(m.metres)
        val next = 76 + BandText.width(far, 24) + 12
        box(c, 14, 42, next - 14 + if (m.change != null) 58 else 2, 56, theme.bg, 24f)
        icon(c, "n${m.action}", 24, 45)
        text(c, far, 76, 56, 24, theme.text)
        val here = band.here(along)
        m.change?.let { sign(c, next, 52, 48, 36, if (it == Trail.NONE) here.trail else it); if (it == Trail.NONE) icon(c, "end", next, 52) }
        if (here.trail != Trail.NONE) sign(c, 250, 49, 58, 43, here.trail)
        icon(c, if (follow) "z$up" else "zn", 259, if (here.trail != Trail.NONE) 100 else 50)

        box(c, 0, 430, W, 50, theme.bg)
        // Before a turn the street is more important.
        val soon = if (here.turn != 14 && here.turnIn < 60 && band.street(along) != null) null else band.near(along)
        if (soon != null) near(c, soon, route.path.at(along), up) else next(c, along)
        if (panel && flat != null) {
            box(c, 0, 374, W, 56, theme.bg)
            text(c, flat, W / 2, 386, 24, theme.text, middle = true)
        }
        head(c, along)
    }

    /** A favourite or chosen place beside the route, with an arrow to it. */
    private fun near(c: Canvas, m: Mark, here: Pos, up: Int) {
        val far = hypot(m.place.x - here.x, m.place.y - here.y)
        val value = if (far < 15) "here" else "${floor(far / 10 + 0.5).toInt() * 10} m"
        val right = if (far < 15) 312 else 274
        icon(c, "p" + m.kind.letter, 24, 438)
        text(c, BandText.cut(m.name!!, 24, right - 62 - 10 - BandText.width(value, 24)), 62, 437, 24, theme.text)
        text(c, value, right, 437, 24, theme.text, right = true)
        if (far >= 15) icon(c, "j" + dir16(Math.toDegrees(atan2(m.place.x - here.x, m.place.y - here.y)) - up), 282, 438)
    }

    /** The street, the next place or the arrival. */
    private fun next(c: Canvas, along: Double) {
        val street = band.street(along)
        val place = if (street == null) band.place(along) else null
        val value = if (street != null) "" else place?.let { BandRoute.metres(it.at - along) } ?: clock(total.toDouble())
        val name = street?.first ?: place?.let { if (it.kind == BandRoute.Kind.TOP) "Top" else what(it) } ?: "Arrive"
        val x = if (place == null && street?.second == null) 24 else 62
        street?.second?.let { icon(c, "pn$it", 24, 438) }
        place?.let { icon(c, "p" + iconOf(it).drop(1), 24, 438) }
        text(c, BandText.cut(name, 24, 302 - x - BandText.width(value, 24)), x, 437, 24, if (place == null && street == null) theme.muted else theme.text)
        text(c, value, 312, 437, 24, theme.text, right = true)
    }

    protected fun iconOf(p: BandRoute.Next) = p.mark?.let { "e" + it.letter } ?: ICONS.getValue(p.kind)

    /** The places near the route, upright whatever side is up. One that would be cut or covered is left out, as in hike.lua. */
    private fun marks(c: Canvas, along: Double, panel: Boolean) {
        val here = route.path.at(along)
        val up = up(along)
        var room = 8
        for (m in band.marks) {
            val e = (m.at.x - here.x) / route.tiles.mpp
            val n = (m.at.y - here.y) / route.tiles.mpp
            val (dx, dy) = when (up) { 90 -> -n to -e; 180 -> -e to n; 270 -> n to e; else -> e to -n }
            val x = floor(MX + dx + 0.5).toInt()
            val y = floor(markerY(panel) + dy + 0.5).toInt()
            if (x < 24 || x > W - 24 || y < 120 || y > 406 || x > 225 && y < 166) continue
            icon(c, "b" + m.kind.letter, x - 25, y - 25)
            if (--room == 0) return
        }
    }

    open fun overview(c: Canvas, along: Double) {
        box(c, 0, 0, W, H, theme.bg)
        c.drawBitmap(pictures.overview, 0f, 44f, picture)
        val p = route.path.at(along)
        val x = (p.x - route.overview.left) / route.overview.mpp
        val y = 44 + (route.overview.top - p.y) / route.overview.mpp
        icon(c, "o" + dir16(route.path.bearing(along - 8, along + 8)), floor(x - 18 + 0.5).toInt(), floor(y - 18 + 0.5).toInt())
        text(c, "%s of %s km".format(kilometres(along.toInt()), kilometres(total)), Overview.W / 2, 418, 24, theme.text, middle = true)
        head(c, along)
    }

    /** A large arrow, then the new way and what follows it. */
    private fun turn(c: Canvas, along: Double) {
        box(c, 0, 0, W, H, theme.bg)
        val m = band.manoeuvre(along)
        icon(c, "h${m.action}", 28, 78)
        text(c, BandRoute.metres(m.metres), 166, 88, 46, theme.text)
        text(c, TURNS.getValue(m.action), 166, 148, 22, theme.muted)
        val a = band.after(along + m.metres, m.change)
        val marked = a != null && a.trail != Trail.NONE
        val name = if (a == null) "Arrive " + clock(total.toDouble()) else a.street ?: if (marked || m.change != null) trailName(a.trail) else null
        val soon = a != null && a.metres <= 300
        val top = if (name != null) 80 else 0
        if (name != null || soon) box(c, 18, 244, 300, top + if (soon) 62 else 0, theme.card, 22f)
        if (name != null) {
            val x = if (marked) 98 else 38
            if (marked) sign(c, 38, 267, 48, 36, a!!.trail)
            text(c, BandText.cut(name, 26, 298 - x), x, if (a != null) 254 else 267, 26, theme.text)
            if (a != null) text(c, "for " + BandRoute.metres(a.metres), x, 288, 20, theme.muted)
        }
        if (soon) {
            if (name != null) box(c, 38, 323, 260, 2, theme.soft)
            val y = 244 + top + 4
            text(c, "then", 38, y + 10, 22, theme.muted)
            icon(c, if (a!!.action == 14) "ef2" else "pn${a.action}", 94, y + 11)
            val next = a.nextStreet?.takeIf { it != a.street } ?: a.nextTrail?.let(::trailName) ?: TURNS.getValue(a.action)
            text(c, BandText.cut(next, 24, 166), 132, y + 9, 24, theme.text)
        }
        head(c, along)
    }

    protected fun trailName(t: Trail) = if (t == Trail.NONE) "No marks" else "${t.title} trail"

    fun ahead(c: Canvas, along: Double) {
        box(c, 0, 0, W, H, theme.bg)
        val list = band.ahead(along, 4)
        var from = along
        for ((i, p) in list.withIndex()) {
            box(c, 57, 351 - i * 89 - 20, 10, 89, theme.trails.getValue(band.trailAfter(from)))
            from = p.at
        }
        val times = list.map { start + band.seconds(0.0, along) + band.seconds(along, it.at) }
        val skies = BandText.changes(forecast, times)
        for ((i, p) in list.withIndex()) {
            val y = 351 - i * 89
            box(c, 38, y - 44, 48, 48, theme.soft, 24f)
            if (p.kind == BandRoute.Kind.COLOUR) box(c, 50, y - 32, 24, 24, theme.trails.getValue(p.trail!!), 12f)
            else icon(c, if (p.kind == BandRoute.Kind.TURN) "n${p.action}" else iconOf(p), 40, y - 42)
            text(c, BandRoute.metres(maxOf(0.0, p.at - along)), 102, y - 46, 32, theme.text)
            text(c, clock(p.at), 310, y - 46, 28, theme.text, right = true)
            var room = 208
            skies[i]?.let { s ->
                val temp = "${s.temp}°"
                val left = 310 - BandText.width(temp, 28) - 4 - 26
                text(c, temp, 310, y - 17, 28, theme.text, right = true)
                s.kind?.let { icon(c, "y" + sky(it, times[i]), left, y - 10) }
                room = left - 8 - 102
            }
            text(c, BandText.cut(what(p), 20, room), 102, y - 8, 20, theme.muted)
        }
        icon(c, "m0", 38, 396)
        val trail = band.here(along).trail
        text(c, if (trail == Trail.NONE) "No marks" else "${trail.title} trail", 102, 404, 24, theme.trails.getValue(trail))
        band.heights(along)?.let { text(c, "${it.now} m", 310, 404, 24, theme.muted, right = true) }
        head(c, along)
    }

    private fun trip(c: Canvas, along: Double, look: Look) {
        box(c, 0, 0, W, H, theme.bg)
        val walked = band.seconds(0.0, along).toLong()
        val left = band.seconds(along, total.toDouble()).toLong()
        val now = start + walked
        val arrive = now + left
        val light = BandText.arrival(now, arrive, route.ground.lat0, route.ground.lon0)
        box(c, 18, 44, 300, 184, theme.card, 22f)
        text(c, "Arrive in " + BandText.span(left), 40, 52, 24, theme.text)
        text(c, clock(total.toDouble()), 40, 78, 52, theme.text)
        weather(now)?.let { s ->
            text(c, "${s.temp}°", 298, 92, 40, theme.text, right = true)
            s.kind?.let { icon(c, "x" + sky(it, now), 262, 60) }
        }
        val at = daylight(c, 40, 174, 256, 12, now, arrive, maxOf(light.end, arrive) + 1800)
        icon(c, "ef2", at(arrive) - 12, 142)
        text(c, rain(light, now, arrive) ?: light.words, 40, 192, 22, if (light.warning) theme.alert else theme.text)

        // While GPS sleeps with the screen, the distance walked is not known: its row is left out.
        val few = look.gps != Gps.ALWAYS
        val h = band.heights(along)
        val size = 30
        fun tile(col: Int, row: Int, name: String, value: String, what: String) {
            val x = if (col == 1) 40 else 182
            val y = 240 + (row - if (few) 2 else 1) * 66
            icon(c, name, x, y + 9)
            val number = value.substringBefore(' ')
            text(c, number, x + 30, y, size, theme.text)
            if (' ' in value) text(c, value.substringAfter(' '), x + 30 + BandText.width(number, size) + 5, y + 12, 19, theme.unit)
            text(c, what, x + 30, y + 38, 18, theme.muted)
        }
        if (!few) {
            tile(1, 1, "iw", BandRoute.metres(along), if (walked >= 60) "in " + BandText.span(walked) else "walked")
            tile(2, 1, "iv", if (walked >= 60 && along >= 50) "${BandRoute.oneDigit(along / walked * 3.6)} km/h" else "--", "average")
        }
        if (h != null) {
            tile(1, 2, "eu", "${h.up} m", "climb left")
            tile(2, 2, "ed", "${down(along)} m", "descent left")
            tile(1, 3, "im", "${h.now} m", "height")
            tile(2, 3, "ib", "63 %", "battery")
        } else {
            tile(1, 2, "ib", "63 %", "battery")
            val flat = route.flat
            if (flat != null) tile(2, 2, "im", "Flat", if (flat > 0) "within $flat m" else "all the way")
            else text(c, "No heights in this route", 40, 381, 20, theme.muted)
        }
        head(c, along)
    }

    protected fun weather(now: Long) = if (stored) BandText.at(forecast, now) else null
    /** A clear sky has a moon at night. */
    protected fun sky(kind: Char, time: Long) = if (kind == 'c' && BandText.night(time, route.ground.lat0, route.ground.lon0)) 'm' else kind
    private fun wet(now: Long, arrive: Long) = if (stored) BandText.wet(forecast, now, arrive) else emptyList()
    /** Rain is told only while the light is no problem. */
    protected fun rain(light: BandText.Arrival, now: Long, arrive: Long) = if (light.warning) null else BandText.words(wet(now, arrive), now, arrive)

    /** The line of the day: daylight on dark, the part behind you, rain on the lower half, and where you are now. Gives the place of a time. */
    protected fun daylight(c: Canvas, x: Int, y: Int, w: Int, h: Int, now: Long, arrive: Long, end: Long): (Long) -> Int {
        fun at(t: Long) = floor(((t - start).toDouble() / maxOf(1, end - start)).coerceIn(0.0, 1.0) * w).toInt()
        fun part(from: Long, to: Long, top: Int, tall: Int, colour: Int, radius: Float) = minOf(at(from), w - 6).let { box(c, x + it, top, maxOf(6, at(to) - it), tall, colour, radius) }
        box(c, x, y, w, h, theme.gentle, 5f)
        for ((from, to) in BandText.light(start, end, route.ground.lat0, route.ground.lon0).take(2)) part(from, to, y, h, theme.day, 5f)
        if (at(now) >= 6) box(c, x, y, at(now), h, theme.muted, 5f)
        for (s in wet(now, arrive).take(3)) part(s.from, s.to, y + h / 2, h / 2, theme.trails.getValue(Trail.BLUE), 3f)
        box(c, x + minOf(w - 6, at(now)), y - 4, 6, h + 8, theme.text, 3f)
        return { x + at(it) }
    }

    protected fun down(along: Double): Int {
        val h = route.heights
        val i = h.indexOfFirst { it.at >= along }.let { if (it < 0) h.lastIndex else maxOf(1, it) }
        val a = h[i - 1]
        val b = h[i]
        val k = if (b.at > a.at) ((along - a.at) / (b.at - a.at)).coerceIn(0.0, 1.0) else 1.0
        return floor(h.last().down - (a.down + (b.down - a.down) * k) + 0.5).toInt()
    }

    private fun settings(c: Canvas, along: Double, look: Look) {
        box(c, 0, 0, W, H, theme.bg)
        for ((i, b) in buttons(look, "Screen on only").withIndex()) {
            val y = 48 + i * 125
            box(c, 18, y, 300, 115, if (b.on) theme.card else theme.pale, 26f)
            icon(c, b.icon, 38, y + 35)
            text(c, b.title, 100, y + 21, 21, if (b.on) theme.muted else theme.faint)
            text(c, b.value, 100, y + 51, 28, if (b.on) theme.text else theme.faint)
        }
        text(c, "Tap here for the map", W / 2, 422, 20, theme.muted, middle = true)
        head(c, along)
    }

    protected class Button(val icon: String, val title: String, val value: String, val on: Boolean = true)

    /** Always three. One without a choice is pale: the map with only one map, GPS where only the phone has one. */
    protected fun buttons(look: Look, screen: String): List<Button> {
        val both = look.map == MapChoice.BOTH
        val phone = look.source == Gps.PHONE
        return listOf(
            Button((if (both) "s" else "d") + if (follow) "a" else "n", "Map", if (follow) "Follows route" else "North up", both),
            Button((if (device.gps) "s" else "d") + if (phone) "p" else "g", "GPS", when (look.source) { Gps.ALWAYS -> "Always on"; Gps.SCREEN -> screen; Gps.PHONE -> "From phone" }, device.gps),
            Button(if (look.vibrates) "sv" else "so", "Vibration", if (look.vibrates) "On" else "Off"),
        )
    }

    /** What TalkBack reads for the band. */
    fun describe(along: Double): String {
        val here = band.here(along)
        val next = band.ahead(along, 4).firstOrNull()?.let { "Next in ${BandRoute.metres(it.at - along)}: ${what(it)}." }.orEmpty()
        return "Preview of the band, ${kilometres(along.toInt())} of ${kilometres(total)} km. ${if (here.trail == Trail.NONE) "No marks" else "${here.trail.title} trail"}. $next"
    }

    protected open fun head(c: Canvas, along: Double) {
        box(c, 0, 0, W, 40, theme.bg)
        val left = BandRoute.metres(total - along)
        val flag = 308 - BandText.width(left, 24) - 24
        icon(c, if (byPhone) "cg" else "ig", 28, 9)
        text(c, clock(along), 55, 6, 24, theme.text)
        text(c, "63 %", (121 + flag) / 2, 8, 20, theme.muted, middle = true)
        icon(c, "if", flag, 10)
        text(c, left, 308, 6, 24, theme.text, right = true)
    }

    /** The painted sign: white, the colour, white. Black gets a thin white line at the sides and a taller stripe. */
    protected fun sign(c: Canvas, x: Int, y: Int, w: Int, h: Int, trail: Trail) {
        box(c, x, y, w, h, BLACK, 4f)
        box(c, x + 2, y + 2, w - 4, h - 4, WHITE, 2f)
        val black = trail == Trail.BLACK
        val side = if (black) 2 else 0
        val tall = (h - 4) / 3 + if (black) 4 else 0
        box(c, x + 2 + side, y + 2 + (h - 4 - tall) / 2, w - 4 - 2 * side, tall, paint(trail))
    }

    protected fun what(p: BandRoute.Next) = when (p.kind) {
        BandRoute.Kind.COLOUR -> if (p.trail == Trail.NONE) "No marks" else "${p.trail!!.title} trail"
        BandRoute.Kind.TOP -> "Top ${floor(p.height + 0.5).toInt()} m"
        BandRoute.Kind.SADDLE -> p.name ?: "Pass"
        else -> p.name ?: p.kind.name.lowercase().replaceFirstChar { it.uppercase() }
    }

    /** The hike of the preview starts at nine. */
    protected fun clock(at: Double) = ((9 * 3600 + band.seconds(0.0, at)) / 60).let { "%02d:%02d".format(it / 60 % 24, it % 60) }

    protected fun dir16(a: Double) = floor(a / 22.5 + 0.5).toInt().mod(16)
    protected fun icon(c: Canvas, name: String, x: Int, y: Int) = c.drawBitmap(files.icon(base, name, device), x.toFloat(), y.toFloat(), picture)

    protected fun box(c: Canvas, x: Int, y: Int, w: Int, h: Int, colour: Int, radius: Float = 0f) {
        fill.color = colour
        c.drawRoundRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), radius, radius, fill)
    }

    protected fun text(c: Canvas, s: String, x: Int, y: Int, size: Int, colour: Int, right: Boolean = false, middle: Boolean = false) {
        label.textSize = size.toFloat()
        label.color = colour
        label.textAlign = if (right) Paint.Align.RIGHT else if (middle) Paint.Align.CENTER else Paint.Align.LEFT
        c.drawText(s.split('°').joinToString("°", transform = device::shown), x.toFloat(), y + size * 0.93f, label)
    }

    companion object {
        fun of(files: FaceFiles, pictures: LookPictures, band: BandRoute) = if (pictures.route.device.layout == Layout.LARGE) BandPainter(files, pictures, band) else CompactPainter(files, pictures, band)

        private const val BLACK = 0xFF000000.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        val TURNS = mapOf(1 to "Straight on", 2 to "Turn left", 3 to "Turn right", 4 to "Slightly left", 5 to "Slightly right", 8 to "Turn back", 9 to "Turn back", 14 to "Finish")
        private val ICONS = mapOf(
            BandRoute.Kind.TOP to "es", BandRoute.Kind.PEAK to "es", BandRoute.Kind.SADDLE to "es", BandRoute.Kind.HUT to "eh", BandRoute.Kind.VIEWPOINT to "ev",
            BandRoute.Kind.WATERFALL to "ew", BandRoute.Kind.SPRING to "ew", BandRoute.Kind.SHELTER to "et", BandRoute.Kind.FINISH to "ef",
        )

        /** The paint on trees and rocks. */
        fun paint(trail: Trail): Int = when (trail) {
            Trail.RED -> 0xFFE3000F
            Trail.BLUE -> 0xFF0064D2
            Trail.GREEN -> 0xFF009640
            Trail.YELLOW -> 0xFFFFD500
            Trail.BLACK -> 0xFF000000
            Trail.NONE -> 0xFFFFFFFF
        }.toInt()
    }
}
