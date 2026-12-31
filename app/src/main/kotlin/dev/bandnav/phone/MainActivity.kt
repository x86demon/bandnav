package dev.bandnav.phone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import dev.bandnav.core.Invites
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.io.IOException

class MainActivity : ComponentActivity() {
    private val model: MainModel by viewModels()
    private val look = mutableIntStateOf(0) // changes when the preview theme of the debug build changes

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Preview.read(this, intent)
        if (savedInstanceState == null) receive(intent)
        setContent {
            look.intValue
            val dark = Preview.dark(this) ?: when (model.app.settings.appearance) {
                Appearance.PHONE -> isSystemInDarkTheme()
                Appearance.LIGHT -> false
                Appearance.DARK -> true
            }
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
                enableEdgeToEdge(bars, bars)
                window.isNavigationBarContrastEnforced = false
            }
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, Preview.font(this) ?: density.fontScale)) { BandNavTheme(dark) { Screens() } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Preview.read(this, intent)
        look.intValue++
        receive(intent)
    }

    /** A GPX from another app. The list of recent apps repeats old intents; those are not opened again. */
    private fun receive(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            Intent.ACTION_SEND -> { val file = stream(intent); val text = intent.getStringExtra(Intent.EXTRA_TEXT); if (file == null && text != null) invitation(text) else model.open(file ?: Uri.EMPTY) }
            Intent.ACTION_VIEW -> if (intent.scheme == "bandnav" || intent.scheme == "https") invitation(intent.dataString.orEmpty()) else model.open(intent.data ?: Uri.EMPTY)
        }
    }

    private fun invitation(text: String) {
        val invite = Invites.read(text) ?: return say("This invitation is not complete, or made with an older BandNav. Update BandNav on both phones and ask your friend for a new one.")
        if (model.app.hub.state.value.walk != null) return say("End the hike first, then open the invitation again.")
        model.join(invite)
    }

    private fun stream(intent: Intent): Uri? = runCatching {
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
    }.getOrNull()

    @Composable
    private fun Screens() {
        val app = model.app
        val routes by app.routes.all.collectAsState()
        val jobs by app.regions.jobs.collectAsState()
        val installed by app.regions.installed.collectAsState()
        var busy by remember { mutableStateOf(false) }
        var noGadgetbridge by rememberSaveable { mutableStateOf<Int?>(null) }
        var saving by rememberSaveable { mutableStateOf<Int?>(null) }
        var savingNote by rememberSaveable { mutableStateOf<String?>(null) }
        var scanning by rememberSaveable { mutableStateOf(false) }

        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) model.open(uri) }
        val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            val route = saving?.let(app.routes::find)
            if (uri != null && route != null) lifecycleScope.launch {
                say(withContext(Dispatchers.IO) {
                    try {
                        // The bytes that were checked are the ones written.
                        val face = app.routes.face(route).readBytes()
                        FaceRules.problem(face, route.look.device) ?: run { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(face) }; savingNote ?: "Saved" }
                    } catch (e: IOException) {
                        "The file could not be saved there."
                    }
                })
            }
            saving = null
            savingNote = null
        }
        val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        LaunchedEffect(jobs.isNotEmpty()) { if (jobs.isNotEmpty() && Build.VERSION.SDK_INT >= 33) allow.launch(Manifest.permission.POST_NOTIFICATIONS) }

        // Without Gadgetbridge: the switch in Settings.
        var asking by rememberSaveable { mutableStateOf<List<Int>?>(null) }
        var last by rememberSaveable { mutableStateOf<List<Int>?>(null) }
        fun direct(numbers: List<Int>) { last = numbers; model.direct.send(numbers.mapNotNull(app.routes::find).map { Parcel(it.number, it.name, app.routes.face(it), it.made, it.look.device) }) }
        var granted by remember { mutableIntStateOf(0) }
        val nearby = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asking?.let(::direct); asking = null; granted++ } // a refusal is told there
        fun sendDirect(numbers: List<Int>) = when {
            !app.bandKey.saved -> { say("Connect your band first"); model.tab(Screen.DEVICES) }
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED -> { asking = numbers; nearby.launch(Manifest.permission.BLUETOOTH_CONNECT) }
            else -> direct(numbers)
        }

        // For a hike. Without the location the band stays connected, but nothing can tell it about turns.
        val band by app.hub.state.collectAsState()
        var linking by remember { mutableStateOf<Band?>(null) }
        // What is open of the devices: the page or the key of one of them.
        var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
        var about by rememberSaveable { mutableStateOf<String?>(null) }
        fun panel(what: Panel, b: Band? = null) { panel = what; about = b?.address }
        fun link(to: Band?) {
            fun go() { app.hub.connect(to); if (app.hub.current != null) HikeService.start(this) }
            // Another one is let go first.
            if (to != null && app.hub.current.let { it != null && it.address != to.address }) lifecycleScope.launch { app.hub.free(); go() } else go()
        }
        val permits = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { link(linking) }
        fun connect(to: Band?) {
            if (to != null && !app.bandKey.has(to)) return panel(Panel.KEY, to)
            if (!app.bandKey.saved) { say("Connect your band first"); return model.tab(Screen.DEVICES) }
            val missing = listOfNotNull(
                Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null,
            ).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isEmpty()) link(to) else { linking = to; permits.launch(missing.toTypedArray()) }
        }
        val usable = app.settings.direct && app.bandKey.saved
        // Also when the user comes back from the Bluetooth settings.
        LifecycleResumeEffect(Unit) { granted++; onPauseOrDispose {} }
        val paired = remember(model.stack, asking, granted, panel, app.settings.forgotten) { try { app.bands.paired() } catch (e: SecurityException) { null } }
        val around = listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        val search = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted++ }
        val searchable = remember(granted, model.stack) { around.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } }
        val devices = MyDevices(band, paired, app.bandKey, { search.launch(around.toTypedArray()) }, ::connect, app.hub::disconnect, { panel(Panel.PAGE, it) }, searchable, app.hub::helpGps)
        // New routes are made for the one used last.
        LaunchedEffect(band.connection == Connection.ON, band.to?.address) { if (band.connection == Connection.ON) band.to?.device?.takeIf { it in OFFERED && it != app.settings.device }?.let { app.settings.device = it } }
        var setout by remember { mutableStateOf<Setout?>(null) }
        fun allowed(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
        fun setOut(s: Setout) {
            app.hub.start(s.route.number, s.broadcast, s.demo, s.together)
            model.inviting = s.together != null && !s.joining
            val withBand = usable && allowed(Manifest.permission.BLUETOOTH_CONNECT)
            if (withBand) {
                val made = s.route.look.device
                val right = paired.orEmpty().any { it.device == made }
                // The connected one cannot show this route, and the right one is paired: change over.
                if (right && app.hub.current?.device.let { it != null && it != made }) {
                    lifecycleScope.launch { app.hub.free(); if (app.hub.state.value.walk != null) { app.hub.connect(); HikeService.start(this@MainActivity) } }
                } else app.hub.connect()
            }
            if (withBand || allowed(Manifest.permission.ACCESS_FINE_LOCATION) || s.together != null && allowed(Manifest.permission.BLUETOOTH_ADVERTISE)) HikeService.start(this)
            model.tab(Screen.HIKE)
        }
        val hikePermits = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { setout?.let(::setOut); setout = null }
        fun startHike(s: Setout) {
            model.ask(null)
            // Used, or not wanted. A demo walk before the hike does not count.
            if (!s.demo && model.kept.of(s.route.number) != null) model.kept.drop()
            val missing = listOfNotNull(
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, if (usable) Manifest.permission.BLUETOOTH_CONNECT else null, if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null,
            ).plus(if (s.together != null) BleRadio.PERMISSIONS else emptyList()).filter { !allowed(it) }
            if (missing.isEmpty()) setOut(s) else { setout = s; hikePermits.launch(missing.toTypedArray()) }
        }
        LaunchedEffect(band.walk == null) { if (band.walk == null) model.hiked() }
        LaunchedEffect(app.settings.direct) { if (!app.settings.direct) app.hub.disconnect() }

        // A kept watchface gets the weather of today first; one just built has it already.
        fun save(route: Saved, fresh: Boolean = false, note: String? = null) = checked(listOf(route), fresh, "Saved", note) { all, told ->
            val kept = all.single()
            saving = kept.number
            savingNote = told
            create.launch(fileName(kept.name))
        }
        var asked by rememberSaveable { mutableStateOf<Int?>(null) }
        fun hand(kept: Saved) { if (Sender.send(this, app.routes.face(kept))) model.handedOver(kept) else noGadgetbridge = kept.number }
        fun send(route: Saved, fresh: Boolean = false, note: String? = null) = checked(listOf(route), fresh, "Sent", note) { all, told ->
            val kept = all.single()
            if (app.settings.direct) { told?.let(::say); sendDirect(listOf(kept.number)) }
            else { told?.let(::say); if (app.settings.sure(kept.look.device)) hand(kept) else asked = kept.number }
        }
        fun sendAll(routes: List<Saved>) = checked(routes, false, "Sent", null) { all, told -> told?.let(::say); sendDirect(all.map { it.number }) }
        fun choose() = pick.launch(arrayOf("application/gpx+xml", "application/gpx", "application/xml", "text/xml", "application/octet-stream", "text/plain"))
        fun finish(weather: Boolean = true, then: (Finished) -> Unit) {
            val editor = model.editor ?: return
            busy = true
            lifecycleScope.launch {
                try {
                    val route = editor.finish(weather)
                    if (model.editor === editor) { model.finished(); then(route) }
                } catch (e: IOException) {
                    say(e.message ?: "This watchface could not be kept.")
                } finally {
                    busy = false
                }
            }
        }

        BackHandler(model.stack.size > 1, model::back)
        Box(Modifier.fillMaxSize().background(hues.ground)) {
            AnimatedContent(model.stack to model.editor, transitionSpec = {
                val forward = targetState.first.size >= initialState.first.size
                (fadeIn(tween(260)) + slideInHorizontally(tween(260)) { if (forward) it / 8 else -it / 8 }) togetherWith fadeOut(tween(160))
            }, contentKey = { (stack, editor) -> stack.last() to editor.takeIf { stack.last() == Screen.NEW || stack.last() == Screen.JOIN } }, label = "screen") { (stack, editor) ->
                when (stack.last()) {
                    Screen.ROUTES -> RoutesScreen(routes, model.sent, jobs.values.toList(), app.routes, model.weather, band.takeIf { app.settings.direct }, band.walk?.let { it.number to band.next }, app.bandKey.saved, { app.places() }, ::choose, model::tab, model::go, RouteActions(
                        open = { model.open(it.number) }, send = { send(it) }, save = { save(it) },
                        rename = { r, name -> background { app.routes.rename(r.number, cleanName(name)) } }, delete = { r -> if (band.walk?.number == r.number) app.hub.finish(); background { app.routes.delete(r.number) } },
                        weather = model::weatherFor, sendAll = ::sendAll, hike = { if (band.walk?.number == it.number) model.tab(Screen.HIKE) else model.ask(it.number) },
                        demo = { if (band.walk == null) startHike(setout(it, usable, demo = true)) else say("End the hike first") },
                    ), { model.tab(Screen.DEVICES); if (!searchable) devices.allow() }) { scanning = true }
                    Screen.NEW -> editor?.let { EditorScreen(it, jobs, app.regions, busy, band, model::back, ::choose, { finish { send(it.route, true, if (it.noWeather) noWeather("Sent") else null) } }, { finish(weather = false) { say("Saved in Routes") } }) }
                    Screen.JOIN -> editor?.let { JoinScreen(it, jobs, app.regions, busy, model::back) { finish(weather = false) { done -> model.joined(done.route.number) } } }
                    Screen.REGIONS -> RegionsScreen(app.regions, installed, jobs, model::back) { model.go(Screen.BROWSE) }
                    Screen.BROWSE -> BrowseScreen(app.regions, installed, jobs, model::back)
                    Screen.SETTINGS -> SettingsScreen(app.settings, app.keys, { provider, key -> WeatherModel.testKey(app.weather(), provider, key) }, mapsText(installed, jobs.values), model::tab, model::go)
                    Screen.START -> StartScreen(app.settings, model::back)
                    Screen.DEVICES -> DevicesScreen(devices, app.settings.direct, app.pairing, remember(granted, app.settings.forgotten) { try { app.bands.forgotten() } catch (e: SecurityException) { emptyList() } }, routes, model::tab, { app.settings.direct = true }) { b ->
                        app.settings.forgotten -= b.address
                        granted++
                        connect(b) // asks for the key first
                    }
                    Screen.ABOUT -> AboutScreen(model::back)
                    Screen.HIKE -> band.walk?.let { walk ->
                        routes.find { it.number == walk.number }?.let { route ->
                            HikeScreen(band, walk, route, model.hikeMap(walk.number), app.faceFiles, app.settings, usable, HikeActions(
                                app.hub::watch, app.hub::broadcast, ::connect, app.hub::finish, app.hub::play, app.hub::pause, { app.hub.skip(100) }, app.hub::demoSpeed,
                            ), model.inviting, { model.inviting = it }, model::back)
                        }
                    }
                }
            }
        }
        val one = paired.orEmpty().find { it.address == about }
        val shut = { panel = null }
        when (panel) {
            Panel.KEY -> one?.let { BandKeySheet(app.bandKey, it, shut, "Connect") { shut(); connect(it) } }
            Panel.CHANGE -> one?.let { BandKeySheet(app.bandKey, it, { panel = Panel.PAGE }) }
            Panel.PAGE -> one?.let { b -> DevicePage(devices, b, routes, shut, { panel = Panel.CHANGE }) {
                if (app.hub.current?.address == b.address) app.hub.disconnect()
                app.bandKey.remove(b)
                app.settings.forgotten += b.address
                shut()
            } }
            null -> {}
        }
        if (scanning) ScanScreen({ scanning = false }) { scanning = false; invitation(it) }
        model.starting?.let(app.routes::find)?.let { StartSheet(it, app.settings, usable, model.invited?.takeIf { i -> i.first == it.number }?.second, { model.ask(null) }, ::startHike) }
        DirectDialog(model.direct, ::connect, { model.direct.stop(); last?.let(::sendDirect) }, model::open) {
            // The other band is let go first; then only bands of the right kind are asked.
            model.direct.stop()
            lifecycleScope.launch { app.hub.free(); last?.let(::sendDirect) }
        }
        asked?.let(app.routes::find)?.let { kept ->
            CheckDevice(kept.look.device, { asked = null }) { sure -> asked = null; if (sure) app.settings.trust(kept.look.device); hand(kept) }
        }
        noGadgetbridge?.let { number ->
            AlertDialog(
                { noGadgetbridge = null },
                confirmButton = { TextButton({ noGadgetbridge = null; app.routes.find(number)?.let { save(it) } }) { Text("Save to file", style = Type.strong) } },
                dismissButton = { TextButton({ noGadgetbridge = null }) { Text("Close", style = Type.strong) } },
                title = { Text("Gadgetbridge is missing") },
                text = { Text("Gadgetbridge installs watchfaces on the band. Install it from gadgetbridge.org and connect the band, then send again. Or save the file for later. The watchface is kept in Routes.") },
                shape = RoundedCornerShape(28.dp), containerColor = hues.card,
            )
        }
    }

    private var checking = false

    /** Old files are checked too, right before they leave the app. A second tap meanwhile does nothing. */
    private fun checked(routes: List<Saved>, fresh: Boolean, verb: String, note: String?, then: (List<Saved>, String?) -> Unit) {
        if (checking) return
        checking = true
        lifecycleScope.launch {
            try {
                if (!fresh) for (r in routes) model.app.renew(r)
                val told = if (fresh) note else routes.map { model.app.freshForecast(it, verb) }.firstNotNullOfOrNull { it }
                val kept = routes.map { model.app.routes.find(it.number) ?: it }
                val problem = withContext(Dispatchers.IO) {
                    kept.firstNotNullOfOrNull { r -> try { FaceRules.problem(model.app.routes.face(r).readBytes(), r.look.device) } catch (e: IOException) { FaceRules.DAMAGED } }
                }
                if (problem == null) then(kept, told) else say(problem)
            } finally {
                checking = false
            }
        }
    }

    private fun background(work: () -> Unit) {
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { work() }
            } catch (e: IOException) {
                say("This could not be written to the phone.")
            } catch (e: IllegalArgumentException) {
                // Renaming a file that is not a watchface any more.
                say(FaceRules.DAMAGED)
            }
        }
    }


    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}

/** KEY: before connecting; CHANGE: from the page of a device. */
private enum class Panel { KEY, CHANGE, PAGE }
