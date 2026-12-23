package dev.bandnav.phone

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import dev.bandnav.core.Base
import dev.bandnav.core.Drawing
import dev.bandnav.core.FaceAssets
import dev.bandnav.core.IndexedPng
import dev.bandnav.core.Layers
import dev.bandnav.core.MapDrawing
import dev.bandnav.core.Near
import dev.bandnav.core.Overview
import dev.bandnav.core.Rasteriser
import dev.bandnav.core.RouteModel
import dev.bandnav.core.Scheme
import dev.bandnav.core.Shape
import dev.bandnav.core.TileGrid
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Paints like the Java2D one of the core's tests: smooth lines with round ends, even-odd areas. */
object AndroidRasteriser : Rasteriser {
    override fun draw(d: Drawing, x: Int, y: Int, w: Int, h: Int): IntArray {
        val bitmap = bitmap(d, x, y, w, h)
        return IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h); bitmap.recycle() }
    }

    fun bitmap(d: Drawing, x: Int, y: Int, w: Int, h: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        canvas.drawColor(d.background)
        canvas.translate(-x.toFloat(), -y.toFloat())
        for (s in d.shapes) if (s.touches(x, y, w, h)) when (s) {
            is Shape.Line -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = s.width
                paint.color = s.colour
                canvas.drawPath(path(listOf(s.xy), close = false), paint)
            }
            is Shape.Polygon -> { paint.style = Paint.Style.FILL; paint.color = s.colour; canvas.drawPath(path(s.rings, close = true), paint) }
            is Shape.Circle -> { paint.style = Paint.Style.FILL; paint.color = s.colour; canvas.drawCircle(s.x, s.y, s.radius, paint) }
        }
        return bitmap
    }

    private fun path(lines: List<FloatArray>, close: Boolean) = Path().apply {
        fillType = Path.FillType.EVEN_ODD
        for (xy in lines) {
            moveTo(xy[0], xy[1])
            for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
            if (close) close()
        }
    }
}

/** The scripts and icons of the watchface, and the icons as pictures for the drawn band. */
class FaceFiles(private val assets: AssetManager) {
    val all: FaceAssets by lazy { FaceAssets(files("lua"), Base.entries.associateWith { files("icons/${it.name.lowercase()}") }) }
    private val icons = ConcurrentHashMap<Pair<Base, String>, Bitmap>()

    fun icon(base: Base, name: String): Bitmap = icons.getOrPut(base to name) {
        val png = all.icons.getValue(base).getValue("$name.png")
        BitmapFactory.decodeByteArray(png, 0, png.size)
    }

    private fun files(dir: String) = assets.list("face/$dir")!!.associateWith { name -> assets.open("face/$dir/$name").use { it.readBytes() } }
}

/** The pictures of one route in one look, made when they are needed. They pass through the same PNG as those for the band. */
class LookPictures(val route: RouteModel, near: Near, val scheme: Scheme, val look: Look) {
    private val map = MapDrawing.map(route, near, scheme, look.layers)
    val overview: Bitmap = png(MapDrawing.overview(route, near, scheme, look.layers), 0, 0, Overview.W, Overview.H, 128)
    private val tileCount = AtomicInteger()
    private val tileBytes = AtomicLong()
    /** Bytes of a tile on average, of those drawn so far. */
    val tileSize: Long? get() = tileCount.get().let { if (it == 0) null else tileBytes.get() / it }

    fun tile(id: Int): Bitmap {
        val bytes = encoded(map, id % route.tiles.cols * SIZE, id / route.tiles.cols * SIZE, SIZE, SIZE, 64)
        tileCount.incrementAndGet()
        tileBytes.addAndGet(bytes.size.toLong())
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private fun encoded(d: Drawing, x: Int, y: Int, w: Int, h: Int, colours: Int) = IndexedPng.encode(AndroidRasteriser.draw(d, x, y, w, h), w, h, colours)

    private fun png(d: Drawing, x: Int, y: Int, w: Int, h: Int, colours: Int): Bitmap =
        encoded(d, x, y, w, h, colours).let { BitmapFactory.decodeByteArray(it, 0, it.size) }

    companion object {
        const val SIZE = TileGrid.TILE
        const val BAND_W = 336
        const val BAND_H = 480

        /** A part of the map around a place, for the row of colour schemes. */
        fun cut(route: RouteModel, near: Near, scheme: Scheme, layers: Layers, at: Double, w: Int, h: Int): Bitmap {
            val p = route.path.at(at)
            val g = route.tiles
            val map = MapDrawing.map(route, near, scheme, layers)
            return AndroidRasteriser.bitmap(map, ((p.x - g.left) / TileGrid.MPP).toInt() - w / 2, ((g.top - p.y) / TileGrid.MPP).toInt() - h / 2, w, h)
        }
    }
}
