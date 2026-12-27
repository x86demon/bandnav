package dev.bandnav.phone

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

/** The shortest way from one direction to another, -180 to 180. */
fun turnBetween(from: Float, to: Float): Float = (to - from + 540f).mod(360f) - 180f

/** Where the top of the screen points, in degrees from true north. The sensor runs only while on; null without one. */
@Composable
fun compass(on: Boolean, place: Spotted?): Float? {
    val context = LocalContext.current
    val view = LocalView.current
    var heading by remember { mutableStateOf<Float?>(null) }
    // It changes by less than a degree on a whole hike.
    val error = remember(place != null) { place?.let { GeomagneticField(it.lat.toFloat(), it.lon.toFloat(), 0f, System.currentTimeMillis()).declination } ?: 0f }
    LifecycleResumeEffect(on, error) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = if (on) manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) else null
        var smooth: Float? = null
        val listener = object : SensorEventListener {
            private val r = FloatArray(9)
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(r, event.values)
                val now = heading(r, view.display?.rotation ?: Surface.ROTATION_0) + error
                val next = smooth?.let { it + 0.2f * turnBetween(it, now) } ?: now
                smooth = next
                if (heading.let { it == null || kotlin.math.abs(turnBetween(it, next)) >= 2 }) heading = next.mod(360f)
            }
        }
        if (sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onPauseOrDispose { manager.unregisterListener(listener); heading = null }
    }
    return heading
}

/** From the matrix of the sensor. For a phone held upright the back of it tells the direction, because its top points to the sky. */
internal fun heading(r: FloatArray, rotation: Int): Float {
    val (east, north) = when (rotation) {
        Surface.ROTATION_90 -> r[0] to r[3]
        Surface.ROTATION_180 -> -r[1] to -r[4]
        Surface.ROTATION_270 -> -r[0] to -r[3]
        else -> r[1] to r[4]
    }
    val (x, y) = if (hypot(east, north) < 0.5f) -r[2] to -r[5] else east to north
    return (atan2(x, y) * 180 / PI).toFloat().mod(360f)
}
