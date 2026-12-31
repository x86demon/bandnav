package dev.bandnav.core

import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.abs
import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The files of the watchface built on the PC, which the core has to reproduce. */
object Reference {
    val root = File(System.getProperty("bandnav.root"))
    val build = File(System.getProperty("bandnav.build")).apply { mkdirs() }
    val hike = File(root, "watchface")
    val work = File(hike, "work")
    val gpx: Gpx by lazy { File(work, "route.gpx").inputStream().use(GpxReader::read) }
    val near: Near by lazy { nearJson(File(work, "near.json")) }
    val route: RouteModel by lazy { RouteBuilder.build(gpx, near) }

    private fun nearJson(file: File): Near {
        val json = Json.parseToJsonElement(file.readText()).jsonObject
        val trails = json.getValue("rels").jsonObject.mapValues { (_, r) -> Trail.of(r.jsonObject.text("osmc:symbol"), r.jsonObject.text("colour")) }
        fun coords(points: JsonArray) = Coords(points.doubles(0), points.doubles(1))
        return Near(
            json.getValue("ways").jsonArray.mapIndexed { i, w ->
                val g = w.jsonObject.getValue("g").jsonArray
                val on = w.jsonObject.getValue("rels").jsonArray.mapNotNull { trails[it.jsonPrimitive.content] }.toSet()
                Way(i.toLong(), w.jsonObject.text("highway"), on, LongArray(g.size) { g[it].jsonArray[2].jsonPrimitive.long }, coords(g))
            },
            json.getValue("water").jsonArray.mapIndexed { i, w -> Water(i.toLong(), coords(w.jsonArray)) },
            json.getValue("pois").jsonArray.mapIndexed { i, p ->
                val at = p.jsonObject.getValue("at").jsonArray
                Poi(i.toLong(), p.jsonObject.text("kind")!!, p.jsonObject.text("name"), p.jsonObject.text("ele"), at[0].jsonPrimitive.double, at[1].jsonPrimitive.double)
            },
        )
    }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonArray.doubles(i: Int) = DoubleArray(size) { this[it].jsonArray[i].jsonPrimitive.double }
}

object JavaPen : Pen {
    private fun font(size: Int): java.awt.Font {
        val noto = File("/usr/share/fonts/noto/NotoSans-Regular.ttf")
        return if (noto.exists()) java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, noto).deriveFont(size.toFloat()) else java.awt.Font(java.awt.Font.SANS_SERIF, 0, size)
    }
    private val fonts = HashMap<Int, java.awt.Font>()
    override fun read(png: ByteArray): Picture = javax.imageio.ImageIO.read(png.inputStream()).let { Picture(it.width, it.height, it.getRGB(0, 0, it.width, it.height, null, 0, it.width)) }
    override fun width(text: String, size: Int): Float =
        fonts.getOrPut(size) { font(size) }.getStringBounds(text, java.awt.font.FontRenderContext(null, true, true)).width.toFloat()
    override fun write(text: String, size: Int, colour: Int, w: Int, h: Int, base: Int): Picture {
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.font = fonts.getOrPut(size) { font(size) }
        g.color = Color(colour)
        g.drawString(text, 1f, base.toFloat())
        g.dispose()
        return Picture(w, h, image.getRGB(0, 0, w, h, null, 0, w))
    }
}

object Java2D : Rasteriser {
    override fun draw(d: Drawing, x: Int, y: Int, w: Int, h: Int): IntArray {
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.color = Color(d.background)
        g.fillRect(0, 0, w, h)
        g.translate(-x, -y)
        for (s in d.shapes) if (s.touches(x, y, w, h)) when (s) {
            is Shape.Line -> {
                g.color = Color(s.colour)
                g.stroke = BasicStroke(s.width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                g.draw(path(listOf(s.xy), close = false))
            }
            is Shape.Polygon -> { g.color = Color(s.colour); g.fill(path(s.rings, close = true)) }
            is Shape.Circle -> { g.color = Color(s.colour); g.fill(Ellipse2D.Float(s.x - s.radius, s.y - s.radius, 2 * s.radius, 2 * s.radius)) }
        }
        g.dispose()
        return image.getRGB(0, 0, w, h, null, 0, w)
    }

    private fun path(lines: List<FloatArray>, close: Boolean) = Path2D.Float(Path2D.WIND_EVEN_ODD).apply {
        for (xy in lines) {
            moveTo(xy[0], xy[1])
            for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
            if (close) closePath()
        }
    }
}

class Face(val id: String, val name: String, val files: Map<String, ByteArray>, val preview: ByteArray)

/** Port of unpack in watchface/packer/facepack.py. */
fun unpack(file: ByteArray): Face {
    val b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
    val table = b.getInt(0xB0 + 44)
    val files = (0 until b.getInt(0xB0 + 40)).associate { i ->
        val at = b.getInt(table + 16 * i + 8)
        val sizes = b.getInt(at)
        val content = at + 20 + (sizes ushr 24)
        String(file, at + 20, sizes ushr 24) to file.copyOfRange(content, content + (sizes and 0xFFFFFF))
    }
    fun text(at: Int) = String(file, at, (at until at + 64).first { file[it] == 0.toByte() } - at)
    val start = b.getInt(0x20)
    val preview = ByteBuffer.allocate(b.getShort(start + 4) * b.getShort(start + 6) * 4)
    var p = start + 20
    while (p < start + 12 + b.getInt(start + 8)) {
        val n = file[p].toInt() and 0xFF
        if (n and 0x80 != 0) { preview.put(file, p + 1, 4 * (n and 0x7F)); p += 1 + 4 * (n and 0x7F) }
        else { repeat(n) { preview.put(file, p + 1, 4) }; p += 5 }
    }
    return Face(text(0x28), text(0x68), files, preview.array())
}

private val TOKEN = Regex("\"(?:[^\"\\\\]|\\\\.)*\"|-?\\d+(?:\\.\\d+)?|[a-z]\\w*|[{}\\[\\]=,]")

/** The same trailmap.lua after the first line; numbers may differ in the last digit. */
fun sameTrailmap(reference: String, text: String): String {
    val want = TOKEN.findAll(reference.substringAfter('\n')).map { it.value }.toList()
    val got = TOKEN.findAll(text.substringAfter('\n')).map { it.value }.toList()
    assertEquals(want.size, got.size)
    var largest = 0.0
    for ((w, g) in want.zip(got)) if (w != g) {
        val d = abs((w.toDoubleOrNull() ?: throw AssertionError("$g instead of $w")) - g.toDouble())
        assertTrue("$g instead of $w", d <= 0.1001)
        largest = maxOf(largest, d)
    }
    return "${want.size} tokens, largest difference $largest, same text after the first line: ${text.substringAfter('\n') == reference.substringAfter('\n')}"
}

/** Runs a command and returns its output; fails when the command fails. */
fun run(dir: File, vararg command: String): String {
    val process = ProcessBuilder(*command).directory(dir).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader().readText()
    check(process.waitFor() == 0) { "${command.joinToString(" ")} failed:\n$output" }
    return output
}

fun assets(): FaceAssets {
    fun files(dir: String) = File(Reference.hike, dir).listFiles()!!.filter { it.isFile }.associate { it.name to it.readBytes() }
    return FaceAssets(files("src"), mapOf(Base.DARK to files("icons/dark"), Base.LIGHT to files("icons/light")), files("src/compact"), files("src/letters"), mapOf(Base.DARK to files("icons/big/dark"), Base.LIGHT to files("icons/big/light")))
}
