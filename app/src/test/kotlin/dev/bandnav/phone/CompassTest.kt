package dev.bandnav.phone

import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class CompassTest {
    @Test fun theShortWayRound() {
        assertEquals(20f, turnBetween(350f, 10f), 0.01f)
        assertEquals(-20f, turnBetween(10f, 350f), 0.01f)
        assertEquals(-20f, turnBetween(730f, 350f), 0.01f)
        assertEquals(90f, turnBetween(-360f, 90f), 0.01f)
    }

    /** The columns of the matrix are the sides of the phone in the world: right, top, screen; the rows east, north, up. */
    private fun matrix(course: Double, tilt: Double): FloatArray {
        val a = Math.toRadians(course)
        val t = Math.toRadians(tilt)
        val right = listOf(cos(a), -sin(a), 0.0)
        val top = listOf(sin(a) * cos(t), cos(a) * cos(t), sin(t))
        val screen = listOf(-sin(a) * sin(t), -cos(a) * sin(t), cos(t))
        return FloatArray(9) { listOf(right, top, screen)[it % 3][it / 3].toFloat() }
    }

    @Test fun flatOrUpright() {
        for (course in listOf(0.0, 45.0, 170.0, 300.0)) for (tilt in listOf(0.0, 30.0, 55.0, 70.0, 90.0))
            assertEquals("$course at $tilt", 0f, turnBetween(course.toFloat(), heading(matrix(course, tilt), Surface.ROTATION_0)), 0.1f)
        assertEquals(135f, heading(matrix(45.0, 20.0), Surface.ROTATION_90), 0.1f)
        assertEquals(315f, heading(matrix(45.0, 20.0), Surface.ROTATION_270), 0.1f)
    }

    @Test fun shortReasons() {
        assertEquals("Another app may be using it", reason("No link to the band. It takes only one app at a time: disconnect it in Gadgetbridge, or pause Mi Fitness."))
        assertEquals("Not paired, or Bluetooth is off", reason(BandHub.NO_BAND))
        assertEquals("The band was out of reach for an hour.", reason("The band was out of reach for an hour."))
    }
}
