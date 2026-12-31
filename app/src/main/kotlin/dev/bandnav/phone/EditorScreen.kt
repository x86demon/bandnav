package dev.bandnav.phone

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.bandnav.core.FaceSize
import dev.bandnav.core.Base
import dev.bandnav.core.MapChoice
import dev.bandnav.core.Gps
import dev.bandnav.core.RouteModel
import dev.bandnav.core.Scheme
import dev.bandnav.core.Schemes
import dev.bandnav.core.Trail

private enum class Choices { LOOK, MAP, SCREENS, START, MARKS, DEVICE }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(editor: Editor, jobs: Map<String, Job>, regions: Regions, busy: Boolean, link: BandState?, back: () -> Unit, pick: () -> Unit, send: () -> Unit, keep: () -> Unit) {
    val h = hues
    var sheet by rememberSaveable { mutableStateOf(false) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<Choices?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var saving by rememberSaveable { mutableStateOf(false) }
    var eating by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val leave = { if (busy) Unit else if (editor.unsaved) leaving = true else back() }
    BackHandler(busy || eating || editor.unsaved) { if (eating) eating = false else leave() }
    fun save() { if (editor.reason == null) open = Choices.DEVICE else if (!busy) { saving = true; keep() } }
    if (eating) return EatScreen(editor.foods, editor.name.ifBlank { "Hike" }, editor.look, {
        if (editor.withoutShops.isNotEmpty()) OldMaps(editor.withoutShops, "Places to eat need a new map", jobs, regions)
    }, editor::choose) { eating = false }
    val missing = editor.missing
    val running = missing?.regions?.mapNotNull { jobs[it.id] }.orEmpty()
    LaunchedEffect(missing != null, editor.painter != null) {
        if (missing != null && editor.painter != null && !asked && running.isEmpty()) { asked = true; sheet = true }
    }
    // Nothing says which device it is for.
    LaunchedEffect(editor.reason, editor.band != null) { if (editor.reason == null && editor.band != null) open = Choices.DEVICE }
    val scroll = rememberScrollState()
    // The band has to be in view while something is chosen for it.
    LaunchedEffect(open) { if (open != null) scroll.animateScrollTo(0) }
    val ready = editor.hasMap || editor.withoutMap
    Box(Modifier.fillMaxSize().background(h.ground)) {
        Column(Modifier.fillMaxSize()) {
            val band = editor.band
            TopBar(if (band == null) "New watchface" else editor.name.ifBlank { "Hike" }, leave, band?.route?.run {
                listOfNotNull("${kilometres(metres)} km", climb?.let { "$it m up" }, walkingTime(plannedSeconds(editor.kmh))).joinToString("  ·  ")
            }) { if (band != null) SoftIcon(Icons.pencil, "Rename") { naming = true } }
            if (editor.failure != null) { WrongFile(editor.failure!!, pick); return@Column }
            if (band == null) { Reading(); return@Column }

            val pager = rememberPagerState { editor.look.pages().size }
            val parts = remember(band) { band.route.sections.map { Part(it.trail, minOf(it.to, band.route.metres) - it.from) } }
            Column(Modifier.weight(1f).verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
                if (OFFERED.size > 1) Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp)) { DeviceRow(editor.look.device, chosenLine(editor, link)) { open = Choices.DEVICE } }
                DrawnBand(editor, pager)
                PageTabs(pager, editor.look.pages(), Modifier.padding(horizontal = 16.dp).fillMaxWidth())
                Row(Modifier.padding(start = 6.dp, end = 20.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RouteSlider(editor, parts, band.route.metres, Modifier.weight(1f))
                    Text("${kilometres(editor.along.toInt())} km", Modifier.padding(start = 4.dp).widthIn(min = 56.dp).clearAndSetSemantics {}, style = Type.strong, textAlign = TextAlign.End, maxLines = 1)
                }
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
                    if (!editor.hasMap && !editor.withoutMap) MapNeeded(editor, running, regions, { sheet = true }, Modifier)
                    Problems(editor)
                    Tiles(editor, { eating = true }) { open = it }
                    climbNote(band.route)?.let { Note(Icons.info, it, modifier = Modifier.padding(horizontal = 6.dp)) }
                    Facts(band, editor.kmh, parts, Modifier.padding(start = 6.dp, end = 6.dp, top = 12.dp))
                    if (editor.known != null) Note(Icons.info, "You made this route before. Sending it again replaces that watchface on the band.", modifier = Modifier.padding(6.dp))
                }
            }
            Column(Modifier.fillMaxWidth().background(h.ground).navigationBarsPadding().padding(16.dp, 8.dp, 16.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
                if (ready) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                        Icon(if (!editor.look.device.gps) Icons.phone else if (editor.look.weather) Icons.sunCloud else Icons.info, null, Modifier.size(18.dp), h.muted)
                        Quiet(if (!editor.look.device.gps) "Keep the phone with you on the hike" else if (editor.look.weather) "The forecast is stored when you send" else "Without a forecast")
                    }
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(3.dp)) {
                        MainButton(sendTo(editor.direct, editor.look.device), Icons.band, Modifier.weight(1f), enabled = !editor.tooLarge && !editor.changing, split = true) { if (editor.reason == null) open = Choices.DEVICE else if (!busy) { saving = false; send() } }
                        SideButton("Save", enabled = !busy && !editor.tooLarge && !editor.changing) { save() }
                    }
                } else if (running.any { it.active }) MainButton("Waiting for the map", null, Modifier.fillMaxWidth(), enabled = false) {}
                else if (missing != null) MainButton("Get the map", Icons.download, Modifier.fillMaxWidth()) { sheet = true }
                else MainButton("Try again", Icons.refresh, Modifier.fillMaxWidth(), action = editor::retryMap)
            }
        }
        // Short work does not flash a new page.
        AnimatedVisibility(busy, enter = fadeIn(tween(200, delayMillis = 200)), exit = fadeOut(tween(100))) { SendingScreen(editor, saving) }
    }
    if (sheet && missing != null) MapSheet(missing.regions, missing, regions, { sheet = false }, editor::findSizes, { mobile -> sheet = false; editor.download(mobile) }) {
        QuietButton("Go on without it", modifier = Modifier.fillMaxWidth()) { sheet = false; editor.goWithoutMap() }
    }
    if (naming) RenameSheet(editor.name, null, { naming = false }) { naming = false; editor.name = it }
    if (leaving) AlertDialog(
        { leaving = false },
        confirmButton = { TextButton({ leaving = false; save() }) { Text("Save", style = Type.strong) } },
        dismissButton = { TextButton({ leaving = false; back() }) { Text("Don't save", style = Type.strong) } },
        title = { Text(if (editor.known == null) "Save this route?" else "Save the changes?") },
        text = { Text("It stays in Routes on this phone. You can send it to the band later.") },
        shape = RoundedCornerShape(28.dp), containerColor = hues.card,
    )
    val close = { open = null }
    when (open) {
        Choices.LOOK -> ChoiceSheet("Look", close, low = true) {
            SchemeRow(editor.look.scheme, editor::choose) { s -> editor.thumbs[s.id]?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
            DarkIsLighter(editor.look)
            LayerSwitches(editor.look, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), editor::choose)
            if (editor.look.buildings && editor.withoutBuildings.isNotEmpty()) OldMaps(editor.withoutBuildings, "Buildings need a new map", jobs, regions)
            else if (editor.withoutStreets.isNotEmpty()) OldMaps(editor.withoutStreets, "Street names need a new map", jobs, regions)
        }
        Choices.MAP -> ChoiceSheet("Map direction", close, low = true) { DirectionChoices(editor.look, editor::size, editor::fits, editor::choose) }
        Choices.SCREENS -> ChoiceSheet("Screens on the band", close, low = true) { ScreenChoices(editor.look, editor::choose) }
        Choices.MARKS -> ChoiceSheet("Marks on the map", close, low = true) {
            MarkChoices(editor.look, editor.chains, editor::choose)
            if (editor.withoutShops.isNotEmpty()) OldMaps(editor.withoutShops, "Shops need a new map", jobs, regions)
        }
        Choices.START -> ChoiceSheet("When the watchface starts", close, low = true) { StartChoices(editor.look, editor.service, editor::choose) }
        Choices.DEVICE -> DeviceSheet(editor.look.device.takeIf { editor.reason != null }, link, close) { editor.choose(it); close() }
        null -> {}
    }
}

