package dev.bandnav.phone

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bandnav.core.Device
import dev.bandnav.core.Layout
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** The body of the device with something on its screen. */
@Composable
fun BandBody(width: Dp, device: Device, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val edge = width * 0.045f
    val corner = (width - edge * 2) * (device.radius.toFloat() / device.w)
    Box(modifier.width(width).drawBehind {
        val rim = 2.5.dp.toPx()
        val r = (corner + edge).toPx()
        drawRoundRect(Brush.linearGradient(listOf(Color(0xFFD9DDD8), Color(0xFF7D8681), Color(0xFFB9C0BB), Color(0xFF59625D))), cornerRadius = CornerRadius(r))
        drawRoundRect(Color(0xFF050706), Offset(rim, rim), Size(size.width - 2 * rim, size.height - 2 * rim), CornerRadius(r - rim))
    }.padding(edge)) { Box(Modifier.fillMaxWidth().aspectRatio(device.w.toFloat() / device.h).clip(RoundedCornerShape(corner)), content = content) }
}

@Composable
private fun BandPicture(editor: Editor, painter: BandPainter, page: Page, panel: Boolean, modifier: Modifier = Modifier) = Canvas(modifier.fillMaxSize().clipToBounds()) {
    drawIntoCanvas {
        val c = it.nativeCanvas
        val save = c.save()
        c.scale(size.width / painter.W, size.width / painter.W)
        painter.draw(c, page, editor.along, editor.look, panel, editor.tiles::get)
        c.restoreToCount(save)
    }
}

/** The band with the real pictures of the watchface. Swiping changes the screen as a tap does on the band. */
@Composable
fun DrawnBand(editor: Editor, pager: PagerState, modifier: Modifier = Modifier) {
    val device = editor.look.device
    // About as high as the Band 9 Pro whatever its shape.
    val width = when (device.layout) { Layout.LARGE -> 176.dp; Layout.WIDE -> 208.dp; Layout.NARROW -> 118.dp }
    val painter = editor.painter
    if (painter != null) LaunchedEffect(painter) { snapshotFlow { editor.along }.collectLatest { editor.loadTiles(painter, it) } }
    val hero = hues.hero
    var panel by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth().drawBehind {
        // A soft shape behind the band, like a pebble.
        val w = minOf(size.width * 0.87f, 340.dp.toPx())
        val high = size.height - 46.dp.toPx()
        val left = (size.width - w) / 2
        val top = (size.height - high) / 2
        val pebble = Path().apply {
            addRoundRect(RoundRect(left, top, left + w, top + high, CornerRadius(w * .44f, high * .54f), CornerRadius(w * .56f, high * .46f), CornerRadius(w * .52f, high * .54f), CornerRadius(w * .48f, high * .46f)))
        }
        rotate(-5f) { drawPath(pebble, hero) }
    }.padding(vertical = 14.dp), Alignment.Center) {
        BandBody(width, device) {
            HorizontalPager(pager, Modifier.fillMaxSize().semantics {
                contentDescription = painter?.describe(editor.along) ?: "Preview of the band, loading"
            }, beyondViewportPageCount = 1) { page ->
                val shown = editor.look.pages().getOrElse(page) { Page.MAP }
                if (painter == null) Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) { CircularProgressIndicator(color = hues.accent) }
                else BandPicture(editor, painter, shown, panel, Modifier.pointerInput(shown, device) {
                    // As on the band: a tap on the bottom of the map.
                    if (shown == Page.MAP) detectTapGestures { if (device.layout != Layout.NARROW && it.y > size.height * 0.75f) panel = !panel }
                })
            }
        }
    }
}

