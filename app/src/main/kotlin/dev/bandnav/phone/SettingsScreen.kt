package dev.bandnav.phone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.bandnav.core.Layers
import dev.bandnav.core.Scheme
import dev.bandnav.core.Schemes
import dev.bandnav.core.Trail

private enum class Setting { LOOK, MARKS, MAP, SCREENS, WEATHER, KEY, DEVICE }

@Composable
fun SettingsScreen(settings: Settings, keys: Keys, bandKey: BandKey, test: suspend (Provider, String) -> String, link: BandState, paired: List<Band>?, allow: () -> Unit, go: (Screen) -> Unit, about: () -> Unit) = Box(Modifier.fillMaxSize().background(hues.ground)) {
    var open by rememberSaveable { mutableStateOf<Setting?>(null) }
    var keyOf by rememberSaveable { mutableStateOf<String?>(null) }
    val look = settings.look
    fun change(next: Look) { settings.look = next }
    Column(Modifier.fillMaxSize()) {
        PageTitle("Settings")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 112.dp)) {
            GroupTitle("New routes start with")
            Group {
                row(Icons.sun, "Look", "${(Schemes.all.find { it.id == look.scheme } ?: Schemes.dark).title}, ${look.layersText().replaceFirstChar { it.lowercase() }}") { open = Setting.LOOK }
                row(Icons.flag, "Marks on the map", listOf(look.marksText()).plus(look.favourites).joinToString()) { open = Setting.MARKS }
                row(Icons.map, "Map direction", look.map.short) { open = Setting.MAP }
                row(Icons.phone, "Screens on the band", look.screensText()) { open = Setting.SCREENS }
                if (look.device.gps) line { GpsChoice(look, ::change, Icons.target) }
                switch("Vibration", look.vibrates, "Only while the screen of the band is on", Icons.band) { change(look.vibrating(it)) }
                if (look.large) switch("Store the forecast", look.forecast, "Fetched when you send the watchface", Icons.sunCloud) { change(look.copy(forecast = it)) }
            }
            GroupTitle("Walking and weather")
            Group {
                line { Speed(settings.kmh) { settings.kmh = it } }
                row(Icons.sunCloud, "Weather source", settings.weather.title) { open = Setting.WEATHER }
            }
            GroupTitle("Band or watch")
            Group {
                if (OFFERED.size > 1) row(Icons.band, "Device for new routes", settings.device?.let { "The connected one, else ${it.title}" } ?: "The connected one") { open = Setting.DEVICE }
                line { Column {
                    IconLine(Icons.share, "Send with")
                    Choice(listOf(true to "BandNav", false to "Gadgetbridge"), settings.direct, Modifier.padding(vertical = 9.dp)) { settings.direct = it }
                    Quiet(if (settings.direct) "BandNav connects itself. It sees the device, checks the match, and can send phone GPS." else "Gadgetbridge installs the watchface. It does not tell BandNav which device it is connected to.")
                } }
            }
            if (settings.direct) {
                GroupTitle("Paired with this phone")
                Group {
                    if (paired == null) row(Icons.search, "Show paired devices", "Asks for the permission Nearby devices", allow)
                    else if (paired.isEmpty()) line { Quiet("None that BandNav knows, or Bluetooth is off.") }
                    for (b in paired.orEmpty()) {
                        val on = link.connection == Connection.ON && link.facts?.address == b.address
                        val key = bandKey.has(b)
                        row(if (key) Icons.check else Icons.warning, "${b.device?.title ?: b.name} ${b.tail}", if (!key) "Key needed to log in" else if (on) "Connected, key saved" else "Key saved, encrypted") { keyOf = b.address; open = Setting.KEY }
                    }
                }
                Quiet("Each device has its own key.", Modifier.padding(start = 6.dp, top = 8.dp))
            }
            GroupTitle("App")
            Group {
                line { Column { IconLine(Icons.moon, "Appearance"); Choice(Appearance.entries.map { it to it.title }, settings.appearance, Modifier.padding(top = 9.dp, bottom = 4.dp)) { settings.appearance = it } } }
                row(Icons.info, "About BandNav", "Privacy, map data and credits", about)
            }
        }
    }
    MainBar(Screen.SETTINGS, go)
    val close = { open = null }
    when (open) {
        Setting.LOOK -> ChoiceSheet("Look", close) {
            SchemeRow(look.scheme, { change(look.with(it)) }) { Sample(it, look.layers) }
            LayerSwitches(look, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), ::change)
        }
        Setting.MARKS -> ChoiceSheet("Marks on the map", close) { MarkChoices(look, emptyList(), ::change) }
        Setting.MAP -> ChoiceSheet("Map direction", close) { DirectionChoices(look, { null }, change = ::change) }
        Setting.SCREENS -> ChoiceSheet("Screens on the band", close) { ScreenChoices(look, ::change) }
        Setting.WEATHER -> ChoiceSheet("Weather source", close) {
            Column(Modifier.padding(horizontal = 22.dp)) {
                WeatherChoice.entries.forEachIndexed { i, w ->
                    if (i > 0) HorizontalDivider(color = hues.line)
                    Option(w.title, w.text, settings.weather == w) { settings.weather = w }
                    if (settings.weather == w) w.keyed?.let { KeyField(keys, it, test) }
                }
            }
        }
        Setting.KEY -> BandKeySheet(bandKey, paired.orEmpty().find { it.address == keyOf }, close)
        Setting.DEVICE -> DeviceSheet(look.device, link, close, "Routes you made keep their device.") { settings.device = it; open = null }
        null -> {}
    }
}

