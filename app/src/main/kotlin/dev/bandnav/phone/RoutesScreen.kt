package dev.bandnav.phone

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.bandnav.core.Device
import dev.bandnav.core.Schemes
import dev.bandnav.core.Trail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val REFUSED = "BandNav may not use your location. Choose a place instead."

class RouteActions(val open: (Saved) -> Unit, val send: (Saved) -> Unit, val save: (Saved) -> Unit, val rename: (Saved, String) -> Unit, val delete: (Saved) -> Unit, val weather: (Saved) -> Unit, val sendAll: (List<Saved>) -> Unit, val hike: (Saved) -> Unit = {})

/** band is null when Gadgetbridge does the sending. walk: the route of the hike that is going on, and the next turn. */
@Composable
fun RoutesScreen(routes: List<Saved>, sent: Int?, jobs: List<Job>, store: RouteStore, weather: WeatherModel, band: BandState?, walk: Pair<Int, String?>?, link: BandActions, places: () -> PlaceSearch, pick: () -> Unit, go: (Screen) -> Unit, actions: RouteActions, scan: () -> Unit = {}) {
    val h = hues
    val context = LocalContext.current
    var choosing by rememberSaveable { mutableStateOf(false) }
    var showing by rememberSaveable { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf(false) }
    // Asked only on a tap. Without it a place is chosen by name.
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) weather.update(Spot.HERE) else { weather.problem = REFUSED; choosing = true }
    }
    fun here() {
        choosing = false
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) weather.update(Spot.HERE)
        else allow.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
    fun update() {
        val spot = weather.spot
        if (spot == null) { weather.problem = null; choosing = true } else if (spot.lat == null) here() else weather.update(spot)
    }
    // The answer comes in the weather sheet.
    val withWeather = RouteActions(actions.open, actions.send, actions.save, actions.rename, actions.delete, { showing = true; actions.weather(it) }, actions.sendAll, actions.hike)
    // Several routes for the band at once; null when none are being chosen.
    var several by rememberSaveable { mutableStateOf<List<Int>?>(null) }
    val ticked = several?.let { all -> routes.filter { it.number in all } }
    if (ticked != null && band != null) return SeveralRoutes(routes, ticked, band.facts, store, { several = null }, { r -> several = several.orEmpty().let { if (r.number in it) it - r.number else it + r.number } }) {
        several = null
        actions.sendAll(ticked)
    }
    val choose = if (band != null && routes.size > 1) ({ r: Saved -> several = listOf(r.number) }) else null
    Box(Modifier.fillMaxSize().background(h.ground)) {
        Column(Modifier.fillMaxSize()) {
            PageTitle("Routes") {
                if (walk == null) SoftIcon(Icons.scan, "Join a hike", action = scan)
                if (band != null) BandPill(band) { linking = true }
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 128.dp)) {
                walk?.let { (number, next) -> routes.find { it.number == number }?.let { r ->
                    item("hike") {
                        Row(Modifier.animateItem().padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(h.accent).clickable(role = Role.Button) { actions.hike(r) }.heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                            Icon(Icons.map, null, Modifier.size(28.dp), h.onAccent)
                            Column(Modifier.weight(1f)) {
                                Text("On a hike: ${r.name}", color = h.onAccent, style = Type.heading, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(next ?: "Looking for your place", color = h.onAccent, style = Type.small)
                            }
                            Icon(Icons.chevron, null, Modifier.size(20.dp), h.onAccent)
                        }
                    }
                } }
                item("weather") { WeatherRow(weather, { showing = true }, ::update, Modifier.padding(bottom = 12.dp)) }
                items(jobs, { "job " + it.id }) { job ->
                    Card(Modifier.animateItem().padding(bottom = 12.dp), action = { go(Screen.REGIONS) }) {
                        Text(job.name, style = Type.strong)
                        Text(stageText(job), Modifier.padding(bottom = 10.dp), color = if (job.stage == Stage.FAILED) h.alert else h.muted, style = Type.small)
                        ProgressLine(progress(job), job.active)
                    }
                }
                if (routes.isEmpty()) item { FirstSteps(band != null) }
                routes.firstOrNull()?.let { r -> item(r.number) { NewestRoute(r, r.number == sent, r.number == walk?.first, band != null, band?.takeIf { it.route == r.number }?.next, band?.facts, choose, store, withWeather, Modifier.animateItem()) } }
                if (routes.size > 1) item("earlier") { Text("Earlier", Modifier.padding(start = 6.dp, top = 20.dp, bottom = 8.dp).semantics { heading() }, color = h.muted, style = Type.strong) }
                itemsIndexed(routes.drop(1), { _, r -> r.number }) { i, r -> EarlierRoute(r, i == 0, i == routes.size - 2, r.number == sent, band != null, band?.takeIf { it.route == r.number }?.next, band?.facts, choose, store, withWeather, Modifier.animateItem()) }
            }
        }
        MainBar(Screen.ROUTES, go, Icons.plus, "GPX", "Open GPX", pick)
    }
    if (choosing) PlaceSheet(places, weather.problem, { choosing = false }, ::here) { choosing = false; weather.update(it) }
    else if (showing) ChoiceSheet("Weather for the band", { showing = false }) { WeatherFacts(weather, band != null, ::update, { weather.problem = null; choosing = true }, Modifier.padding(horizontal = 22.dp)) }
    else if (linking && band != null) BandSheet(band, routes, link) { linking = false }
}

