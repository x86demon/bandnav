package dev.bandnav.phone

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps a download and its preparation going while the app is not on the screen. */
class RegionWorker(context: Context, private val params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = coroutineScope {
        val id = params.inputData.getString("id") ?: return@coroutineScope Result.failure()
        val regions = (applicationContext as BandNavApp).regions
        // Not allowed when the work starts again in the background; then it runs without a notification.
        val visible = runCatching { setForeground(info(id, regions.jobs.value[id])) }.isSuccess
        val notes = launch {
            if (visible) regions.jobs.map { it[id] }.conflate().collect { job ->
                if (job != null) applicationContext.getSystemService(NotificationManager::class.java).notify(note(id), info(id, job).notification)
                delay(1000)
            }
        }
        try {
            if (regions.run(id, runAttemptCount) == Regions.Outcome.DONE) Result.success() else Result.retry()
        } finally {
            notes.cancel()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = info(params.inputData.getString("id").orEmpty(), null)

    private fun info(id: String, job: Job?): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("regions", "Map regions", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(applicationContext, 0, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(applicationContext, "regions")
            .setSmallIcon(R.drawable.notification)
            .setColor(0xFF173D2E.toInt())
            .setContentTitle(job?.name ?: "Map region")
            .setContentText(job?.let(::stageText) ?: "Starting")
            .setProgress(1000, job?.let { (progress(it) * 1000).toInt() } ?: 0, job == null || job.stage == Stage.WAITING || job.stage == Stage.CHECKING)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        return ForegroundInfo(note(id), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun note(id: String) = 1000 + (id.hashCode() and 0xFFFF)
}

fun progress(job: Job): Float = if (job.stage == Stage.PREPARING) job.share else if (job.bytes > 0) job.done.toFloat() / job.bytes else 0f

fun stageText(job: Job): String = when (job.stage) {
    Stage.WAITING -> if (job.mobileData || job.checked) "Waiting for the network" else "Waiting for Wi-Fi"
    Stage.LOADING -> "${megabytes(job.done)} of ${megabytes(job.bytes)}"
    Stage.CHECKING -> "Checking the download"
    Stage.PREPARING -> "Preparing the map, ${(job.share * 100).toInt()} %"
    Stage.PAUSED -> if (job.checked) "Paused, the download is complete" else "Paused at ${megabytes(job.done)} of ${megabytes(job.bytes)}"
    Stage.FAILED -> job.problem ?: "Stopped"
}
