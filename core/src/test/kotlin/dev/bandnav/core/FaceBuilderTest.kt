package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.system.measureTimeMillis

class FaceBuilderTest {
    private val route = Reference.route

    @Test fun wholeFaceOpensWithThePython() {
        // What assets.sh of watchface/ puts into the watchface for the same route, the choices of the app and the places on the map.
        val expected = File(Reference.work, "dark").list()!!.map { "lua/$it" }.toSortedSet() + "lua/setup.lua" + "lua/marks.lua"
        for (scheme in Schemes.all) {
            lateinit var face: ByteArray
            val steps = ArrayList<Float>()
            val ms = measureTimeMillis { face = FaceBuilder(assets(), Java2D).build("167220001", "Sněžka loop", route, Reference.near, scheme, Layers(), progress = steps::add) }
            assertEquals(expected, unpack(face).files.keys.toSortedSet())
            assertEquals(1f, steps.last())
            val file = File(Reference.build, "${scheme.id}.face").apply { writeBytes(face) }
            val script = "import sys, importlib.util as u; s = u.spec_from_file_location('facepack', sys.argv[1]); m = u.module_from_spec(s); s.loader.exec_module(m); " +
                "i, n, f, p, wh = m.unpack(open(sys.argv[2], 'rb').read()); assert m.pack(i, n, f, p) == open(sys.argv[2], 'rb').read(); print(i, n, len(f), wh)"
            val opened = run(Reference.build, "python3", "-I", "-B", "-c", script, File(Reference.root, "watchface/packer/facepack.py").path, file.path).trim()
            assertEquals("167220001 Sněžka loop ${expected.size} (230, 328)", opened)
            if (scheme.id == "dark") println("face: ${face.size} bytes, $ms ms, opened by facepack.py: $opened")
        }
    }

    /** A watchface of an earlier version gets the scripts of this one, and keeps its maps and choices. */
    @Test fun anOldOneIsRenewed() {
        for (device in listOf(Device.BAND_9_PRO, Device.WATCH_6)) {
            val scheme = Schemes.light
            val now = FaceBuilder(assets(), Java2D).build("167220001", "Old one", RouteBuilder.zoom(RouteBuilder.build(Reference.gpx, Reference.near, device = device), 1.1), Reference.near, scheme, Layers(), setup = Setup(gps = Gps.PHONE), stamp = 5)
            assertNull("$device: nothing to do", assets().renewed(now, scheme))
            val old = FacePacker.put(now, mapOf("lua/phone.lua" to "return {}".toByteArray(), "lua/main.lua" to "-- old".toByteArray(), "lua/n1.png" to FacePacker.files(now).getValue("lua/n2.png")))
            assertArrayEquals("$device", now, assets().renewed(old, scheme))
            assertNull("too different", assets().renewed(FacePacker.put(old, "lua/trailmap.lua", "return { pts = {} }".toByteArray()), scheme))
        }
    }

    /** The number is known before anything is drawn, and never too low. */
    @Test fun countsTheFiles() {
        for (choice in MapChoice.entries) {
            val face = FaceBuilder(assets(), Java2D).build("167220001", "x", route, Reference.near, Schemes.dark, Layers(), map = choice)
            val told = assets().files(route, choice)
            println("files: $choice ${FacePacker.count(face)}, told $told")
            assertTrue(told - FacePacker.count(face) in 0..7)
        }
    }

    /** A long route gets a map further away, and one far too long gets none. */
    @Test fun zoomsOutToFit() {
        fun walk(km: Int) = RouteBuilder.build(Gpx("x", List(km * 10) { GpxPoint(50 + (it % 40) * 0.0002, 15 + it * 0.0014, 300.0) }), Near(emptyList(), emptyList(), emptyList()))
        assertEquals(MapChoice.entries.associateWith { 1.1 }, assets().fit(walk(8)).mapValues { it.value.tiles.mpp })
        for (km in listOf(16, 20, 30, 40, 60, 90)) {
            val route = walk(km)
            val fit = assets().fit(route)
            println("zoom: ${route.metres} m " + MapChoice.entries.map { fit[it]?.tiles?.mpp })
            for ((choice, r) in fit) {
                assertTrue(assets().files(r, choice) <= FaceSize.FILES)
                TileGrid.ZOOMS.filter { it < r.tiles.mpp }.forEach { assertTrue(assets().files(RouteBuilder.zoom(route, it), choice) > FaceSize.FILES) }
                assertTrue("mpp = ${r.tiles.mpp}," in TrailmapLua.write(r, choice = choice))
            }
        }
        assertTrue(assets().fit(walk(90)).isEmpty())
    }

