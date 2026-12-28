package dev.bandnav.phone

import dev.bandnav.core.Follower
import org.junit.Assert.*
import org.junit.Test

class GuideTest {
    private fun step(metres: Double, off: Double = 5.0, offRoute: Boolean = false) = Follower.Step(off, 1000.0, offRoute, 2, metres, null, null, null)

    /** The GPS is most of the energy: it works no more often than the band or the map needs it. */
    @Test fun paceOfTheGps() {
        val far = step(2000.0)
        assertEquals(20, Guide.pace(far, false, null))
        assertEquals(listOf(5, 10, 10), listOf(10, 30, 60).map { Guide.pace(far, false, it) })
        assertEquals(2, Guide.pace(far, true, 30))
        for (refresh in listOf(null, 10, 30, 60)) {
            assertEquals(1, Guide.pace(step(30.0), false, refresh))
            assertEquals(5, Guide.pace(step(500.0, 80.0, true), false, refresh))
        }
        assertEquals(5, Guide.pace(step(90.0), false, 30))
    }
}
