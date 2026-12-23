package dev.bandnav.phone

import android.Manifest
import android.app.ActivityManager
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.bandnav.core.Schemes
import dev.bandnav.core.Trail
import java.io.IOException
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Progress of one region with its controls. */
@Composable
fun JobProgress(job: Job, regions: Regions) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Column {
        Text(job.name, style = Type.heading)
        Text(stageText(job), color = if (job.stage == Stage.FAILED) hues.alert else hues.muted)
    }
    if (job.stage != Stage.FAILED) ProgressLine(progress(job), job.active)
    if (job.stage == Stage.LOADING || job.stage == Stage.PREPARING) Text("You can leave the app. This goes on in the background.", color = hues.muted, style = Type.small)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (job.active) QuietButton("Pause", Icons.pause, Modifier.weight(1f)) { regions.pause(job.id) }
        else QuietButton(if (job.stage == Stage.FAILED) "Try again" else "Go on", if (job.stage == Stage.FAILED) Icons.refresh else Icons.play, Modifier.weight(1f)) { regions.resume(job.id) }
        QuietButton("Cancel", null, Modifier.weight(1f), hues.muted) { regions.cancel(job.id) }
    }
}

@Composable
fun RegionsScreen(regions: Regions, installed: List<Installed>, jobs: Map<String, Job>, go: (Screen) -> Unit, browse: () -> Unit) {
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<Region?>(null) }
    var deleting by remember { mutableStateOf<Installed?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var why by rememberSaveable { mutableStateOf(false) }
    var looking by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var here by remember { mutableStateOf<String?>(null) }
    fun look() {
        if (looking) return
        looking = true
        problem = null
        here = null
        scope.launch {
            try {
                val place = Place.find(context)
                val index = regions.index()
                val region = withContext(Dispatchers.Default) { index.at(place.latitude, place.longitude) }
                when {
                    region == null -> problem = "There is no region for this place."
                    regions.installed.value.any { it.id == region.id } -> here = "You are in ${region.name}. Its map is on this phone."
                    regions.jobs.value[region.id] != null -> here = "You are in ${region.name}. Its map is on the way."
                    else -> update = region
                }
            } catch (e: Place.Unknown) {
                problem = e.message
            } catch (e: DownloadException) {
                problem = e.message
            } finally {
                looking = false
            }
        }
    }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes -> if (yes) look() else problem = Place.REFUSED }
    Box(Modifier.fillMaxSize().background(hues.ground)) { Column(Modifier.fillMaxSize()) {
        PageTitle("Maps") { SoftIcon(Icons.target, if (looking) "Looking for your region" else "Use my location") {
            if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) look() else why = true
        } }
        // Above the list: a line put into it could stay hidden over the first card.
        val line = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }
        problem?.let { Note(Icons.warning, it, hues.alert, line) }
        here?.let { Note(Icons.check, it, hues.tint, line) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 128.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(jobs.values.toList(), { "job " + it.id }) { Card(Modifier.animateItem()) { JobProgress(it, regions) } }
            if (installed.isEmpty() && jobs.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(20.dp, 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    TrailSign(Trail.GREEN, width = 84.dp, height = 62.dp)
                    Text("No regions yet", Modifier.padding(top = 24.dp), style = Type.title)
                    Text("Open a GPX and BandNav finds the region of your hike. Or choose one now, while you have Wi-Fi.", Modifier.padding(top = 8.dp), color = hues.muted, textAlign = TextAlign.Center)
                }
            }
            items(installed, { it.id }) { r ->
                Card(Modifier.animateItem()) {
                    Text(r.name, style = Type.heading)
                    Text(r.place, color = hues.muted)
                    Text(listOfNotNull(megabytes(r.bytes), mapDay(r.mapDate)?.let { "map of $it" }).joinToString(", "), Modifier.padding(top = 6.dp), style = Type.strong)
                    downloadedToday(r.made)?.let { Note(Icons.check, "The newest map, downloaded today at $it", hues.tint, Modifier.padding(top = 6.dp)) }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        QuietButton("Update", Icons.refresh, Modifier.weight(1f), enabled = jobs[r.id]?.active != true && !checking) {
                            checking = true
                            problem = null
                            here = null
                            scope.launch {
                                try {
                                    val region = regions.index()[r.id]
                                    // Without an answer the question itself tells what is wrong.
                                    val remote = try { region?.let { regions.find(it) } } catch (e: IOException) { null }
                                    if (remote != null && r.isNewest(remote)) here = "You already have the newest map of ${r.name}." else update = region
                                } catch (e: DownloadException) {
                                    problem = e.message
                                } finally {
                                    checking = false
                                }
                            }
                        }
                        QuietButton("Delete", Icons.trash, Modifier.weight(1f), hues.alert) { deleting = r }
                    }
                }
            }
            if (installed.isNotEmpty()) item { Note(Icons.info, "Maps use ${megabytes(installed.sumOf { it.bytes })}. You need them only to make or change a watchface.", modifier = Modifier.padding(8.dp)) }
        }
    }
        MainBar(Screen.REGIONS, go, Icons.search, "Find", "Find a region", browse)
    }
    if (why) AlertDialog(
        { why = false },
        confirmButton = { TextButton({ why = false; allow.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }) { Text("Go on", style = Type.strong) } },
        dismissButton = { TextButton({ why = false }) { Text("Not now", style = Type.strong) } },
        title = { Text("Use your location?") },
        text = { Text("BandNav compares your approximate place with the borders of the regions, only on this phone, and does not keep it.") },
        shape = RoundedCornerShape(28.dp), containerColor = hues.card,
    )
    update?.let { AskFor(it, regions) { update = null } }
    deleting?.let { r ->
        AlertDialog(
            { deleting = null },
            confirmButton = { TextButton({ regions.delete(r.id); deleting = null }) { Text("Delete", color = hues.alert, style = Type.strong) } },
            dismissButton = { TextButton({ deleting = null }) { Text("Keep", style = Type.strong) } },
            title = { Text("Delete this region?") },
            text = { Text("${r.name} frees ${megabytes(r.bytes)}. Your routes stay. To change their colours you need the region again.") },
            shape = RoundedCornerShape(28.dp), containerColor = hues.card,
        )
    }
}

