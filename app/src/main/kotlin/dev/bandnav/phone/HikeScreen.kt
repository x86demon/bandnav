package dev.bandnav.phone

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.bandnav.core.Base
import dev.bandnav.core.Company
import dev.bandnav.core.Follower
import dev.bandnav.core.Gps
import dev.bandnav.core.Invites
import dev.bandnav.core.Pos
import dev.bandnav.core.Schemes
import kotlinx.coroutines.delay
import java.security.SecureRandom
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** What a hike starts with. joining: the group is that of a friend. */
class Setout(val route: Saved, val broadcast: Boolean, val demo: Boolean, val together: Together? = null, val joining: Boolean = false)

class HikeActions(
    val watch: (Boolean) -> Unit, val broadcast: (Boolean) -> Unit, val connect: (Band?) -> Unit, val end: () -> Unit,
    val play: () -> Unit, val pause: () -> Unit, val skip: () -> Unit, val speed: (Int) -> Unit,
)

/** Asked before each hike; the last answer is kept. usable: BandNav can connect to the band itself. invited: the secret of the group that this route came from. */
@Composable
fun StartSheet(route: Saved, settings: Settings, usable: Boolean, invited: ByteArray?, close: () -> Unit, start: (Setout) -> Unit) {
    // Without the phone these devices know no place.
    val needed = !route.look.device.gps
    var broadcast by rememberSaveable { mutableStateOf(settings.broadcast || needed) }
    var together by rememberSaveable { mutableStateOf(invited != null || settings.together) }
    var name by rememberSaveable { mutableStateOf(settings.myName) }
    val ready = !together || name.isNotBlank()
    fun go(demo: Boolean) {
        if (usable && !needed) settings.broadcast = broadcast
        if (invited == null) settings.together = together
        if (together) settings.myName = name.trim()
        val key = invited ?: ByteArray(Invites.KEY_BYTES).also(SecureRandom()::nextBytes)
        start(Setout(route, usable && broadcast, demo, if (together) Together(key, name.trim()) else null, joining = invited != null))
    }
    ChoiceSheet("Start hike", close, button = "Close") {
        Column(Modifier.padding(horizontal = 22.dp), Arrangement.spacedBy(14.dp)) {
            Text("The phone shows the map and the next turn.${if (usable) " It also connects to the band, which vibrates at turns." else ""}", color = hues.muted)
            if (usable) BroadcastChoices(broadcast, settings, route) { broadcast = it }
            Group(ground = hues.sunk) { switch("Hike together", together, "Friends see each other, by Bluetooth") { together = it } }
            if (together) {
                Column {
                    Text("Your name for the others", Modifier.padding(bottom = 6.dp), style = Type.strong)
                    ShortNameField(name) { name = it }
                }
                Quiet("Only people with your invitation see you. Nothing goes to the internet.")
            }
            MainButton(if (!together) "Start hike" else if (invited != null) "Start and join" else "Start and invite", Icons.play, Modifier.fillMaxWidth(), enabled = ready) { go(demo = false) }
            QuietButton("Demo walk", null, Modifier.fillMaxWidth(), enabled = ready) { go(demo = true) }
            Quiet("The demo walks the route by itself, to try it at home.")
            if (!usable) Note(Icons.band, if (needed) "${route.look.device.title} needs the GPS of the phone. In Settings choose Send with BandNav and enter the key of the device." else "A band navigates alone, with its own GPS. To send it the GPS of the phone, choose Send with BandNav in Settings and enter the band key.")
        }
    }
}

@Composable
private fun BroadcastChoices(on: Boolean, settings: Settings, route: Saved, change: (Boolean) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Group(ground = hues.sunk) { switch("Broadcast GPS", on, "The band gets its place from the phone", change = change) }
    if (on) {
        Text("Refresh", style = Type.strong)
        Choice(Settings.REFRESH, settings.refresh) { settings.refresh = it }
        Note(Icons.warning, "The band may write every place to its storage, which wears out with use. A longer time is gentler. Near a turn it gets one every 10 s.")
        Note(Icons.info, "${if (route.look.source == Gps.PHONE) "" else "On the band, set GPS to \"From phone\". "}Until the hike ends, the weather on the band shows wrong numbers.")
    }
}

