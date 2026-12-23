package dev.bandnav.phone

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.bandnav.core.Eating
import dev.bandnav.core.OpeningHours
import dev.bandnav.core.Sight
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

private val GROUPS = listOf(
    "Hiking" to listOf(Sight.HUTS to "Huts", Sight.SHELTERS to "Shelters", Sight.WATER to "Water", Sight.PEAKS to "Peaks", Sight.VIEWS to "Views"),
    "Sights" to listOf(Sight.CHURCHES to "Churches", Sight.CASTLES to "Castles", Sight.MUSEUMS to "Museums", Sight.MONUMENTS to "Monuments"),
    "Shopping" to listOf(Sight.MALLS to "Malls", Sight.SUPERMARKETS to "Supermarkets", Sight.MARKETS to "Markets", Sight.GROCERIES to "Small groceries", Sight.SHOPS to "Other shops"),
    "City" to listOf(Sight.STATIONS to "Stations", Sight.PARKS to "Parks"),
)

/** "Hiking, some sights" */
fun Look.marksText(): String {
    if (shown.size == Sight.entries.size) return "Everything"
    val names = GROUPS.mapNotNull { (title, all) -> all.count { it.first in shown }.let { n -> if (n == 0) null else if (n == all.size) title.lowercase() else "some ${title.lowercase()}" } }
    return names.joinToString().replaceFirstChar { it.uppercase() }.ifEmpty { if (favourites.isEmpty()) "None" else "Favourites only" }
}

/** Which places the map shows. chains: names from the map around the route, offered as favourites. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarkChoices(look: Look, chains: List<String>, change: (Look) -> Unit) = Column(Modifier.padding(horizontal = 22.dp), Arrangement.spacedBy(16.dp)) {
    var adding by rememberSaveable { mutableStateOf(false) }
    @Composable fun group(title: String, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = Type.strong)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { content() }
    }
    group("Favourites, always first") {
        for (f in look.favourites) Pill(f, "Remove $f", Icons.close) { change(look.copy(favourites = look.favourites - f)) }
        Pill("Add", "Add a favourite", Icons.plus) { adding = true }
    }
    if (look.favourites.isEmpty()) Quiet("A name such as Lidl. The band tells you the way to it when you are near.")
    for ((title, all) in GROUPS) group(title) {
        for ((sight, name) in all) Tick(name, sight in look.shown) { on -> change(look.copy(places = true, sights = if (on) look.shown + sight else look.shown - sight)) }
    }
    if (adding) FavouriteSheet(look.favourites, chains, { adding = false }) { adding = false; change(look.copy(favourites = look.favourites + it)) }
}

@Composable
private fun Pill(text: String, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, action: () -> Unit) = Row(
    Modifier.clip(CircleShape).background(hues.raised).clickable(role = Role.Button, onClick = action).semantics(mergeDescendants = true) { contentDescription = label }.heightIn(min = 48.dp).padding(horizontal = 14.dp),
    Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
) {
    Text(text, style = Type.label)
    Icon(icon, null, Modifier.size(18.dp), hues.tint)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FavouriteSheet(have: List<String>, chains: List<String>, close: () -> Unit, add: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val clean = cleanName(name).trim()
    val done = if (clean.isEmpty() || have.any { it.equals(clean, true) }) null else ({ add(clean) })
    ChoiceSheet("Favourite", close, button = "Add", done = done) {
        Column(Modifier.padding(horizontal = 22.dp), Arrangement.spacedBy(14.dp)) {
            OutlinedTextField(
                name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, textStyle = Type.body, shape = RoundedCornerShape(16.dp), label = { Text("Name of a shop or place") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { done?.invoke() },
            )
            val offer = chains.filter { c -> have.none { it.equals(c, true) } }
            if (offer.isNotEmpty()) {
                Quiet("Near this route")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { for (c in offer) Pill(c, "Add $c", Icons.plus) { add(c) } }
            }
        }
    }
}

private val KINDS = listOf("milk_bar" to "Milk bars", "fast_food" to "Fast food", "bakery" to "Bakeries", "cafe" to "Cafes", "restaurant" to "Restaurants")
private val ONE = mapOf("milk_bar" to "Milk bar", "fast_food" to "Fast food", "bakery" to "Bakery", "cafe" to "Cafe", "restaurant" to "Restaurant")
private val PEOPLES = setOf(
    "american", "asian", "chinese", "czech", "french", "georgian", "german", "greek", "hungarian", "indian", "italian", "japanese", "korean", "mexican", "polish", "slovak", "spanish", "thai", "turkish", "ukrainian", "vietnamese",
)

/** "Fast food, burger, chain" */
fun Eating.words(): String {
    val food = poi.cuisine.orEmpty().split(';', ',').map { it.trim().replace('_', ' ') }.filter { it.isNotEmpty() && it != "milk bar" && it != "fine dining" && it != "regional" }
        .map { if (it in PEOPLES) it.replaceFirstChar(Char::uppercase) else it }.take(2)
    return (listOf(ONE.getValue(kind)) + listOfNotNull("fine dining".takeIf { fine }) + food + listOfNotNull("chain".takeIf { chain })).joinToString()
}

