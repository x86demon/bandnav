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
    /** On a large watch everything is larger, icons 1.15 times. */
    private val big = device.big
    /** The edges of what stands at the left and the right, and the middle of the row with the next turn. */
    private val L = pick(40, 48)
    private val R = pick(350, 382)
    private val ROW = pick(88, 92)
    private val TS = pick(24, 28)
    private val barY = H - if (narrow) 88 else pick(58, 64)
    private val hills = route.heights.size >= 2

    private fun pick(a: Int, b: Int) = if (big) b else a
    private fun k(n: Int) = if (big) floor(n * 1.15 + 0.5).toInt() else n
    /** Text of a wide screen, y as in words() of compact.lua. */
    private fun words(c: Canvas, s: String, x: Int, y: Int, size: Int, colour: Int, right: Boolean = false, middle: Boolean = false) = text(c, s, x, y + floor(size * 0.15 + 0.5).toInt(), size, colour, right, middle)
    /** Text whose digits have their middle on this line. */
    private fun level(c: Canvas, s: String, x: Int, line: Int, size: Int, colour: Int, right: Boolean = false, middle: Boolean = false) = words(c, s, x, floor(line - 0.724 * size + 0.5).toInt(), size, colour, right, middle)

    override fun markerY(panel: Boolean) = if (follow && !(panel && !narrow)) device.low else device.mid

    override fun draw(c: Canvas, page: Page, along: Double, look: Look, panel: Boolean, tile: (Int) -> Bitmap?) {
        shows(look)
        if (page == Page.MAP) return map(c, along, panel, tile)
        box(c, 0, 0, W, H, theme.bg)
        when (page) {
            Page.OVERVIEW -> overview(c, along)
            Page.TURN -> if (narrow) turnNarrow(c, along) else turnWide(c, along)
            Page.CLIMB -> climb(c, along)
            Page.AHEAD -> points(c, along)
            Page.SETTINGS -> settings(c, look)
            else -> trip(c, along)
        }
        head(c, along)
    }

    override fun head(c: Canvas, along: Double) {
        box(c, 0, 0, W, top, theme.bg)
        val hour = clock(along)
        val gps = if (byPhone) "cg" else "ig"
        if (narrow) { icon(c, gps, M - 50, 32); return text(c, hour, M - 20, 29, 24, theme.text) }
        val size = pick(28, 31)
        val left = BandRoute.metres(total - along)
        val from = L + k(22) + pick(5, 4)
        val flag = R - BandText.width(left, size) - pick(27, 28)
        icon(c, gps, L, 33 - k(22) / 2)
        level(c, hour, from, 33, size, theme.text)
        level(c, "63 %", (from + BandText.width("00:00", size) + flag) / 2, 33, pick(20, 22), theme.muted, middle = true)
        icon(c, "if", flag, 33 - k(20) / 2)
        level(c, left, R, 33, size, theme.text, right = true)
    }

    override fun map(c: Canvas, along: Double, panel: Boolean, tile: (Int) -> Bitmap?) {
        box(c, 0, 0, W, H, theme.bg)
        val up = up(along)
        for (t in placed(along, panel)) tile(t.id)?.let {
            c.withRotation(-up.toFloat(), t.x + TileGrid.TILE / 2f, t.y + TileGrid.TILE / 2f) { drawBitmap(it, t.x.toFloat(), t.y.toFloat(), picture) }
        }
        val ty = if (narrow) 72 else ROW - 28
        marks(c, along, panel, up, ty)
        icon(c, "m" + dir16(route.path.bearing(along - 8, along + 8) - up), M - 24, markerY(panel) - 24)
        val m = band.manoeuvre(along)
        val here = band.here(along).trail
        val change = m.change
        val far = BandRoute.metres(m.metres)
        fun next(x: Int, y: Int, w: Int, h: Int) { sign(c, x, y, w, h, if (change == Trail.NONE) here else change!!); if (change == Trail.NONE) icon(c, "end", x, y) }
        if (narrow) {
            val tx = M - 86
            box(c, tx, ty, 172, 46, theme.bg, 22f)
            icon(c, "n${m.action}", tx, ty + 1)
            text(c, far, tx + 44, ty + 8, 24, theme.text)
            if (change != null) next(tx + 124, ty + 5, 48, 36) else if (here != Trail.NONE) sign(c, tx + 124, ty + 5, 48, 36, here)
        } else {
            val x = L + 4 + k(44)
            val nx = x + BandText.width(far, TS) + 12
            box(c, L - 14, ty, nx - L + 14 + if (change != null) k(48) + 10 else 2, 56, theme.bg, 24f)
            icon(c, "n${m.action}", L - 4, ROW - floor(24.5 * (if (big) 1.15 else 1.0) + 0.5).toInt())
            level(c, far, x, ROW, TS, theme.text)
            if (change != null) next(nx, ROW - k(36) / 2, k(48), k(36))
            if (here != Trail.NONE) sign(c, R - k(58), ROW - k(43) / 2, k(58), k(43), here)
            icon(c, if (follow) "z$up" else "zn", R - k(58) / 2 - k(40) / 2, if (here != Trail.NONE) ROW + k(43) / 2 + 8 else ROW - k(40) / 2)
        }
        bar(c, along, up)
        if (panel && !narrow) {
            val y = barY - 114
            box(c, 0, y, W, 114, theme.bg)
            if (hills) {
                val l = band.leg(along)
                icon(c, if (l.up) "eu" else "ed", L - 1, y + 11)
                text(c, "${rest(l, along)} m", L + k(26), y + 7, TS, theme.text)
                text(c, BandRoute.metres(l.to - along), M + 19, y + 7, TS, theme.muted, middle = true)
                text(c, clock(l.to.toDouble()), R, y + 7, TS, theme.muted, right = true)
                graph(c, l, along, 36, y + 112, pick(62, 58), 36, (W - 72) / 36)
            } else text(c, route.flat?.let { if (it > 0) "Flat route, $it m" else "Flat route" } ?: "No heights in this route", M, y + 40, 24, theme.text, middle = true)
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
        val x = L + if (icon != null) k(30) + 8 else 0
        val right = R - if (way != null) k(30) + 6 else 0
        val mid = barY + pick(26, 29)
        if (icon != null) icon(c, icon, L - 1, mid - k(30) / 2)
        level(c, BandText.cut(name, TS, right - x - 10 - BandText.width(value, TS)), x, mid, TS, colour)
        level(c, value, right, mid, TS, theme.text, right = true)
        if (way != null) icon(c, "j$way", R - k(30), mid - k(30) / 2)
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
            if (x < 24 || x > W - 24 || y < ty + 76 || y > barY - 24 || !narrow && x > R - k(58) - 24 && y < ROW + 100) continue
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
        text(c, "${kilometres(along.toInt())} of ${kilometres(total)} km", M, pick(400, 460), TS, theme.text, middle = true)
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
        icon(c, "h${m.action}", 53, pick(94, 104))
        words(c, BandRoute.metres(m.metres), pick(203, 216), pick(110, 118), pick(48, 58), theme.text)
        words(c, TURNS.getValue(m.action), pick(203, 218), pick(169, 188), pick(22, 26), theme.muted)
        // The same card as on the Pro bands.
        val x = pick(20, 24)
        val y = pick(258, 288)
        val wide = W - 2 * x
        val first = if (f.name != null) pick(80, 92) else 0
        val soon = f.soon
        if (f.name == null && soon == null) return
        box(c, x, y, wide, first + if (soon != null) pick(62, 72) else 0, theme.card, pick(24, 26).toFloat())
        val left = x + 14
        if (f.name != null) {
            val size = pick(26, 31)
            val at = if (f.marked) pick(70, 78) else 6
            if (f.marked) sign(c, left + pick(6, 8), y + 6 + pick(17, 20), k(48), k(36), f.after!!.trail)
            words(c, BandText.cut(f.name, size, wide - 34 - at), left + at, y + 6 + if (f.after != null) 4 else 17, size, theme.text)
            if (f.after != null) words(c, "for " + BandRoute.metres(f.after.metres), left + at, y + 6 + pick(38, 44), pick(20, 23), theme.muted)
        }
        if (soon != null) {
            val low = y + first + 2
            if (f.name != null) box(c, x + 20, y + first - 1, wide - 40, 2, theme.soft)
            words(c, "then", left + 6, low + pick(12, 17), pick(22, 25), theme.muted)
            icon(c, if (soon.action == 14) "ef2" else "pn${soon.action}", left + pick(64, 73), low + pick(13, 15))
            words(c, BandText.cut(soon.nextStreet?.takeIf { it != soon.street } ?: soon.nextTrail?.let(::trailName) ?: TURNS.getValue(soon.action), TS, wide - pick(138, 150)), left + pick(104, 116), low + pick(11, 15), TS, theme.text)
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
        val rows = if (narrow) 3 else 4
        val x = if (narrow) 40 else pick(44, 52)
        val bottom = if (narrow) H - 96 else pick(392, 452)
        val step = if (narrow) (bottom - top - 46) / 3 else pick(77, 90)
        val tx = if (narrow) x + 34 else pick(80, 94)
        val right = if (narrow) W - 10 else pick(370, 408)
        val round = k(48)
        val list = band.ahead(along, rows)
        val times = list.map { start + band.seconds(0.0, along).toLong() + band.seconds(along, it.at).toLong() }
        val skies = if (weather(start) == null) times.map { null } else BandText.changes(forecast, times)
        var from = along
        for ((i, p) in list.withIndex()) {
            box(c, x - k(10) / 2, bottom - (i + 1) * step, k(10), step, theme.trails.getValue(band.trailAfter(from)))
            from = p.at
        }
        for ((i, p) in list.withIndex()) {
            val y = bottom - (i + 1) * step
            box(c, x - round / 2, y - round / 2, round, round, theme.soft, round / 2f)
            if (p.kind == BandRoute.Kind.COLOUR) box(c, x - round / 4, y - round / 4, round / 2, round / 2, theme.trails.getValue(p.trail!!), round / 4f)
            else icon(c, if (p.kind == BandRoute.Kind.TURN) "n${p.action}" else iconOf(p), x - round / 2 + 2, y - round / 2 + 2)
            val far = BandRoute.metres(maxOf(0.0, p.at - along))
            val temp = skies[i]?.let { "${it.temp}°" }
            val sky = skies[i]?.kind?.let { "y" + sky(it, times[i]) }
            if (narrow) {
                text(c, far, tx, y - 24, 27, theme.text)
                text(c, BandText.cut(what(p), 19, right - tx), tx, y + 8, 19, theme.muted)
                text(c, clock(p.at), tx, y + 31, 19, theme.text)
                if (sky != null) icon(c, sky, tx + 51, y + 29)
                if (temp != null) text(c, temp, tx + 78, y + 31, 19, theme.muted)
            } else {
                val at = right - BandText.width(temp.orEmpty(), pick(20, 23)) - k(26) - 5
                words(c, far, tx, y - pick(25, 31), pick(27, 32), theme.text)
                words(c, BandText.cut(what(p), pick(19, 22), if (sky != null) at - 8 - tx else right - tx), tx, y + 6, pick(19, 22), theme.muted)
                words(c, clock(p.at), right, y - pick(23, 28), pick(24, 28), theme.text, right = true)
                if (temp != null) words(c, temp, right, y + 6, pick(20, 23), theme.muted, right = true)
                if (sky != null) icon(c, sky, at, y + pick(7, 6))
            }
        }
        icon(c, "m0", x - 24, bottom - 24)
        val trail = band.here(along).trail
        val colour = theme.trails.getValue(trail)
        if (narrow) return text(c, trailName(trail).removeSuffix(" trail"), tx, bottom - 13, 21, colour)
        words(c, trailName(trail), tx, bottom - pick(13, 15), pick(21, 25), colour)
        band.heights(along)?.let { words(c, "${it.now} m", right - pick(20, 16), bottom - pick(12, 14), pick(20, 23), theme.muted, right = true) }
    }

    private fun settings(c: Canvas, look: Look) {
        val x = pick(20, 24)
        val tall = pick(102, 122)
        for ((i, b) in buttons(look, "Screen on").withIndex()) {
            val y = pick(60, 62) + i * pick(112, 132)
            val m = y + tall / 2
            box(c, x, y, pick(350, 384), tall, if (b.on) theme.card else theme.pale, pick(26, 28).toFloat())
            icon(c, b.icon, x + pick(24, 26), m - k(44) / 2)
            words(c, b.title, x + pick(88, 96), m - pick(36, 38), pick(20, 24), if (b.on) theme.muted else theme.faint)
            words(c, b.value, x + pick(88, 96), m - 7, pick(28, 32), if (b.on) theme.text else theme.faint)
        }
        words(c, "Tap here for the map", M, pick(402, 460), pick(20, 23), theme.muted, middle = true)
    }

    private fun trip(c: Canvas, along: Double) {
        val x = if (narrow) 12 else pick(20, 24)
        val y = if (narrow) top + 6 else 60
        val walked = band.seconds(0.0, along).toLong()
        val left = band.seconds(along, total.toDouble()).toLong()
        val now = start + walked
        val arrive = now + left
        val light = BandText.arrival(now, arrive, route.ground.lat0, route.ground.lon0)
        val words = rain(light, now, arrive) ?: if (narrow) light.short else light.words
        val colour = if (light.warning) theme.alert else theme.text
        val sky = weather(now)
        box(c, x, y, W - 2 * x, if (narrow) 152 else pick(158, 180), theme.card, pick(24, 26).toFloat())
        if (narrow) {
            // The word, the picture and the temperature stand in the middle together.
            val a = BandText.width("Arrive", 20)
            val temp = sky?.let { "${it.temp}°" }.orEmpty()
            val gap = if (sky == null) 0 else if (sky.kind != null) 34 else 8
            val at = M - (a + gap + BandText.width(temp, 20)) / 2
            text(c, "Arrive", at, y + 13, 20, theme.muted)
            sky?.kind?.let { icon(c, "y" + sky(it, now), at + a + 5, y + 10) }
            text(c, temp, at + a + gap, y + 13, 20, theme.text)
            text(c, clock(total.toDouble()), M, y + 41, 46, theme.text, middle = true)
            text(c, words, M, y + 122, 17, colour, middle = true)
            daylight(c, 30, top + 106, W - 60, 12, now, arrive, light.end)
        } else {
            val from = pick(42, 46)
            val wide = pick(306, 340)
            words(c, "Arrive in " + BandText.span(left), from, pick(68, 69), pick(24, 27), theme.text)
            words(c, clock(total.toDouble()), from - 1, pick(90, 95), pick(48, 60), theme.text)
            sky?.kind?.let { icon(c, "x" + sky(it, now), from + wide - k(36), pick(68, 72)) }
            if (sky != null) words(c, "${sky.temp}°", from + wide, pick(105, 109), pick(38, 43), theme.text, right = true)
            words(c, words, from, pick(182, 199), pick(24, 25), colour)
            daylight(c, from, pick(162, 176), wide, pick(12, 14), now, arrive, light.end)
        }

        var i = 0
        fun cell(icon: String, w: Int, value: String, what: String) {
            val number = value.substringBefore(' ')
            val unit = value.substringAfter(' ', "")
            if (narrow) {
                val cy = top + 202 + floor(i * (H - 334) / 2.35).toInt()
                icon(c, icon, 45 - w / 2, cy - 23)
                text(c, number, 62, cy - 28, 28, theme.text)
                text(c, unit, 62 + BandText.width(number, 28) + 6, cy - 20, 19, theme.unit)
                text(c, what, 62, cy + 7, 19, theme.muted)
            } else {
                val cx = pick(64, 78) + i % 2 * pick(171, 184)
                val cy = (if (hills) pick(258, 278) else pick(270, 292)) + i / 2 * if (hills) pick(65, 76) else pick(80, 88)
                val size = pick(28, 34)
                val small = pick(20, 22)
                icon(c, icon, cx - pick(17, 20) - k(w) / 2, cy - pick(12, 9) - k(22) / 2)
                val at = cx + pick(4, 0)
                words(c, number, at, cy - 32, size, theme.text)
                words(c, unit, at + BandText.width(number, size) + 6, cy - pick(24, 20), small, theme.unit)
                words(c, what, at, cy + pick(4, 6), small, theme.muted)
            }
            i++
        }
        val heights = if (hills) band.heights(along) else null
        val speed = if (walked >= 60 && along >= 50) "${BandRoute.oneDigit(along / walked * 3.6)} km/h" else "--"
        cell("iw", 20, BandRoute.metres(along), if (walked >= 60) "in " + BandText.span(walked) else "walked")
        if (!narrow) cell("iv", 22, speed, "average")
        if (heights != null) cell("eu", 22, "${heights.up} m", "climb left")
        if (heights != null && !narrow) { cell("ed", 22, "${down(along)} m", "descent left"); cell("im", 22, "${heights.now} m", "height") }
        cell("ib", 22, "63 %", "battery")
        if (narrow && !hills) cell("iv", 22, speed, "average")
    }
}