private fun chosenLine(editor: Editor, link: BandState?): String {
    val on = link?.connection == Connection.ON && link.facts?.let { Band(it.name, it.address).device } == editor.look.device
    return when (editor.reason) {
        Reason.CONNECTED -> if (on) "Connected, chosen for you" else "Chosen for you"
        Reason.CHOSEN -> if (on) "Connected" else "Chosen by you"
        Reason.ONLY -> "Paired with this phone"
        null -> "Choose your device"
    }
}

/** The route of an invitation: only what somebody without a band needs. */
@Composable
fun JoinScreen(editor: Editor, jobs: Map<String, Job>, regions: Regions, busy: Boolean, back: () -> Unit, join: () -> Unit) {
    val h = hues
    var sheet by rememberSaveable { mutableStateOf(false) }
    val missing = editor.missing
    val running = missing?.regions?.mapNotNull { jobs[it.id] }.orEmpty()
    BackHandler(busy) {}
    Box(Modifier.fillMaxSize().background(h.ground)) {
        Column(Modifier.fillMaxSize()) {
            TopBar("Hike together", back)
            val band = editor.band
            if (editor.failure != null) { Note(Icons.warning, editor.failure!!, h.alert, Modifier.padding(24.dp)); return@Column }
            if (band == null) { Reading(); return@Column }
            val parts = remember(band) { band.route.sections.map { Part(it.trail, minOf(it.to, band.route.metres) - it.from) } }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp, 8.dp), Arrangement.spacedBy(16.dp)) {
                Card {
                    Text("You are invited to", color = h.muted)
                    Text(editor.name.ifBlank { "Hike" }, style = Type.title)
                    FlowRowOfFacts(band.route, editor.kmh)
                    RouteBar(parts, Modifier.padding(top = 14.dp))
                }
                if (!editor.hasMap && !editor.withoutMap) MapNeeded(editor, running, regions, { sheet = true }, Modifier)
                editor.buildProblem?.let { Note(Icons.warning, it, h.alert, Modifier.padding(horizontal = 6.dp)) }
                Note(Icons.people, "On the way you see the others on the map, and they see you, by Bluetooth. You need no band.", modifier = Modifier.padding(horizontal = 6.dp))
            }
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 8.dp, 16.dp, 12.dp)) {
                if (editor.hasMap || editor.withoutMap) MainButton("Join", Icons.people, Modifier.fillMaxWidth(), enabled = !busy && editor.buildProblem == null, action = join)
                else if (running.any { it.active }) MainButton("Waiting for the map", null, Modifier.fillMaxWidth(), enabled = false) {}
                else if (missing != null) MainButton("Get the map", Icons.download, Modifier.fillMaxWidth()) { sheet = true }
                else MainButton("Try again", Icons.refresh, Modifier.fillMaxWidth(), action = editor::retryMap)
            }
        }
        AnimatedVisibility(busy, enter = fadeIn(tween(200, delayMillis = 200)), exit = fadeOut(tween(100))) { SendingScreen(editor, saving = true, "Preparing the route") }
    }
    if (sheet && missing != null) MapSheet(missing.regions, missing, regions, { sheet = false }, editor::findSizes, { mobile -> sheet = false; editor.download(mobile) }) {
        QuietButton("Go on without it", modifier = Modifier.fillMaxWidth()) { sheet = false; editor.goWithoutMap() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowOfFacts(route: RouteModel, kmh: Double) = FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(26.dp), Arrangement.spacedBy(6.dp)) {
    Figure(kilometres(route.metres), "km")
    route.climb?.let { Figure("$it", "m up") }
    Figure(walkingTime(route.plannedSeconds(kmh)), "walking")
}

/** What is chosen now; a tap opens the choices. */
@Composable
private fun Tiles(editor: Editor, eat: () -> Unit, open: (Choices) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val look = editor.look
    val size = if (editor.buildProblem != null) null else editor.size(look.map)
    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        Tile(Icons.sun, "Look", editor.scheme.title, look.layersText(), Modifier.weight(1f)) { open(Choices.LOOK) }
        Tile(Icons.map, "Map direction", look.map.short, size?.let(::sizeText) ?: "–", Modifier.weight(1f)) { open(Choices.MAP) }
    }
    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        Tile(Icons.flag, "Marks", look.marksText(), if (look.favourites.isEmpty()) "No favourites" else look.favourites.joinToString(), Modifier.weight(1f)) { open(Choices.MARKS) }
        Tile(Icons.food, "Places to eat", if (editor.picked == 0) "None chosen" else "${editor.picked} chosen", if (editor.foods.isEmpty()) "None on the map here" else "${editor.foods.size} near the route", Modifier.weight(1f), eat)
    }
    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        Tile(Icons.phone, "Screens", look.screensText(), look.pages().joinToString { it.title }, Modifier.weight(1f)) { open(Choices.SCREENS) }
        if (!look.device.gps) Tile(Icons.target, "GPS", "From the phone", if (look.vibrates) "Vibration on" else "Vibration off", Modifier.weight(1f)) { open(Choices.START) }
        else Tile(Icons.target, "On start", when (look.gps) { Gps.ALWAYS -> "GPS always on"; Gps.SCREEN -> "GPS with screen"; Gps.PHONE -> "GPS of the phone" }, if (look.vibrates) "Vibration on" else "Vibration off", Modifier.weight(1f)) { open(Choices.START) }
    }
}

