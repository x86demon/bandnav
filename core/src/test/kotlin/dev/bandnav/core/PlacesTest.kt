package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.cos

class PlacesTest {
    private val monday = LocalDate.of(2024, 1, 1)
    private fun on(text: String, day: Int) = OpeningHours.parse(text)?.on(monday.plusDays(day.toLong()))?.let(OpeningHours::words)
    private fun open(text: String, day: Int, hour: Int, minute: Int = 0) = OpeningHours.parse(text)!!.isOpen(LocalDateTime.of(monday.plusDays(day.toLong()), java.time.LocalTime.of(hour, minute)))

    @Test fun hoursAsWritten() {
        val shop = "Mo-Fr 08:00-18:30; Sa 09:00-14:00; Su,PH off"
        assertEquals(listOf("08:00-18:30", "08:00-18:30", "09:00-14:00", ""), listOf(0, 4, 5, 6).map { on(shop, it) })
        assertEquals("08:00-12:00, 13:00-17:00", on("Mo-Fr 08:00-12:00,13:00-17:00", 2))
        assertEquals("", on("Mo-Fr 08:00-17:00", 6))
        assertEquals("all day", on("24/7", 6))
        assertEquals("all day", on("Mo-Su 00:00-24:00", 3))
        assertEquals("a later rule replaces", "10:00-14:00", on("08:00-20:00; Su 10:00-14:00", 6))
        assertEquals("over the end of the week", listOf("10:00-22:00", ""), listOf(0, 2).map { on("Fr-Mo 10:00-22:00", it) })
        assertEquals("a comma adds", "08:00-10:00, 12:00-14:00", on("Mo-Fr 08:00-10:00, We 12:00-14:00", 2))
        assertEquals("08:00-10:00", on("Mo-Fr 08:00-10:00, We 12:00-14:00", 3))
        assertEquals("06:30-22:00", on("Mo-Sa: 6:30-22:00", 0))
    }

    @Test fun nothingIsBetterThanWrongHours() {
        for (t in listOf("", "Apr-Oct 08:00-18:00", "Mo-Fr 08:00+", "sunrise-sunset", "Mo[1] 10:00-12:00", "call us", "Mo-Fr 8-18", "Mo-PH 08:00-10:00", "25:00-26:00", "08:70-10:00")) assertNull(t, OpeningHours.parse(t))
    }

    @Test fun openNow() {
        assertTrue(open("Mo-Fr 08:00-18:30", 0, 8)); assertFalse(open("Mo-Fr 08:00-18:30", 0, 18, 30)); assertFalse(open("Mo-Fr 08:00-18:30", 5, 12))
        assertTrue("until one at night", open("Fr-Sa 18:00-01:00", 6, 0, 30)); assertFalse(open("Fr-Sa 18:00-01:00", 6, 1)); assertFalse(open("Fr-Sa 18:00-01:00", 0, 0, 30))
        assertTrue(open("24/7", 3, 0)); assertTrue(open("24/7", 3, 23, 59))
    }

    @Test fun toEatInTheOrderOfTheRoute() {
        val route = RouteBuilder.build(Gpx("x", List(201) { GpxPoint(50 + it * 10 / 111320.0, 15.0, 500.0) }), Near(emptyList(), emptyList(), emptyList()))
        fun poi(id: Long, kind: String, x: Double, y: Double, name: String?, cuisine: String? = null) = Poi(id, kind, name, null, 50 + y / 111320, 15 + x / (111320 * cos(Math.toRadians(50.0))), cuisine = cuisine)
        val all = listOf(
            poi(1, "restaurant", 26.0, 1500.0, "Late", "fine_dining"), poi(2, "bakery", -190.0, 200.0, "Early"), poi(3, "cafe", 205.0, 700.0, "Too far"), poi(4, "cafe", 5.0, 700.0, null), poi(5, "supermarket", 5.0, 700.0, "Shop"),
        )
        val got = Places.toEat(route, all)
        assertEquals(listOf(2L, 1L), got.map { it.poi.id })
        assertEquals(200.0, got[0].at.toDouble(), 4.0); assertEquals(190.0, got[0].aside.toDouble(), 1.0); assertEquals(26.0, got[1].aside.toDouble(), 1.0)
        assertTrue(got[1].fine); assertFalse(got[0].fine)
    }
}
