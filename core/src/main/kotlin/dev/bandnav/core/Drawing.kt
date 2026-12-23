package dev.bandnav.core

/** A picture as a list of shapes in pixels, painted in order. Colours are ARGB. A line has round ends and corners. */
public class Drawing(public val width: Int, public val height: Int, public val background: Int, public val shapes: List<Shape>) {
    /** The same picture larger or smaller and moved, on a sheet of another size. */
    public fun placed(width: Int, height: Int, scale: Float, dx: Float, dy: Float): Drawing =
        Drawing(width, height, background, shapes.map { it.placed(scale, dx, dy) })
}

public sealed class Shape {
    /** Left, top, right and bottom with the width of the line, to skip what is outside a tile. */
    public abstract val bounds: FloatArray
    internal abstract fun placed(scale: Float, dx: Float, dy: Float): Shape

    public fun touches(x: Int, y: Int, w: Int, h: Int): Boolean =
        bounds[0] <= x + w && bounds[2] >= x && bounds[1] <= y + h && bounds[3] >= y

    /** xy holds x and y in turn. */
    public class Line(public val xy: FloatArray, public val colour: Int, public val width: Float) : Shape() {
        override val bounds: FloatArray = bounds(listOf(xy), width / 2)
        override fun placed(scale: Float, dx: Float, dy: Float): Shape = Line(xy.placed(scale, dx, dy), colour, width * scale)
    }

    /** Filled with the even-odd rule, so that rings inside others are holes. */
    public class Polygon(public val rings: List<FloatArray>, public val colour: Int) : Shape() {
        override val bounds: FloatArray = bounds(rings, 0f)
        override fun placed(scale: Float, dx: Float, dy: Float): Shape = Polygon(rings.map { it.placed(scale, dx, dy) }, colour)
    }

    public class Circle(public val x: Float, public val y: Float, public val radius: Float, public val colour: Int) : Shape() {
        override val bounds: FloatArray = floatArrayOf(x - radius, y - radius, x + radius, y + radius)
        override fun placed(scale: Float, dx: Float, dy: Float): Shape = Circle(x * scale + dx, y * scale + dy, radius * scale, colour)
    }

    private companion object {
        fun FloatArray.placed(scale: Float, dx: Float, dy: Float) = FloatArray(size) { this[it] * scale + if (it % 2 == 0) dx else dy }

        fun bounds(lines: List<FloatArray>, margin: Float): FloatArray {
            val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            for (xy in lines) for (i in xy.indices) {
                val side = i % 2
                b[side] = minOf(b[side], xy[i] - margin)
                b[side + 2] = maxOf(b[side + 2], xy[i] + margin)
            }
            return b
        }
    }
}

/** Paints a part of a drawing, w x h pixels from x, y. The result has one opaque ARGB value for each pixel. */
public fun interface Rasteriser {
    public fun draw(d: Drawing, x: Int, y: Int, w: Int, h: Int): IntArray
}