@Composable
private fun Tile(icon: ImageVector, title: String, value: String, line: String, modifier: Modifier, action: () -> Unit) = Column(
    modifier.fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(hues.card).clickable(role = Role.Button, onClick = action).heightIn(min = 94.dp).padding(horizontal = 15.dp, vertical = 13.dp), Arrangement.SpaceBetween,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), hues.tint)
        Text(title, color = hues.tint, style = Type.label)
    }
    Column(Modifier.padding(top = 8.dp)) {
        Text(value, style = Type.strong, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(line, color = hues.muted, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Only what the user has to know before sending. */
@Composable
private fun Problems(editor: Editor) {
    val bytes = editor.face?.size?.toLong()
    val side = Modifier.padding(horizontal = 6.dp)
    editor.buildProblem?.let { Note(Icons.warning, it, hues.alert, side) }
    if (editor.tooLarge) Note(Icons.warning, FaceRules.TOO_LARGE, hues.alert, side)
    else if (bytes != null && bytes > FaceSize.WARN) Note(Icons.warning, "This is a large watchface. A shorter route or fewer layers make it smaller.", hues.alert, side)
    if (editor.reduced && editor.buildProblem == null) Note(
        Icons.warning, "This route is very long. The watchface has only the map with north up: it does not turn with the route.", hues.alert, side,
    ) else if (editor.zoomedOut && editor.buildProblem == null) Note(
        Icons.map, "Long route: the map is zoomed out to fit the band." + if (editor.closer) " ${if (editor.look.large || editor.look.map == MapChoice.BOTH) "With one map direction" else "With north up"} it is closer." else "", hues.tint, side,
    )
    if (editor.single && editor.buildProblem == null) Note(Icons.map, "Route too long for both maps", hues.tint, side)
    if (editor.withoutMap && !editor.hasMap) Note(Icons.warning, "A part of the map is missing. There the watchface shows only the line of the route.", hues.alert, side)
}

@Composable
private fun Reading() = Column(Modifier.fillMaxSize(), Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    CircularProgressIndicator(Modifier.size(52.dp), color = hues.tint, trackColor = hues.sunk, strokeWidth = 5.dp)
    Text("Reading the route", style = Type.heading)
}

@Composable
private fun WrongFile(text: String, pick: () -> Unit) = Column(Modifier.fillMaxSize().navigationBarsPadding().padding(28.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    // The sign of a trail that ends here.
    Box(contentAlignment = Alignment.Center) {
        TrailSign(Trail.RED, width = 112.dp, height = 82.dp)
        Box(Modifier.offset(48.dp, 38.dp).size(44.dp).background(hues.alert, CircleShape).border(3.dp, hues.ground, CircleShape), Alignment.Center) { Icon(Icons.close, null, Modifier.size(24.dp), hues.ground) }
    }
    Text("No route here", Modifier.padding(top = 32.dp), style = Type.title)
    Text(text, Modifier.padding(top = 8.dp, bottom = 28.dp), color = hues.muted, textAlign = TextAlign.Center)
    MainButton("Choose another file", Icons.folder, Modifier.fillMaxWidth(), action = pick)
}

@Composable
private fun MapNeeded(editor: Editor, running: List<Job>, regions: Regions, open: () -> Unit, modifier: Modifier) = Card(modifier) {
    when {
        running.isNotEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(18.dp)) { for (j in running) JobProgress(j, regions) }
        editor.problem != null -> {
            Text("The map is missing", style = Type.heading)
            Text(editor.problem!!, Modifier.padding(top = 4.dp, bottom = 14.dp), color = hues.muted)
            QuietButton("Go on without it", modifier = Modifier.fillMaxWidth(), action = editor::goWithoutMap)
        }
        editor.missing != null -> {
            Text("Map needed", style = Type.heading)
            Text("Trail colours, turns and paths come from the map of ${editor.missing!!.regions.joinToString(" and ") { it.name }}.", Modifier.padding(top = 4.dp), color = hues.muted)
        }
        else -> Text("Looking for the right map", style = Type.heading)
    }
}

/** Why the watchface will have no climb view, or null when it has one. */
fun climbNote(route: RouteModel): String? = when {
    route.heights.isNotEmpty() -> null
    route.flat != null -> "Flat route, no climb view"
    else -> "No heights in this file, no climb view"
}

/** An older region has everything but buildings, so it goes on working until the new one is ready. */
@Composable
private fun OldMaps(old: List<Region>, title: String, jobs: Map<String, Job>, regions: Regions) {
    var asked by remember { mutableStateOf<Region?>(null) }
    Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 18.dp)) {
        for (r in old) {
            val job = jobs[r.id]
            if (job != null) JobProgress(job, regions)
            else {
                Text(title, style = Type.heading)
                Text("The map of ${r.name} on this phone was made without them.", Modifier.padding(top = 4.dp, bottom = 14.dp), color = hues.muted)
                QuietButton("Update the map", Icons.refresh, Modifier.fillMaxWidth()) { asked = r }
            }
        }
    }
    asked?.let { AskFor(it, regions) { asked = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Facts(band: BandRoute, kmh: Double, parts: List<Part>, modifier: Modifier) = Column(modifier) {
    val route = band.route
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(12.dp)) {
        Figure(kilometres(route.metres), "km")
        route.climb?.let { Figure("$it", "m up") }
        route.descent?.let { Figure("$it", "m down") }
        Figure(walkingTime(route.plannedSeconds(kmh)), "walking")
    }
    FlowRow(Modifier.padding(top = 18.dp), Arrangement.spacedBy(20.dp), Arrangement.spacedBy(12.dp)) {
        for ((trail, all) in parts.groupBy { it.trail }) Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            TrailSign(trail)
            Text("${trail.title} ${kilometres(all.sumOf { it.metres })} km", style = Type.body)
        }
    }
}

@Composable
fun Figure(value: String, unit: String) = Column(Modifier.semantics(mergeDescendants = true) {}) {
    Text(value, style = Type.figure)
    Text(unit, color = hues.muted, style = Type.small)
}

@Composable
fun NameField(name: String, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val h = hues
    Column {
        OutlinedTextField(
            name, { change(cleanName(it)) }, Modifier.fillMaxWidth(), singleLine = true, textStyle = Type.body, shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { focus.clearFocus() },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = h.tint, unfocusedBorderColor = h.line, focusedContainerColor = h.card, unfocusedContainerColor = h.card, cursorColor = h.tint,
            ),
        )
        val left = bytesLeft(name)
        Text(
            if (left <= 1) "The name is full" else "Room for $left more letters. Letters such as ż take two.",
            Modifier.padding(start = 4.dp, top = 6.dp), color = if (left <= 1) h.alert else h.muted, style = Type.small,
        )
    }
}

/** All colour schemes side by side, each with a picture. first: one more choice before them, which is chosen while chosen is null. */
@Composable
fun SchemeRow(chosen: String?, choose: (Scheme) -> Unit, first: Triple<String, Scheme, () -> Unit>? = null, picture: @Composable (Scheme) -> Unit) {
    val state = rememberLazyListState(maxOf(0, Schemes.all.indexOfFirst { it.id == chosen } - (if (first == null) 1 else 0)))
    LazyRow(Modifier, state, PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (first != null) item("first") { SchemePicture(first.first, chosen == null, first.third) { picture(first.second) } }
        items(Schemes.all, { it.id }) { s -> SchemePicture(s.title, s.id == chosen, { choose(s) }) { picture(s) } }
    }
}

/** Beside a light look: black pixels need no power. */
@Composable
fun DarkIsLighter(look: Look) {
    if (Schemes.all.find { it.id == look.scheme }?.base == Base.LIGHT) Quiet("Dark saves battery", Modifier.padding(start = 20.dp, top = 10.dp))
}

@Composable
private fun SchemePicture(title: String, on: Boolean, choose: () -> Unit, picture: @Composable () -> Unit) {
    val h = hues
    Column(Modifier.width(106.dp).selectable(on, role = Role.RadioButton, onClick = choose).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(98.dp, 126.dp).clip(RoundedCornerShape(22.dp)).background(if (on) h.accent else h.raised).padding(if (on) 4.dp else 1.dp)) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(if (on) 18.dp else 21.dp)).background(h.sunk)) {
                picture()
                if (on) Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(28.dp).background(h.accent, CircleShape), Alignment.Center) { Icon(Icons.check, null, Modifier.size(19.dp), h.onAccent) }
            }
        }
        // The long names have to fit under the picture, also with very large text.
        LimitedText(1.2f) { Text(title, Modifier.padding(top = 7.dp), style = Type.label, color = if (on) h.ink else h.muted, textAlign = TextAlign.Center, maxLines = 1, softWrap = false) }
    }
}

@Composable
fun LayerSwitches(look: Look, modifier: Modifier = Modifier, change: (Look) -> Unit) = Group(modifier, hues.sunk) {
    switch("Streams and rivers", look.streams) { change(look.copy(streams = it)) }
    switch("Other marked trails", look.otherTrails) { change(look.copy(otherTrails = it)) }
    switch("Forest", look.forest) { change(look.copy(forest = it)) }
    switch("Buildings", look.buildings) { change(look.copy(buildings = it)) }
}
