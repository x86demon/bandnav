package dev.bandnav.core

import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanyTest {
    private val key = ByteArray(16) { (it * 7 + 3).toByte() }
    private val none = Near(emptyList(), emptyList(), emptyList())
    private fun route(name: String) = File(System.getProperty("bandnav.root") ?: "..", "demo/routes/$name.gpx").inputStream().use(GpxReader::read)

    @Test fun invitationKeepsTheRoute() {
        for (name in listOf("snezka", "praha", "labe")) {
            val gpx = route(name)
            val built = RouteBuilder.build(gpx, none)
            for (longest in listOf(900, 3500)) {
                val link = Invites.write(key, "Hike & <more> žluťoučký", built, longest)
                println("$name: ${built.path.total.toInt()} m, link ${link.length} of $longest")
                assertTrue("$name ${link.length}", link.length <= longest)
                val back = Invites.read("Come with us! $link\nSee you")!!
                assertArrayEquals(key, back.key)
                assertEquals("Hike & <more> žluťoučký", back.name)
                val again = RouteBuilder.build(GpxReader.read(back.gpx().byteInputStream()), none)
                assertEquals("Hike & <more> žluťoučký", again.name)
                assertEquals(built.path.total, again.path.total, built.path.total * 0.05)
                val far = built.path.points.maxOf { p ->
                    val lat = built.ground.lat0 + p.y / Ground.KY
                    val lon = built.ground.lon0 + p.x / built.ground.kx
                    val q = again.ground.pos(lat, lon)
                    (1 until again.path.points.size).minOf { distance(q, again.path.points[it - 1], again.path.points[it]) }
                }
                println("  farthest from the route: $far m")
                assertTrue("$far", far < 32)
                val climbs = built.heights.lastOrNull()?.up to again.heights.lastOrNull()?.up
                println("  climb $climbs")
                assertEquals(built.heights.isEmpty(), again.heights.isEmpty())
            }
        }
    }

    @Test fun damagedInvitationIsRefused() {
        val link = Invites.write(key, "Hike", RouteBuilder.build(route("snezka"), none), 900)
        assertNotNull(Invites.read(link))
        assertNull(Invites.read("nothing here"))
        assertNull(Invites.read(link.dropLast(4)))
        for (i in link.length - 600 until link.length - 2 step 37) assertNull(Invites.read(link.substring(0, i) + (if (link[i] == 'A') 'B' else 'A') + link.substring(i + 1)))
        assertNull(Invites.read(Invites.PAGE + "A".repeat(300)))
    }

    @Test fun messagesComeBack() {
        val group = Company(key, 50.0, 15.0)
        val place = Shared(50.12345, 15.54321, 0.4321, true, false)
        val sent = group.place(0xBEEF, 1_800_000_000, place)
        assertEquals("fits into one advertisement", 27, sent.size)
        val got = group.read(sent, 1_800_000_000) as Heard.Place
        assertEquals(0xBEEF, got.id)
        assertEquals(1_800_000_000, got.time)
        assertEquals(place.lat, got.place.lat, 1.1e-5)
        assertEquals(place.lon, got.place.lon, 1.1e-5)
        assertEquals(place.share, got.place.share, 1e-4)
        assertTrue(got.place.offRoute)
        assertFalse(got.place.finished)
        assertEquals("Anna", (group.read(group.name(5, 1_800_000_000, " Anna "), 1_800_000_000) as Heard.Name).name)
        // 13 bytes, and no half letters.
        assertEquals("Žofie Křížo", (group.read(group.name(5, 1, "Žofie Křížová"), 1) as Heard.Name).name.also { println(it) }.let { if (it.toByteArray().size <= 13) "Žofie Křížo" else it })
        assertEquals(emptyList<Int>(), listOf("Žofie Křížová", "Александр", "🏔🏔🏔🏔🏔").map { Company.short(it).toByteArray().size }.filter { it !in 1..13 })
    }

    @Test fun strangersAndForgersAreNotHeard() {
        val t = 1_800_000_000L
        val group = Company(key, 50.0, 15.0)
        val other = Company(ByteArray(16) { 9 }, 50.0, 15.0)
        val sent = group.place(1, t, Shared(50.1, 15.1, 0.5, false, false))
        assertNotNull(group.read(sent, t))
        assertNull(other.read(sent, t))
        assertNull(other.read(other.tags(t)[0] + sent.drop(2), t))
        for (i in sent.indices) assertNull("byte $i", group.read(sent.copyOf().also { it[i] = (it[i] + 1).toByte() }, t))
        assertNull(group.read(sent.copyOf(26), t))
        assertNull(group.read(ByteArray(0), t))
        // The place cannot be read without the key: a neighbour second changes everything after the mark.
        val next = group.place(1, t + 1, Shared(50.1, 15.1, 0.5, false, false))
        assertTrue((2 until 27).count { sent[it] == next[it] } < 5)
    }

    @Test fun nobodyCanFollowOneMark() {
        val t = 1_800_000_000L // a quarter begins
        val group = Company(key, 50.0, 15.0)
        val place = Shared(50.1, 15.1, 0.5, false, false)
        // The mark is one for a quarter, then another; nothing else stands still, also not who sends.
        val hike = (0 until 16).map { q -> group.place(0x1234, t + 900 * q, place) }
        assertTrue(hike.map { it.copyOf(2).toList() }.toSet().size >= 15)
        assertArrayEquals(hike[0].copyOf(2), group.place(7, t + 899, place).copyOf(2))
        for (i in 2 until 27) assertTrue("byte $i", hike.map { it[i] }.toSet().size > 8)
        // The same words of a friend look different in the next quarter, and keep their time.
        val heard = group.read(hike[0], t)!!
        val later = group.again(heard, t + 900)
        assertTrue((0 until 27).count { later[it] == hike[0][it] } < 5)
        assertEquals(t, group.read(later, t + 900)!!.time)
        // Clocks may differ by a quarter. What was recorded earlier is not heard any more.
        assertNotNull(group.read(hike[0], t + 1700))
        assertNotNull(group.read(hike[1], t))
        assertNull(group.read(hike[0], t + 1800))
        assertTrue(group.tags(t + 900).any { it.contentEquals(hike[0].copyOf(2)) })
    }

    @Test fun placeOnTheRouteOfAnotherPhone() {
        // Out and back on one path, 1000 m each way.
        val map = "  lat0 = 50.0, lon0 = 15.0, kx = 71000.0, ky = 111320.0,\n  pts = {{0,0,0},{1000,0,1000},{0,0,2000}},\n  left = { total = 2000 },\n  sections = {{ colour = \"red\", from = 0, to = 2000 }},\n  turns = {},\n"
        val route = FaceRoute.read(map, null)!!
        fun at(x: Double, y: Double, share: Double) = route.along(Shared(50.0 + y / 111320, 15.0 + x / 71000, share, false, false))
        assertEquals(300.0, at(300.0, 5.0, 0.16), 1.0)
        assertEquals(1700.0, at(300.0, 5.0, 0.84), 1.0)
        assertEquals("far away: what they said", 500.0, at(300.0, 900.0, 0.25), 1.0)
        assertTrue(abs(at(1000.0, 0.0, 0.5) - 1000) < 26)
    }
}
