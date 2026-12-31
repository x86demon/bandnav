package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DeviceTest {
    @Test fun devicesByName() {
        val names = mapOf(
            "Xiaomi Smart Band 9 Pro A1B2" to Device.BAND_9_PRO, "Xiaomi Smart Band 10 Pro 00FF" to Device.BAND_10_PRO, "Xiaomi Smart Band 9 A1B2" to Device.BAND_9,
            "Xiaomi Smart Band 10 A1B2" to Device.BAND_10, "Xiaomi Smart Band 11 A1B2" to Device.BAND_10, "Redmi Watch 6 A1B2" to Device.WATCH_6,
            "REDMI Watch 6 NFC A1B2" to Device.WATCH_6, "Redmi Watch 4 A1B2" to Device.WATCH_4,
            // Others, some of them with a name that begins in the same way.
            "Xiaomi Smart Band 9 Active A1B2" to null, "Xiaomi Smart Band 9 Pro" to null, "Xiaomi Smart Band 8 A1B2" to null, "Xiaomi Smart Band 8 Pro A1B2" to null,
            "Redmi Watch 5 A1B2" to null, "Redmi Watch 5 Lite A1B2" to null, "Xiaomi Smart Band 9 Pro A1B2 copy" to null, "Headphones" to null, "" to null,
        )
        for ((name, device) in names) assertEquals(name, device, Device.of(name))
    }

    @Test fun idsForTheBand() {
        for (d in Device.entries) for (n in listOf(167220001, 167220002, 167220999)) assertTrue("$d", Regex("[0-9]{9}").matches(d.id(n)))
        assertEquals("167220001", Device.BAND_10.id(167220001))
        assertEquals("167301000", Device.WATCH_4.id(167220001))
        assertEquals("168299000", Device.WATCH_4.id(167220999))
    }

    /** The map around the route is as large as this screen needs, and the rest of the route is the same. */
    @Test fun sameRouteForEachScreen() {
        val base = Reference.route
        assertSame(base, RouteBuilder.fit(base, Device.BAND_9_PRO))
        for (d in Device.entries) {
            val r = RouteBuilder.fit(base, d)
            val whole = RouteBuilder.build(Reference.gpx, Reference.near, d)
            assertEquals("$d", TrailmapLua.write(whole), TrailmapLua.write(r))
            assertEquals(base.turns, r.turns)
            assertEquals(d.over.w to d.over.h, r.overview.w to r.overview.h)
            println("device: $d ${r.maps().pictures} pictures, ${assets().files(r, MapChoice.ROUTE)} files")
        }
    }

    /** The real files of each device: packed, whole, and run by the real scripts on a made-up device. */
    @Test fun watchfaceForEachDevice() {
        for (d in Device.entries) for ((scheme, layers) in listOf(Schemes.dark to Layers(), Schemes.light to Layers(buildings = true, forest = true))) {
            val route = assets().fit(RouteBuilder.fit(Reference.route, d)).getValue(MapChoice.ROUTE)
            val face = FaceBuilder(assets(), Java2D, JavaPen).build(d.id(167220001), "Sněžka loop", route, Reference.near, scheme, layers, setup = Setup(Gps.PHONE), map = MapChoice.ROUTE)
            FacePacker.check(face)
            assertEquals("the file says what it is for", d, Device.madeFor(face))
            val open = unpack(face)
            assertEquals(d.previewW * d.previewH * 4, open.preview.size)
            assertTrue("$d", FacePacker.count(face) <= FaceSize.FILES)
            println("face: $d ${scheme.id} ${FacePacker.count(face)} files, ${face.size} bytes")
            val dir = File(Reference.build, "faces/${d.name.lowercase()}-${scheme.id}").apply { deleteRecursively(); mkdirs() }
            for ((name, content) in open.files) File(dir, name.removePrefix("lua/")).writeBytes(content)
            assertTrue("$d", assets().files(route, MapChoice.ROUTE) - FacePacker.count(face) in 0..20)
            assertEquals(d != Device.BAND_9_PRO, File(dir, "screen.lua").exists())
            if (d.layout == Layout.LARGE) continue
            assertFalse(File(dir, "hike.lua").exists())
            File(Reference.hike, "work").mkdirs()
            println(run(Reference.hike, "lua", "tests/test_compact.lua", dir.path, "${d.name.lowercase()}-${scheme.id}").trim())
        }
    }

    /** The only watch where the app offers both maps. */
    @Test fun bothMapsOnTheWatch() {
        val d = Device.WATCH_4
        val route = assets().fit(RouteBuilder.fit(Reference.route, d)).getValue(MapChoice.BOTH)
        val face = FaceBuilder(assets(), Java2D, JavaPen).build(d.id(167220001), "Sněžka loop", route, Reference.near, Schemes.dark, Layers(), setup = Setup(Gps.PHONE), map = MapChoice.BOTH)
        println("face: both maps ${FacePacker.count(face)} files, ${route.tiles.mpp} m/px")
        assertTrue(FacePacker.count(face) <= FaceSize.FILES)
        val dir = File(Reference.build, "faces/watch_4-both").apply { deleteRecursively(); mkdirs() }
        for ((name, content) in unpack(face).files) File(dir, name.removePrefix("lua/")).writeBytes(content)
        File(Reference.hike, "work").mkdirs()
        println(run(Reference.hike, "lua", "tests/test_compact.lua", dir.path, "watch_4-both").trim())
    }

    @Test fun plainLetters() {
        assertEquals("Lucni bouda, Sniezka, Laka", Letters.plain("Luční bouda, Śnieżka, Łąka"))
        assertEquals("Hoverla, Yaremche", Letters.plain("Hoverla, Yaremche"))
        assertEquals("Goverla - \"x\\\"\"", Letters.plain("Говерла – \"x\\\"\""))
    }

    /** What the watch reads back is the same picture. */
    @Test fun runsOfBytes() {
        val p = Picture(40, 30, IntArray(1200) { if (it % 7 < 3) 0xFF000000.toInt() or it * 13 % 200 else if (it % 40 < 9) 0 else 0x80FFFFFF.toInt() })
        val b = java.nio.ByteBuffer.wrap(Rle.encode(p)).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(10 or (40 shl 10) or (30 shl 21), b.getInt()); assertEquals(0x5AA521E0, b.getInt())
        val raw = java.nio.ByteBuffer.allocate(b.getInt() ushr 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        while (b.hasRemaining()) {
            val n = b.get().toInt() and 0xFF
            if (n >= 128) repeat(n - 128) { raw.put(b.get()) } else b.get().let { v -> repeat(n) { raw.put(v) } }
        }
        assertFalse(raw.hasRemaining())
        for (i in 0 until 1200) assertEquals(p.argb[i], raw.getInt(4 * (raw.get(1024 + i).toInt() and 0xFF)))
    }
}