/** Only as long as the message for the others. */
@Composable
private fun ShortNameField(name: String, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val h = hues
    OutlinedTextField(
        name, { change(if (Company.short(it) == it.trim()) it else Company.short(it)) }, Modifier.fillMaxWidth().semantics { contentDescription = "Your name" }, singleLine = true, textStyle = Type.body, shape = RoundedCornerShape(16.dp),
        placeholder = { Text("First name", color = h.muted, style = Type.body) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { focus.clearFocus() },
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = h.tint, unfocusedBorderColor = h.line, focusedContainerColor = h.card, unfocusedContainerColor = h.card, cursorColor = h.tint),
    )
}

private val Green = Color(0xFF22C55E)

/** The map around you on the whole screen, the next turn on top and one thin bar below. The rest is behind that bar. */
@Composable
fun HikeScreen(state: BandState, walk: Walk, route: Saved, map: HikeMap, files: FaceFiles, settings: Settings, usable: Boolean, actions: HikeActions, inviting: Boolean, invite: (Boolean) -> Unit, back: () -> Unit) {
    val h = hues
    var open by rememberSaveable { mutableStateOf(false) }
    var changing by rememberSaveable { mutableStateOf(false) }
    var looking by rememberSaveable { mutableStateOf(false) }
    var tick by remember { mutableLongStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(5000); tick++ } }
    val now = tick.let { SystemClock.elapsedRealtime() }
    val friends = walk.party?.friends.orEmpty()
    LifecycleResumeEffect(Unit) { actions.watch(true); onPauseOrDispose { actions.watch(false) } }
    BackHandler(open) { open = false }
    Box(Modifier.fillMaxSize().background(h.ground)) {
        MapView(map, walk, settings, open, friends, now)
        // The clock of the phone stays readable on any map.
        Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(h.ground.copy(alpha = 0.8f), Color.Transparent))).statusBarsPadding().height(12.dp))
        Row(Modifier.statusBarsPadding().padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.Top) {
            SoftIcon(Icons.back, "Back", h.card, back)
            NextTurn(state, walk, files, Modifier.weight(1f))
        }
        val step = walk.step
        val total = map.ready?.route?.metres ?: route.metres
        val along = step?.along?.takeIf { step.off <= 2000 }
        val left = kilometres(maxOf(0, total - (along ?: 0.0).toInt()))
        val arrive = map.ready?.band?.let { LocalTime.now().plusSeconds(it.seconds(along ?: 0.0, total.toDouble()).toLong()).run { "%d:%02d".format(hour, minute) } } ?: "–"
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            if (!open) SilentFriend(friends, along, now, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp))
            if (usable) BandNews(state.connection, Modifier.padding(start = 12.dp, bottom = 8.dp))
            if (!open) ThinBar(left, arrive, state.connection.takeIf { usable }) { open = true }
            else Column(
                // With large text the map keeps a part of the screen.
                Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(h.card).heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.6f).dp)
                    .verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(36.dp).pull { if (it > 0) open = false }.clickable(role = Role.Button) { open = false }.semantics { contentDescription = "Show less" }, Alignment.Center) {
                    Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(h.muted))
                }
                LimitedText(1.3f) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Figure(along?.let { kilometres(it.toInt()) } ?: "–", "km done")
                        Figure(left, "km left")
                        Figure(arrive, "arrive")
                    }
                }
                if (walk.demo != null) DemoControls(walk, walk.demo, actions)
                walk.party?.let { party ->
                    // Where the ways part is where a group loses somebody.
                    val turn = map.ready?.route?.turns?.lastOrNull { it.at <= (along ?: 0.0) - 10 }
                    Friends(party, along, now, turn?.let { "${passed(party.friends, it.at)} of ${party.friends.size + 1} passed the last turn" })
                }
                if (usable) BandLine(state, walk, route.look.device, settings, actions) { changing = true }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    QuietButton("Map look", Icons.sun, Modifier.weight(1f)) { looking = true }
                    if (walk.party != null) QuietButton("Invite", Icons.people, Modifier.weight(1f)) { invite(true) }
                }
                QuietButton(if (walk.demo != null) "End demo" else "End hike", null, Modifier.fillMaxWidth(), action = actions.end)
            }
        }
    }
    if (looking) MapLook(map) { looking = false }
    if (inviting) InviteSheet(route.name, walk.party, now, usable && state.connection == Connection.OFF, { actions.connect(null) }) { invite(false) }
    if (changing) ChoiceSheet("GPS for the band", { changing = false }) {
        Column(Modifier.padding(horizontal = 22.dp)) { BroadcastChoices(walk.broadcast, settings, route) { settings.broadcast = it; actions.broadcast(it) } }
    }
}

