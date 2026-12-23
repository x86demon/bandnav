package dev.bandnav.phone

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope

enum class Screen { ROUTES, NEW, REGIONS, BROWSE, SETTINGS, ABOUT }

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

    init {
        if (Screen.NEW in stack) {
            val number = state.get<Int>("number") ?: 0
            editor = Editor(app, if (number > 0) Source.Made(number) else Source.Draft, settings)
        }
    }

    fun go(screen: Screen) = show(stack + screen)

    /** One of the pages in the bar at the bottom. Back leads to the routes from each of them. */
    fun tab(screen: Screen) = show(listOf(Screen.ROUTES, screen).distinct())

    fun back() {
        if (stack.last() == Screen.NEW) closeEditor()
        show(stack.dropLast(1).ifEmpty { listOf(Screen.ROUTES) })
    }

    fun open(uri: Uri) = edit(Source.Shared(uri), 0)
    fun open(number: Int) = edit(Source.Made(number), number)

    fun finished() { closeEditor(); show(listOf(Screen.ROUTES)) }
    fun handedOver(route: Saved) { sent = route.number }
    fun weatherFor(route: Saved) { sent = null; weather.update(route) }

    private fun edit(source: Source, number: Int) {
        closeEditor()
        state["number"] = number
        editor = Editor(app, source, settings)
        show(listOf(Screen.ROUTES, Screen.NEW))
    }

    private fun closeEditor() { editor?.close(); editor = null }
    private fun show(next: List<Screen>) { stack = next; state["stack"] = ArrayList(next.map { it.name }) }
    override fun onCleared() { closeEditor(); weather.close(); direct.stop() }
}
