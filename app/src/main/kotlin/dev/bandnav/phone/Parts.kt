package dev.bandnav.phone

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bandnav.core.Trail

/** Unmarked parts are not painted on trees; the watchface shows them in cyan. */
fun lineColour(trail: Trail): Color = if (trail == Trail.NONE) Color(0xFF17A5C2) else Color(BandPainter.paint(trail))

/** A painted trail sign: white, the colour, white. */
fun DrawScope.paintSign(trail: Trail, at: Offset, size: Size, outline: Color, corner: Float) {
    if (size.width <= 0f) return
    val radius = CornerRadius(minOf(corner, size.width / 2))
    drawRoundRect(outline, at - Offset(1f, 1f), Size(size.width + 2, size.height + 2), radius)
    drawRoundRect(Color.White, at, size, radius)
    val tall = size.height * if (trail == Trail.BLACK) 0.4f else 0.36f
    drawRect(lineColour(trail), at + Offset(0f, (size.height - tall) / 2), Size(size.width, tall))
}

@Composable
fun TrailSign(trail: Trail, modifier: Modifier = Modifier, width: Dp = 34.dp, height: Dp = 25.dp) {
    val outline = hues.ink.copy(alpha = 0.35f)
    Canvas(modifier.size(width, height)) {
        if (trail == Trail.NONE) drawRoundRect(lineColour(trail), Offset(0f, size.height * 0.36f), Size(size.width, size.height * 0.28f), CornerRadius(size.height * 0.14f))
        else paintSign(trail, Offset.Zero, size, outline, 3.dp.toPx())
    }
}

/** The icon of the launcher. As there, only the middle 72 of its 108 units show. */
@Composable
fun AppIcon(size: Dp) = Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)), Alignment.Center) {
    for (part in listOf(R.drawable.icon_ground, R.drawable.icon_sign)) Image(painterResource(part), null, Modifier.requiredSize(size * 1.5f))
}

/** The whole route as one painted line. Parts without marks are a thin line. */
fun DrawScope.paintRoute(parts: List<Part>, height: Float, outline: Color) {
    val total = parts.sumOf { it.metres }.coerceAtLeast(1).toFloat()
    val top = (size.height - height) / 2
    var x = 0f
    for (p in parts) {
        val w = p.metres / total * size.width
        if (p.trail == Trail.NONE) drawRoundRect(lineColour(p.trail), Offset(x, size.height / 2 - height * 0.18f), Size(w, height * 0.36f), CornerRadius(height * 0.18f))
        else paintSign(p.trail, Offset(x + 1, top), Size(maxOf(w - 2, 3f), height), outline, height * 0.22f)
        x += w
    }
}

@Composable
fun RouteBar(parts: List<Part>, modifier: Modifier = Modifier, height: Dp = 16.dp) {
    val outline = hues.ink.copy(alpha = 0.3f)
    Canvas(modifier.fillMaxWidth().heightIn(min = height + 2.dp).semantics { contentDescription = describe(parts) }) { paintRoute(parts, height.toPx(), outline) }
}

fun describe(parts: List<Part>): String = parts.groupBy { it.trail }
    .map { (t, p) -> "${if (t == Trail.NONE) "without marks" else "${t.title.lowercase()} trail"} ${kilometres(p.sumOf { it.metres })} km" }.joinToString()

/** The top of a page that was opened from another one. */
@Composable
fun TopBar(title: String, back: () -> Unit, line: String? = null, end: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        SoftIcon(Icons.back, "Back", action = back)
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.semantics { heading() }, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (line != null) Text(line, color = hues.muted, style = Type.small)
        }
        end()
    }
}

/** The top of one of the three main pages. */
@Composable
fun PageTitle(title: String, end: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 6.dp).heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Text(title, Modifier.weight(1f).semantics { heading() }, style = Type.screen)
    end()
}

@Composable
fun SoftIcon(icon: ImageVector, label: String, ground: Color = hues.card, action: () -> Unit) =
    Box(Modifier.size(48.dp).clip(CircleShape).background(ground).clickable(role = Role.Button, onClick = action), Alignment.Center) { Icon(icon, label, Modifier.size(23.dp), hues.ink) }

