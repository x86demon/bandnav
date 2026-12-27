package dev.bandnav.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.bandnav.core.Gps
import dev.bandnav.core.MapChoice

/** What the watchface does on the band: direction of the map, screens, start and weather. For one route, and in the settings for the next ones. */
@Composable
fun DirectionChoices(look: Look, size: (MapChoice) -> Pair<Long, Boolean>?, fits: (MapChoice) -> Boolean = { true }, change: (Look) -> Unit) = Column(Modifier.padding(horizontal = 16.dp).selectableGroup(), Arrangement.spacedBy(8.dp)) {
    for ((choice, title, line) in listOfNotNull(
        Triple(MapChoice.BOTH, "Follows route and north up", "You choose on the band").takeIf { look.large },
        Triple(MapChoice.ROUTE, "Follows route", "The way ahead is mostly up"),
        Triple(MapChoice.NORTH, "North up", "Like a paper map, best for long routes"),
    )) fits(choice).let { can -> Direction(look.map == choice, title, if (can) line else "Too many map pictures for this route", if (can) size(choice) else null, can) { change(look.copy(map = choice)) } }
}

val MapChoice.short get() = when (this) { MapChoice.BOTH -> "Route + north"; MapChoice.ROUTE -> "Follows route"; MapChoice.NORTH -> "North up" }

@Composable
fun ScreenChoices(look: Look, change: (Look) -> Unit) = Column(Modifier.padding(horizontal = 16.dp)) {
    Group(ground = hues.sunk) {
        if (Page.OVERVIEW in look.device.pages) switch("Overview", look.overview, "The whole route in one picture") { change(look.copy(overview = it)) }
        switch("Next turn", look.turn, "A large arrow, the new street or trail") { change(look.copy(turn = it)) }
        switch("Ahead", look.ahead, if (look.large) "The next points with time and weather" else "The next points with the time") { change(look.copy(ahead = it)) }
        switch("Trip", look.trip, if (look.large) "Arrival, sunset, climb and battery" else "Arrival, climb and battery") { change(look.copy(trip = it)) }
        if (look.large) switch("Settings", look.settings, "Map, GPS and vibration on the band") { change(look.copy(settings = it)) }
    }
    Quiet("The map ${if (Page.CLIMB in look.device.pages) "and the climb are" else "is"} always there. A tap on the band shows the next screen.", Modifier.padding(start = 6.dp, top = 10.dp))
}

/** "All 5", or the names of those that are there. */
fun Look.screensText(): String = pages().let { if (it.size == device.pages.size) "All ${it.size}" else if (it.size == 1) "Map only" else "${it.size} of ${device.pages.size}" }

fun Look.layersText(): String = listOfNotNull("Streams".takeIf { streams }, "trails".takeIf { otherTrails }, "forest".takeIf { forest }, "buildings".takeIf { buildings })
    .joinToString().replaceFirstChar { it.uppercase() }.ifEmpty { "Paths only" }

@Composable
fun StartChoices(look: Look, service: String?, change: (Look) -> Unit) = Column(Modifier.padding(horizontal = 16.dp)) {
    Group(ground = hues.sunk) {
        if (look.device.gps) line { GpsChoice(look, change) } else line { Column { IconLine(null, "GPS", "From the phone"); Quiet(PHONE_GPS, Modifier.padding(top = 6.dp)) } }
        switch("Vibration", look.vibrates, "Turns, trail changes, off the route, finish. Only while the screen is on.${if (look.device.tested) "" else " Not tried on this device yet."}") { change(look.vibrating(it)) }
        if (look.large) switch("Store the forecast", look.forecast, service?.let { "$it, fetched when you send the watchface" } ?: "Fetched when you send the watchface") { change(look.copy(forecast = it)) }
    }
    if (look.large && look.settings) Quiet("You can change GPS and vibration on the band later.", Modifier.padding(start = 6.dp, top = 10.dp))
}

private const val PHONE_GPS = "Keep the phone with you. BandNav sends its place during a hike, with Broadcast GPS switched on."

@Composable
fun GpsChoice(look: Look, change: (Look) -> Unit, icon: ImageVector? = null) = Column {
    IconLine(icon, "GPS")
    Choice(listOf(Gps.ALWAYS to "Always on", Gps.SCREEN to "Screen on", Gps.PHONE to "Phone"), look.gps, Modifier.padding(vertical = 9.dp), ground = if (icon == null) hues.card else hues.sunk) { change(look.copy(gps = it)) }
    Quiet(when (look.gps) {
        Gps.ALWAYS -> "The band knows your position at once, and counts the walked distance."
        Gps.SCREEN -> "Saves battery. The position needs time to come back, and walked distance is not counted."
        Gps.PHONE -> "BandNav sends the place of the phone while the band is connected and Broadcast GPS is on. The GPS of the band stays off."
    })
}

@Composable
fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = hues.muted, style = Type.small)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Direction(on: Boolean, title: String, line: String, size: Pair<Long, Boolean>?, can: Boolean, choose: () -> Unit) {
    val h = hues
    val shape = RoundedCornerShape(24.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(h.sunk).border(3.dp, if (on) h.accent else h.sunk, shape).selectable(on, enabled = can, role = Role.RadioButton, onClick = choose).padding(16.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp).background(if (on) h.accent else h.sunk, CircleShape).border(2.dp, if (on) h.accent else h.muted, CircleShape), Alignment.Center) {
            if (on) Icon(Icons.check, null, Modifier.size(18.dp), h.onAccent)
        }
        Column(Modifier.weight(1f)) {
            // With large text the size goes under the title.
            FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(title, Modifier.padding(end = 8.dp), color = if (can) h.ink else h.muted, style = Type.strong)
                size?.let { Text(sizeText(it), color = if (on) h.ink else h.muted, style = Type.small) }
            }
            Quiet(line, Modifier.padding(top = 2.dp))
        }
    }
}

/** An estimate is rounded and marked. */
fun sizeText(size: Pair<Long, Boolean>): String = size.let { (bytes, exact) -> if (exact) megabytes(bytes) else "~" + megabytes((bytes + 5_000) / 10_000 * 10_000) }