private fun LocalDate.short() = dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
private fun clock(minutes: Int) = "%02d:%02d".format(minutes / 60 % 24, minutes % 60)

/** What matters now: until when it is open, or when it opens. */
fun openText(hours: OpeningHours?, now: LocalDateTime): String {
    if (hours == null) return "Hours not known"
    val today = now.toLocalDate()
    val minute = now.hour * 60 + now.minute
    if (hours.isOpen(now)) {
        val end = hours.on(today).find { minute >= it.first && minute < it.last }?.last ?: (hours.on(today.minusDays(1)).last().last - 24 * 60)
        return if (end == 24 * 60 && hours.on(today.plusDays(1)).any { it.first == 0 }) "Open all night" else "Open until ${clock(end)}"
    }
    for (i in 0L..7L) hours.on(today.plusDays(i)).firstOrNull { i > 0 || it.first > minute }?.let { return "Closed, opens ${if (i == 0L) "at" else today.plusDays(i).short()} ${clock(it.first)}" }
    return "Closed"
}

/** The week, with neighbouring days of the same hours together: "Mon to Fri" and "08:00-18:30". */
fun week(hours: OpeningHours): List<Pair<String, String>> {
    val monday = LocalDate.of(2024, 1, 1)
    val days = (0L..6L).map { monday.plusDays(it) }
    val out = ArrayList<Pair<String, String>>()
    var from = 0
    for (i in 1..7) if (i == 7 || hours.on(days[i]) != hours.on(days[from])) {
        val name = if (from == 0 && i == 7) "Every day" else if (i - from == 1) days[from].short() else "${days[from].short()} to ${days[i - 1].short()}"
        out += name to OpeningHours.words(hours.on(days[from])).ifEmpty { "Closed" }
        from = i
    }
    return out
}

