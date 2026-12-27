package dev.bandnav.phone

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps BandNav running during a hike and while the band is connected, with a notification that tells so. Android does not start it again by itself. */
class HikeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val hub get() = (application as BandNavApp).hub
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) hub.finish()
        val band = if (listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE).any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        val place = if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        try {
            startForeground(ID, note(hub.state.value), band or place)
        } catch (e: SecurityException) { // a permission was taken away meanwhile
            stopSelf()
            return START_NOT_STICKY
        }
        if (!watching) {
            watching = true
            scope.launch {
                hub.state.map { Triple(it.connection != Connection.OFF || it.walk != null, words(it), it) }.distinctUntilChanged { a, b -> a.first == b.first && a.second == b.second }.conflate().collect { (needed, _, state) ->
                    if (!needed) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
                    else getSystemService(NotificationManager::class.java).notify(ID, note(state))
                    delay(1000)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        hub.finish()
        super.onDestroy()
    }

    private fun note(state: BandState): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("watchface", "Hike and band", NotificationManager.IMPORTANCE_LOW))
        val (title, text) = words(state)
        return NotificationCompat.Builder(this, "watchface")
            .setSmallIcon(R.drawable.notification)
            .setColor(0xFF173D2E.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, if (state.walk != null) "End hike" else "Disconnect", PendingIntent.getService(this, 1, Intent(this, HikeService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val STOP = "stop"
        private const val ID = 900

        fun start(context: Context) { context.startForegroundService(Intent(context, HikeService::class.java)) }

        fun words(s: BandState): Pair<String, String> {
            if (s.walk != null) return (s.next ?: "Looking for your place") to when (s.connection) {
                Connection.ON -> if (s.walk.broadcast) "The band gets the GPS of the phone" else "Band connected"
                Connection.AWAY -> "Band out of reach"
                Connection.CONNECTING -> "Connecting to the band"
                Connection.OFF -> "Hike on the phone"
            }
            val battery = s.facts?.battery?.let { ", battery $it %" }.orEmpty()
            return when (s.connection) {
                Connection.ON -> if (s.next != null) s.next to "Band connected$battery" else "Band connected" to battery.removePrefix(", ").replaceFirstChar { it.uppercase() }.ifEmpty { "Battery unknown" }
                Connection.AWAY -> "Band out of reach" to "BandNav keeps trying. The band navigates alone."
                Connection.CONNECTING -> "Connecting to the band" to "Keep it near the phone."
                Connection.OFF -> "Band not connected" to "The band navigates alone."
            }
        }
    }
}
