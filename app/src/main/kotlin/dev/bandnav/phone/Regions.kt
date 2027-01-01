package dev.bandnav.phone

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dev.bandnav.core.Box
import dev.bandnav.core.GpxPoint
import dev.bandnav.core.Near
import dev.bandnav.core.RegionException
import dev.bandnav.core.RegionFile
import dev.bandnav.core.RegionShrinker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** A region ready for use. mapDate is the day of the OpenStreetMap data. buildings, streets and shops are null when it was prepared without them. */
@Serializable data class Installed(val id: String, val name: String, val place: String, val bytes: Long, val mapDate: String, val made: Long, val buildings: Int? = null, val streets: Int? = null, val shops: Boolean? = null)

enum class Stage { WAITING, LOADING, CHECKING, PREPARING, PAUSED, FAILED }

/** A region on its way to the phone. Kept in a file, so that it goes on after the app was closed. */
@Serializable data class Job(
    val id: String, val name: String, val place: String, val source: String, val url: String, val bytes: Long, val etag: String?, val md5: String,
    val mobileData: Boolean, val stage: Stage = Stage.WAITING, val done: Long = 0, val share: Float = 0f, val problem: String? = null, val checked: Boolean = false,
) {
    val active get() = stage != Stage.PAUSED && stage != Stage.FAILED
}

/** The day of the map data, from the name of a file on the server; empty when it has none. */
fun mapDate(url: String): String = Regex("-(\\d{2})(\\d{2})(\\d{2})\\.osm\\.pbf$").find(url)?.destructured?.let { (y, m, d) -> "20$y-$m-$d" }.orEmpty()

/** Nothing to gain from a download: the same map, prepared with everything BandNav keeps today. */
fun Installed.isNewest(remote: Remote): Boolean = mapDate.isNotEmpty() && mapDate == mapDate(remote.url) && buildings != null && streets != null && shops != null

class Regions(private val context: Context, files: File) {
    private val regions = File(files, "regions").apply { mkdirs() }
    private val downloads = File(files, "downloads").apply { mkdirs() }
    private val indexFile = File(files, "index-v1.json")
    private val work = WorkManager.getInstance(context)
    private val indexLock = Mutex()
    private val shrinkLock = Mutex()
    private val locks = ConcurrentHashMap<String, Mutex>()
    @Volatile private var loaded: RegionIndex? = null
    private var asked = false // whether this run of the app has tried to renew the list

    private val installedFlow = MutableStateFlow(load<Installed>(regions).filter { File(regions, slug(it.id) + ".region").exists() }.sortedBy { it.name })
    val installed: StateFlow<List<Installed>> = installedFlow
    private val jobsFlow = MutableStateFlow(load<Job>(downloads).associate { it.id to it.copy(stage = if (it.active) Stage.WAITING else it.stage, done = part(it.id).length()) })
    val jobs: StateFlow<Map<String, Job>> = jobsFlow

    init { for (j in jobsFlow.value.values) if (j.active) enqueue(j, ExistingWorkPolicy.KEEP) }

    /** Loaded once; a month later a new list is fetched when there is a network. */
    suspend fun index(): RegionIndex = withContext(Dispatchers.IO) {
        indexLock.withLock {
            val old = !asked && System.currentTimeMillis() - indexFile.lastModified() > TimeUnit.DAYS.toMillis(30)
            loaded?.takeIf { !old } ?: run {
                if (!indexFile.exists() || old) try {
                    asked = indexFile.exists()
                    val text = Downloader().text(Downloader.INDEX, 30_000_000)
                    RegionIndex.parse(text) // a broken list never replaces a good one
                    write(indexFile, text.toByteArray())
                } catch (e: Exception) {
                    if (!indexFile.exists()) throw DownloadException("BandNav could not load the list of regions. Check the network and try again.")
                }
                RegionIndex.parse(indexFile.readText()).also { loaded = it }
            }
        }
    }

