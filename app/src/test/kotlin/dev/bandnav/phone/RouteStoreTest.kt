package dev.bandnav.phone

import dev.bandnav.core.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class RouteStoreTest {
    private val dir = kotlin.io.path.createTempDirectory("store").toFile()
    private val face = FacePacker.pack("167220001", "x", mapOf("lua/main.lua" to ByteArray(3)), ByteArray(FacePacker.PREVIEW_W * FacePacker.PREVIEW_H * 4))
    @After fun clean() { dir.deleteRecursively() }

    private fun gpx(lat: Double) = Gpx("a", List(20) { GpxPoint(lat + it * 0.001, 15.0, it * 10.0) })
    private fun save(store: RouteStore, number: Int, name: String): Saved {
        val from = File(dir, "in.gpx").apply { writeText("gpx") }
        return store.save(Hike.route, from, number, name, Look(), FacePacker.rename(face, name), ByteArray(1), 4.0)
    }

    @Test fun oneNumberForEachShape() {
        val store = RouteStore(dir)
        assertEquals(167220001, store.number(gpx(50.0)))
        assertEquals(167220002, store.number(gpx(51.0)))
        assertEquals(167220001, store.number(gpx(50.0).copy(name = "other name")))
        save(store, 167220001, "One")
        store.delete(167220001)
        assertEquals(167220001, RouteStore(dir).number(gpx(50.0)))
        // Another device gets a watchface of its own for the same route.
        val watch = store.number(gpx(50.0), dev.bandnav.core.Device.WATCH_6)
        assertEquals(167220003, watch)
        assertEquals(watch, RouteStore(dir).number(gpx(50.0), dev.bandnav.core.Device.WATCH_6))
        assertEquals(167220001, store.number(gpx(50.0)))
        assertEquals(167220004, RouteStore(dir).number(gpx(52.0)))
    }

    @Test fun keepsRenamesAndDeletes() {
        val store = RouteStore(dir)
        val a = save(store, 167220001, "Same / name")
        val b = save(store, 167220002, "Same / name")
        assertNotEquals(store.face(a), store.face(b))
        store.rename(167220001, "Śnieżka ..")
        val again = RouteStore(dir)
        val renamed = again.find(167220001)!!
        assertEquals("Śnieżka ..", renamed.name)
        assertEquals("Śnieżka.face", again.face(renamed).name)
        assertFalse(store.face(a).exists())
        assertTrue(String(again.face(renamed).readBytes().copyOfRange(0x68, 0x68 + 12)).startsWith("Śnieżka"))
        assertEquals(Hike.route.metres, renamed.parts.sumOf { it.metres })
        again.delete(167220001)
        assertEquals(listOf(167220002), RouteStore(dir).all.value.map { it.number })
        assertFalse(File(dir, "faces/167220001").exists())
    }

    @Test fun schemesBringTheirLayers() {
        val dark = Look()
        val contrast = dark.with(Schemes.byId("contrast"))
        assertEquals(Look("contrast", streams = false), contrast)
        assertEquals(dark, contrast.with(Schemes.dark))
        assertEquals(Look("light", forest = true, buildings = true), dark.copy(forest = true, buildings = true).with(Schemes.light))
        // Written by the version before buildings.
        assertEquals(Look("osm"), json.decodeFromString<Look>("""{"scheme":"osm","streams":true}"""))
        assertEquals(null, json.decodeFromString<Installed>("""{"id":"a","name":"A","place":"","bytes":1,"mapDate":"","made":1}""").buildings)
    }

    @Test fun safeNames() {
        assertEquals("etc passwd.face", fileName("../../etc/passwd"))
        assertEquals("Hike.face", fileName(String(Character.toChars(0x1F3D4)) + " //"))
        assertEquals("Turbacz 1310.face", fileName("Turbacz  1310"))
        assertEquals(45, fileName("a".repeat(63)).length)
        assertEquals("a b", cleanName("a\nb"))
        assertEquals(63 - 9, bytesLeft("Śnieżka"))
        assertEquals("183 MB|50 MB|1.6 MB|372 KB|4.1 GB", listOf(183_429_439L, 49_600_000, 1_600_000, 372_400, 4_100_000_000).joinToString("|", transform = ::megabytes))
        assertEquals("2 h 05", walkingTime(7500))
    }
}