/** The time of a download of today, else null. */
fun downloadedToday(made: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String? {
    val at = Instant.ofEpochMilli(made).atZone(zone)
    return if (at.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()) at.format(DateTimeFormatter.ofPattern("HH:mm")) else null
}

private fun mapDay(date: String): String? = runCatching { LocalDate.parse(date).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) }.getOrNull()

/** Asks the server for the size of one region, then the user. */
@Composable
fun AskFor(region: Region, regions: Regions, close: () -> Unit) {
    var missing by remember(region) { mutableStateOf(Missing(listOf(region))) }
    var turn by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(region, turn) {
        missing = try {
            Missing(listOf(region), mapOf(region.id to regions.find(region)))
        } catch (e: IOException) {
            Missing(listOf(region), problem = "No connection to the map server. Check the network.")
        } catch (e: DownloadException) {
            Missing(listOf(region), problem = e.message)
        }
    }
    MapSheet(listOf(region), missing, regions, close, { missing = Missing(listOf(region)); turn++ }, { mobile ->
        scope.launch { regions.start(region, missing.remotes.getValue(region.id), regions.index().place(region), mobile); close() }
    })
}

/** Asks before downloading: what, how large, and over which network. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapSheet(wanted: List<Region>, missing: Missing, regions: Regions, close: () -> Unit, retry: () -> Unit, load: (Boolean) -> Unit, more: @Composable () -> Unit = {}) {
    val h = hues
    val bytes = missing.bytes
    val mobile = remember(missing) { regions.onMobileData() }
    val noRoom = remember(missing) { bytes?.let(regions::noRoom) }
    val memory = LocalContext.current.getSystemService(ActivityManager::class.java).largeMemoryClass
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = h.card, shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(24.dp, 0.dp, 24.dp, 16.dp), Arrangement.spacedBy(14.dp)) {
            Text(if (wanted.size == 1) "Download this map?" else "Download these maps?", style = Type.title)
            for (r in wanted) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(h.ground).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(r.name, style = Type.strong)
                    r.local?.let { Text(it, color = h.muted, style = Type.small) }
                }
                val size = missing.remotes[r.id]?.bytes
                if (size != null) Text(megabytes(size), style = Type.heading)
                else if (missing.problem == null) CircularProgressIndicator(Modifier.size(24.dp), color = h.tint, strokeWidth = 3.dp)
            }
            missing.problem?.let { Note(Icons.warning, it, h.alert) }
            noRoom?.let { Note(Icons.warning, it, h.alert) }
            if (missing.remotes.values.any { it.bytes / 1_000_000 > memory * 0.8 }) Note(Icons.warning, "This is a large region. Preparing it may need more memory than this phone gives to an app.", h.alert)
            if (mobile && bytes != null) Note(Icons.warning, "You are on mobile data. This download can be expensive.", h.alert)
            Note(Icons.phone, "BandNav keeps only what it can draw, and names of places, about a third of the size. This takes a few minutes.")
            Note(Icons.info, "The map server sees which region you download, never your route.")
            if (missing.problem != null) MainButton("Try again", Icons.refresh, Modifier.fillMaxWidth(), action = retry)
            else if (mobile && bytes != null && noRoom == null) {
                MainButton("Download on Wi-Fi later", Icons.download, Modifier.fillMaxWidth()) { load(false) }
                QuietButton("Use mobile data, ${megabytes(bytes)}", modifier = Modifier.fillMaxWidth()) { load(true) }
            } else MainButton(if (bytes == null) "Asking for the size" else "Download ${megabytes(bytes)}", if (bytes == null) null else Icons.download, Modifier.fillMaxWidth(), enabled = bytes != null && noRoom == null) { load(false) }
            more()
        }
    }
}

/** All regions of Geofabrik, by name. */
@Composable
fun BrowseScreen(regions: Regions, installed: List<Installed>, jobs: Map<String, Job>, back: () -> Unit) {
    var words by rememberSaveable { mutableStateOf("") }
    var index by remember { mutableStateOf<RegionIndex?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    var found by remember { mutableStateOf(emptyList<Pair<Region, String>>()) }
    var chosen by remember { mutableStateOf<Region?>(null) }
    LaunchedEffect(turn) { problem = null; try { index = regions.index() } catch (e: DownloadException) { problem = e.message } }
    LaunchedEffect(index, words) {
        val all = index ?: return@LaunchedEffect
        found = withContext(Dispatchers.Default) {
            val wanted = plain(words).split(' ').filter { it.isNotEmpty() }
            all.regions.map { it to all.place(it) }.filter { (r, place) -> plain("${r.name} ${r.local.orEmpty()} $place").let { text -> wanted.all { it in text } } }
                .sortedWith(compareBy({ (r, _) -> wanted.isNotEmpty() && !plain("${r.name} ${r.local.orEmpty()}").contains(wanted[0]) }, { it.second }, { it.first.name }))
        }
    }
    val h = hues
    Column(Modifier.fillMaxSize().background(h.ground).imePadding()) {
        TopBar("Find a region", back)
        Box(Modifier.padding(16.dp, 4.dp, 16.dp, 12.dp)) {
            OutlinedTextField(
                words, { words = it }, Modifier.fillMaxWidth(), singleLine = true, textStyle = Type.body, shape = RoundedCornerShape(18.dp),
                placeholder = { Text("Country or part of it", color = h.muted) }, leadingIcon = { Icon(Icons.search, null, tint = h.muted) },
                trailingIcon = if (words.isEmpty()) null else ({ RoundIcon(Icons.close, "Clear", h.muted) { words = "" } }),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = h.card, unfocusedContainerColor = h.card, focusedBorderColor = h.accent, unfocusedBorderColor = h.card, cursorColor = h.tint),
            )
        }
        if (index == null) Column(Modifier.fillMaxSize().padding(28.dp), Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            if (problem == null) {
                CircularProgressIndicator(Modifier.size(48.dp), color = h.tint, trackColor = h.sunk, strokeWidth = 5.dp)
                Text("Loading the list of regions", style = Type.heading)
            } else {
                Text(problem!!, textAlign = TextAlign.Center)
                QuietButton("Try again", Icons.refresh) { turn++ }
            }
        } else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (found.isEmpty() && words.isNotBlank()) item { Text("No region with this name.", Modifier.padding(20.dp, 28.dp), color = h.muted) }
            items(found, { it.first.id }) { (r, place) ->
                Row(Modifier.fillMaxWidth().clickable { chosen = r }.padding(20.dp, 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(r.name, style = Type.strong)
                        Text(listOfNotNull(r.local, place.ifEmpty { null }).joinToString(" · "), color = h.muted, style = Type.small)
                    }
                    if (jobs[r.id]?.active == true) CircularProgressIndicator(Modifier.size(22.dp), color = h.tint, strokeWidth = 3.dp)
                    else if (installed.any { it.id == r.id }) Icon(Icons.check, "On this phone", Modifier.size(24.dp), h.tint)
                    else Icon(Icons.chevron, null, Modifier.size(20.dp), h.muted)
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = h.line)
            }
        }
    }
    chosen?.let { AskFor(it, regions) { chosen = null } }
}

