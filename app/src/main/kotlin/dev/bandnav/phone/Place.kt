package dev.bandnav.phone

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** The approximate place of the phone, asked once and never kept. To find a region it stays here; for the weather it goes out rounded. */
object Place {
    class Unknown(message: String) : Exception(message)

    /** Only after the user has allowed the approximate location. */
    @SuppressLint("MissingPermission") // the caller asks; without it the answer is a SecurityException, handled below
    suspend fun find(context: Context, maxAge: Long = 24 * 3600_000L, instead: String = "search for the region"): Location {
        val manager = context.getSystemService(LocationManager::class.java)
        if (!manager.isLocationEnabled) throw Unknown("Location is switched off on this phone. Switch it on, or $instead.")
        val open = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        try {
            for (provider in open) {
                // A day-old place is good enough for a region.
                manager.getLastKnownLocation(provider)?.takeIf { System.currentTimeMillis() - it.time < maxAge }?.let { return it }
            }
            for (provider in open) withTimeoutOrNull(15_000) { ask(context, manager, provider) }?.let { return it }
        } catch (e: SecurityException) {
            throw Unknown(REFUSED)
        }
        throw Unknown("The phone does not know its place now. Try again outside, or $instead.")
    }

    /** The newest place the phone already knows, without a search. Null when there is none, or it is not allowed now. */
    @SuppressLint("MissingPermission")
    fun last(context: Context, maxAge: Long = 24 * 3600_000L): Location? {
        val manager = context.getSystemService(LocationManager::class.java)
        return listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.filter { System.currentTimeMillis() - it.time < maxAge }.maxByOrNull { it.time }
    }

    @SuppressLint("MissingPermission")
    private suspend fun ask(context: Context, manager: LocationManager, provider: String): Location? = suspendCancellableCoroutine { answer ->
        val signal = CancellationSignal()
        answer.invokeOnCancellation { signal.cancel() }
        manager.getCurrentLocation(provider, signal, context.mainExecutor) { if (answer.isActive) answer.resume(it) }
    }

    const val REFUSED = "BandNav may not use your location. Search for the region, or allow it in the settings of the phone."
}
