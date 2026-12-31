package dev.bandnav.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Shown after the weather of a route. update asks for the own place; choose opens the choice of a place. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeatherFacts(weather: WeatherModel, direct: Boolean, update: () -> Unit, choose: () -> Unit, modifier: Modifier = Modifier) = Column(modifier) {
    val h = hues
    val report = weather.report
    Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Icon(report?.code?.let { Icons.sky(it, report.night) } ?: Icons.sunCloud, null, Modifier.size(44.dp), h.tint)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            if (report == null) {
                Text("Weather of now, for the band", style = Type.strong)
                Text(if (direct) "BandNav sends it while the band is connected." else "Gadgetbridge passes it on.", color = h.muted, style = Type.small)
            } else {
                Text(report.place, style = Type.strong, maxLines = 2)
                Text(listOfNotNull(celsius(report.temp), report.code?.let(::sky)).joinToString("  "), style = Type.title)
                Text("Today ${celsius(report.low)} to ${celsius(report.high)}", color = h.muted, style = Type.small)
            }
        }
    }
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        if (report != null) {
            val sent = report.sent
            if (sent != null) Note(Icons.check, "Sent to ${if (report.direct) "the band" else "Gadgetbridge"} ${at(sent)}", h.tint, Modifier.padding(top = 12.dp))
            else if (report.direct) Note(Icons.info, "The band is not connected. It gets fresh weather when you connect it.", modifier = Modifier.padding(top = 12.dp))
            else Note(Icons.warning, "Gadgetbridge is not on this phone, so the band gets no weather.", h.alert, Modifier.padding(top = 12.dp))
        }
        weather.problem?.let { Note(Icons.warning, it, h.alert, Modifier.padding(top = 12.dp)) }
    }
    FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp)) {
        if (weather.busy) Row(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(24.dp), color = h.tint, trackColor = h.sunk, strokeWidth = 3.dp)
            Text("Getting the weather", style = Type.strong)
        } else {
            QuietButton("At my place", Icons.target, action = update)
            if (weather.spot != null) QuietButton("Change place", action = choose)
        }
    }
    if (report != null) Text(report.credit, Modifier.padding(top = 10.dp), color = h.muted, style = Type.small)
}

/** On Routes: the weather while it is fresh; the sheet has the rest. */
@Composable
fun WeatherRow(weather: WeatherModel, open: () -> Unit, update: () -> Unit, modifier: Modifier) {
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
                Quiet(if (weather.problem != null) "No answer. Tap to see why." else if (report == null) "Now, for your band or watch" else "${report.place}, today ${celsius(report.low)} to ${celsius(report.high)}")
                if (report != null && weather.problem == null) Quiet(listOf(report.source, report.sent?.let { "sent ${at(it)}" } ?: "not sent").filter { it.isNotEmpty() }.joinToString())
            }
        }
        Box(Modifier.padding(horizontal = 6.dp).size(48.dp), Alignment.Center) {
            if (weather.busy) CircularProgressIndicator(Modifier.size(22.dp), color = h.tint, trackColor = h.sunk, strokeWidth = 3.dp)
            else RoundIcon(Icons.refresh, "Update the weather", h.muted, update)
        }
    }
}

/** A real minus sign, and never "-0". */
fun celsius(v: Double): String = v.roundToInt().let { if (it < 0) "${Character.toChars(0x2212)[0]}${-it}" else "$it" } + "°"

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
private val DATE = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** "at 08:40", with the date when that was not today. */
fun at(millis: Long, today: LocalDate = LocalDate.now()): String {
    val time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    return (if (time.toLocalDate() == today) "" else "on ${DATE.format(time)} ") + "at ${CLOCK.format(time)}"
}