@Composable
private fun GroupTitle(text: String) = Text(text, Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp).semantics { heading() }, color = hues.tint, style = Type.label)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Speed(kmh: Double, change: (Double) -> Unit) = FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
    @Composable fun step(icon: ImageVector, label: String, to: Double) {
        val on = to in Settings.SPEEDS
        Box(Modifier.size(48.dp).clip(CircleShape).background(hues.sunk.copy(alpha = if (on) 1f else 0.4f)).clickable(on, role = Role.Button) { change(to) }, Alignment.Center) {
            Icon(icon, label, Modifier.size(22.dp), if (on) hues.ink else hues.muted)
        }
    }
    Column(Modifier.padding(end = 8.dp)) {
        Text("Walking speed", style = Type.strong)
        Quiet("On flat ground")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        step(Icons.minus, "Slower", kmh - 0.5)
        Text("${speed(kmh)} km/h", Modifier.widthIn(min = 82.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = Type.heading, textAlign = TextAlign.Center)
        step(Icons.plus, "Faster", kmh + 0.5)
    }
}

fun speed(kmh: Double): String = BandRoute.oneDigit(kmh).removeSuffix(".0")

@Composable
private fun Option(title: String, text: String, on: Boolean, choose: () -> Unit) = Row(
    Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = choose).heightIn(min = 60.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val h = hues
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(title, style = Type.strong)
        Text(text, color = h.muted, style = Type.small)
    }
    Box(Modifier.size(28.dp).background(if (on) h.accent else h.sunk, CircleShape), Alignment.Center) { if (on) Icon(Icons.check, null, Modifier.size(19.dp), h.onAccent) }
}

/** A made-up piece of map in the colours of a scheme. */
@Composable
internal fun Sample(s: Scheme, layers: Layers) = Canvas(Modifier.fillMaxSize()) {
    drawRect(Color(s.background))
    if (layers.forest) area(s.forest, 0f, 0f, .52f, 0f, .4f, .2f, .3f, .3f, 0f, .42f)
    if (layers.buildings) for ((x, y) in listOf(.62f to .1f, .8f to .16f, .66f to .27f, .1f to .74f, .28f to .8f)) drawRect(Color(s.building), Offset(x * size.width, y * size.height), Size(size.width * .13f, size.height * .07f))
    if (layers.streams) line(s.water.colour, 2.2f, .72f, 1f, .66f, .84f, .78f, .7f, 1f, .6f)
    for ((road, points) in listOf(s.mainRoad to floatArrayOf(0f, .62f, .4f, .56f, 1f, .4f), s.path to floatArrayOf(.36f, 0f, .42f, .22f, .3f, .42f, .4f, .56f, .3f, 1f))) {
        road.casing?.let { line(it, road.width * .5f + 1.3f, *points) }
        line(road.colour, road.width * .5f, *points)
    }
    if (layers.otherTrails) line(s.trails.getValue(Trail.GREEN), 2.4f, .36f, 0f, .42f, .22f, .3f, .42f)
    val route = floatArrayOf(.12f, .9f, .3f, .7f, .4f, .56f, .62f, .48f, .56f, .3f, .84f, 0f)
    line(s.edge, 7f, *route)
    line(s.trails.getValue(Trail.YELLOW), 4.6f, *route)
}

private fun DrawScope.path(points: FloatArray) = Path().apply {
    moveTo(points[0] * size.width, points[1] * size.height)
    for (i in 2 until points.size step 2) lineTo(points[i] * size.width, points[i + 1] * size.height)
}

private fun DrawScope.line(colour: Int, width: Float, vararg points: Float) =
    drawPath(path(points), Color(colour), style = Stroke(width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

private fun DrawScope.area(colour: Int, vararg points: Float) = drawPath(path(points).apply { close() }, Color(colour))
