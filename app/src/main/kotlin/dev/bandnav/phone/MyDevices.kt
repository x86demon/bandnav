package dev.bandnav.phone

import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.PersistableBundle
import android.provider.Settings.ACTION_BLUETOOTH_SETTINGS
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.launch
import java.io.Closeable

/** The user's devices and what can be done with them. paired is null without the permission. */
class MyDevices(
    val band: BandState, val paired: List<Band>?, val key: BandKey, val allow: () -> Unit,
    val connect: (Band) -> Unit, val disconnect: () -> Unit, val open: (Band) -> Unit,
    /** Searching is allowed. */
    val search: Boolean = false, val help: () -> Unit = {},
) {
    /** The connection of this one. */
    fun of(b: Band) = if (band.to?.address == b.address) band.connection else Connection.OFF

    /** With the end of its Bluetooth name when there are two of a kind. */
    fun title(b: Band) = listOfNotNull(b.device?.title ?: b.name, b.tail.takeIf { paired.orEmpty().count { it.device == b.device } > 1 }).joinToString(" ")

    fun line(b: Band) = when (of(b)) {
        Connection.ON -> listOfNotNull("Connected", band.facts?.battery?.let { "$it %" }).joinToString()
        Connection.CONNECTING -> "Connecting…"
        Connection.AWAY -> if (band.taken) "Used by another app" else "Out of reach, retrying…"
        Connection.OFF -> if (key.has(b)) "Not connected" else "Key needed"
    }
}

/** One line for each device, with its button. */
@Composable
private fun DeviceList(my: MyDevices) = Group {
    if (my.paired == null) row(Icons.search, "Show my devices", "Asks for the permission Nearby devices", my.allow)
    for (b in my.paired.orEmpty()) line({ my.open(b) }) {
        IconLine(if (my.of(b) == Connection.ON) Icons.check else Icons.band, my.title(b), my.line(b)) {
            if (my.of(b) != Connection.OFF) Pill("Disconnect", false, my.disconnect)
            else Pill(if (my.key.has(b)) "Connect" else "Enter key", true) { my.connect(b) }
        }
    }
}

@Composable
private fun Pill(text: String, strong: Boolean, action: () -> Unit) = Box(
    Modifier.clip(CircleShape).background(if (strong) hues.ink else hues.ground).clickable(role = Role.Button, onClick = action).heightIn(min = 44.dp).padding(horizontal = 16.dp), Alignment.Center,
) { Text(text, color = if (strong) hues.ground else hues.tint, style = Type.label, maxLines = 1) }

/** Everything about one device. */
@Composable
fun DevicePage(my: MyDevices, b: Band, routes: List<Saved>, close: () -> Unit, change: () -> Unit, forget: () -> Unit) = ChoiceSheet(my.title(b), close) {
    val activity = LocalActivity.current
    var key by remember { mutableStateOf<String?>(null) }
    val on = my.of(b) != Connection.OFF
    Column(Modifier.padding(horizontal = 22.dp), Arrangement.spacedBy(14.dp)) {
        BandNotes(my.band, routes, mine = on)
        if (my.of(b) == Connection.ON) BandFactRows(my.band, routes)
        if (b.device?.takesHelp == true) Group(ground = hues.sunk) {
            if (my.of(b) == Connection.ON) line { IconLine(Icons.target, "GPS of the watch", my.band.help?.text ?: "Starts faster with the position of the phone") { if (my.band.help == Help.BUSY) Spinner() else Pill("Refresh", false, my.help) } }
            line { IconLine(Icons.compass, "Compass", "After every restart: open the Compass app on the watch and draw a figure 8") }
        }
        Group(ground = hues.sunk) {
            line {
                IconLine(Icons.lock, "Key", if (my.key.has(b)) "Saved" else "Needed to connect") {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (my.key.has(b)) Pill("Show", false) { activity?.let { unlock(it) { key = my.key.text(b) } } }
                        Pill(if (my.key.has(b)) "Change" else "Enter key", false, change)
                    }
                }
            }
            row(Icons.trash, "Forget", "Removes its key. It stays paired with the phone.", forget)
        }
        if (on) QuietButton("Disconnect", null, Modifier.fillMaxWidth(), action = my.disconnect)
        else if (my.key.has(b)) MainButton("Connect", Icons.band, Modifier.fillMaxWidth()) { my.connect(b) }
    }
    key?.let { KeyDialog(it) { key = null } }
}

/** Only after the lock of the phone, when it has one. */
private fun unlock(activity: Activity, then: () -> Unit) {
    if (!activity.getSystemService(KeyguardManager::class.java).isDeviceSecure) return then()
    BiometricPrompt.Builder(activity).setTitle("Show the key").setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL).build()
        .authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = then()
        })
}

