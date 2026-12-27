package dev.bandnav.phone

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.google.zxing.qrcode.encoder.Encoder

/** Colours of the others on the map. Blue is you, grey is somebody without a signal. */
private val Crew = listOf(0xFFD63A9B, 0xFF8B4FD0, 0xFF0C8F86, 0xFFC96A12, 0xFF9A5B3C, 0xFF5D7F1E).map { it.toInt() }
const val SILENT_COLOUR = 0xFF6B7280.toInt()
fun colour(index: Int, silent: Boolean) = if (silent) SILENT_COLOUR else Crew[index % Crew.size]
val Friend.letter: String get() = title.let { it.substring(0, it.offsetByCodePoints(0, 1)) }.uppercase()

/** The invitation as a code for the camera of a friend, and as a link. */
@Composable
fun InviteSheet(route: String, party: Party?, now: Long, close: () -> Unit) {
    val context = LocalContext.current
    ChoiceSheet("Invite", close, button = "Close") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            if (party != null) QrCode(party.code, Modifier.widthIn(max = 330.dp).fillMaxWidth())
            else Box(Modifier.widthIn(max = 330.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(Color.White))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Scan it with the camera of the other phone.", style = Type.strong, textAlign = TextAlign.Center)
                Text("The route comes with it. The other phone needs BandNav, but no band.", color = hues.muted, style = Type.small, textAlign = TextAlign.Center)
            }
            QuietButton("Send the link instead", Icons.share, Modifier.fillMaxWidth(), enabled = party != null) {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Hike with me: $route\n${party!!.link}")
                try { context.startActivity(Intent.createChooser(send, "Send the invitation")) } catch (e: ActivityNotFoundException) { /* the chooser is always there */ }
            }
            if (party?.problem != null) Note(Icons.warning, party.problem, hues.alert, Modifier.fillMaxWidth())
            Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
                party?.friends.orEmpty().forEachIndexed { i, f -> if (f.name != null) FriendLine(f, i, now, "${f.name} joined", null) }
            }
            MainButton("To the map", Icons.map, Modifier.fillMaxWidth(), action = close)
        }
    }
}

/** Who is where, in the panel of the hike. turn: how many are past the last turn, in words. */
@Composable
fun Friends(party: Party, mine: Double?, now: Long, turn: String?) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(hues.sunk).padding(14.dp), Arrangement.spacedBy(10.dp),
) {
    when {
        party.problem != null -> Note(Icons.warning, party.problem, hues.alert)
        party.friends.isEmpty() -> Note(Icons.info, "Nobody has joined yet. Tap Invite to show the code.")
    }
    party.friends.forEachIndexed { i, f -> FriendLine(f, i, now, f.title, if (f.silent(now) && !f.finished) "No signal for ${(now - f.at) / 60_000} min, was ${f.where(mine).replaceFirstChar { it.lowercase() }}" else f.where(mine)) }
    if (turn != null && party.friends.isNotEmpty()) Quiet(turn)
}

@Composable
private fun FriendLine(f: Friend, index: Int, now: Long, title: String, line: String?) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    val silent = f.silent(now) && !f.finished
    Box(Modifier.size(34.dp).background(Color(colour(index, silent)), CircleShape).border(2.dp, Color.White, CircleShape), Alignment.Center) { LimitedText(1f) { Text(f.letter, color = Color.White, style = Type.label) } }
    Column(Modifier.weight(1f)) {
        Text(title, style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line != null) Text(line, color = if (silent || f.offRoute) hues.alert else hues.muted, style = Type.small)
    }
}

/** Black on white in both themes, with the quiet edge that cameras need. */
@Composable
fun QrCode(text: String, modifier: Modifier) {
    val dots = remember(text) { qr(text) }
    Canvas(modifier.aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(Color.White).padding(14.dp).semantics { contentDescription = "Code with the invitation" }) {
        val side = size.width / dots.width
        for (y in 0 until dots.height) {
            // Runs instead of single dots: no thin lines between them.
            var x = 0
            while (x < dots.width) {
                if (dots[x, y].toInt() == 0) { x++; continue }
                val from = x
                while (x < dots.width && dots[x, y].toInt() == 1) x++
                drawRect(Color.Black, Offset(from * side, y * side), Size((x - from) * side + 0.5f, side + 0.5f))
            }
        }
    }
}

internal fun qr(text: String): ByteMatrix = Encoder.encode(text, ErrorCorrectionLevel.L, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")).matrix