    /** What buildings cost. */
    @Test fun sizeWithBuildings() {
        val scheme = Schemes.light
        fun size(layers: Layers) = FaceBuilder(assets(), Java2D).build("167220001", "x", route, Region.near, scheme, layers).size
        val sizes = listOf(Layers(), Layers(buildings = true), Layers(forest = true), Layers(forest = true, buildings = true)).map(::size)
        println("size: ${sizes[0]} bytes, with buildings ${sizes[1]}, with forest ${sizes[2]}, with both ${sizes[3]}")
        assertTrue(sizes[1] > sizes[0])
    }

    /** Buildings in a city, where they matter most: a walk through the centre of Prague, in every scheme. */
    @Test fun drawCity() {
        val near = City.near
        val route = RouteBuilder.build(City.gpx, near)
        fun size(layers: Layers) = FaceBuilder(assets(), Java2D).build("167220001", "x", route, near, Schemes.light, layers).size
        println("city: ${route.metres} m, ${near.buildings.size} buildings, ${size(Layers())} bytes, with buildings ${size(Layers(buildings = true))}")
        val sheet = BufferedImage(5 * 340, 2 * 490, BufferedImage.TYPE_INT_RGB)
        for ((i, s) in Schemes.all.withIndex()) {
            val p = route.path.at(450.0)
            val x = ((p.x - route.tiles.left) / TileGrid.MPP).toInt() - 168
            val y = ((route.tiles.top - p.y) / TileGrid.MPP).toInt() - 236
            val map = MapDrawing.map(route, near, s, Layers(forest = true, buildings = true))
            sheet.setRGB(i % 5 * 340, i / 5 * 490, 336, 480, Java2D.draw(map, x, y, 336, 480), 0, 336)
        }
        ImageIO.write(sheet, "png", File(Reference.build, "city.png"))
    }

    /** The real scripts with the theme of every scheme. */
    @Test fun scriptsRunWithEveryTheme() {
        for (scheme in Schemes.all) {
            val dir = File(Reference.build, "themes/${scheme.id}").apply { deleteRecursively(); mkdirs() }
            for (d in listOf("src", "tests")) File(Reference.hike, d).copyRecursively(File(dir, d))
            File(dir, "src/dark/theme.lua").writeText(scheme.theme.toLua())
            File(Reference.work, "dark").copyRecursively(File(dir, "work/dark")) // the walk checks that each tile is there
            File(dir, "work/trailmap.lua").writeText(TrailmapLua.write(route))
            run(dir, "lua", "tests/test_walk.lua")
        }
    }

    /** One picture to look at: the same part of the map and the overview in every scheme, plain and with all layers. */
    @Test fun drawSchemes() {
        val w = 336
        val h = 480
        val rows = Schemes.all.size
        val sheet = BufferedImage(4 * (w + 12) + 12, (rows * (h + 44)), BufferedImage.TYPE_INT_RGB)
        val g = sheet.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(0x777777)
        g.fillRect(0, 0, sheet.width, sheet.height)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 22)
        val grid = route.tiles
        fun view(at: Double) = route.path.at(at).let { ((it.x - grid.left) / TileGrid.MPP).toInt() - w / 2 to ((grid.top - it.y) / TileGrid.MPP).toInt() - 236 }
        for ((i, scheme) in Schemes.all.withIndex()) {
            val y = i * (h + 44) + 34
            g.color = Color.WHITE
            g.drawString("${scheme.title}: map at the start, map at a change of trail, all layers, overview", 12, y - 9)
            val plain = MapDrawing.map(route, Region.near, scheme, scheme.layers)
            val full = MapDrawing.map(route, Region.near, scheme, Layers(streams = true, otherTrails = true, forest = true, buildings = true))
            val overview = MapDrawing.overview(route, Region.near, scheme, scheme.layers).placed(w, h, 1f, 0f, 44f)
            val (ax, ay) = view(900.0)
            val (bx, by) = view(1400.0)
            val pictures = listOf(Java2D.draw(plain, ax, ay, w, h), Java2D.draw(plain, bx, by, w, h), Java2D.draw(full, bx, by, w, h), Java2D.draw(overview, 0, 0, w, h))
            for ((k, p) in pictures.withIndex()) sheet.setRGB(12 + k * (w + 12), y, w, h, p, 0, w)
        }
        g.dispose()
        ImageIO.write(sheet, "png", File(Reference.build, "schemes.png"))
    }
}