/** Between "Send to band" and the watchface: what is done, and what is still to do. */
@Composable
fun SendingScreen(editor: Editor, saving: Boolean, title: String = "Making your watchface") {
    val weather = editor.look.weather && !saving
    val h = hues
    val now = editor.making
    val share = when (now) { Making.MAP -> 0.05f + editor.building * 0.75f; Making.FORECAST -> 0.86f; Making.FILE -> 0.95f }
    val drawn by animateFloatAsState(share, label = "sending")
    // Nothing below can be touched meanwhile.
    Column(Modifier.fillMaxSize().background(h.ground).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }.verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding()) {
        Text(title, Modifier.padding(start = 24.dp, end = 80.dp, top = 24.dp).semantics { heading() }, style = Type.screen)
        Box(Modifier.fillMaxWidth().padding(vertical = 26.dp).height(290.dp), Alignment.Center) {
            Canvas(Modifier.size(284.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo(drawn, 0f..1f) }) {
                val wave = 4.5.dp.toPx()
                val r = size.minDimension / 2 - wave - 5.dp.toPx()
                val pen = Stroke(8.dp.toPx(), cap = StrokeCap.Round)
                val end = drawn * 360
                if (end < 340) drawArc(h.raised, -90 + end + 9, 342 - end, false, Offset(center.x - r, center.y - r), Size(r * 2, r * 2), style = pen)
                val path = Path()
                for (i in 0..end.toInt()) {
                    val a = Math.toRadians(i - 90.0)
                    val d = r + wave * sin(Math.toRadians(i * 26.0)).toFloat()
                    val x = center.x + d * cos(a).toFloat()
                    val y = center.y + d * sin(a).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, h.accent, style = pen)
            }
            BandBody(if (editor.look.device.layout == Layout.NARROW) 92.dp else 128.dp, editor.look.device) { editor.painter?.let { BandPicture(editor, it, Page.MAP, false) } }
        }
        Group(Modifier.padding(horizontal = 16.dp)) {
            fun step(title: String, text: String?, at: Making, icon: ImageVector) = line {
                val order = now.compareTo(at)
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    if (order == 0) CircularProgressIndicator(Modifier.size(22.dp), color = h.tint, trackColor = h.sunk, strokeWidth = 3.dp)
                    else Icon(if (order > 0) Icons.check else icon, if (order > 0) "Done" else null, Modifier.size(22.dp), if (order > 0) h.tint else h.muted)
                    Column {
                        Text(title, style = Type.strong, color = if (order < 0) h.muted else h.ink)
                        if (text != null) Text(text, color = h.muted, style = Type.small)
                    }
                }
            }
            step("Drawing the map", if (now == Making.MAP) "${(editor.building * 100).toInt()} %" else null, Making.MAP, Icons.map)
            if (weather) step("Getting the forecast", editor.service, Making.FORECAST, Icons.sunCloud)
            step("Making the file", if (saving) "Then it is in Routes" else if (editor.direct) "Then BandNav sends it" else "Then Gadgetbridge installs it", Making.FILE, if (saving) Icons.save else Icons.band)
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
fun PageTabs(pager: PagerState, pages: List<Page>, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val h = hues
    // Up to five words have to fit side by side, also with very large text.
    LimitedText(1.1f) { Row(modifier.clip(RoundedCornerShape(24.dp)).background(h.card).padding(4.dp), Arrangement.spacedBy(2.dp)) {
        pages.forEachIndexed { i, page ->
            val on = pager.targetPage == i
            Box(
                Modifier.weight(page.title.length + 3f).clip(RoundedCornerShape(20.dp)).background(if (on) h.ink else Color.Transparent)
                    .clickable(role = Role.Tab) { scope.launch { pager.animateScrollToPage(i) } }.semantics { selected = on }.heightIn(min = 42.dp).padding(horizontal = 2.dp),
                Alignment.Center,
            ) { Text(page.title, color = if (on) h.ground else h.muted, style = if (pages.size > 3) Type.label else Type.strong, textAlign = TextAlign.Center, maxLines = 1, softWrap = false) }
        }
    } }
}

/** The route as a painted trail; the handle is the place shown on the band. */
@Composable
fun RouteSlider(editor: Editor, parts: List<Part>, total: Int, modifier: Modifier = Modifier) {
    val h = hues
    fun move(x: Float, width: Int, edge: Float) { editor.along = ((x - edge) / (width - 2 * edge)).coerceIn(0f, 1f).toDouble() * total }
    Canvas(
        modifier.fillMaxWidth().height(48.dp).semantics {
            contentDescription = "Place on the route"
            stateDescription = "${kilometres(editor.along.toInt())} of ${kilometres(total)} kilometres"
            progressBarRangeInfo = ProgressBarRangeInfo(editor.along.toFloat(), 0f..total.toFloat(), 19)
            setProgress { editor.along = it.toDouble().coerceIn(0.0, total.toDouble()); true }
        }.pointerInput(total) {
            val edge = 15.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                // Up and down still scrolls the page; sideways, or a tap, moves the handle.
                val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume(); move(change.position.x, size.width, edge) }
                if (drag != null) horizontalDrag(drag.id) { it.consume(); move(it.position.x, size.width, edge) }
                else if (currentEvent.changes.all { !it.pressed && !it.isConsumed }) move(down.position.x, size.width, edge)
            }
        },
    ) {
        val edge = 15.dp.toPx()
        val tall = 14.dp.toPx()
        drawContext.transform.inset(edge, 0f, edge, 0f)
        paintRoute(parts, tall, Color.Black.copy(alpha = 0.35f))
        val x = (editor.along / total * size.width).toFloat()
        val middle = Offset(x, size.height / 2)
        drawCircle(Color.Black.copy(alpha = 0.3f), 16.dp.toPx(), middle + Offset(0f, 1.5.dp.toPx()))
        drawCircle(h.ink, 15.dp.toPx(), middle)
        drawPath(Path().apply {
            val u = 7.dp.toPx()
            moveTo(middle.x, middle.y - u); lineTo(middle.x + u * 0.8f, middle.y + u * 0.85f); lineTo(middle.x, middle.y + u * 0.4f); lineTo(middle.x - u * 0.8f, middle.y + u * 0.85f); close()
        }, if (h.dark) Color(0xFF2F6BFF) else Color(0xFF7FA6FF))
        drawCircle(h.ground, 15.dp.toPx(), middle, style = Stroke(1.5.dp.toPx()))
    }
}
