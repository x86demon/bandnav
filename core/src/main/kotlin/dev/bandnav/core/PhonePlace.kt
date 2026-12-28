package dev.bandnav.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Four weather values that carry a place. */
public data class PlaceValues(val air: Int, val uv: Int, val temp: Int, val humidity: Int)

/** Writes the place of the phone, or of a friend who is out of reach, as weather values for a watchface; phone.lua reads them by the same rules. */
public class PhonePlace(route: FaceRoute) {
    private val route = route
    private val left = floor(route.x.min()).toInt() - MARGIN
    private val bottom = floor(route.y.min()).toInt() - MARGIN
    private val unit = maxOf(2, ceil(maxOf(ceil(route.x.max()).toInt() + MARGIN - left, ceil(route.y.max()).toInt() + MARGIN - bottom) / CELLS.toDouble()).toInt())

    private fun x(lon: Double) = ((route.x(lon) - left) / unit).coerceIn(0.0, CELLS.toDouble()).roundToInt()
    private fun y(lat: Double) = ((route.y(lat) - bottom) / unit).coerceIn(0.0, CELLS.toDouble()).roundToInt()

    /** now in unix seconds: the band reads from it how old a place is. Far from the route the place is at the edge. */
    public fun values(lat: Double, lon: Double, now: Long): PlaceValues = pack(x(lon), y(lat) + 10_000 * (now / 10).mod(187))

    /** A friend out of reach was heard last at this time, in unix seconds, and was there. number: 1 to FRIENDS. Watchfaces made before this take it for no place at all. */
    public fun lost(number: Int, lat: Double, lon: Double, heard: Long): PlaceValues = friend(number, x(lon), y(lat), (heard / 180).mod(20))

    public companion object {
        private const val MARGIN = 5000
        private const val CELLS = 9999

        /** As many can be told apart on the band. */
        public const val FRIENDS: Int = 8

        /** This friend is not missing any more. */
        public fun back(number: Int): PlaceValues = friend(number, 0, 0, 20)

        private fun friend(number: Int, x: Int, y: Int, state: Int): PlaceValues {
            require(number in 1..FRIENDS) { "no friend $number" }
            return pack(x, y + 10_000 * ((number - 1) * 24 + state), 89)
        }

        /** The phone stops sending. */
        public fun ended(now: Long): PlaceValues = pack(0, 1_870_000 + now.mod(11))

        private fun pack(air: Int, rest: Int, check: Int = 41): PlaceValues {
            val uv = rest % 960 + 40
            val temp = rest / 960 % 200
            val high = rest / 192_000
            return PlaceValues(air, uv, temp, high * 100 + (3 * air + 7 * uv + 11 * temp + 13 * high + check) % 97)
        }
    }
}
