package dev.bandnav.phone

import dev.bandnav.core.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class MarkTextTest {
    private fun open(hours: String?, day: Int, time: String) = openText(hours?.let(OpeningHours::parse), LocalDate.of(2024, 1, 1).plusDays(day.toLong()).atTime(java.time.LocalTime.parse(time)))

    @Test fun openWords() {
        assertEquals("Open until 18:30", open("Mo-Fr 08:00-18:30", 0, "12:00"))
        assertEquals("Closed, opens at 08:00", open("Mo-Fr 08:00-18:30", 0, "07:59"))
        assertEquals("Closed, opens Tue 08:00", open("Mo-Fr 08:00-18:30", 0, "18:30"))
        assertEquals("Closed, opens Mon 08:00", open("Mo-Fr 08:00-18:30", 4, "20:00"))
        assertEquals("Open until 01:00", open("Fr 18:00-01:00", 4, "23:00")); assertEquals("Open until 01:00", open("Fr 18:00-01:00", 5, "00:30"))
        assertEquals("Open all night", open("24/7", 2, "12:00"))
        assertEquals("Closed, opens at 13:00", open("08:00-12:00,13:00-17:00", 2, "12:30"))
        assertEquals("Closed", open("off", 2, "12:30")); assertEquals("Hours not known", open("by phone", 0, "12:00")); assertEquals("Hours not known", open(null, 0, "12:00"))
    }

    @Test fun weekWords() {
        assertEquals(listOf("Mon to Fri" to "08:00-18:30", "Sat" to "09:00-14:00", "Sun" to "Closed"), week(OpeningHours.parse("Mo-Fr 08:00-18:30; Sa 09:00-14:00")!!))
        assertEquals(listOf("Every day" to "all day"), week(OpeningHours.parse("24/7")!!))
    }

    @Test fun foodWords() {
        fun words(kind: String, cuisine: String?, brand: String? = null) = Eating(Poi(1, kind, "x", null, 0.0, 0.0, brand, cuisine), 0, 0).words()
        assertEquals("Fast food, burger, chain", words("fast_food", "burger", "B"))
        assertEquals("Milk bar, Polish", words("milk_bar", "milk_bar;polish"))
        assertEquals("Restaurant, fine dining, Czech, ice cream", words("restaurant", "czech;fine_dining;ice_cream;pizza"))
        assertEquals("Cafe", words("cafe", null))
    }

    @Test fun marksInWords() {
        assertEquals("Hiking, some sights, city", Look().marksText())
        assertEquals("None", Look(places = false).marksText())
        assertEquals("Favourites only", Look(sights = emptySet(), favourites = listOf("Lidl")).marksText())
        assertEquals("Everything", Look(sights = Sight.entries.toSet()).marksText())
        assertEquals(emptySet<Sight>(), Look(places = false).wish.sights)
    }

    /** Routes and settings of version 0.8 have none of the new choices. */
    @Test fun olderLook() {
        val old = json.decodeFromString<Look>("""{"scheme":"osm","places":true}""")
        assertEquals(Look("osm"), old)
        assertEquals(old, json.decodeFromString<Look>(json.encodeToString(Look.serializer(), old)))
    }
}
