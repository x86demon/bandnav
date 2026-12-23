package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.sqrt

class PictureTest {
    private fun pixels(png: ByteArray) = ImageIO.read(png.inputStream()).let { it.getRGB(0, 0, it.width, it.height, null, 0, it.width) }

    /** Average difference of a colour channel, 0 to 255. */
    private fun difference(a: IntArray, b: IntArray) =
        a.indices.sumOf { i -> (0..16 step 8).sumOf { s -> abs((a[i] shr s and 255) - (b[i] shr s and 255)) } } / 3.0 / a.size

    @Test fun fewColoursStayExact() {
        val picture = IntArray(64 * 3) { 0xFF000000.toInt() or (it % 64 * 0x030201) }
        assertArrayEquals(picture, pixels(IndexedPng.encode(picture, 64, 3, 64)))
    }

    @Test fun manyColoursAreReduced() {
        val random = Random(1)
        val picture = IntArray(180 * 180) { if (it % 3 == 0) 0xFF8A7A55.toInt() else 0xFF000000.toInt() or random.nextInt(0x1000000) }
        val back = pixels(IndexedPng.encode(picture, 180, 180, 16))
        assertTrue(back.distinct().size <= 16)
        assertTrue("flat colours stay exact", back.indices.all { it % 3 != 0 || back[it] == picture[it] })
        assertTrue(difference(picture, back) < 40)
    }

    @Test fun refusesWrongSizes() {
        assertThrows(IllegalArgumentException::class.java) { IndexedPng.encode(IntArray(5), 2, 2, 16) }
        assertThrows(IllegalArgumentException::class.java) { IndexedPng.encode(IntArray(4), 2, 2, 257) }
    }

    /** The same places as in the watchface built on the PC: they have to look the same and not be larger. */
    @Test fun sameTilesAsOnThePc() {
        for ((scheme, dir) in listOf(Schemes.dark to "dark", Schemes.light to "light")) {
            val route = Reference.route
            val map = MapDrawing.map(route, Reference.near, scheme, Layers())
            var ours = 0L
            var theirs = 0L
            var worst = 0.0
            var worstRatio = 0.0
            for (t in route.tiles.have) {
                val png = File(Reference.work, "$dir/t$t.png").readBytes()
                val argb = Java2D.draw(map, t % route.tiles.cols * 180, t / route.tiles.cols * 180, 180, 180)
                val mine = IndexedPng.encode(argb, 180, 180, 64)
                ours += mine.size
                theirs += png.size
                worst = maxOf(worst, difference(pixels(png), pixels(mine)))
                worstRatio = maxOf(worstRatio, mine.size.toDouble() / png.size)
            }
            val over = File(Reference.work, "$dir/over.png").readBytes()
            val overview = MapDrawing.overview(route, Reference.near, scheme, Layers())
            val mine = IndexedPng.encode(Java2D.draw(overview, 0, 0, Overview.W, Overview.H), Overview.W, Overview.H, 128)
            println("$dir: ${route.tiles.have.size} tiles $ours bytes, ImageMagick $theirs, largest ratio %.2f, colour difference at most %.2f; overview ${mine.size}, ImageMagick ${over.size}, difference %.2f"
                .format(worstRatio, worst, difference(pixels(over), pixels(mine))))
            assertTrue(ours <= theirs * 1.2)
            assertTrue(mine.size <= over.size * 1.2)
            assertTrue("a tile differs by $worst", worst < 3)
            assertTrue(difference(pixels(over), pixels(mine)) < 3)
        }
    }

    private fun light(c: Int): Double = (0..2).sumOf { i ->
        val v = (c shr (16 - 8 * i) and 255) / 255.0
        doubleArrayOf(0.2126, 0.7152, 0.0722)[i] * if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }
    private fun contrast(a: Int, b: Int) = (maxOf(light(a), light(b)) + 0.05) / (minOf(light(a), light(b)) + 0.05)