/** Colours and layers of the map behind the sheet. */
@Composable
private fun MapLook(map: HikeMap, close: () -> Unit) = ChoiceSheet("Map look", close, low = true) {
    val own = remember(map) { Schemes.all.find { it.id == map.own.scheme } ?: Schemes.dark }
    val chosen = map.look.takeIf { it !== map.own }
    SchemeRow(chosen?.scheme, { map.choose(map.look.with(it)) }, Triple("Route", own) { map.choose(null) }) { Sample(it, map.look.layers) }
    LayerSwitches(map.look, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) { map.choose(it) }
    Quiet("For the hikes on this phone. The band keeps the colours of the route.", Modifier.padding(start = 22.dp, end = 22.dp, top = 10.dp))
}

/** Whoever has been out of reach the longest. A tap puts it away until there is news from them. */
@Composable
private fun SilentFriend(friends: List<Friend>, mine: Double?, now: Long, modifier: Modifier) {
    var away by remember { mutableStateOf(emptySet<Pair<Int, Long>>()) }
    val silent = friends.filter { it.silent(now) && !it.finished && (it.id to it.at) !in away }.sortedBy { it.at }
    val f = silent.firstOrNull() ?: return
    val gap = if (f.along != null && mine != null) ", " + f.copy(offRoute = false).where(mine).replaceFirstChar { it.lowercase() } else ""
    val more = if (silent.size > 1) ". ${silent.size - 1} more" else ""
    Text(
        "${f.number} ${f.title}: no signal for ${f.minutes(now)} min$gap$more", modifier.clip(RoundedCornerShape(20.dp)).background(hues.card).clickable(role = Role.Button, onClickLabel = "Hide") { away = away + silent.map { it.id to it.at } }
            .semantics { liveRegion = LiveRegionMode.Polite }.heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 11.dp), color = hues.alert, style = Type.strong,
    )
}

/** A finger that moves up (below 0) or down. */
private fun Modifier.pull(done: (Float) -> Unit) = pointerInput(Unit) {
    var way = 0f
    detectVerticalDragGestures({ way = 0f }, { if (abs(way) > 12.dp.toPx()) done(way) }) { _, by -> way += by }
}

/** It keeps its size whatever the band does: only the icon changes. band is null when BandNav does not connect to one. */
@Composable
private fun ThinBar(left: String, arrive: String, band: Connection?, open: () -> Unit) = LimitedText(1.2f) {
    val h = hues
    Row(
        Modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 10.dp).fillMaxWidth().clip(CircleShape).background(h.card).pull { if (it < 0) open() }
            .clickable(role = Role.Button, onClickLabel = "Show more", onClick = open).heightIn(min = 48.dp).padding(horizontal = 18.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Text("$left km left", style = Type.heading, maxLines = 1)
        Row(Modifier.weight(1f), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Text(arrive, style = Type.heading, maxLines = 1); Quiet("arrive") }
        if (band != null) BandSign(band)
        Icon(Icons.chevron, null, Modifier.size(18.dp).rotate(-90f), h.muted)
    }
}

