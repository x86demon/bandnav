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

/** Keeps BandNav running while the band is connected, with a notification that tells so. Android does not start it again by itself. */
class HikeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val hub get() = (application as BandNavApp).hub
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) hub.disconnect()
        val place = if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        try {
            startForeground(ID, note(hub.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or place)
        } catch (e: SecurityException) { // a permission was taken away meanwhile
            stopSelf()
            return START_NOT_STICKY
        }
        if (!watching) {
            watching = true
            scope.launch {
                hub.state.map { Triple(it.connection, words(it), it) }.distinctUntilChanged { a, b -> a.first == b.first && a.second == b.second }.conflate().collect { (connection, _, state) ->
                    if (connection == Connection.OFF) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
                    else getSystemService(NotificationManager::class.java).notify(ID, note(state))
                    delay(1000)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        hub.disconnect()
        super.onDestroy()
    }

    private fun note(state: BandState): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("watchface", "Band connection", NotificationManager.IMPORTANCE_LOW))
        val (title, text) = words(state)
        return NotificationCompat.Builder(this, "watchface")
            .setSmallIcon(R.drawable.notification)
            .setColor(0xFF173D2E.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, "Disconnect", PendingIntent.getService(this, 1, Intent(this, HikeService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE))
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
