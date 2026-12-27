package dev.bandnav.phone

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dev.bandnav.core.Device
import dev.bandnav.core.GpxReader
import dev.bandnav.core.Invite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Screen { ROUTES, NEW, REGIONS, BROWSE, SETTINGS, ABOUT, HIKE, JOIN }

class MainModel(application: Application, private val state: SavedStateHandle) : AndroidViewModel(application) {
    val app = application as BandNavApp
    private val settings = app.settings

    /** Screens below the current one, kept when the system closes the app. */
    var stack by mutableStateOf(state.get<ArrayList<String>>("stack")?.map(Screen::valueOf) ?: listOf(Screen.ROUTES)); private set
    var editor by mutableStateOf<Editor?>(null); private set
    val weather = WeatherModel(app)
    val direct = DirectSender(viewModelScope, app.hub, app.bands)
    /** The route that went to Gadgetbridge last: its card tells what comes next. */
    var sent by mutableStateOf<Int?>(null); private set

    private var hiking: HikeMap? = null

    /** Kept while the screen turns or another page is open. */
    fun hikeMap(number: Int): HikeMap = hiking?.takeIf { it.number == number } ?: HikeMap(app, number, app.resources.displayMetrics.density, viewModelScope).also { hiking = it }

    /** The hike is over. */
    fun hiked() { hiking = null; if (Screen.HIKE in stack) show(listOf(Screen.ROUTES)) }

    /** The code of the invitation is on the screen. */
    var inviting by mutableStateOf(false)
    /** The route of an invitation and the secret of its group. */
    var invited by mutableStateOf<Pair<Int, ByteArray>?>(null); private set
    /** The route whose hike is about to start. */
    var starting by mutableStateOf(state.get<Int>("starting")); private set
    private var secret: ByteArray?
        get() = state["secret"]
        set(value) { state["secret"] = value }

    fun ask(number: Int?) { starting = number; state["starting"] = number }

    /** From a link or a message. A route that is here already needs no second look. */
    fun join(invite: Invite) {
        viewModelScope.launch {
            val known = withContext(Dispatchers.IO) {
                val gpx = invite.gpx().toByteArray()
                write(File(File(app.filesDir, "draft"), "route.gpx"), gpx)
                app.routes.same(GpxReader.read(gpx.inputStream())).firstOrNull()
            }
            if (known != null) { invited = known.number to invite.key; return@launch ask(known.number) }
            closeEditor()
            state["number"] = 0
            secret = invite.key
            editor = Editor(app, Source.Draft, settings)
            show(listOf(Screen.ROUTES, Screen.JOIN))
        }
    }

    /** The route of the invitation is kept now. */
    fun joined(number: Int) { secret?.let { invited = number to it }; secret = null; ask(number) }

    init {
        if (Screen.NEW in stack || Screen.JOIN in stack) {
            val number = state.get<Int>("number") ?: 0
            editor = Editor(app, if (number > 0) Source.Made(number) else Source.Draft, settings)
        }
    }

    fun go(screen: Screen) = show(stack + screen)

    /** One of the pages in the bar at the bottom. Back leads to the routes from each of them. */
    fun tab(screen: Screen) = show(listOf(Screen.ROUTES, screen).distinct())

    fun back() {
        if (stack.last() == Screen.NEW || stack.last() == Screen.JOIN) closeEditor()
        show(stack.dropLast(1).ifEmpty { listOf(Screen.ROUTES) })
    }

    fun open(uri: Uri) = edit(Source.Shared(uri), 0)
    /** device: made again for this one. */
    fun open(number: Int, device: Device? = null) = edit(Source.Made(number), number, device)

    fun finished() { closeEditor(); show(listOf(Screen.ROUTES)) }
    fun handedOver(route: Saved) { sent = route.number }
    fun weatherFor(route: Saved) { sent = null; weather.update(route) }

    private fun edit(source: Source, number: Int, device: Device? = null) {
        closeEditor()
        state["number"] = number
        editor = Editor(app, source, settings, device)
        show(listOf(Screen.ROUTES, Screen.NEW))
    }

    private fun closeEditor() { editor?.close(); editor = null }
    private fun show(next: List<Screen>) { stack = next; state["stack"] = ArrayList(next.map { it.name }) }
    override fun onCleared() { closeEditor(); weather.close(); direct.stop() }
}