/** The weather while it is fresh; the sheet has the rest. */
@Composable
private fun WeatherRow(weather: WeatherModel, open: () -> Unit, update: () -> Unit, modifier: Modifier) {
    val h = hues
    val report = weather.report?.takeIf { System.currentTimeMillis() / 1000 - it.time < 3 * 3600 }
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(h.card), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClick = open).semantics { contentDescription = "Weather" }.heightIn(min = 60.dp).padding(start = 18.dp, top = 10.dp, bottom = 10.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Icon(if (weather.problem != null) Icons.warning else report?.code?.let { Icons.sky(it, report.night) } ?: Icons.sunCloud, null, Modifier.size(32.dp), if (weather.problem != null) h.alert else h.tint)
            Column(Modifier.weight(1f)) {
                Text(if (report == null) "Weather" else listOfNotNull(celsius(report.temp), report.code?.let(::sky)).joinToString("  "), style = Type.heading, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Quiet(if (weather.problem != null) "No answer. Tap to see why." else if (report == null) "Of now, for the band" else "${report.place}, today ${celsius(report.low)} to ${celsius(report.high)}")
            }
        }
        Box(Modifier.padding(horizontal = 6.dp).size(48.dp), Alignment.Center) {
            if (weather.busy) CircularProgressIndicator(Modifier.size(22.dp), color = h.tint, trackColor = h.sunk, strokeWidth = 3.dp)
            else RoundIcon(Icons.refresh, "Update the weather", h.muted, update)
        }
    }
}

/** Three signs along a trail. */
@Composable
private fun FirstSteps(direct: Boolean) {
    Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) {
        Text("Your hike on your wrist", style = Type.title)
        Text("Turn a planned route into a watchface for the band.", Modifier.padding(top = 4.dp, bottom = 24.dp), color = hues.muted)
        Step(Trail.RED, "Plan in your map app", "Make a hiking route and export it as GPX.", last = false)
        Step(Trail.BLUE, "Share the GPX to BandNav", "Or open the file with the yellow button.", last = false)
        Step(Trail.GREEN, "Send to the band", "Choose the colours. ${if (direct) "BandNav" else "Gadgetbridge"} installs the watchface.", last = true)
    }
}

@Composable
private fun Step(trail: Trail, title: String, text: String, last: Boolean) {
    val line = hues.line
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(44.dp).fillMaxHeight().drawBehind {
            if (!last) drawLine(line, Offset(size.width / 2, 34.dp.toPx()), Offset(size.width / 2, size.height + 2.dp.toPx()), 4.dp.toPx())
        }) { TrailSign(trail, width = 44.dp, height = 32.dp) }
        Column(Modifier.padding(start = 16.dp, bottom = if (last) 0.dp else 26.dp)) {
            Text(title, style = Type.heading)
            Text(text, Modifier.padding(top = 2.dp), color = hues.muted)
        }
    }
}

/** The switch in Settings decides who installs the watchface. */
fun sendTo(direct: Boolean, device: Device) = if (!direct) "Send to Gadgetbridge" else if (device == Device.BAND_9_PRO) "Send to band" else "Send to ${device.short}"

private const val HANDED = "Handed to Gadgetbridge. When you set off, choose \"Weather for this route\" in the menu to send the weather to the band."

/** This version of the route is on the band. */
private fun there(route: Saved, facts: BandFacts?) = route.number in facts?.on.orEmpty() && facts?.sent?.get(route.number)?.let { it < route.made } != true

/** Where a route is, as the band told at the last connection. Nothing while that is not known. */
@Composable
private fun Whereabouts(route: Saved, facts: BandFacts?, modifier: Modifier = Modifier) {
    val on = facts?.on ?: return
    val there = route.number in on
    val old = there && facts.sent[route.number]?.let { it < route.made } == true
    Row(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(if (there) Icons.band else Icons.phone, null, Modifier.size(17.dp), if (there) hues.tint else hues.muted)
        Text(if (old) "An older version is on the band" else if (there) "On the band" else "Only on the phone", color = if (there) hues.tint else hues.muted, style = Type.small)
    }
}