    /** Distance in OKLab, where 0.02 is just visible side by side. */
    private fun apart(a: Int, b: Int): Double {
        fun lab(c: Int): DoubleArray {
            val (r, g, bl) = listOf(16, 8, 0).map { s -> (c shr s and 255) / 255.0 }.map { if (it <= 0.04045) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
            val l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * bl)
            val m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * bl)
            val s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * bl)
            return doubleArrayOf(0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s, 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s, 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
        }
        val x = lab(a)
        val y = lab(b)
        return sqrt((0..2).sumOf { (x[it] - y[it]) * (x[it] - y[it]) })
    }

    @Test fun schemesAreReadable() {
        val bad = ArrayList<String>()
        fun check(ok: Boolean, what: () -> String) { if (!ok) bad += what() }
        assertEquals(Schemes.all.size, Schemes.all.map { it.id }.toSet().size)
        for (s in Schemes.all) {
            val around = mapOf("background" to s.background, "path" to s.path.colour, "track" to s.track.colour, "road" to s.road.colour, "main road" to s.mainRoad.colour, "forest" to s.forest)
            for ((trail, colour) in s.trails) {
                val edge = if (trail == Trail.BLACK) s.blackEdge ?: s.edge else s.edge
                for ((name, c) in around) {
                    val best = maxOf(contrast(colour, c), contrast(edge, c))
                    check(best >= 2) { "${s.title}: $trail on $name %.2f".format(best) }
                    // A line whose edge melts into the ground must not look like the thing under it.
                    check(apart(colour, c) >= 0.08 || contrast(edge, c) >= 3) { "${s.title}: $trail looks like $name %.3f".format(apart(colour, c)) }
                }
                for ((other, c) in s.trails) if (other > trail) check(apart(colour, c) >= 0.12) { "${s.title}: $trail and $other %.3f".format(apart(colour, c)) }
            }
            for ((name, stroke) in mapOf("path" to s.path, "track" to s.track, "road" to s.road, "main road" to s.mainRoad)) {
                val best = maxOf(contrast(stroke.colour, s.background), stroke.casing?.let { contrast(it, s.background) } ?: 0.0)
                check(best >= if (name.endsWith("road")) 1.5 else 2.0) { "${s.title}: $name on background %.2f".format(best) }
            }
            val t = s.theme
            for ((name, c) in mapOf("text" to t.text, "muted" to t.muted, "alert" to t.alert)) check(contrast(c, t.bg) >= 4.5) { "${s.title}: $name text %.2f".format(contrast(c, t.bg)) }
            check((light(s.background) < 0.2) == (s.base == Base.DARK)) { "${s.title}: wrong icons" }
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun cardsAreReadableAndMainRoadsStand() {
        for (s in Schemes.all) {
            val t = s.theme
            assertTrue("${s.title}: text on card %.2f".format(contrast(t.text, t.card)), contrast(t.text, t.card) >= 7)
            assertTrue("${s.title}: muted on card %.2f".format(contrast(t.muted, t.card)), contrast(t.muted, t.card) >= 4.5)
            assertTrue("${s.title}: card %.2f".format(contrast(t.card, t.bg)), contrast(t.card, t.bg) >= 1.1)
        }
        for (s in Schemes.all.filter { it.id in listOf("dark", "contrast") }) assertTrue(s.title, light(s.mainRoad.colour) > light(s.road.colour))
    }

    @Test fun themesAreThoseOfTheWatchface() {
        val word = Regex("\\w+ = \"#\\w+\"")
        for ((scheme, dir) in listOf(Schemes.dark to "dark", Schemes.light to "light")) {
            val file = File(Reference.hike, "src/$dir/theme.lua").readText()
            assertEquals(word.findAll(file).map { it.value }.toList(), word.findAll(scheme.theme.toLua()).map { it.value }.toList())
        }
    }
}
