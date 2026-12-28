package dev.bandnav.phone

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.bandnav.core.Device
import dev.bandnav.core.Gps

/** Where the key of the band is entered. A saved key is never shown again. */
@Composable
fun BandKeySheet(key: BandKey, band: Band?, close: () -> Unit) {
    // Not saved with the state of the screen.
    var text by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val saved = if (band == null) key.saved else key.has(band)
    ChoiceSheet(band?.let { "Key of ${it.device?.short ?: it.name} ${it.tail}" } ?: "Band key", close, button = if (text.isEmpty()) "Done" else "Save", done = { if (text.isEmpty() || key.save(text, band)) close() else wrong = true }) {
        Column(Modifier.padding(horizontal = 22.dp), Arrangement.spacedBy(12.dp)) {
            Text("The same key as in Gadgetbridge: 32 digits and letters. It is stored encrypted on this phone and is used only to log in to the band.", color = hues.muted)
            if (saved) Note(Icons.check, "A key is saved. Enter another one to replace it.", hues.tint)
            OutlinedTextField(
                text, { text = it.take(80); wrong = false }, Modifier.fillMaxWidth(), singleLine = true, textStyle = Type.body, shape = RoundedCornerShape(16.dp), label = { Text("Key") }, isError = wrong,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            )
            if (wrong) Text("This is not a band key. It has 32 characters: 0-9 and a-f.", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = hues.alert, style = Type.small)
            if (saved) QuietButton("Remove the key", Icons.trash, Modifier.fillMaxWidth(), hues.alert) { key.remove(band) }
        }
    }
}

class BandActions(val connect: (Band?) -> Unit, val disconnect: () -> Unit)

/** The state of the band in a word or its battery; the sheet has the rest. */
@Composable
fun BandPill(band: BandState, open: () -> Unit) = LimitedText(1.3f) {
    val h = hues
    val on = band.connection == Connection.ON
    Row(
        Modifier.clip(CircleShape).background(h.card).clickable(role = Role.Button, onClick = open).semantics { contentDescription = "Band" }.heightIn(min = 48.dp).padding(horizontal = 14.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        if (band.connection == Connection.CONNECTING) CircularProgressIndicator(Modifier.size(20.dp), color = h.tint, trackColor = h.sunk, strokeWidth = 3.dp)
        else Icon(Icons.band, null, Modifier.size(22.dp), if (on) h.tint else h.muted)
        Text(when (band.connection) {
            Connection.ON -> band.facts?.battery?.let { "$it %" } ?: "Connected"
            Connection.AWAY -> if (band.taken) "Not connected" else "Out of reach"
            Connection.CONNECTING -> "Connecting"
            Connection.OFF -> "Not connected"
        }, color = if (on) h.ink else h.muted, style = Type.label, maxLines = 1)
    }
}

/** What the band says about itself, and the connection for a hike. */
@Composable
fun BandSheet(band: BandState, routes: List<Saved>, actions: BandActions, close: () -> Unit) = ChoiceSheet(band.facts?.name?.removePrefix("Xiaomi ") ?: "Band", close) {
    val h = hues
    val facts = band.facts
    val route = routes.find { it.number == band.route }
    Column(Modifier.padding(horizontal = 22.dp), Arrangement.spacedBy(14.dp)) {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp)) {
            when (band.connection) {
                Connection.ON -> {
                    Note(Icons.check, "Connected", h.tint)
                    if (!band.alerts) Note(Icons.warning, "No turn alerts: location is off, or not allowed", h.alert)
                    else if (route == null) Note(Icons.info, "For turn alerts, show a BandNav watchface")
                }
                Connection.AWAY -> if (!band.taken) Note(Icons.bandOff, "Out of reach, retrying…")
                Connection.CONNECTING -> Note(Icons.band, "Connecting…")
                Connection.OFF -> if (band.problem == null) Column {
                    Text("Not connected", style = Type.strong)
                    Text("Needed only for turn alerts", color = h.muted, style = Type.small)
                }
            }
            Rivals(band)
            if (route?.look?.source == Gps.SCREEN && band.connection == Connection.ON) Note(Icons.info, "Better alerts: on the band, set GPS to \"Always on\"")
        }
        if (band.connection == Connection.ON && band.walk == null && route?.look?.source == Gps.PHONE) Note(Icons.info, "This watchface needs Broadcast GPS: start a hike")
        // Without a link these would be the values of another time.
        if (facts != null && band.connection == Connection.ON) {
            facts.battery?.let { Fact("Battery", "$it %", if (facts.charging) "Charging" else "Not charging") }
            facts.free?.let { free ->
                val one = routes.map { it.bytes }.average().takeIf { it > 0 }
                val fit = one?.let { (free / it).toInt() }?.let { if (it == 0) "no room for another route" else "room for about $it ${if (it == 1) "route" else "routes"}" }
                Fact("Free space", megabytes(free), listOfNotNull(facts.total?.let { "Of ${megabytes(it)}" }, fit).joinToString(", "))
            }
            facts.faces?.let { Fact("Watchfaces", "$it", "${facts.ours ?: 0} from BandNav") }
            facts.weather?.let { Fact("Weather", at(it).removePrefix("at "), "Last sent to the band") }
        }
        if (band.choose.isNotEmpty()) for (b in band.choose) QuietButton(b.name, Icons.band, Modifier.fillMaxWidth()) { actions.connect(b) }
        else if (band.connection == Connection.OFF) MainButton("Connect", Icons.band, Modifier.fillMaxWidth()) { actions.connect(null) }
        else QuietButton("Disconnect", null, Modifier.fillMaxWidth(), action = actions.disconnect)
    }
}

