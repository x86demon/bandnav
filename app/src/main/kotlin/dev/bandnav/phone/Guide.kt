package dev.bandnav.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import dev.bandnav.core.FaceRoute
import dev.bandnav.core.Follower

/** Follows the route on the band with the GPS of the phone while the band is connected. Positions stay on the phone and are not kept. */
class Guide(private val context: Context, private val step: (Int, Follower.Step) -> Unit, private val pulse: () -> Unit) : LocationListener {
    private val manager = context.getSystemService(LocationManager::class.java)
    private var follower: Follower? = null
    private var number: Int? = null
    private var pace = 0L

    fun allowed() = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED && runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
    fun follows(route: Int) = number == route

    fun follow(route: Int?, face: ByteArray?) {
        stop()
        number = route
        follower = face?.let(FaceRoute::read)?.let(::Follower) ?: return
        ask(1000)
    }

    fun stop() {
        manager.removeUpdates(this)
        follower = null
        number = null
        pace = 0
    }

    /** More often near a turn, seldom on a long way without one: that is most of the energy the phone needs here. */
    @SuppressLint("MissingPermission") // without it there are no alerts, which the user is told
    private fun ask(every: Long) {
        if (every == pace || !allowed()) return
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
        val now = follower ?: return
        val route = number ?: return
        if (location.hasAccuracy() && location.accuracy > 40) return
        val s = now.next(location.latitude, location.longitude)
        step(route, s)
        if (s.alert == Follower.Kind.FINISH) { manager.removeUpdates(this); follower = null; return }
        val seconds = if (s.off > 2000) 20.0 else if (s.offRoute) 5.0 else (s.metres - Follower.WARN_M) / 3
        ask(PACES.last { it <= maxOf(1.0, seconds) } * 1000L)
    }

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private companion object { val PACES = listOf(1, 2, 5, 10, 20) }
}