/** Routes with a tick each, and one button for all of them. */
@Composable
private fun SeveralRoutes(routes: List<Saved>, ticked: List<Saved>, facts: BandFacts?, store: RouteStore, close: () -> Unit, flip: (Saved) -> Unit, send: () -> Unit) {
    BackHandler(onBack = close)
    val bytes = ticked.sumOf { it.bytes }
    Column(Modifier.fillMaxSize().background(hues.ground)) {
        PageTitle("Routes") {
            Text("${ticked.size} chosen", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = hues.muted, style = Type.label)
            SoftIcon(Icons.close, "Stop choosing", action = close)
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(routes, { it.number }) { r ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(hues.card).toggleable(r in ticked, role = Role.Checkbox) { flip(r) }.padding(12.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
                ) {
                    Round(r in ticked)
                    Thumbnail(store, r)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                        Text(r.name, style = Type.strong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Quiet(listOf("${kilometres(r.metres)} km", walkingTime(r.seconds), megabytes(r.bytes)).joinToString(" · "))
                        Whereabouts(r, facts)
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 8.dp, 16.dp, 12.dp), Arrangement.spacedBy(10.dp)) {
            val free = facts?.free
            if (free != null && bytes > free) Note(Icons.warning, "${megabytes(bytes)} together, and the band had ${megabytes(free)} free.", hues.alert)
            else Note(Icons.info, "${megabytes(bytes)} together. The forecast is refreshed when you send.")
            MainButton("Send ${ticked.size} to band", Icons.band, Modifier.fillMaxWidth(), enabled = ticked.isNotEmpty(), action = send)
        }
    }
}

/** Only told where it is not the usual device. */
private val Saved.madeFor get() = if (look.device == Device.BAND_9_PRO) null else "For ${look.device.title}"

/** The last route is the one that is most likely needed now. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewestRoute(route: Saved, sent: Boolean, hiking: Boolean, direct: Boolean, next: String?, facts: BandFacts?, choose: ((Saved) -> Unit)?, store: RouteStore, actions: RouteActions, modifier: Modifier) {
    val h = hues
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(34.dp)).background(h.hero).combinedClickable(onLongClick = choose?.let { { it(route) } }, onLongClickLabel = "Choose several") { actions.open(route) }.padding(7.dp)) {
        Box(Modifier.fillMaxWidth().height(226.dp).clip(RoundedCornerShape(28.dp)).background(Color((dev.bandnav.core.Schemes.all.find { it.id == route.look.scheme } ?: dev.bandnav.core.Schemes.dark).background))) {
            Poster(store, route)
            Box(Modifier.align(Alignment.TopStart).padding(10.dp).clip(CircleShape).background(h.ground).padding(horizontal = 14.dp, vertical = 9.dp)) { Text("Newest", style = Type.label) }
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { RouteMenu(route, direct, choose, actions, h.ground) }
        }
        Column(Modifier.padding(start = 13.dp, end = 13.dp, top = 14.dp, bottom = 9.dp)) {
            Text(route.name, style = Type.title, maxLines = 3, overflow = TextOverflow.Ellipsis)
            FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(26.dp), Arrangement.spacedBy(6.dp)) {
                Figure(kilometres(route.metres), "km")
                route.climb?.let { Figure("$it", "m up") }
                Figure(walkingTime(route.seconds), "walking")
            }
            RouteBar(route.parts, Modifier.padding(vertical = 14.dp))
            route.madeFor?.let { Quiet(it, Modifier.padding(bottom = 6.dp)) }
            Whereabouts(route, facts, Modifier.padding(bottom = 14.dp))
            if (next != null) Note(Icons.target, next, h.tint, Modifier.padding(bottom = 14.dp))
            // On the band already: then the hike is what comes next.
            val there = there(route, facts)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(3.dp)) {
                if (hiking) MainButton("Open hike", Icons.map, Modifier.weight(1f), split = true) { actions.hike(route) }
                else if (there) MainButton("Start hike", Icons.play, Modifier.weight(1f), split = true) { actions.hike(route) }
                else MainButton(sendTo(direct, route.look.device), Icons.band, Modifier.weight(1f), split = true) { actions.send(route) }
                SideButton(Icons.pencil, "Change") { actions.open(route) }
            }
            if (there || hiking) QuietButton(sendTo(direct, route.look.device), Icons.band, Modifier.fillMaxWidth().padding(top = 8.dp)) { actions.send(route) }
            else QuietButton("Start hike", Icons.play, Modifier.fillMaxWidth().padding(top = 8.dp)) { actions.hike(route) }
            if (sent) Note(Icons.check, HANDED, h.tint, Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
private fun EarlierRoute(route: Saved, first: Boolean, last: Boolean, sent: Boolean, direct: Boolean, next: String?, facts: BandFacts?, choose: ((Saved) -> Unit)?, store: RouteStore, actions: RouteActions, modifier: Modifier) {
    val top = if (first) 24.dp else 7.dp
    val bottom = if (last) 24.dp else 7.dp
    Column(modifier.padding(bottom = 3.dp).fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(hues.card).combinedClickable(onLongClick = choose?.let { { it(route) } }, onLongClickLabel = "Choose several") { actions.open(route) }.padding(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(store, route)
            Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                Text(route.name, style = Type.strong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Quiet(listOfNotNull("${kilometres(route.metres)} km", route.climb?.let { "$it m up" }, walkingTime(route.seconds)).joinToString(" · "))
                route.madeFor?.let { Quiet(it) }
                if (facts?.on == null) Quiet(day(route.made)) else Whereabouts(route, facts)
            }
            RouteMenu(route, direct, choose, actions, hues.card)
        }
        if (next != null) Note(Icons.target, next, hues.tint, Modifier.padding(8.dp))
        if (sent) Note(Icons.check, HANDED, hues.tint, Modifier.padding(8.dp))
    }
}

@Composable
private fun RouteMenu(route: Saved, direct: Boolean, choose: ((Saved) -> Unit)?, actions: RouteActions, ground: Color) {
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Box {
        SoftIcon(Icons.more, "Menu for ${route.name}", ground) { menu = true }
        DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(22.dp), containerColor = hues.card, border = BorderStroke(1.dp, hues.line)) {
            @Composable fun entry(text: String, icon: ImageVector, colour: Color = hues.ink, action: () -> Unit) =
                DropdownMenuItem({ Text(text, color = colour, style = Type.body) }, { menu = false; action() }, leadingIcon = { Icon(icon, null, Modifier.size(22.dp), colour) })
            entry("Start hike", Icons.play) { actions.hike(route) }
            entry(sendTo(direct, route.look.device), Icons.band) { actions.send(route) }
            if (choose != null) entry("Send several", Icons.check) { choose(route) }
            entry("Weather for this route", Icons.sunCloud) { actions.weather(route) }
            entry("Change", Icons.map) { actions.open(route) }
            entry("Save to file", Icons.save) { actions.save(route) }
            entry("Rename", Icons.pencil) { renaming = true }
            entry("Delete", Icons.trash, hues.alert) { deleting = true }
        }
    }
    if (renaming) RenameSheet(route.name, "Send it to the band again to see the new name there.", { renaming = false }) { renaming = false; actions.rename(route, it) }
    if (deleting) AlertDialog(
        { deleting = false },
        confirmButton = { TextButton({ deleting = false; actions.delete(route) }) { Text("Delete", color = hues.alert, style = Type.strong) } },
        dismissButton = { TextButton({ deleting = false }) { Text("Keep", style = Type.strong) } },
        title = { Text("Delete this route?") },
        text = { Text("“${route.name}” is removed from the phone. A watchface already on the band stays there.") },
        shape = RoundedCornerShape(28.dp), containerColor = hues.card,
    )
}

/** Closing it in another way keeps the old name. */
@Composable
fun RenameSheet(old: String, note: String?, close: () -> Unit, done: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old) }
    ChoiceSheet("Name", close, button = "Save", done = if (name.isBlank()) null else ({ done(name.trim()) })) {
        Column(Modifier.padding(horizontal = 22.dp)) {
            NameField(name) { name = it }
            if (note != null) Quiet(note, Modifier.padding(start = 4.dp, top = 8.dp))
        }
    }
}

/** Routes of older versions have only the tall picture of the band: it is shown whole. */
@Composable
private fun Poster(store: RouteStore, route: Saved) {
    val picture by produceState<Pair<ImageBitmap, Boolean>?>(null, route.number, route.made) {
        value = withContext(Dispatchers.IO) {
            val wide = BitmapFactory.decodeFile(store.poster(route.number).path)
            (wide ?: BitmapFactory.decodeFile(store.picture(route.number).path))?.asImageBitmap()?.let { it to (wide != null) }
        }
    }
    picture?.let { (image, wide) -> Image(image, null, Modifier.fillMaxSize(), contentScale = if (wide) ContentScale.Crop else ContentScale.Fit) }
}

@Composable
private fun Thumbnail(store: RouteStore, route: Saved) {
    val picture by produceState<ImageBitmap?>(null, route.number, route.made) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(store.picture(route.number).path)?.asImageBitmap() }
    }
    Box(Modifier.size(58.dp, 64.dp).clip(RoundedCornerShape(16.dp)).background(hues.sunk)) {
        picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
