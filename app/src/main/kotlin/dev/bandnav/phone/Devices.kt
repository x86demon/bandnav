package dev.bandnav.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.bandnav.core.Device
import dev.bandnav.core.Layout

/** The devices the user can choose. Those that nobody has tried are only in builds for testers. */
val OFFERED: List<Device> = Device.entries.filter { it.tested || BuildConfig.ALL_DEVICES }

/** Why a device was chosen for a new route. */
enum class Reason { CONNECTED, CHOSEN, ONLY }

/** The device for a new route: the connected one, else the one chosen last, else the only one paired with the phone. Null: the user has to say it. */
fun deviceFor(connected: Device?, last: Device?, paired: List<Device>, offered: List<Device> = OFFERED): Pair<Device, Reason>? {
    if (connected in offered) return connected!! to Reason.CONNECTED
    if (last in offered) return last!! to Reason.CHOSEN
    return (paired.filter { it in offered }.distinct().singleOrNull() ?: offered.singleOrNull())?.let { it to Reason.ONLY }
}

/** Short enough for a button. */
val Device.short get() = title.removePrefix("Smart ")

/** Which one of several devices of the same kind: the end of its Bluetooth name. */
val Band.tail get() = name.takeLast(4)

private val Device.looks get() = when (layout) { Layout.LARGE -> "Large screen"; Layout.WIDE -> "Large screen"; Layout.NARROW -> "Narrow screen" }

/** The device a route is made for; a tap opens the list. */
@Composable
fun DeviceRow(device: Device, line: String, open: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(hues.card).clickable(role = Role.Button, onClick = open).padding(horizontal = 15.dp, vertical = 13.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Icon(Icons.band, null, Modifier.size(24.dp), hues.tint)
    Column(Modifier.weight(1f)) {
        Text(device.title, style = Type.strong)
        Quiet(line)
    }
    Icon(Icons.chevron, null, Modifier.size(20.dp), hues.muted)
}

/** connected: the device BandNav is connected to now, with its battery. */
@Composable
fun DeviceSheet(chosen: Device?, band: BandState?, close: () -> Unit, note: String = "Changing the device builds the map again.", choose: (Device) -> Unit) = ChoiceSheet("Your device", close, button = if (chosen != null) "Done" else "Later") {
    val facts = band?.facts?.takeIf { band.connection == Connection.ON }
    val now = facts?.let { Band(it.name, it.address) }
    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        @Composable fun group(title: String, all: List<Device>, text: (Device) -> String) {
            if (all.isEmpty()) return
            Text(title, Modifier.padding(start = 6.dp, top = 8.dp).semantics { heading() }, color = hues.tint, style = Type.label)
            Group(ground = hues.sunk) {
                for (d in all) line({ choose(d) }) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.title, style = Type.strong)
                            Quiet(text(d))
                        }
                        if (!d.tested) Text("Not tested", Modifier.clip(CircleShape).background(hues.card).padding(horizontal = 10.dp, vertical = 5.dp), color = hues.alert, style = Type.label)
                        if (d == chosen) Icon(Icons.check, "Chosen", Modifier.size(22.dp), hues.tint)
                    }
                }
            }
        }
        val here = now?.device?.takeIf { it in OFFERED }
        group("Connected now", listOfNotNull(here)) { listOfNotNull(now!!.tail, facts.battery?.let { "battery $it %" }).joinToString() }
        val others = OFFERED - listOfNotNull(here).toSet()
        group("GPS in the band, no phone needed", others.filter { it.gps }) { if (it.tested) "Works" else it.looks }
        group("GPS from the phone, keep it with you", others.filter { !it.gps }) { it.looks }
        if (OFFERED.any { !it.tested }) Quiet("Not tested: made for the size of this screen, but nobody has walked with it yet. Tell us how it goes.", Modifier.padding(horizontal = 6.dp))
        Quiet(note, Modifier.padding(horizontal = 6.dp))
    }
}

/** BandNav is connected to one device and the watchface is for another. build is null for several routes. */
@Composable
fun OtherDevice(made: Device, now: Band, close: () -> Unit, build: (() -> Unit)?, other: () -> Unit) = ChoiceSheet("Another device is connected", close, button = "Close") {
    Column(Modifier.padding(horizontal = 22.dp), Arrangement.spacedBy(12.dp)) {
        Group(ground = hues.sunk) {
            line { Column { Quiet("This watchface is made for"); Text(made.title, style = Type.strong) } }
            line { Column { Quiet("Connected now"); Text(now.device?.title ?: now.name, style = Type.strong) } }
        }
        Text("Nothing was sent. It would not run there.")
        if (build != null && now.device in OFFERED) MainButton("Build for ${now.device!!.title}", Icons.band, Modifier.fillMaxWidth(), action = build)
        QuietButton("Choose another device", null, Modifier.fillMaxWidth(), action = other)
    }
}

/** Gadgetbridge installs a watchface on any device, also on a wrong one. */
@Composable
fun CheckDevice(device: Device, close: () -> Unit, open: (sure: Boolean) -> Unit) {
    var sure by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        close,
        confirmButton = { TextButton({ open(sure) }) { Text("Open Gadgetbridge", style = Type.strong) } },
        dismissButton = { TextButton(close) { Text("Cancel", style = Type.strong) } },
        title = { Text("Check the device") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Gadgetbridge does not tell BandNav which device it is connected to. This watchface is only for")
                Text(device.title, Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(hues.sunk).padding(14.dp), style = Type.strong, textAlign = TextAlign.Center)
                Tick("Do not ask again for this device", sure) { sure = it }
            }
        },
        shape = RoundedCornerShape(28.dp), containerColor = hues.card,
    )
}