/** What went wrong, and the way to stop the app that holds the band. */
@Composable
private fun Rivals(band: BandState) {
    val context = LocalContext.current
    val apps = remember(band.connection) { Rival.installed(context) }
    val name = apps.joinToString(" or ") { it.name }
    if (band.taken) Note(Icons.warning, "${name.ifEmpty { "Another app" }} is using the band", hues.alert)
    else band.problem?.let { Note(Icons.warning, it, hues.alert) }
    if (band.taken || band.problem == BandHub.NO_LINK) for (a in apps) QuietButton("Force stop ${a.name}", null, Modifier.fillMaxWidth()) { a.settings(context) }
}

@Composable
private fun Fact(title: String, value: String, text: String) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(title, style = Type.strong)
        Text(text, color = hues.muted, style = Type.small)
    }
    Text(value, color = hues.tint, style = Type.strong)
}

/** Progress and result of sending without Gadgetbridge. */
@Composable
fun DirectDialog(sender: DirectSender, stay: (Band) -> Unit, retry: () -> Unit, build: (Int, Device) -> Unit, other: () -> Unit) {
    val state = sender.state ?: return
    if (state is DirectSender.State.Other) {
        val one = state.parcels.singleOrNull()
        return OtherDevice(state.parcels.first().device, state.band, sender::stop, one?.let { p -> { sender.stop(); state.band.device?.let { build(p.number, it) } } }, other)
    }
    @Composable fun button(text: String, action: () -> Unit) = TextButton(action) { Text(text, style = Type.strong) }
    if (state is DirectSender.State.Sending) {
        val window = LocalActivity.current?.window
        DisposableEffect(window) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
    }
    AlertDialog(
        { if (state !is DirectSender.State.Sending) sender.stop() },
        confirmButton = {
            when (state) {
                is DirectSender.State.Failed -> button("Try again", retry)
                is DirectSender.State.Done -> if (state.staying) button("Done", sender::stop) else button("Stay connected") { stay(state.band); sender.stop() }
                else -> button("Cancel", sender::stop)
            }
        },
        dismissButton = { if (state is DirectSender.State.Failed) button("Close", sender::stop) else if (state is DirectSender.State.Done && !state.staying) button("Disconnect", sender::stop) },
        title = {
            Text(when (state) {
                is DirectSender.State.Choose -> "Which one?"
                is DirectSender.State.Other -> ""
                is DirectSender.State.Sending -> "Sending to the band"
                is DirectSender.State.Done -> "On the band"
                is DirectSender.State.Failed -> "Not sent"
            })
        },
        text = {
            when (state) {
                is DirectSender.State.Choose -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (b in state.bands) QuietButton(b.name, Icons.band, Modifier.fillMaxWidth()) { sender.send(state.parcels, b) }
                }
                is DirectSender.State.Other -> {}
                is DirectSender.State.Sending -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    state.which?.let { Text(it, style = Type.strong) }
                    Text(if (state.share == null) "Connecting. Keep the band near the phone." else "${(state.share * 100).toInt()} %. Keep the band near the phone and BandNav open.")
                    Text(state.about, color = hues.muted, style = Type.small)
                    ProgressLine(state.share ?: 0f, state.share == null, Modifier.fillMaxWidth())
                }
                is DirectSender.State.Done -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(if (state.count > 1) "${state.count} watchfaces are on the band. Choose one there." else if (state.chosen) "The watchface is on the band." else "The watchface was sent. Choose it on the band.")
                    if (state.left.isNotEmpty()) Note(Icons.info, "Not sent, made for another device: ${state.left.joinToString()}.")
                    if (!state.staying) Text("Stay connected to feel turns while its screen is dark. Without it the band navigates alone, and other apps can use it.")
                    Text(state.about, color = hues.muted, style = Type.small)
                }
                is DirectSender.State.Failed -> Text(state.text)
            }
        },
        shape = RoundedCornerShape(28.dp), containerColor = hues.card,
    )
}

/** Why there is no link, short enough for the panel; the sheet of the band has the whole text. */
internal fun reason(problem: String) = when {
    problem == BandHub.NO_LINK -> "Another app may be using it"
    problem == BandHub.NO_BAND -> "Not paired, or Bluetooth is off"
    problem == BandHub.NO_PERMISSION -> "Nearby devices is not allowed"
    problem == BandHub.STOPPED -> "It stopped answering"
    else -> problem
}
