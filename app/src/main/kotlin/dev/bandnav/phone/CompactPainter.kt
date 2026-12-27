package dev.bandnav.phone

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.withRotation
import dev.bandnav.core.Layout
import dev.bandnav.core.Mark
import dev.bandnav.core.TileGrid
import dev.bandnav.core.Trail
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot

/** Draws the screens of a narrow band or a watch. Places and sizes are those of compact.lua. */
class CompactPainter(files: FaceFiles, pictures: LookPictures, band: BandRoute) : BandPainter(files, pictures, band) {
    private val narrow = device.layout == Layout.NARROW
    private val M = W / 2
    private val top = if (narrow) 66 else 54
    private val barY = H - if (narrow) 88 else 58
    private val hills = route.heights.size >= 2

    override fun markerY(panel: Boolean) = if (follow && !(panel && !narrow)) device.low else device.mid

    override fun draw(c: Canvas, page: Page, along: Double, look: Look, panel: Boolean, tile: (Int) -> Bitmap?) {
        if (page == Page.MAP) return map(c, along, panel, tile)
        box(c, 0, 0, W, H, theme.bg)
        when (page) {
            Page.OVERVIEW -> overview(c, along)
            Page.TURN -> if (narrow) turnNarrow(c, along) else turnWide(c, along)
            Page.CLIMB -> climb(c, along)
            Page.AHEAD -> points(c, along)
            else -> trip(c, along)
        }
        head(c, along)
    }

    override fun head(c: Canvas, along: Double) {
        box(c, 0, 0, W, top, theme.bg)
        val x = if (narrow) M - 50 else M - 95
        val y = if (narrow) 29 else 17
        icon(c, "cg", x, y + 3)
        text(c, clock(along), x + 30, y, 24, theme.text)
        if (!narrow) { icon(c, "if", M + 25, y + 4); text(c, BandRoute.metres(total - along), M + 49, y, 24, theme.text) }
    }

    override fun map(c: Canvas, along: Double, panel: Boolean, tile: (Int) -> Bitmap?) {
        box(c, 0, 0, W, H, theme.bg)
        val up = up(along)
        for (t in placed(along, panel)) tile(t.id)?.let {
            c.withRotation(-up.toFloat(), t.x + TileGrid.TILE / 2f, t.y + TileGrid.TILE / 2f) { drawBitmap(it, t.x.toFloat(), t.y.toFloat(), picture) }
        }
        val tx = if (narrow) M - 86 else 24
        val ty = if (narrow) 72 else 60
        marks(c, along, panel, up, ty)
        icon(c, "m" + dir16(route.path.bearing(along - 8, along + 8) - up), M - 24, markerY(panel) - 24)
        val m = band.manoeuvre(along)
        val here = band.here(along).trail
        val change = m.change
        box(c, tx, ty, if (narrow) 172 else if (change != null) 200 else 142, if (narrow) 46 else 52, theme.bg, 22f)
        icon(c, "n${m.action}", tx + if (narrow) 0 else 6, ty + if (narrow) 1 else 4)
        text(c, BandRoute.metres(m.metres), tx + if (narrow) 44 else 54, ty + if (narrow) 8 else 11, 24, theme.text)
        val nx = tx + if (narrow) 124 else 142
        val ny = ty + if (narrow) 5 else 8
        if (change != null) { sign(c, nx, ny, 48, 36, if (change == Trail.NONE) here else change); if (change == Trail.NONE) icon(c, "end", nx, ny) }
        else if (narrow && here != Trail.NONE) sign(c, nx, ny, 48, 36, here)
        if (!narrow) {
            if (here != Trail.NONE) sign(c, W - 90, 62, 58, 43, here)
            if (follow) icon(c, "z$up", W - 80, 116)
        }
        bar(c, along, up)
        if (panel && !narrow) {
            box(c, 0, H - 172, W, 114, theme.bg)
            if (hills) {
                val l = band.leg(along)
                val y = H - 172
                icon(c, if (l.up) "eu" else "ed", 39, y + 11)
                text(c, "${rest(l, along)} m", 68, y + 7, 24, theme.text)
                text(c, BandRoute.metres(l.to - along), M + 14, y + 7, 24, theme.muted, middle = true)
                text(c, clock(l.to.toDouble()), W - 38, y + 7, 24, theme.muted, right = true)
                graph(c, l, along, 36, y + 112, 62, 36, (W - 72) / 36)
            } else text(c, route.flat?.let { if (it > 0) "Flat route, $it m" else "Flat route" } ?: "No heights in this route", M, H - 132, 24, theme.text, middle = true)
        }
        head(c, along)
    }