/** Not in screenshots, and gone when the user leaves the app. */
@Composable
private fun KeyDialog(key: String, close: () -> Unit) {
    val context = LocalContext.current
    LifecycleStartEffect(Unit) { onStopOrDispose { close() } }
    AlertDialog(
        close,
        confirmButton = { TextButton({ copy(context, key); close() }) { Text("Copy", style = Type.strong) } },
        dismissButton = { TextButton(close) { Text("Close", style = Type.strong) } },
        title = { Text("Key") },
        text = { Text(key.chunked(8).chunked(2).joinToString("\n") { it.joinToString(" ") }, style = Type.heading.copy(fontFamily = FontFamily.Monospace)) },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn), shape = RoundedCornerShape(28.dp), containerColor = hues.card,
    )
}

private fun copy(context: Context, key: String) {
    val clip = ClipData.newPlainText("Key", key)
    // Android 13 and later do not show it then.
    clip.description.extras = PersistableBundle().apply { putBoolean(if (android.os.Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true) }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

/** The page of the devices. It looks for new ones by itself, but not during a connection, which that would disturb. here: paired with the phone already, but forgotten in BandNav. */
@Composable
fun DevicesScreen(my: MyDevices, direct: Boolean, pairing: Pairing, here: List<Band>, routes: List<Saved>, go: (Screen) -> Unit, change: () -> Unit, paired: (Band) -> Unit) = Box(Modifier.fillMaxSize().background(hues.ground)) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var round by remember { mutableIntStateOf(0) }
    var found by remember { mutableStateOf(emptyList<Band>()) }
    var searching by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<Band?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val known = my.paired.orEmpty()
    val free = my.band.connection == Connection.OFF
    LaunchedEffect(direct, my.search) { if (direct && my.search && free && round == 0) round = 1 }
    DisposableEffect(round) {
        val search: Closeable? = if (round == 0) null else try {
            searching = true
            problem = null
            pairing.search({ b -> if (found.none { it.address == b.address }) found = found + b }, { searching = false }).also { if (it == null) problem = "Bluetooth is off" }
        } catch (e: SecurityException) { problem = "BandNav may not search. Allow Nearby devices."; null }
        if (search == null) searching = false
        onDispose { search?.close() }
    }
    Column(Modifier.fillMaxSize()) {
        PageTitle("Devices")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp), Arrangement.spacedBy(12.dp)) {
            if (!direct) {
                Text("Gadgetbridge connects your band and installs the routes.", Modifier.padding(horizontal = 6.dp), color = hues.muted)
                Text("BandNav can do it too, and can send the GPS of the phone.", Modifier.padding(horizontal = 6.dp), color = hues.muted)
                MainButton("Connect with BandNav", Icons.band, Modifier.fillMaxWidth(), action = change)
                return@Column
            }
            BandNotes(my.band, routes, mine = !free)
            if (known.isNotEmpty() || my.paired == null) {
                Title("My devices")
                DeviceList(my)
            }
            for (b in my.band.choose) QuietButton(b.name, Icons.band, Modifier.fillMaxWidth()) { my.connect(b) }
            val new = (here + found).distinctBy { it.address }.filter { b -> known.none { it.address == b.address } }
            if (searching || new.isNotEmpty() || known.isEmpty()) Title("Nearby", if (searching) "Searching…" else null)
            if (new.isNotEmpty()) Group {
                for (b in new) line {
                    IconLine(Icons.band, b.device?.title ?: b.name, if (busy === b) "Accept on the phone and the watch" else b.tail) {
                        if (busy === b) Spinner() else Pill("Connect", true) {
                            if (busy == null) {
                                busy = b; problem = null
                                scope.launch {
                                    val ok = try { pairing.pair(b) } catch (e: SecurityException) { false }
                                    busy = null
                                    if (ok) paired(b) else problem = "Not paired. On the watch choose Pair new phone, then try again."
                                }
                            }
                        }
                    }
                }
            }
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { problem?.let { Note(Icons.warning, it, hues.alert) } }
            if (problem != null) QuietButton("Bluetooth settings", null, Modifier.fillMaxWidth()) { context.startActivity(Intent(ACTION_BLUETOOTH_SETTINGS)) }
            if (busy == null) Quiet("Not in the list? On the watch choose Pair new phone. Do not reset it: that changes its key.", Modifier.padding(horizontal = 6.dp))
        }
    }
    if (direct) MainBar(Screen.DEVICES, go, Icons.search, "Find", "Search") { if (my.search) round++ else my.allow() } else MainBar(Screen.DEVICES, go)
}

@Composable
private fun Title(text: String, end: String? = null) = Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp)) {
    Text(text, Modifier.weight(1f).semantics { heading() }, color = hues.tint, style = Type.label)
    if (end != null) Text(end, color = hues.muted, style = Type.small)
}

@Composable
private fun Spinner() = CircularProgressIndicator(Modifier.size(22.dp), color = hues.tint, trackColor = hues.sunk, strokeWidth = 3.dp)