/** The bar that floats at the bottom of the main pages, with the one thing to do there. */
@Composable
fun BoxScope.MainBar(here: Screen, go: (Screen) -> Unit, icon: ImageVector? = null, text: String = "", label: String = text, action: () -> Unit = {}) {
    val h = hues
    Box(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to h.ground.copy(alpha = 0f), 0.5f to h.ground.copy(alpha = 0.92f), 1f to h.ground)).navigationBarsPadding().padding(12.dp, 26.dp, 12.dp, 14.dp),
        Alignment.Center,
    ) {
        LimitedText(1.15f) { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.clip(RoundedCornerShape(32.dp)).background(h.raised).padding(7.dp), Arrangement.spacedBy(3.dp)) {
                for ((screen, sign, name) in listOf(Triple(Screen.ROUTES, Icons.map, "Routes"), Triple(Screen.REGIONS, Icons.download, "Maps"), Triple(Screen.SETTINGS, Icons.settings, "Settings"))) {
                    val on = screen == here
                    Row(
                        Modifier.height(50.dp).clip(RoundedCornerShape(25.dp)).background(if (on) h.ink else Color.Transparent)
                            .clickable(role = Role.Tab) { if (!on) go(screen) }.semantics { selected = on }.widthIn(min = 54.dp).padding(horizontal = 15.dp),
                        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
                    ) {
                        Icon(sign, if (on) null else name, Modifier.size(23.dp), if (on) h.ground else h.ink)
                        if (on) Text(name, color = h.ground, style = Type.label, maxLines = 1, softWrap = false)
                    }
                }
            }
            if (icon != null) Row(
                Modifier.height(64.dp).clip(RoundedCornerShape(22.dp)).background(h.accent).clickable(role = Role.Button, onClickLabel = label, onClick = action).semantics { contentDescription = label }.padding(horizontal = 19.dp),
                Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
            ) {
                Icon(icon, null, Modifier.size(24.dp), h.onAccent)
                Text(text, Modifier.clearAndSetSemantics {}, color = h.onAccent, style = Type.strong, maxLines = 1, softWrap = false)
            }
        } }
    }
}

/** Lines that belong together: large corners outside, small ones between. */
class Lines {
    class Line(val action: (() -> Unit)?, val padded: Boolean, val content: @Composable () -> Unit)
    val all = ArrayList<Line>()
    fun line(action: (() -> Unit)? = null, padded: Boolean = true, content: @Composable () -> Unit) { all += Line(action, padded, content) }
    fun row(icon: ImageVector?, title: String, text: String? = null, action: () -> Unit) = line(action) {
        IconLine(icon, title, text) { Icon(Icons.chevron, null, Modifier.size(18.dp), hues.muted) }
    }
    fun switch(text: String, on: Boolean, line: String? = null, icon: ImageVector? = null, change: (Boolean) -> Unit) = line(padded = false) { SwitchRow(text, on, line, icon, change) }
}

@Composable
fun Group(modifier: Modifier = Modifier, ground: Color = hues.card, build: Lines.() -> Unit) = Column(modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp)) {
    val all = Lines().apply(build).all
    all.forEachIndexed { i, line ->
        val top = if (i == 0) 24.dp else 7.dp
        val bottom = if (i == all.lastIndex) 24.dp else 7.dp
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(ground).then(if (line.action != null) Modifier.clickable(role = Role.Button, onClick = line.action) else Modifier)
                .then(if (line.padded) Modifier.heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 11.dp) else Modifier),
            Alignment.CenterStart,
        ) { line.content() }
    }
}

@Composable
fun IconLine(icon: ImageVector?, title: String, text: String? = null, end: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    if (icon != null) Icon(icon, null, Modifier.size(23.dp), hues.tint)
    Column(Modifier.weight(1f)) {
        Text(title, style = Type.strong)
        if (text != null) Text(text, color = hues.muted, style = Type.small)
    }
    end()
}

