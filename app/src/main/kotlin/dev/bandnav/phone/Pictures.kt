package dev.bandnav.phone

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import dev.bandnav.core.Base
import dev.bandnav.core.Device
import dev.bandnav.core.Drawing
import dev.bandnav.core.FaceAssets
import dev.bandnav.core.IndexedPng
import dev.bandnav.core.Layers
import dev.bandnav.core.MapDrawing
import dev.bandnav.core.Near
import dev.bandnav.core.Pen
import dev.bandnav.core.Picture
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

/** For a device that cannot write: the letters of the phone as pictures. */
object AndroidPen : Pen {
    private fun paint(size: Int) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.NORMAL); textSize = size.toFloat() }

    override fun read(png: ByteArray): Picture = BitmapFactory.decodeByteArray(png, 0, png.size).let { b -> pixels(b) }
    override fun width(text: String, size: Int): Float = paint(size).measureText(text)
    override fun write(text: String, size: Int, colour: Int, w: Int, h: Int, base: Int): Picture {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawText(text, 1f, base.toFloat(), paint(size).apply { color = colour })
        return pixels(bitmap)
    }

    private fun pixels(b: Bitmap) = Picture(b.width, b.height, IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height); b.recycle() })
}

/** The scripts and icons of the watchface, and the icons as pictures for the drawn band. */
class FaceFiles(private val assets: AssetManager) {
    val all: FaceAssets by lazy { FaceAssets(files("lua"), Base.entries.associateWith { files("icons/${it.name.lowercase()}") }, files("compact"), files("letters"), Base.entries.associateWith { files("icons/big/${it.name.lowercase()}") }) }
    private val icons = ConcurrentHashMap<Triple<Base, String, Boolean>, Bitmap>()

    /** As large as this device has it. */
    fun icon(base: Base, name: String, device: Device = Device.BAND_9_PRO): Bitmap = icons.getOrPut(Triple(base, name, device.big)) {
        val png = (if (device.big) all.icons(device, base) else all.icons.getValue(base)).getValue("$name.png")
        BitmapFactory.decodeByteArray(png, 0, png.size)
    }

    private fun files(dir: String) = assets.list("face/$dir")!!.associateWith { name -> assets.open("face/$dir/$name").use { it.readBytes() } }
}

/** The pictures of one route in one look, made when they are needed. They pass through the same PNG as those for the band. */
class LookPictures(val route: RouteModel, near: Near, val scheme: Scheme, val look: Look) {
    private val map = MapDrawing.map(route, near, scheme, look.layers)
    val overview: Bitmap = png(MapDrawing.overview(route, near, scheme, look.layers), 0, 0, route.overview.w, route.overview.h, 128)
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

        /** A part of the map around a place, for the row of colour schemes. */
        fun cut(route: RouteModel, near: Near, scheme: Scheme, layers: Layers, at: Double, w: Int, h: Int): Bitmap {
            val p = route.path.at(at)
            val g = route.tiles
            val map = MapDrawing.map(route, near, scheme, layers)
            return AndroidRasteriser.bitmap(map, ((p.x - g.left) / g.mpp).toInt() - w / 2, ((g.top - p.y) / g.mpp).toInt() - h / 2, w, h)
        }
    }
}
