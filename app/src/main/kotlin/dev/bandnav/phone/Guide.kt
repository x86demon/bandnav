package dev.bandnav.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.SystemClock
import dev.bandnav.core.FaceRoute
import dev.bandnav.core.Follower
import dev.bandnav.core.PhonePlace

/** Where the phone is. course: degrees from north, or null before the first metres. at: milliseconds since the phone started; moved: the same for the last metres walked. */
data class Spotted(val lat: Double, val lon: Double, val course: Float?, val at: Long, val moved: Long)

/** Follows a route with the GPS of the phone, on a hike or while the band is connected. Positions go nowhere but to the band, and only when the user wants that; they are not kept. */
class Guide(private val context: Context, private val refresh: () -> Int, private val step: (Int, Follower.Step, Spotted) -> Unit, private val place: (PhonePlace, Location, Follower.Step) -> Unit, private val pulse: () -> Unit) : LocationListener {
    private val manager = context.getSystemService(LocationManager::class.java)
    private var follower: Follower? = null
    private var number: Int? = null
    private var pace = 0L
    private var grid: PhonePlace? = null
    var route: FaceRoute? = null; private set
    private var demo = false

    private var before: Location? = null
    private var course: Float? = null
    private var moved = 0L
    /** On a hike the phone goes on after the finish too. */
    private var hike = false

    val total get() = route?.total ?: 0.0

    /** The band gets the places, so the phone looks more often. refresh: how often the band gets one, in seconds. */
    var broadcast = false
        set(on) { field = on; again() }
    /** Somebody looks at the map on the phone. */
    var watched = false
        set(on) { if (field != on) { field = on; again() } }

    private fun again() { if (follower != null) { pace = 0; ask(1000) } }

    fun allowed() = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED && runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
    fun follows(route: Int) = number == route

    fun follow(to: Int?, face: ByteArray?, hike: Boolean = false) {
        stop()
        this.hike = hike
        number = to
        val read = face?.let(FaceRoute::read) ?: return
        follower = Follower(read)
        grid = PhonePlace(read)
        route = read
        ask(1000)
    }

    fun stop() {
        manager.removeUpdates(this)
        follower = null
        grid = null
        route = null
        demo = false
        before = null
        course = null
        hike = false
        number = null
        pace = 0
    }

    /** A demo walk: this place on the route instead of the one of the phone, until another route is followed. */
    fun demo(metres: Double) {
        val on = route ?: return
        if (!demo) { demo = true; manager.removeUpdates(this) }
        val (lat, lon) = on.pointAt(metres)
        // The way the route goes there, also right after a jump.
        val (from, to) = on.pointAt(maxOf(0.0, metres - 8)) to on.pointAt(minOf(on.total, metres + 8))
        val way = FloatArray(2).also { Location.distanceBetween(from.first, from.second, to.first, to.second, it) }[1]
        take(Location("demo").apply { latitude = lat; longitude = lon; bearing = way.mod(360f); speed = 1.4f })
    }

    /** More often near a turn, seldom on a long way without one: that is most of the energy the phone needs here. */
    @SuppressLint("MissingPermission") // without it there are no alerts, which the user is told
    private fun ask(every: Long) {
        if (demo || every == pace || !allowed()) return
        pace = every
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, LocationRequest.Builder(every).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build(), context.mainExecutor, this)
        } catch (e: SecurityException) {
            pace = 0
        } catch (e: IllegalArgumentException) { // no GPS in this phone
            pace = 0
        }
    }

    override fun onLocationChanged(location: Location) {
        pulse()
        if (demo || location.hasAccuracy() && location.accuracy > 40) return
        take(location)
    }

    private fun take(location: Location) {
        val now = follower ?: return
        val shown = number ?: return
        val s = now.next(location.latitude, location.longitude)
        if (broadcast) grid?.let { place(it, location, s) }
        turnTo(location)
        step(shown, s, Spotted(location.latitude, location.longitude, course, SystemClock.elapsedRealtime(), moved))
        if (s.alert == Follower.Kind.FINISH && !hike) { manager.removeUpdates(this); follower = null; return }
        ask(pace(s, watched, if (broadcast) refresh() else null) * 1000L)
    }

    /** The GPS knows the direction only of somebody who moves; else it comes from the last metres. */
    private fun turnTo(l: Location) {
        val from = before
        if (l.hasBearing() && l.speed > 0.5f) { course = l.bearing; before = l; moved = SystemClock.elapsedRealtime() }
        else if (from == null) before = l
        else if (from.distanceTo(l) >= 8) { course = from.bearingTo(l).mod(360f); before = l; moved = SystemClock.elapsedRealtime() }
    }

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    companion object {
        private val PACES = listOf(1, 2, 5, 10, 20)

        /** Seconds until the next look at the GPS. refresh: how often the band gets a place, or null when it gets none. */
        fun pace(s: Follower.Step, watched: Boolean, refresh: Int?): Int {
            val seconds = if (s.off > 2000) 20.0 else if (s.offRoute) 5.0 else (s.metres - Follower.WARN_M) / 3
            val most = when {
                watched -> 2.0
                refresh == null -> 20.0
                refresh < 30 || s.offRoute || s.metres < BandHub.NEAR_M -> 5.0
                else -> 10.0
            }
            return PACES.last { it <= maxOf(1.0, minOf(seconds, most)) }
        }
    }
}