@Composable
private fun BandSign(band: Connection) = Row(verticalAlignment = Alignment.CenterVertically) {
    val (icon, colour, text) = when (band) {
        Connection.ON -> Triple(Icons.band, Green, "Band connected")
        Connection.CONNECTING -> Triple(Icons.band, hues.muted, "Connecting to the band")
        Connection.AWAY, Connection.OFF -> Triple(Icons.bandOff, hues.alert, "Band not connected")
    }
    Icon(icon, text, Modifier.size(24.dp), colour)
    if (band == Connection.CONNECTING) Text("…", color = hues.muted, style = Type.strong)
}

/** Tells for some seconds that the band is gone. */
@Composable
private fun BandNews(now: Connection, modifier: Modifier) {
    var before by remember { mutableStateOf(now) }
    var news by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(now) {
        val old = before
        before = now
        news = when {
            old == now || old == Connection.OFF -> null
            now == Connection.AWAY -> "Band lost. Trying again."
            now == Connection.OFF -> "Band not connected"
            else -> null
        }
        if (news != null) { delay(5000); news = null }
    }
    news?.let { Text(it, modifier.clip(CircleShape).background(hues.card).semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 16.dp, vertical = 8.dp), color = hues.alert, style = Type.strong) }
}

@Composable
private fun NextTurn(state: BandState, walk: Walk, files: FaceFiles, modifier: Modifier) {
    val h = hues
    val s = walk.step
    // Without a new place for a while the last one is not the truth any more.
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { delay(5000); now = SystemClock.elapsedRealtime() } }
    val old = walk.place?.let { (now - it.at) / 60_000 }?.takeIf { it >= 1 }
    Row(
        modifier.clip(RoundedCornerShape(24.dp)).background(h.card).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        if (s == null) {
            Icon(if (state.alerts) Icons.target else Icons.warning, null, Modifier.size(28.dp), if (state.alerts) h.tint else h.alert)
            Text(if (state.alerts) "Looking for your place. Go outside, or to a window." else "BandNav needs the precise location of the phone, and location switched on.", style = Type.small)
            return@Row
        }
        val away = s.off > 2000 || s.offRoute
        if (away) Icon(Icons.warning, null, Modifier.size(40.dp), h.alert)
        else Image(remember(s.action, h.dark) { files.icon(if (h.dark) Base.DARK else Base.LIGHT, "h${s.action}").asImageBitmap() }, null, Modifier.size(56.dp))
        Column(Modifier.weight(1f)) {
            Text(BandRoute.metres(if (away) s.off else s.metres), style = Type.figure, color = if (away) h.alert else h.ink)
            Text(if (s.off > 2000) "to the route" else if (s.offRoute) "Off the route" else (listOf(BandHub.turn(s)) + BandHub.where(s)).joinToString(", "), style = Type.strong, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (old != null) Quiet("Place from $old min ago")
        }
    }
}

/** What the band does during the hike, in two lines. */
@Composable
private fun BandLine(state: BandState, walk: Walk, made: dev.bandnav.core.Device, settings: Settings, actions: HikeActions, change: () -> Unit) {
    val h = hues
    val on = state.connection == Connection.ON
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(h.sunk).clickable(role = Role.Button, onClick = change).heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        BandSign(state.connection)
        Column(Modifier.weight(1f)) {
            Text(when (state.connection) {
                Connection.ON -> if (walk.broadcast) "Broadcast GPS, every ${Settings.REFRESH.first { it.first == settings.refresh }.second}" else "Broadcast GPS is off"
                Connection.CONNECTING -> "Connecting to the band"; Connection.AWAY -> "Band out of reach"; Connection.OFF -> "Band not connected"
            }, style = Type.strong)
            Quiet(when {
                on && state.facts?.let { Band(it.name, it.address).device } != made -> "This route is made for ${made.title}"
                on && state.route != walk.number -> "Choose the watchface of this route on the band"
                on && !walk.broadcast -> "The band uses its own GPS"
                on -> state.placed?.let { "Place sent ${at(it)}" } ?: "No place sent yet"
                state.connection == Connection.OFF -> state.problem?.let(::reason) ?: "The phone vibrates at turns"
                else -> "The phone vibrates at turns"
            })
        }
        if (state.connection == Connection.OFF && state.choose.isEmpty())
            Box(Modifier.clip(CircleShape).background(h.ink).clickable(role = Role.Button) { actions.connect(null) }.heightIn(min = 44.dp).padding(horizontal = 16.dp), Alignment.Center) { Text("Connect", color = h.ground, style = Type.strong) }
        else Icon(Icons.settings, "Change", Modifier.size(22.dp), h.muted)
    }
    for (b in state.choose) QuietButton(b.name, Icons.band, Modifier.fillMaxWidth()) { actions.connect(b) }
}

