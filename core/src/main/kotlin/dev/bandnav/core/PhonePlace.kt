package dev.bandnav.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Four weather values that carry a place. */
public data class PlaceValues(val air: Int, val uv: Int, val temp: Int, val humidity: Int)

/** Writes the place of the phone as weather values for a watchface; phone.lua reads them by the same rules. */
public class PhonePlace(route: FaceRoute) {
    private val route = route
    private val left = floor(route.x.min()).toInt() - MARGIN
    private val bottom = floor(route.y.min()).toInt() - MARGIN
    private val unit = maxOf(2, ceil(maxOf(ceil(route.x.max()).toInt() + MARGIN - left, ceil(route.y.max()).toInt() + MARGIN - bottom) / CELLS.toDouble()).toInt())

    /** now in unix seconds: the band reads from it how old a place is. Far from the route the place is at the edge. */
    public fun values(lat: Double, lon: Double, now: Long): PlaceValues {
        val x = ((route.x(lon) - left) / unit).coerceIn(0.0, CELLS.toDouble()).roundToInt()
        val y = ((route.y(lat) - bottom) / unit).coerceIn(0.0, CELLS.toDouble()).roundToInt()
        return pack(x, y + 10_000 * (now / 10).mod(187))
    }

    public companion object {
        private const val MARGIN = 5000
        private const val CELLS = 9999

        /** The phone stops sending. */
        public fun ended(now: Long): PlaceValues = pack(0, 1_870_000 + now.mod(11))

        private fun pack(air: Int, rest: Int): PlaceValues {
            val uv = rest % 960 + 40
            val temp = rest / 960 % 200
            val high = rest / 192_000
            return PlaceValues(air, uv, temp, high * 100 + (3 * air + 7 * uv + 11 * temp + 13 * high + 41) % 97)
        }
    }
}