    private fun bar(c: Canvas, along: Double, up: Int) {
        box(c, 0, barY, W, H - barY, theme.bg)
        val now = band.here(along)
        val at = route.path.at(along)
        val street = band.street(along)
        val soon = if (now.turn != 14 && now.turnIn < 60 && street != null) null else band.near(along)
        if (soon != null) {
            val far = hypot(soon.place.x - at.x, soon.place.y - at.y)
            if (far < 15) return row(c, "p" + soon.kind.letter, soon.name!!, "here")
            return row(c, "p" + soon.kind.letter, soon.name!!, "${floor(far / 10 + 0.5).toInt() * 10} m", way = dir16(Math.toDegrees(atan2(soon.place.x - at.x, soon.place.y - at.y)) - up))
        }
        if (street != null) return row(c, street.second?.let { "pn$it" }, street.first, "")
        val place = band.place(along) ?: return row(c, null, "Arrive", clock(total.toDouble()), quiet = true)
        row(c, "p" + iconOf(place).drop(1), if (place.kind == BandRoute.Kind.TOP) "Top" else what(place), BandRoute.metres(place.at - along))
    }

    private fun row(c: Canvas, icon: String?, name: String, value: String, quiet: Boolean = false, way: Int? = null) {
        val colour = if (quiet) theme.muted else theme.text
        if (narrow) {
            text(c, BandText.cut(name, 22, W - 28), M, barY + 8, 22, colour, middle = true)
            return text(c, value, M, barY + 38, 20, theme.muted, middle = true)
        }
        val x = if (icon != null) 100 else 66
        val right = W - if (way != null) 102 else 66
        if (icon != null) icon(c, icon, 63, barY + 9)
        text(c, BandText.cut(name, 24, right - x - 10 - BandText.width(value, 24)), x, barY + 10, 24, colour)
        text(c, value, right, barY + 10, 24, theme.text, right = true)
        if (way != null) icon(c, "j$way", W - 94, barY + 9)
    }

    private fun marks(c: Canvas, along: Double, panel: Boolean, up: Int, ty: Int) {
        val here = route.path.at(along)
        var room = 6
        for (m: Mark in band.marks) {
            val e = (m.at.x - here.x) / route.tiles.mpp
            val n = (m.at.y - here.y) / route.tiles.mpp
            val (dx, dy) = when (up) { 90 -> -n to -e; 180 -> -e to n; 270 -> n to e; else -> e to -n }
            val x = floor(M + dx + 0.5).toInt()
            val y = floor(markerY(panel) + dy + 0.5).toInt()
            if (x < 24 || x > W - 24 || y < ty + 76 || y > barY - 24 || !narrow && follow && x > W - 106 && y < 180) continue
            icon(c, "b" + m.kind.letter, x - 25, y - 25)
            if (--room == 0) return
        }
    }

    override fun overview(c: Canvas, along: Double) {
        val o = device.over
        c.drawBitmap(pictures.overview, o.x.toFloat(), o.y.toFloat(), picture)
        val p = route.path.at(along)
        val v = route.overview
        icon(c, "o" + dir16(route.path.bearing(along - 8, along + 8)), floor(o.x + (p.x - v.left) / v.mpp - 18).toInt(), floor(o.y + (v.top - p.y) / v.mpp - 18).toInt())
        text(c, "${kilometres(along.toInt())} of ${kilometres(total)} km", M, H - 50, 24, theme.text, middle = true)
    }

    private class Follows(val after: BandRoute.After?, val name: String?, val marked: Boolean) { val soon get() = after?.takeIf { it.metres <= 300 } }

    private fun follows(along: Double, m: BandRoute.Manoeuvre): Follows {
        val a = band.after(along + m.metres, m.change) ?: return Follows(null, "Arrive " + clock(total.toDouble()), false)
        val marked = a.trail != Trail.NONE
        return Follows(a, a.street ?: if (marked || m.change != null) trailName(a.trail) else null, marked)
    }

    private fun turnNarrow(c: Canvas, along: Double) {
        val s = (H - 490) / 2
        val m = band.manoeuvre(along)
        val f = follows(along, m)
        icon(c, "h${m.action}", M - 64, 80 + s)
        text(c, BandRoute.metres(m.metres), M, 212 + s, 50, theme.text, middle = true)
        val street = if (f.after == null) f.name else f.after.street
        text(c, street?.let { BandText.cut(it, 22, W - 16) } ?: TURNS.getValue(m.action), M, 272 + s, 22, if (street != null) theme.text else theme.muted, middle = true)
        val low = street == null && f.marked
        if (low) sign(c, M - 31, 306 + s, 62, 42, f.after!!.trail)
        if (f.after != null) text(c, "for " + BandRoute.metres(f.after.metres), M, (if (low) 358 else 304) + s, 22, theme.text, middle = true)
        if (!low) f.soon?.let {
            box(c, M - 74, 346 + s, 148, 50, theme.card, 18f)
            text(c, "then", M - 60, 359 + s, 20, theme.muted)
            icon(c, if (it.action == 14) "ef2" else "pn${it.action}", M - 16, 356 + s)
            text(c, BandRoute.metres(it.metres), M + 18, 359 + s, 20, theme.text)
        }
        text(c, BandRoute.metres(total - along) + " left", M, H - 58, 20, theme.muted, middle = true)
    }