@Composable
fun SwitchRow(text: String, on: Boolean, line: String? = null, icon: ImageVector? = null, change: (Boolean) -> Unit) = Box(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change).heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 7.dp), Alignment.CenterStart,
) {
    val h = hues
    IconLine(icon, text, line) {
        Switch(on, null, thumbContent = if (on) ({ Icon(Icons.check, null, Modifier.size(15.dp)) }) else null, colors = SwitchDefaults.colors(
            checkedTrackColor = h.tint, checkedThumbColor = if (h.dark) h.pineNear else h.card, checkedIconColor = h.tint, uncheckedTrackColor = h.raised, uncheckedThumbColor = h.muted, uncheckedBorderColor = h.raised,
        ))
    }
}

/** Choices that open over the page. low leaves the band above in view, and does not make it darker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoiceSheet(title: String, close: () -> Unit, low: Boolean = false, button: String = "Done", done: (() -> Unit)? = close, content: @Composable ColumnScope.() -> Unit) {
    val h = hues
    val most = if (low) (LocalConfiguration.current.screenHeightDp * 0.5f).dp else Dp.Unspecified
    ModalBottomSheet(
        close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = h.card, shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp),
        scrimColor = if (low) Color.Transparent else Color.Black.copy(alpha = 0.4f),
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = most).imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).padding(end = 10.dp).semantics { heading() }, style = Type.title)
                Box(Modifier.clip(CircleShape).background(if (done != null) h.ink else h.sunk).clickable(done != null, role = Role.Button) { done?.invoke() }.heightIn(min = 44.dp).padding(horizontal = 18.dp), Alignment.Center) { Text(button, color = if (done != null) h.ground else h.muted, style = Type.strong) }
            }
            content()
        }
    }
}

@Composable
fun RoundIcon(icon: ImageVector, label: String, colour: Color = hues.ink, action: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = action), Alignment.Center) { Icon(icon, label, Modifier.size(24.dp), colour) }
}

/** The one thing to do next. progress fills the button while the work goes on. */
@Composable
fun MainButton(text: String, icon: ImageVector?, modifier: Modifier = Modifier, enabled: Boolean = true, progress: Float? = null, split: Boolean = false, action: () -> Unit) {
    val h = hues
    val shape = if (split) RoundedCornerShape(32.dp, 10.dp, 10.dp, 32.dp) else RoundedCornerShape(32.dp)
    val share by animateFloatAsState(progress ?: 1f, label = "progress")
    Row(
        modifier.clip(shape).background(if (enabled) h.accent.copy(alpha = if (progress == null) 1f else 0.45f) else h.sunk)
            .drawBehind { if (enabled && progress != null) drawRect(h.accent, size = Size(size.width * share, size.height)) }
            .clickable(enabled, role = Role.Button, onClick = action).heightIn(min = 62.dp).padding(horizontal = if (split) 13.dp else 20.dp, vertical = 12.dp),
        Arrangement.Center, Alignment.CenterVertically,
    ) {
        val colour = if (enabled) h.onAccent else h.muted
        if (icon != null) { Icon(icon, null, Modifier.size(26.dp), colour); Spacer(Modifier.width(if (split) 9.dp else 12.dp)) }
        // A long word must not break in the middle with the largest text.
        LimitedText(if (split) 1.4f else 2f) { Text(text, color = colour, style = Type.button, textAlign = TextAlign.Center) }
    }
}

/** The smaller second half of a main button. */
@Composable
fun SideButton(icon: ImageVector, label: String, enabled: Boolean = true, action: () -> Unit) = Box(
    Modifier.fillMaxHeight().heightIn(min = 56.dp).width(62.dp).clip(RoundedCornerShape(10.dp, 32.dp, 32.dp, 10.dp)).background(if (enabled) hues.accent else hues.sunk).clickable(enabled, role = Role.Button, onClick = action), Alignment.Center,
) { Icon(icon, label, Modifier.size(23.dp), if (enabled) hues.onAccent else hues.muted) }

/** The same with a word instead of a picture. */
@Composable
fun SideButton(text: String, enabled: Boolean = true, action: () -> Unit) = Box(
    Modifier.fillMaxHeight().heightIn(min = 56.dp).clip(RoundedCornerShape(10.dp, 32.dp, 32.dp, 10.dp)).background(if (enabled) hues.accent else hues.sunk).clickable(enabled, role = Role.Button, onClick = action).padding(start = 15.dp, end = 19.dp),
    Alignment.Center,
) { LimitedText(1.4f) { Text(text, color = if (enabled) hues.onAccent else hues.muted, style = Type.strong) } }