/** Lower case without accents, so that "lodz" finds "Łódź". */
fun plain(s: String): String = Normalizer.normalize(s.lowercase().replace('ł', 'l').replace('ø', 'o'), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

@Composable
fun AboutScreen(back: () -> Unit) = Column(Modifier.fillMaxSize().background(hues.ground)) {
    TopBar("About", back)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(60.dp)
                Column(Modifier.padding(start = 16.dp)) {
                    Text("BandNav", style = Type.title)
                    Text("Hikes for the Smart Band 9 Pro", color = hues.muted)
                }
            }
        }
        Card {
            Heading("Your routes stay on this phone")
            Text("BandNav uses the internet for maps and weather. The map server sees which region you download.", Modifier.padding(top = 6.dp), color = hues.muted)
            Text("When you update the weather, the weather service sees one place, rounded to about a kilometre. A search for a place sends the words you type to Open-Meteo.", Modifier.padding(top = 8.dp), color = hues.muted)
            Text("While you keep the band connected, BandNav asks for the weather every hour and follows the route with the GPS of the phone. Your positions stay on the phone and are not kept.", Modifier.padding(top = 8.dp), color = hues.muted)
            Text("Your weather keys stay on this phone and go only to their own service.", Modifier.padding(top = 8.dp), color = hues.muted)
            Text("If you enter the band key, it stays encrypted on this phone and is used only to log in to the band.", Modifier.padding(top = 8.dp), color = hues.muted)
        }
        Card {
            Heading("Map data")
            Text("© OpenStreetMap contributors, Open Database License (ODbL). openstreetmap.org/copyright", Modifier.padding(top = 6.dp), color = hues.muted)
            Text("Region files by Geofabrik, download.geofabrik.de", Modifier.padding(top = 8.dp), color = hues.muted)
        }
        Card {
            Heading("Weather")
            Text("Weather data by Open-Meteo.com (CC BY 4.0)", Modifier.padding(top = 6.dp), color = hues.muted)
            Text("Weather data provided by OpenWeather, openweathermap.org", Modifier.padding(top = 8.dp), color = hues.muted)
            Text("Powered by WeatherAPI.com, weatherapi.com", Modifier.padding(top = 8.dp), color = hues.muted)
            Text("Place names by Open-Meteo.com, from GeoNames", Modifier.padding(top = 8.dp), color = hues.muted)
        }
        Card {
            Heading("Colour schemes")
            Text("Known looks take their map colours from these styles. Some values are changed to stay readable on the wrist.", Modifier.padding(top = 6.dp, bottom = 4.dp), color = hues.muted)
            for (s in dev.bandnav.core.Schemes.all) if (s.source != "BandNav") {
                Text(s.title, Modifier.padding(top = 10.dp), style = Type.strong)
                Text(s.source, color = hues.muted, style = Type.small)
            }
        }
        Card {
            Heading("Font")
            Text("Barlow by the Barlow Project Authors, SIL Open Font License 1.1", Modifier.padding(top = 6.dp), color = hues.muted)
        }
    }
}
