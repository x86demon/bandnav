package dev.bandnav.phone

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Hands a finished file to Gadgetbridge. Its FileInstallerActivity takes ACTION_SEND with any type and finds the band itself. */
object Sender {
    const val AUTHORITY = "dev.bandnav.phone.faces"
    const val WEATHER = "nodomain.freeyourgadget.gadgetbridge.ACTION_GENERIC_WEATHER"
    private val APPS = listOf(
        "nodomain.freeyourgadget.gadgetbridge", "nodomain.freeyourgadget.gadgetbridge.nightly", "nodomain.freeyourgadget.gadgetbridge.nightly_nopebble",
    )

    /** False when Gadgetbridge is not installed or does not take files. */
    fun send(activity: Activity, file: File): Boolean {
        val uri = FileProvider.getUriForFile(activity, AUTHORITY, file)
        val intent = Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri)
        // The right to read goes with this one intent and ends with the screen that got it.
        intent.clipData = ClipData.newRawUri(null, uri)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val target = installer(activity, intent) ?: return false
        return try { activity.startActivity(intent.setClassName(target.first, target.second)); true } catch (e: ActivityNotFoundException) { false }
    }

    /** Gives the weather to every Gadgetbridge on the phone. False when there is none. Whether it reaches the band is not known. */
    fun weather(context: Context, json: String): Boolean {
        val installed = APPS.filter { app -> runCatching { context.packageManager.getPackageInfo(app, 0) }.isSuccess }
        for (app in installed) context.sendBroadcast(Intent(WEATHER).setPackage(app).putExtra("WeatherJson", json))
        return installed.isNotEmpty()
    }

    private fun installer(context: Context, intent: Intent): Pair<String, String>? = APPS.firstNotNullOfOrNull { app ->
        context.packageManager.queryIntentActivities(Intent(intent).setPackage(app), 0).map { it.activityInfo }
            .firstOrNull { it.exported && it.name.endsWith(".FileInstallerActivity") }?.let { it.packageName to it.name }
    }
}