@Composable
private fun DemoControls(walk: Walk, demo: DemoWalk, actions: HikeActions) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Choice(DemoWalk.SPEEDS.map { it to "$it km/h" }, walk.kmh) { actions.speed(it) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        if (demo.playing) QuietButton("Pause", Icons.pause, Modifier.weight(1f), action = actions.pause)
        else QuietButton("Play", Icons.play, Modifier.weight(1f), action = actions.play)
        QuietButton("+100 m", null, Modifier.weight(1f), action = actions.skip)
    }
}

/** The map stays with you until it is moved by hand. The direction of walking is up, or north. */
@Composable
private fun MapView(map: HikeMap, walk: Walk, settings: Settings, covered: Boolean, friends: List<Friend>, clock: Long) {
    val h = hues
    val now = map.ready
    val place = walk.place
    val north = settings.northUp
    var follow by rememberSaveable { mutableStateOf(true) }
    var scale by rememberSaveable { mutableDoubleStateOf(1.5) } // metres in a dp
    var moved by remember { mutableStateOf<Pos?>(null) }

    // Who stands turns around with the phone in the hand; who walks may have it in a pocket.
    var time by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { delay(2000); time = SystemClock.elapsedRealtime() } }
    val stands = walk.demo == null && place != null && maxOf(time, place.at) - place.moved > STANDS
    val compass = compass(stands && follow, place)
    val course = compass ?: place?.course
    // Goes on past 360, so that the map always takes the short way round.
    var up by remember { mutableFloatStateOf(if (north) 0f else course ?: 0f) }
    LaunchedEffect(north, course, follow) {
        val by = turnBetween(up, if (north) 0f else course ?: 0f)
        // Small changes are errors of the GPS more often than a bend of the way.
        if (follow && (north || abs(by) >= if (compass != null) 2 else 8)) up += by
    }
    val turned by animateFloatAsState(up, tween(500), label = "up")

    val here = if (now != null && place != null) now.route.ground.pos(place.lat, place.lon) else null
    val area = now?.area
    // Far from the route its start is more useful than an empty map.
    val inside = here != null && area != null && here.x in area.left..area.left + area.width && here.y in area.top - area.height..area.top
    val centre = moved?.takeIf { !follow } ?: here?.takeIf { inside } ?: now?.route?.path?.points?.first() ?: Pos(0.0, 0.0)
    val seen by rememberUpdatedState(centre)
    val angle by rememberUpdatedState(turned)
    val anchor by animateFloatAsState(if (covered) 0.4f else if (north) 0.5f else 0.66f, label = "anchor")
    val names = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); textAlign = Paint.Align.CENTER } }
    Box(Modifier.fillMaxSize().background(Color(map.scheme.background))) {
        Canvas(Modifier.fillMaxSize().clipToBounds().semantics { contentDescription = "Map" }.pointerInput(map) {
            detectTransformGestures { _, pan, zoom, _ ->
                val mpp = scale / density
                // Two fingers only change the scale while the map follows.
                if (zoom == 1f || !follow) {
                    val a = Math.toRadians(angle.toDouble())
                    moved = Pos(seen.x - (pan.x * cos(a) - pan.y * sin(a)) * mpp, seen.y + (pan.y * cos(a) + pan.x * sin(a)) * mpp)
                    follow = false
                }
                scale = (scale / zoom).coerceIn(HikeMap.SCALES.first() / 1.5, HikeMap.SCALES.last())
            }
        }) {
            map.fresh
            if (now == null || area == null) return@Canvas
            val mpp = scale / density
            val midX = size.width / 2
            val midY = size.height * anchor
            // Pixels from the centre with north up, and on the turned screen.
            fun x(p: Pos) = ((p.x - centre.x) / mpp).toFloat()
            fun y(p: Pos) = ((centre.y - p.y) / mpp).toFloat()
            val a = Math.toRadians(-turned.toDouble())
            fun sx(x: Float, y: Float) = midX + (x * cos(a) - y * sin(a)).toFloat()
            fun sy(x: Float, y: Float) = midY + (x * sin(a) + y * cos(a)).toFloat()
            val reach = hypot(midX, maxOf(midY, size.height - midY)) * mpp

            fun squares(c: android.graphics.Canvas, level: Int): Set<Long> {
                val side = HikeMap.SIZE * map.mpp(level) // metres
                val wide = (side / mpp).toFloat()
                val half = wide * 0.71f
                val keys = HashSet<Long>()
                fun range(from: Double, length: Double) = maxOf(0, ((from - reach) / side).toInt())..minOf(HikeMap.count(length, map.mpp(level)) - 1, ((from + reach) / side).toInt())
                for (row in range(area.top - centre.y, area.height)) for (col in range(centre.x - area.left, area.width)) {
                    val left = x(Pos(area.left + col * side, 0.0))
                    val top = y(Pos(0.0, area.top - row * side))
                    val atX = sx(left + wide / 2, top + wide / 2)
                    val atY = sy(left + wide / 2, top + wide / 2)
                    if (atX < -half || atY < -half || atX > size.width + half || atY > size.height + half) continue
                    val key = HikeMap.key(level, col, row)
                    keys += key
                    // A little larger, or the turned map shows lines between the squares.
                    map.square(key)?.let { c.drawBitmap(it, null, RectF(left - 0.5f, top - 0.5f, left + wide + 0.5f, top + wide + 0.5f), Smooth) }
                }
                return keys
            }
            val level = map.level(scale)
            drawIntoCanvas { canvas ->
                val c = canvas.nativeCanvas
                val save = c.save()
                c.translate(midX, midY)
                c.rotate(-turned)
                // Until the squares of a new scale are drawn, those of the next ones stand in.
                if (level + 1 < HikeMap.SCALES.size) squares(c, level + 1)
                if (level > 0) squares(c, level - 1)
                map.want(squares(c, level))
                c.restoreToCount(save)
                if (scale < 8) {
                    names.textSize = 14 * density
                    for (p in now.route.points) {
                        val name = p.name ?: continue
                        val at = now.route.path.at(p.at.toDouble())
                        val atX = sx(x(at), y(at))
                        val atY = sy(x(at), y(at)) - 12 * density
                        names.style = Paint.Style.STROKE; names.strokeWidth = 4 * density; names.color = map.scheme.background
                        c.drawText(name, atX, atY, names)
                        names.style = Paint.Style.FILL; names.color = map.scheme.theme.text
                        c.drawText(name, atX, atY, names)
                    }
                }
                crew(c, friends, walk.step?.along, clock, density, h.card.toArgb(), h.ink.toArgb(), size.width, { f -> now.route.ground.pos(f.lat!!, f.lon!!).let { sx(x(it), y(it)) to sy(x(it), y(it)) } })
                if (here != null) you(c, sx(x(here), y(here)), sy(x(here), y(here)), course?.let { it - turned }, density)
            }
        }
        if (map.problem != null) Note(Icons.warning, map.problem!!, h.alert, Modifier.align(Alignment.Center).padding(40.dp))
        else if (now == null) CircularProgressIndicator(Modifier.align(Alignment.Center).size(34.dp), color = h.tint, trackColor = h.sunk)
        Column(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 104.dp, end = 12.dp), Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(h.card).clickable(role = Role.Button) { settings.northUp = !north; follow = true; moved = null }.semantics { contentDescription = if (north) "Turn the map with me" else "North up" }, Alignment.Center) {
                val ink = h.ink
                Canvas(Modifier.size(30.dp)) {
                    rotate(-turned) {
                        fun half(way: Float) = Path().apply { moveTo(center.x, center.y + way * size.height / 2); lineTo(center.x + size.width * 0.18f, center.y); lineTo(center.x - size.width * 0.18f, center.y); close() }
                        drawPath(half(-1f), Color(0xFFE5483A)); drawPath(half(1f), ink)
                    }
                }
            }
            if (!follow) SoftIcon(Icons.target, "Back to my place") { follow = true; moved = null }
        }
    }
}

