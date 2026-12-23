package dev.bandnav.phone

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException

/** Where the weather is for: here, or a place found by its name. note says why here did not work. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaceSheet(search: () -> PlaceSearch, note: String?, close: () -> Unit, here: () -> Unit, choose: (Spot) -> Unit) {
    val h = hues
    var name by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Found>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var work by remember { mutableStateOf<Job?>(null) }
    var looking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun look() {
        if (name.trim().length < 2 || looking) return
        looking = true
        problem = null
        found = null
        work = scope.launch {
            try {
                found = search().find(name)
            } catch (e: IOException) {
                problem = "No answer. Check the network and try again."
            } finally {
                looking = false
            }
        }
    }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = h.card, shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 20.dp), Arrangement.spacedBy(12.dp)) {
            Text("Weather for", style = Type.title)
            if (note != null) Note(Icons.warning, note, h.alert)
            MainButton("Use my location", Icons.target, Modifier.fillMaxWidth(), action = here)
            Text("Or a place by its name", color = h.muted)
            OutlinedTextField(
                name, { name = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, textStyle = Type.body, shape = RoundedCornerShape(16.dp), placeholder = { Text("Town or village") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { look() }),
            )
            QuietButton(if (looking) "Searching" else "Search", Icons.search, Modifier.fillMaxWidth(), enabled = !looking && name.trim().length >= 2) { look() }
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                problem?.let { Note(Icons.warning, it, h.alert) }
                if (found?.isEmpty() == true) Text("No place of that name.", color = h.muted)
                for (place in found.orEmpty()) Column(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { choose(Spot(place.name, place.lat, place.lon)) }.heightIn(min = 56.dp).padding(vertical = 8.dp),
                ) {
                    Text(place.name, style = Type.strong)
                    Text(place.area, color = h.muted, style = Type.small)
                }
            }
            Text("Place names by Open-Meteo.com, from GeoNames", color = h.muted, style = Type.small)
        }
    }
}