/** The places to eat along the route. Only those chosen here are shown on the band. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EatScreen(all: List<Eating>, name: String, look: Look, old: @Composable () -> Unit, change: (Look) -> Unit, back: () -> Unit) {
    val h = hues
    var kinds by rememberSaveable { mutableStateOf(listOf("milk_bar", "fast_food", "bakery")) }
    var openNow by rememberSaveable { mutableStateOf(false) }
    var detail by rememberSaveable { mutableStateOf<Long?>(null) }
    val hours = remember(all) { all.associate { it.poi.id to it.poi.hours?.let(OpeningHours::parse) } }
    val now = LocalDateTime.now()
    fun on(e: Eating) = e.poi.id in look.picked
    fun flip(e: Eating) = change(look.copy(picked = if (on(e)) look.picked - e.poi.id else look.picked + e.poi.id))
    // A chosen place stays in the list whatever the filters say.
    val shown = all.filter { on(it) || it.kind in kinds && (!openNow || hours[it.poi.id]?.isOpen(now) == true) }
    Column(Modifier.fillMaxSize().background(h.ground)) {
        TopBar("Places to eat", back, "Along $name")
        FlowRow(Modifier.padding(16.dp, 8.dp), Arrangement.spacedBy(7.dp), Arrangement.spacedBy(7.dp)) {
            for ((kind, title) in KINDS) if (all.any { it.kind == kind }) Tick(title, kind in kinds) { kinds = if (it) kinds + kind else kinds - kind }
            if (all.isNotEmpty()) Tick("Open now", openNow) { openNow = it }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { old() }
            if (shown.isEmpty()) item {
                Quiet(if (all.isEmpty()) "The map knows no place to eat within 200 m of this route. Huts are among the marks on the map." else "None of these near the route. Try more kinds.", Modifier.padding(8.dp))
            }
            items(shown, { it.poi.id }) { e ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(h.card).clickable(role = Role.Button) { detail = e.poi.id }.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 11.dp)) {
                        Text(e.poi.name!!, style = Type.strong)
                        Quiet("${e.words()}  ·  at ${BandRoute.metres(e.at.toDouble())}${if (e.aside >= 50) ", ${e.aside} m aside" else ""}")
                        val hour = hours[e.poi.id]
                        Text(openText(hour, now), color = if (hour?.isOpen(now) == true) h.tint else h.muted, style = Type.small)
                    }
                    Box(Modifier.size(62.dp).toggleable(on(e), role = Role.Checkbox) { flip(e) }.semantics { contentDescription = "Show ${e.poi.name} on the band" }, Alignment.Center) { Round(on(e)) }
                }
            }
        }
        val count = all.count(::on)
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 8.dp, 16.dp, 12.dp)) { MainButton(if (count == 0) "Done" else "Show $count on the band", if (count == 0) null else Icons.band, Modifier.fillMaxWidth(), action = back) }
    }
    all.find { it.poi.id == detail }?.let { e -> PlaceDetail(e, hours[e.poi.id], on(e), { detail = null }) { detail = null; flip(e) } }
}

@Composable
private fun PlaceDetail(e: Eating, hours: OpeningHours?, on: Boolean, close: () -> Unit, flip: () -> Unit) = ChoiceSheet(e.poi.name!!, close, button = "Close") {
    val context = LocalContext.current
    @Composable fun line(title: String, value: String) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
        Text(title, color = hues.muted)
        Text(value, Modifier.weight(1f), style = Type.strong, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
    Column(Modifier.padding(horizontal = 22.dp), Arrangement.spacedBy(12.dp)) {
        Text(e.words(), color = hues.muted)
        line("On the route", "at ${BandRoute.metres(e.at.toDouble())}, ${e.aside} m aside")
        if (hours != null) for ((days, times) in week(hours)) line(days, times) else line("Open", e.poi.hours ?: "Not known")
        e.poi.takeaway?.let { line("Takeaway", when (it) { "yes" -> "Yes"; "no" -> "No"; "only" -> "Only"; else -> it }) }
        Note(Icons.info, "The map knows no prices or ratings. Google Maps has them, with photos and often the menu.")
        QuietButton("Look it up in Google Maps", Icons.search, Modifier.fillMaxWidth()) {
            val page = Uri.parse("https://www.google.com/maps/search/${Uri.encode(e.poi.name)}/@${e.poi.lat},${e.poi.lon},18z")
            try { context.startActivity(Intent(Intent.ACTION_VIEW, page)) } catch (_: ActivityNotFoundException) {}
        }
        MainButton(if (on) "Leave it out" else "Show on the band", if (on) null else Icons.band, Modifier.fillMaxWidth(), action = flip)
    }
}