    private fun turnWide(c: Canvas, along: Double) {
        val m = band.manoeuvre(along)
        val f = follows(along, m)
        val mid = floor(H * 0.38).toInt()
        val big = if (W < 400) 48 else 54
        icon(c, "h${m.action}", M - floor(W * 0.2).toInt() - 64, mid - 84)
        text(c, BandRoute.metres(m.metres), M + 8, mid - big, big, theme.text)
        text(c, TURNS.getValue(m.action), M + 8, mid + 11, 22, theme.muted)
        val y = floor(H * 0.6).toInt()
        val first = if (f.name != null) 64 else 0
        val soon = f.soon
        if (f.name == null && soon == null) return
        box(c, 30, y, W - 60, first + if (soon != null) 64 else 0, theme.card, 24f)
        if (f.name != null) {
            val far = f.after?.let { BandRoute.metres(it.metres) }.orEmpty()
            val x = if (f.marked) 64 else 6
            if (f.marked) sign(c, 48, y + 15, 48, 36, f.after!!.trail)
            text(c, BandText.cut(f.name, 26, W - 106 - x - BandText.width(far, 22)), 44 + x, y + 16, 26, theme.text)
            text(c, far, W - 50, y + 19, 22, theme.muted, right = true)
        }
        if (soon != null) {
            if (f.name != null) box(c, 50, y + 63, W - 100, 2, theme.soft)
            text(c, "then", 50, y + first + 18, 22, theme.muted)
            icon(c, if (soon.action == 14) "ef2" else "pn${soon.action}", 108, y + first + 17)
            text(c, BandText.cut(soon.nextStreet?.takeIf { it != soon.street } ?: soon.nextTrail?.let(::trailName) ?: TURNS.getValue(soon.action), 24, W - 200), 148, y + first + 16, 24, theme.text)
        }
    }

    private fun rest(l: BandRoute.Leg, along: Double) = band.heights(along)!!.now.let { maxOf(0, floor((if (l.up) l.h2 - it else it - l.h2) + 0.5).toInt()) }

    /** The bars of a climb: steeper parts are brighter, those behind you are dark. */
    private fun graph(c: Canvas, l: BandRoute.Leg, along: Double, x: Int, base: Int, tall: Int, n: Int, w: Int) {
        fun at(i: Int) = l.from + (l.to - l.from) * i.toDouble() / n
        fun high(m: Double) = band.heights(m)!!.now
        val low = minOf(l.h1, l.h2)
        for (i in 0 until n) {
            val a = at(i)
            val b = at(i + 1)
            val h = floor(10 + (high((a + b) / 2) - low) / maxOf(1.0, abs(l.h2 - l.h1)) * (tall - 10)).toInt().coerceIn(6, tall)
            val slope = abs(high(b) - high(a)) / maxOf(1.0, b - a)
            box(c, x + i * w, base - h, w - 1, h, if (b < along) theme.soft else if (slope > 0.25) theme.steep else if (slope > 0.12) theme.medium else theme.gentle)
        }
        box(c, x - 2 + floor(((along - l.from) / (l.to - l.from)).coerceIn(0.0, 1.0) * n * w).toInt(), base - tall - 8, 4, tall + 8, theme.alert, 2f)
    }

    private fun climb(c: Canvas, along: Double) {
        if (!hills) return text(c, "No climb", M, floor(H * 0.45).toInt(), 24, theme.muted, middle = true)
        val l = band.leg(along)
        val base = floor(H * 0.68).toInt()
        val n = (W - 32) / 5
        val words = "${rest(l, along)} m"
        val x = M - (BandText.width(words, 38) + 28) / 2
        icon(c, if (l.up) "eu" else "ed", x, 94)
        text(c, words, x + 28, 81, 38, theme.text)
        text(c, if (l.up) "to climb" else "to descend", M, 128, 20, theme.muted, middle = true)
        graph(c, l, along, (W - n * 5) / 2, base, floor(H * 0.27).toInt(), n, 5)
        text(c, (if (l.up) "top in " else "down in ") + BandRoute.metres(l.to - along), M, base + 16, 22, theme.text, middle = true)
        text(c, "at " + clock(l.to.toDouble()), M, base + 46, 22, theme.muted, middle = true)
    }

