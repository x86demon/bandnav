package dev.bandnav.phone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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

private enum class Setting { SPEED, WEATHER, SEND, APPEARANCE }

/** One row for each thing; what can be chosen opens from the bottom. */
@Composable
fun SettingsScreen(settings: Settings, keys: Keys, test: suspend (Provider, String) -> String, maps: String, go: (Screen) -> Unit, page: (Screen) -> Unit) = Box(Modifier.fillMaxSize().background(hues.ground)) {
    var open by rememberSaveable { mutableStateOf<Setting?>(null) }
    val look = settings.look
    Column(Modifier.fillMaxSize()) {
        PageTitle("Settings")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 112.dp)) {
            GroupTitle("Routes")
            Group {
                row(Icons.map, "New routes start with", listOf(look.schemeTitle, look.screensText().replaceFirstChar { it.lowercase() } + if (look.pages().size == look.device.pages.size) " screens" else "", "GPS " + look.source.title.replaceFirstChar { it.lowercase() }).joinToString()) { page(Screen.START) }
                row(Icons.download, "Maps", maps) { page(Screen.REGIONS) }
                row(Icons.hills, "Walking speed", "${speed(settings.kmh)} km/h") { open = Setting.SPEED }
                row(Icons.sunCloud, "Weather", settings.weather.title) { open = Setting.WEATHER }
            }
            GroupTitle("App")
            Group {
                row(Icons.band, "Send with", if (settings.direct) "BandNav" else "Gadgetbridge") { open = Setting.SEND }
                row(Icons.moon, "Appearance", settings.appearance.title) { open = Setting.APPEARANCE }
                row(Icons.info, "About BandNav") { page(Screen.ABOUT) }
            }
        }
    }
    MainBar(Screen.SETTINGS, go)
    val close = { open = null }
    @Composable fun choices(content: @Composable () -> Unit) = Column(Modifier.padding(horizontal = 16.dp).selectableGroup(), Arrangement.spacedBy(8.dp)) { content() }
    when (open) {
        Setting.SPEED -> ChoiceSheet("Walking speed", close) { Speed(settings.kmh) { settings.kmh = it } }
        Setting.WEATHER -> ChoiceSheet("Weather", close) {
            choices {
                for (w in WeatherChoice.entries) {
                    Pick(settings.weather == w, w.title, w.text) { settings.weather = w }
                    if (settings.weather == w) w.keyed?.let { KeyField(keys, it, test) }
                }
            }
        }
        Setting.SEND -> ChoiceSheet("Send with", close) {
            choices {
                Pick(settings.direct, "BandNav", "Connects itself, can send phone GPS") { settings.direct = true }
                Pick(!settings.direct, "Gadgetbridge", "Installs the watchface. No phone GPS.") { settings.direct = false }
            }
        }
        Setting.APPEARANCE -> ChoiceSheet("Appearance", close) {
            choices { for (a in Appearance.entries) Pick(settings.appearance == a, a.title, if (a == Appearance.PHONE) "Follows the phone" else null) { settings.appearance = a } }
        }
        null -> {}
    }
}

private enum class Start { LOOK, MARKS, MAP, SCREENS, GPS }

private val Look.schemeTitle get() = (Schemes.all.find { it.id == scheme } ?: Schemes.dark).title

/** The choices a new route begins with. */
@Composable
fun StartScreen(settings: Settings, back: () -> Unit) = Column(Modifier.fillMaxSize().background(hues.ground)) {
    var open by rememberSaveable { mutableStateOf<Start?>(null) }
    val look = settings.look
    fun change(next: Look) { settings.look = next }
    TopBar("New routes start with", back)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        Quiet("Each route can still be changed on its own.", Modifier.padding(horizontal = 6.dp))
        GroupTitle("Map")
        Group {
            row(Icons.sun, "Look", "${look.schemeTitle}, ${look.layersText().replaceFirstChar { it.lowercase() }}") { open = Start.LOOK }
            row(Icons.flag, "Marks on the map", listOf(look.marksText()).plus(look.favourites).joinToString()) { open = Start.MARKS }
            row(Icons.map, "Map direction", look.map.short) { open = Start.MAP }
        }
        GroupTitle(if (look.large) "On the band" else "On the watch")
        Group {
            row(Icons.phone, "Screens", look.screensText()) { open = Start.SCREENS }
            if (look.device.gps) row(Icons.target, "GPS", look.gps.title) { open = Start.GPS }
            switch("Vibration", look.vibrates, if (look.device.awake) "Also with a dark screen" else "While the screen is on", Icons.band) { change(look.vibrating(it)) }
            switch("Store the forecast", look.forecast, "Fetched when you send", Icons.sunCloud) { change(look.copy(forecast = it)) }
        }
    }
    val close = { open = null }
    when (open) {
        Start.LOOK -> ChoiceSheet("Look", close) {
            SchemeRow(look.scheme, { change(look.with(it)) }) { Sample(it, look.layers) }
            DarkIsLighter(look)
            LayerSwitches(look, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), ::change)
        }
        Start.MARKS -> ChoiceSheet("Marks on the map", close) { MarkChoices(look, emptyList(), ::change) }
        Start.MAP -> ChoiceSheet("Map direction", close) { DirectionChoices(look, { null }, change = ::change) }
        Start.SCREENS -> ChoiceSheet("Screens", close) { ScreenChoices(look, ::change) }
        Start.GPS -> ChoiceSheet("GPS", close) { GpsChoices(look, ::change) }
        null -> {}
    }
}

/** For the row in Settings. */
fun mapsText(installed: List<Installed>, jobs: Collection<Job>): String =
    if (jobs.any { it.active }) "Downloading" else if (installed.isEmpty()) "None yet" else "${installed.size} ${if (installed.size == 1) "region" else "regions"}, ${megabytes(installed.sumOf { it.bytes })}"

@Composable
private fun GroupTitle(text: String) = Text(text, Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp).semantics { heading() }, color = hues.tint, style = Type.label)

@Composable
private fun Speed(kmh: Double, change: (Double) -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
    @Composable fun step(icon: ImageVector, label: String, to: Double) {
        val on = to in Settings.SPEEDS
        Box(Modifier.size(60.dp).clip(CircleShape).background(hues.sunk.copy(alpha = if (on) 1f else 0.4f)).clickable(on, role = Role.Button) { change(to) }, Alignment.Center) {
            Icon(icon, label, Modifier.size(24.dp), if (on) hues.ink else hues.muted)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        step(Icons.minus, "Slower", kmh - 0.5)
        LimitedText(1.4f) { Text("${speed(kmh)} km/h", Modifier.widthIn(min = 130.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = Type.screen, textAlign = TextAlign.Center) }
        step(Icons.plus, "Faster", kmh + 0.5)
    }
    Quiet("On flat ground. Used for arrival times.")
}

fun speed(kmh: Double): String = BandRoute.oneDigit(kmh).removeSuffix(".0")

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