    /** The map around a route. A long route is read in pieces, so that the empty land between its ends is not. */
    suspend fun near(points: List<GpxPoint>, ids: List<String>): Near = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext Near(emptyList(), emptyList(), emptyList())
        val boxes = pieces(points).map(Box::around)
        Near.join(ids.flatMap { id -> RegionFile(File(regions, slug(id) + ".region")).use { file -> boxes.map(file::near) } })
    }

    suspend fun find(region: Region): Remote = withContext(Dispatchers.IO) { Downloader().find(region.url) }

    fun onMobileData(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val now = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return !now.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** Null when there is room, or a sentence for the user. */
    fun noRoom(bytes: Long, whole: Long = bytes): String? {
        // What is still to load, then for the whole region its temporary files (nine tenths) and the finished file beside it, and a reserve.
        val needed = bytes + whole * 13 / 10 + 50_000_000
        val free = downloads.usableSpace
        return if (free >= needed) null else "Not enough space: about ${megabytes(needed)} needed for a moment, ${megabytes(free)} free."
    }

    fun start(region: Region, remote: Remote, place: String, mobileData: Boolean) {
        if (jobsFlow.value[region.id]?.active == true) return
        val old = jobsFlow.value[region.id]
        if (old != null && old.url != remote.url) part(region.id).delete()
        val job = Job(region.id, region.name, place, region.url, remote.url, remote.bytes, remote.etag, remote.md5, mobileData, done = part(region.id).length())
        set(job)
        enqueue(job, ExistingWorkPolicy.REPLACE)
    }

    fun pause(id: String) {
        change(id) { it.copy(stage = Stage.PAUSED, problem = null) }
        work.cancelUniqueWork(name(id))
    }

    fun resume(id: String, mobileData: Boolean? = null) {
        change(id) { it.copy(stage = Stage.WAITING, problem = null, mobileData = mobileData ?: it.mobileData) }
        jobsFlow.value[id]?.let { enqueue(it, ExistingWorkPolicy.REPLACE) }
    }

    fun cancel(id: String) {
        work.cancelUniqueWork(name(id))
        jobsFlow.update { it - id }
        file(id).delete()
        part(id).delete()
    }

    fun delete(id: String) {
        installedFlow.update { all -> all.filter { it.id != id } }
        File(regions, slug(id) + ".json").delete()
        File(regions, slug(id) + ".region").delete()
    }

    enum class Outcome { DONE, AGAIN }

    /** Downloads, checks and prepares one region. Called by RegionWorker; stops when that is cancelled. */
    suspend fun run(id: String, attempt: Int): Outcome = locks.getOrPut(id) { Mutex() }.withLock {
        coroutineScope {
            val downloader = Downloader()
            val stopped = AtomicBoolean()
            val watch = launch { try { awaitCancellation() } finally { stopped.set(true); downloader.abort() } }
            try {
                withContext(Dispatchers.IO) { steps(id, downloader, stopped::get) }
                Outcome.DONE
            } catch (e: CancellationException) {
                // Stopped by the system, such as when Wi-Fi is gone. Preparing goes on without a network.
                step(id) { it.copy(stage = Stage.WAITING) }
                jobsFlow.value[id]?.takeIf { it.active && it.checked }?.let { enqueue(it, ExistingWorkPolicy.REPLACE) }
                throw e
            } catch (e: IOException) {
                if (stopped.get()) { step(id) { it.copy(stage = Stage.WAITING) }; throw CancellationException("stopped") }
                val gone = part(id).length() == 0L && attempt >= 5
                val room = jobsFlow.value[id]?.let { noRoom(it.bytes - part(id).length(), it.bytes) }
                when {
                    room != null -> { fail(id, room); Outcome.DONE }
                    gone || attempt >= 20 -> { fail(id, "The connection keeps breaking. Try again later."); Outcome.DONE }
                    else -> { step(id) { it.copy(stage = Stage.WAITING) }; Outcome.AGAIN }
                }
            } catch (e: RegionException) {
                fail(id, e.message!!)
                part(id).delete()
                Outcome.DONE
            } catch (e: DownloadException) {
                fail(id, e.message!!)
                Outcome.DONE
            } catch (e: OutOfMemoryError) {
                fail(id, "This region needs more memory than this phone gives to an app.")
                part(id).delete()
                Outcome.DONE
            } finally {
                watch.cancel()
            }
        }
    }

    private suspend fun steps(id: String, downloader: Downloader, stopped: () -> Boolean) {
        val part = part(id)
        var job = jobsFlow.value[id] ?: return
        if (!job.active) return
        var tries = 0
        while (!job.checked) {
            noRoom(job.bytes - part.length(), job.bytes)?.let { throw DownloadException(it) }
            step(id) { it.copy(stage = Stage.LOADING, problem = null) }
            try {
                downloader.fetch(Remote(job.url, job.bytes, job.etag, job.md5), part, { done -> show(id) { it.copy(done = done) } }, stopped)
                if (stopped()) throw CancellationException("stopped")
                step(id) { it.copy(stage = Stage.CHECKING, done = job.bytes) }
                val sum = md5(part, stopped)
                if (stopped()) throw CancellationException("stopped")
                if (sum == job.md5) { step(id) { it.copy(checked = true) }; break }
                part.delete()
                if (tries++ > 0) throw DownloadException("The download arrived damaged twice. Try again later.")
            } catch (e: ChangedException) {
                part.delete()
                if (tries++ > 2) throw IOException("the file keeps changing")
                val now = downloader.find(job.source)
                step(id) { it.copy(url = now.url, bytes = now.bytes, etag = now.etag, md5 = now.md5, done = 0) }
            }
            job = jobsFlow.value[id] ?: return
        }
        // One at a time: preparing takes a lot of memory.
        shrinkLock.withLock {
            step(id) { it.copy(stage = Stage.PREPARING, share = 0f) }
            val began = System.nanoTime()
            var peak = 0L
            val out = File(regions, slug(id) + ".region")
            val info = RegionShrinker().shrink(part, out, { share ->
                peak = maxOf(peak, Runtime.getRuntime().run { totalMemory() - freeMemory() })
                show(id) { it.copy(share = share) }
            }, stopped)
            Log.i("BandNav", "prepared ${job.id}: ${(System.nanoTime() - began) / 1_000_000_000} s, ${peak / 1_000_000} MB heap, ${info.bytes} bytes")
            val date = mapDate(job.url)
            val done = Installed(id, job.name, job.place, info.bytes, date, System.currentTimeMillis(), info.buildings, info.streets, info.shops.takeIf { it })
            write(File(regions, slug(id) + ".json"), json.encodeToString(done).toByteArray())
            installedFlow.update { all -> (all.filter { it.id != id } + done).sortedBy { it.name } }
        }
        part.delete()
        file(id).delete()
        jobsFlow.update { it - id }
    }

    private fun fail(id: String, text: String) = change(id) { it.copy(stage = Stage.FAILED, problem = text) }

    /** Progress is only shown; a change of stage is also written down. */
    private fun show(id: String, change: (Job) -> Job) = jobsFlow.update { all -> all[id]?.takeIf { it.active }?.let { all + (id to change(it)) } ?: all }

    /** A change made by the work itself: never brings back a job that was paused or removed in the meantime. */
    @Synchronized private fun step(id: String, change: (Job) -> Job) {
        if (jobsFlow.value[id]?.active == true) change(id, change)
    }

    @Synchronized private fun change(id: String, change: (Job) -> Job) {
        val old = jobsFlow.value[id] ?: return
        set(change(old))
    }

    @Synchronized private fun set(job: Job) {
        write(file(job.id), json.encodeToString(job).toByteArray())
        jobsFlow.update { it + (job.id to job) }
    }

    private fun enqueue(job: Job, policy: ExistingWorkPolicy) {
        // Nothing is left to load once the file is checked.
        val network = if (job.checked) NetworkType.NOT_REQUIRED else if (job.mobileData) NetworkType.CONNECTED else NetworkType.UNMETERED
        work.enqueueUniqueWork(
            name(job.id), policy,
            OneTimeWorkRequestBuilder<RegionWorker>().setInputData(workDataOf("id" to job.id))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS).build(),
        )
    }

    private fun name(id: String) = "region-$id"
    private fun part(id: String) = File(downloads, slug(id) + ".osm.pbf")
    private fun file(id: String) = File(downloads, slug(id) + ".json")
    private inline fun <reified T> load(dir: File) =
        dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f -> runCatching { json.decodeFromString<T>(f.readText()) }.getOrNull() }

    companion object {
        private const val PIECE = 0.15 // degrees, about 17 km

        /** Cuts a route into parts that share their ends. */
        fun pieces(points: List<GpxPoint>): List<List<GpxPoint>> = buildList {
            var from = 0
            var south = 90.0
            var north = -90.0
            var west = 180.0
            var east = -180.0
            for ((i, p) in points.withIndex()) {
                south = minOf(south, p.lat); north = maxOf(north, p.lat)
                west = minOf(west, p.lon); east = maxOf(east, p.lon)
                if (i == points.lastIndex || north - south > PIECE || east - west > PIECE * 1.6) {
                    add(points.subList(from, i + 1))
                    from = i
                    south = p.lat; north = p.lat; west = p.lon; east = p.lon
                }
            }
        }

        /** The id comes from the net: only simple characters go into a file name. */
        private fun slug(id: String) = id.map { if (it in 'a'..'z' || it in '0'..'9' || it == '-') it else '_' }.joinToString("")
    }
}