    private fun points(c: Canvas, along: Double) {
        val x = if (narrow) 40 else 66
        val bottom = H - if (narrow) 96 else 66
        val step = (bottom - top - 46) / 3
        val tx = x + 34
        val room = W - tx - if (narrow) 10 else 50
        val list = band.ahead(along, 3)
        var from = along
        for ((i, p) in list.withIndex()) {
            box(c, x - 5, bottom - (i + 1) * step, 10, step, theme.trails.getValue(band.trailAfter(from)))
            from = p.at
        }
        for ((i, p) in list.withIndex()) {
            val y = bottom - (i + 1) * step
            box(c, x - 24, y - 24, 48, 48, theme.soft, 24f)
            if (p.kind == BandRoute.Kind.COLOUR) box(c, x - 12, y - 12, 24, 24, theme.trails.getValue(p.trail!!), 12f)
            else icon(c, if (p.kind == BandRoute.Kind.TURN) "n${p.action}" else iconOf(p), x - 22, y - 22)
            text(c, BandRoute.metres(maxOf(0.0, p.at - along)), tx, y - 24, 27, theme.text)
            text(c, BandText.cut(what(p), 19, room), tx, y + 8, 19, theme.muted)
            if (narrow) text(c, clock(p.at), tx, y + 31, 19, theme.text) else text(c, clock(p.at), W - 40, y - 21, 24, theme.text, right = true)
        }
        icon(c, "m0", x - 24, bottom - 24)
        val trail = band.here(along).trail
        text(c, trailName(trail).let { if (narrow) it.removeSuffix(" trail") else it }, tx, bottom - 13, 21, theme.trails.getValue(trail))
    }

    private fun trip(c: Canvas, along: Double) {
        val x = if (narrow) 12 else 28
        val w = W - 2 * x
        val y = top + 8
        val walked = band.seconds(0.0, along).toLong()
        val left = band.seconds(along, total.toDouble()).toLong()
        val now = start + walked
        val arrive = now + left
        val sunset = BandText.sunset(now, route.ground.lat0, route.ground.lon0)
        val late = if (sunset != null && arrive > sunset) theme.alert else theme.text
        box(c, x, y, w, 128, theme.card, 24f)
        if (narrow) {
            text(c, "Arrive", M, y + 11, 20, theme.muted, middle = true)
            text(c, clock(total.toDouble()), M, y + 35, 46, late, middle = true)
        } else {
            text(c, "Arrive in " + BandText.span(left), x + 20, y + 11, 22, theme.muted)
            text(c, clock(total.toDouble()), x + 20, y + 37, 48, late)
            text(c, BandRoute.metres(total - along), W - 48, y + 56, 28, theme.text, right = true)
        }
        val bx = x + 18
        val bw = w - 36
        val by = y + 102
        val end = maxOf(arrive, sunset ?: arrive)
        fun at(t: Long) = floor(((t - start).toDouble() / maxOf(1, end - start)).coerceIn(0.0, 1.0) * bw).toInt()
        box(c, bx, by, bw, 8, theme.soft, 4f)
        box(c, bx, by, maxOf(8, at(sunset ?: end)), 8, theme.day, 4f)
        box(c, bx, by, maxOf(8, at(now)), 8, theme.muted, 4f)
        box(c, bx + minOf(bw - 6, at(now)), by - 5, 6, 18, theme.text, 3f)

        val under = y + 128
        var i = 0
        fun cell(icon: String, value: String, what: String) {
            val cx = if (narrow) 62 else 70 + i % 2 * (M - 14)
            val cy = if (narrow) under + 42 + floor(i * (H - 70 - under - 42) / 2.35).toInt() else under + (H - under - 170) / 2 + 48 + i / 2 * 84
            val size = if (narrow) 28 else 29
            icon(c, icon, cx - 31, cy - 20)
            val number = value.substringBefore(' ')
            text(c, number, cx, cy - size, size, theme.text)
            if (' ' in value) text(c, value.substringAfter(' '), cx + BandText.width(number, size) + 6, cy - 18, 19, theme.unit)
            text(c, what, cx, cy + 7, 19, theme.muted)
            i++
        }
        cell("iw", BandRoute.metres(along), "of " + BandRoute.metres(total.toDouble()))
        if (hills) cell("eu", "${band.heights(along)!!.up} m", "climb left")
        cell("ib", "63 %", "battery")
        if (!narrow || !hills) cell("iv", if (walked >= 60 && along >= 50) "${BandRoute.oneDigit(along / walked * 3.6)} km/h" else "--", "average")
    }
}