/** The friends as dots with their number, or as rings where the place is old, and beside each the name and how far along the route they are. */
private fun crew(c: android.graphics.Canvas, friends: List<Friend>, mine: Double?, now: Long, d: Float, ground: Int, ink: Int, width: Float, at: (Friend) -> Pair<Float, Float>) {
    val taken = ArrayList<RectF>()
    friends.filter { it.lat != null }.sortedBy { !it.silent(now) }.forEach { f ->
        val (x, y) = at(f)
        val old = f.old(now)
        Dot.color = 0xFFFFFFFF.toInt(); c.drawCircle(x, y, 15.5f * d, Dot)
        Dot.color = f.colour; c.drawCircle(x, y, (if (old) 14.5f else 13f) * d, Dot)
        if (old) { Dot.color = 0xFFFFFFFF.toInt(); c.drawCircle(x, y, 10.5f * d, Dot) }
        Word.textSize = 15 * d; Word.color = if (old) f.colour else 0xFFFFFFFF.toInt(); Word.textAlign = Paint.Align.CENTER
        c.drawText("${f.number}", x, y + 5.4f * d, Word)
        val gap = if (f.along != null && mine != null) abs(f.along - mine) else null
        val text = (if (gap == null || gap < 15) f.title else "${f.title} ${BandRoute.metres(gap)}") + if (old) ", ${f.minutes(now)} min ago" else ""
        Word.textSize = 13.5f * d; Word.textAlign = Paint.Align.LEFT
        val long = Word.measureText(text) + 14 * d
        // On the other side where the screen ends, and below another name that is there already.
        val left = if (x + 20 * d + long > width) x - 20 * d - long else x + 20 * d
        val box = RectF(left, y - 11 * d, left + long, y + 11 * d)
        while (true) { val hit = taken.find { RectF.intersects(it, box) } ?: break; box.offset(0f, hit.bottom + 2 * d - box.top) }
        taken += box
        Dot.color = ground; c.drawRoundRect(box, 11 * d, 11 * d, Dot)
        Word.color = ink
        c.drawText(text, box.left + 7 * d, box.centerY() + 4.8f * d, Word)
    }
}

private val Dot = Paint(Paint.ANTI_ALIAS_FLAG)
private val Word = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }

private const val STANDS = 10_000L

private val Smooth = Paint(Paint.FILTER_BITMAP_FLAG)
private val You = Paint(Paint.ANTI_ALIAS_FLAG)

/** A blue arrow to where you walk or look, or a dot while that is not known. */
private fun you(c: android.graphics.Canvas, x: Float, y: Float, course: Float?, d: Float) {
    val save = c.save()
    c.translate(x, y)
    c.rotate(course ?: 0f)
    val shape = android.graphics.Path().apply {
        if (course == null) addCircle(0f, 0f, 10 * d, android.graphics.Path.Direction.CW)
        else { moveTo(0f, -21 * d); lineTo(15 * d, 17 * d); lineTo(0f, 8 * d); lineTo(-15 * d, 17 * d); close() }
    }
    You.color = 0xFFFFFFFF.toInt(); You.style = Paint.Style.FILL_AND_STROKE; You.strokeWidth = 5 * d; You.strokeJoin = Paint.Join.ROUND
    c.drawPath(shape, You)
    You.color = 0xFF2F6BFF.toInt(); You.style = Paint.Style.FILL
    c.drawPath(shape, You)
    c.restoreToCount(save)
}