/** A word that can be on or off. */
@Composable
fun Tick(text: String, on: Boolean, change: (Boolean) -> Unit) = Row(
    Modifier.clip(CircleShape).background(if (on) hues.hero else hues.sunk).toggleable(on, role = Role.Checkbox, onValueChange = change).heightIn(min = 48.dp).padding(horizontal = 14.dp),
    Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
) {
    if (on) Icon(Icons.check, null, Modifier.size(18.dp), hues.tint)
    Text(text, color = if (on) hues.ink else hues.muted, style = Type.label)
}

/** The round sign of a chosen row. */
@Composable
fun Round(on: Boolean) = Box(Modifier.size(30.dp).clip(CircleShape).background(if (on) hues.accent else hues.sunk).border(2.dp, if (on) hues.accent else hues.muted, CircleShape), Alignment.Center) {
    if (on) Icon(Icons.check, null, Modifier.size(20.dp), hues.onAccent)
}

@Composable
fun QuietButton(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, colour: Color = hues.tint, enabled: Boolean = true, action: () -> Unit) {
    Row(
        modifier.clip(CircleShape).background(hues.raised.copy(alpha = if (enabled) 1f else 0.4f))
            .clickable(enabled, role = Role.Button, onClick = action).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        Arrangement.Center, Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(21.dp), if (enabled) colour else hues.muted); Spacer(Modifier.width(9.dp)) }
        Text(text, color = if (enabled) colour else hues.muted, style = Type.strong, textAlign = TextAlign.Center)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, action: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(hues.card)
            .then(if (action != null) Modifier.clickable(onClick = action) else Modifier).padding(16.dp),
        content = content,
    )
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, modifier.semantics { heading() }, style = Type.heading, color = hues.ink)

/** Progress drawn as a trail: the walked part is painted. */
@Composable
fun ProgressLine(share: Float, moving: Boolean, modifier: Modifier = Modifier) {
    val h = hues
    val now by animateFloatAsState(share.coerceIn(0f, 1f), label = "share")
    Canvas(modifier.fillMaxWidth().heightIn(min = 14.dp)) {
        val tall = 12.dp.toPx()
        val top = (size.height - tall) / 2
        drawRoundRect(h.sunk, Offset(0f, top), Size(size.width, tall), CornerRadius(tall / 2))
        val w = maxOf(tall, size.width * now)
        if (now > 0f) {
            drawRoundRect(if (moving) h.tint else h.muted, Offset(0f, top), Size(w, tall), CornerRadius(tall / 2))
            drawCircle(if (moving) h.accent else h.card, tall * 0.3f, Offset(w - tall / 2, size.height / 2))
        }
    }
}

/** For words that have to fit into a fixed place: their size does not grow without end. */
@Composable
fun LimitedText(largest: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, largest)), content = content)
}

/** A few words side by side, one of them chosen. */
@Composable
fun <T> Choice(all: List<Pair<T, String>>, chosen: T, modifier: Modifier = Modifier, ground: Color = hues.sunk, choose: (T) -> Unit) = LimitedText(1.25f) {
    val h = hues
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(ground).padding(4.dp), Arrangement.spacedBy(2.dp)) {
        for ((value, name) in all) {
            val on = value == chosen
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(if (on) h.ink else Color.Transparent).selectable(on, role = Role.RadioButton) { choose(value) }
                    .heightIn(min = 46.dp).padding(horizontal = 6.dp),
                Alignment.Center,
            ) { Text(name, color = if (on) h.ground else h.muted, style = Type.strong, textAlign = TextAlign.Center) }
        }
    }
}

@Composable
fun Note(icon: ImageVector, text: String, colour: Color = hues.muted, modifier: Modifier = Modifier) {
    Row(modifier, Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, Modifier.padding(top = 1.dp).size(20.dp), colour)
        Text(text, color = if (colour == hues.muted) hues.muted else hues.ink, style = Type.small)
    }
}
