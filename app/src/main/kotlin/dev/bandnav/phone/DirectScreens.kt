package dev.bandnav.phone

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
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
import androidx.compose.runtime.saveable.rememberSaveable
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

/** Where the key of a device is entered. saved is called with a new one. verb: what comes next. */
@Composable
fun BandKeySheet(key: BandKey, band: Band, close: () -> Unit, verb: String = "Save", saved: () -> Unit = close) {
    val context = LocalContext.current
    // Not saved with the state of the screen.
    var text by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var where by rememberSaveable { mutableStateOf(false) }
    ChoiceSheet("Key of ${band.device?.short ?: band.name} ${band.tail}", close, button = "Close") {
        Column(Modifier.padding(horizontal = 22.dp), Arrangement.spacedBy(12.dp)) {
            Text("32 digits and letters. You do this once.", color = hues.muted)
            if (key.has(band)) Note(Icons.check, "Saved. A new one replaces it.", hues.tint)
            OutlinedTextField(
                text, { text = it.take(80); wrong = false }, Modifier.fillMaxWidth(), singleLine = true, textStyle = Type.body, shape = RoundedCornerShape(16.dp), label = { Text("Key") }, isError = wrong,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            )
            if (wrong) Text("This is not a key. It has 32 characters: 0-9 and a-f.", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = hues.alert, style = Type.small)
            QuietButton("Paste", null, Modifier.fillMaxWidth()) {
                val copied = context.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
                text = copied.take(80)
                wrong = BandLink.key(copied) == null
            }
            MainButton(verb, if (verb == "Save") null else Icons.band, Modifier.fillMaxWidth(), enabled = text.isNotEmpty()) { if (key.save(text, band)) saved() else wrong = true }
            if (where) {
                Text("Mi Fitness makes the key when it pairs the watch. The guide shows how to read it. It is stored encrypted, only on this phone.", color = hues.muted, style = Type.small)
                QuietButton("Open the guide", null, Modifier.fillMaxWidth()) { try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KEY_GUIDE))) } catch (e: ActivityNotFoundException) { /* no browser */ } }
            } else TextButton({ where = true }, Modifier.align(Alignment.CenterHorizontally)) { Text("Where do I find the key?", color = hues.tint, style = Type.strong) }
        }
    }
}

private const val KEY_GUIDE = "https://github.com/x86demon/bandnav/blob/main/docs/guide.md#2-get-the-key-of-your-band"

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

/** What the user should know about the connection. mine: it is about this device. */
@Composable
fun BandNotes(band: BandState, routes: List<Saved>, mine: Boolean) = Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp)) {
    val route = routes.find { it.number == band.route }
    if (mine && band.connection == Connection.ON) {
        if (!band.alerts) Note(Icons.warning, "No turn alerts: location is off, or not allowed", hues.alert)
        else if (route == null) Note(Icons.info, "For turn alerts, show a BandNav watchface")
        if (route?.look?.source == Gps.SCREEN) Note(Icons.info, "Better alerts: on the band, set GPS to \"Always on\"")
        if (band.walk == null && route?.look?.source == Gps.PHONE) Note(Icons.info, "This watchface needs Broadcast GPS: start a hike")
    }
    if (mine || band.connection == Connection.OFF) Rivals(band)
}

/** Only with a link: without it these would be the values of another time. */
@Composable
fun BandFactRows(band: BandState, routes: List<Saved>) {
    val facts = band.facts ?: return
    facts.battery?.let { Fact("Battery", "$it %", if (facts.charging) "Charging" else "Not charging") }
    facts.free?.let { free ->
        val one = routes.map { it.bytes }.average().takeIf { it > 0 }
        val fit = one?.let { (free / it).toInt() }?.let { if (it == 0) "no room for another route" else "room for about $it ${if (it == 1) "route" else "routes"}" }
        Fact("Free space", megabytes(free), listOfNotNull(facts.total?.let { "Of ${megabytes(it)}" }, fit).joinToString(", "))
    }
    facts.faces?.let { Fact("Watchfaces", "$it", "${facts.ours ?: 0} from BandNav") }
    facts.weather?.let { Fact("Weather", at(it).removePrefix("at "), "Last sent to the band") }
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
