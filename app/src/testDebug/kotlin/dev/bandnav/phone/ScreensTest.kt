package dev.bandnav.phone

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.bandnav.core.GpxReader
import dev.bandnav.core.MapChoice
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import dev.bandnav.core.Marks
import dev.bandnav.core.Device
import dev.bandnav.core.Layout
import dev.bandnav.core.Near
import dev.bandnav.core.RegionShrinker
import dev.bandnav.core.RouteBuilder
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Draws every screen with Android's own graphics on the PC, with the real route and the real region. Only with -Pshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31], qualifiers = "w392dp-h872dp-440dpi")
class ScreensTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val root = File(System.getProperty("bandnav.root")!!)
    private val out = File(root, "build/shots").apply { mkdirs() }
    private val app get() = ApplicationProvider.getApplicationContext<BandNavApp>().also { it.air = null } // no real service in a test
    private lateinit var scenario: ActivityScenario<MainActivity>
    private var mode = ""

    @Before fun only() {
        assumeTrue(System.getProperty("bandnav.shots") == "true")
        // Keeps the folder of the test before.
        (androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>).clear()
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
    }

    private fun prepare(region: Boolean, buildings: Int? = 539_867, device: Device? = Device.BAND_9_PRO) {
        app.settings.direct = false // most of the tests send with Gadgetbridge
        if (device != null) { app.settings.device = device; app.settings.trust(device) }
        fun square(id: String, name: String, parent: String?, w: Double, e: Double) =
            """{"properties":{"id":"$id","name":"$name","parent":${parent?.let { "\"$it\"" }},"urls":{"pbf":"https://download.geofabrik.de/$id-latest.osm.pbf"}},"geometry":{"coordinates":[[[[$w,49],[$e,49],[$e,52],[$w,52],[$w,49]]]]}}"""
        val all = listOf(
            square("europe", "Europe", null, -20.0, 60.0), square("czech-republic", "Czech Republic", "europe", 12.0, 18.9),
            square("kralovehradecky", "Královéhradecký kraj", "czech-republic", 15.2, 16.6), square("praha", "Praha", "czech-republic", 14.2, 14.7),
            square("pardubicky", "Pardubický kraj", "czech-republic", 16.7, 16.9), square("liberecky", "Liberecký kraj", "czech-republic", 14.8, 15.1), square("slovakia", "Slovakia", "europe", 40.0, 43.0),
        )
        offline() // sending asks for the forecast: nothing of the route goes to a real service
        File(app.filesDir, "index-v1.json").writeText("{\"features\":[${all.joinToString(",")}]}")
        if (!region) return
        val dir = File(app.filesDir, "regions").apply { mkdirs() }
        for ((id, name) in listOf("kralovehradecky" to "Královéhradecký kraj", "praha" to "Praha")) {
            val cached = File(root, "build/shots-$id")
            if (!cached.exists()) RegionShrinker().shrink(File(root, "demo/data/$id.osm.pbf"), cached, {}, { false })
            cached.copyTo(File(dir, "$id.region"), overwrite = true)
            File(dir, "$id.json").writeText(json.encodeToString(Installed(id, name, "Europe, Czech Republic", cached.length(), "2026-12-21", 1L, buildings, buildings?.let { 6341 }, buildings?.let { true })))
        }
    }

    private fun start(dark: Boolean, share: ByteArray? = null) {
        mode = if (dark) "dark" else "light"
        app.getSharedPreferences("preview", Context.MODE_PRIVATE).edit().putString("theme", mode).commit()
        val intent = Intent(app, MainActivity::class.java)
        if (share != null) {
            val uri = Uri.parse("content://test.files/route")
            shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(share) }
            intent.setAction(Intent.ACTION_SEND).setType("application/gpx+xml").putExtra(Intent.EXTRA_STREAM, uri)
        }
        scenario = ActivityScenario.launch(intent)
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        scenario.onActivity { a ->
            val sheet = Bitmap.createBitmap(a.window.decorView.width, a.window.decorView.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(sheet)
            val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
            @Suppress("UNCHECKED_CAST") val views = (global.javaClass.getDeclaredField("mViews").apply { isAccessible = true }.get(global) as List<View>)
            for (v in views) {
                val p = v.layoutParams as? WindowManager.LayoutParams
                if (v !== a.window.decorView && p != null && p.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) canvas.drawColor(Color.argb((p.dimAmount * 255).toInt(), 0, 0, 0))
                val at = IntArray(2).also(v::getLocationOnScreen)
                val x = if (v.width < sheet.width && at[0] == 0) (sheet.width - v.width) / 2 else at[0]
                val y = if (v.height < sheet.height && at[1] == 0) (sheet.height - v.height) / 2 else at[1]
                canvas.save(); canvas.translate(x.toFloat(), y.toFloat()); v.draw(canvas); canvas.restore()
            }
            File(out, "$name-$mode.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun wait(what: String, ready: () -> Boolean) = rule.waitUntil(what, 90_000) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); ready() }
    private fun shows(text: String, part: Boolean = false) = rule.onAllNodesWithText(text, substring = part).fetchSemanticsNodes().isNotEmpty()
    private val gpx get() = route("snezka")
    private fun route(name: String) = File(root, "demo/routes/$name.gpx").readBytes()

    private fun editor(dark: Boolean) {
        prepare(region = true)
        start(dark, share = gpx)
        built("the file is built")
        wait("thumbnails") { var n = 0; scenario.onActivity { n = androidx.lifecycle.ViewModelProvider(it)[MainModel::class.java].editor!!.thumbs.size }; n == 10 }
    }

    private fun editor(): Editor {
        var found: Editor? = null
        scenario.onActivity { found = androidx.lifecycle.ViewModelProvider(it)[MainModel::class.java].editor }
        return found!!
    }

    /** The sizes on the screen are estimates at first: this waits for the file itself. */
    private fun built(what: String) = wait(what) { editor().let { it.face != null && it.painter != null } }

    private fun tab(name: String) = rule.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    /** Opens the choices behind one of the four tiles. */
    private fun tile(name: String, work: () -> Unit) {
        rule.onNode(hasText(name) and hasClickAction()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait(name) { shows("Done") }
        work()
        rule.onNodeWithText("Done").performSemanticsAction(SemanticsActions.OnClick)
        wait("the sheet is closed") { !shows("Done") }
    }
    private fun flip(name: String) = rule.onNode(hasText(name) and isToggleable()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)

    /** Map direction, screens, start and weather; then the choices are put back. */
    private fun newChoices() {
        tile("Map direction") {
            shot("choices-map")
            rule.onNodeWithText("Like a paper map, best for long routes").performScrollTo().performClick()
            built("north up")
            shot("choices-north")
        }
        shot("new-map-north")
        tile("Screens") { shot("choices-screens"); for (name in listOf("Overview", "Trip")) flip(name) }
        tile("On start") {
            shot("choices-start")
            rule.onNodeWithText("Phone").performScrollTo().performClick(); shot("choices-start-phone")
            rule.onNodeWithText("Screen on").performScrollTo().performClick()
            flip("Store the forecast")
        }
        assertTrue("the page says so", shows("Without a forecast"))
        tab("Settings").performScrollTo().performClick(); rule.waitForIdle(); shot("settings-page-north")
        assertEquals(listOf("Map", "Next turn", "Ahead", "Settings"), editor().look.pages().map { it.title })
        assertEquals("the choices are those of the next route", editor().look.withBandOf(app.settings.look), editor().look)
        tile("Screens") { for (name in listOf("Overview", "Trip")) flip(name) }
        tile("On start") { rule.onNodeWithText("Always on").performScrollTo().performClick(); flip("Store the forecast") }
        tile("Map direction") { rule.onNodeWithText("Follows route and north up").performScrollTo().performClick() }
        built("both maps again")
        println("sizes: " + MapChoice.entries.joinToString { "$it ${editor().size(it)}" })
        tab("Map").performScrollTo().performClick()
    }

    private fun walkThrough(dark: Boolean) {
        editor(dark)
        shot("new-map")
        for (name in listOf("Overview", "Ahead", "Trip", "Settings")) { tab(name).performClick(); rule.waitForIdle(); shot("new-${name.lowercase()}") }
        tab("Map").performClick()
        newChoices()
        tile("Look") {
            shot("choices-look")
            for ((i, name) in listOf("Light", "Classic", "Night blue").withIndex()) {
                rule.onNode(hasScrollToKeyAction() and !hasContentDescription("Preview", substring = true)).performScrollToKey(listOf("light", "osm", "googlenight")[i])
                rule.onNode(hasText(name) and isSelectable()).performClick()
                built("the file in $name")
                shot("scheme-${i + 1}")
            }
            flip("Forest")
            built("the forest")
        }
        tab("Ahead").performClick(); shot("scheme-ahead"); tab("Map").performClick()
        shot("new-forest")
        tile("Look") { flip("Buildings") }
        built("the buildings")
        shot("new-buildings")
        rule.onNodeWithText("walking").performScrollTo(); shot("new-end")
        rule.onNodeWithContentDescription("Rename").performClick(); shot("new-name")
        rule.onNode(hasSetTextAction()).performTextInput("Round ")
        rule.onAllNodesWithText("Save").onLast().performSemanticsAction(SemanticsActions.OnClick)
        wait("the sheet is closed") { !shows("Room for", part = true) }
        assertTrue("the new name", editor().name.contains("Round"))
        rule.onNodeWithText("Send to Gadgetbridge").performClick()
        wait("the route is kept") { shows("Gadgetbridge is missing") }
        assertTrue("sent without network", app.routes.all.value.single().let { it.takesForecast && !it.hasForecast })
        shot("no-gadgetbridge")
        rule.onNodeWithText("Close").performClick()
        shot("routes")
        rule.onNodeWithContentDescription("Menu for", substring = true).performClick(); shot("routes-menu")
        rule.onNodeWithText("Delete").performClick(); shot("delete")
        rule.onNodeWithText("Keep").performClick()
        maps(); shot("regions")
        rule.onNodeWithText("Find a map").performScrollTo().performClick()
        wait("the list") { shows("Královéhradecký kraj") }
        shot("browse")
        repeat(3) { scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        settings()
        rule.onNodeWithText("About BandNav").performScrollTo().performClick(); shot("about")
        assertTrue("the version", shows("Version ${BuildConfig.VERSION_NAME}, build ${BuildConfig.VERSION_CODE}"))
        rule.onNodeWithText("Credits").performScrollTo().performClick(); rule.onNodeWithText("Weather").performScrollTo(); shot("about-end")
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertTrue("back in the settings", shows("Send with"))
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        weather()
        offline()
        keys("key-$mode")
        // The file as the app makes it, with Android's own drawing.
        val saved = app.routes.all.value.single()
        app.routes.face(saved).copyTo(File(out, "hike-$mode.face"), overwrite = true)
        println("face: ${saved.bytes} bytes, number ${saved.number}")
        scenario.close()
    }

    /** The page between "Send to band" and the watchface, and the list with more than one route. */
    private fun sending(dark: Boolean) {
        editor(dark)
        val first = editor()
        val held = java.util.concurrent.CountDownLatch(1)
        ServerSocket(0).use { socket ->
            thread(isDaemon = true) { while (!socket.isClosed) runCatching { socket.accept().use { held.await() } } }
            app.weather = { WeatherClient("http://localhost:${socket.localPort}") { url -> url.host == "localhost" } }
            rule.onNodeWithText("Send to Gadgetbridge").performClick()
            wait("the steps") { shows("Getting the forecast") && first.making == Making.FORECAST }
            shot("sending")
            held.countDown()
            wait("the route is kept") { shows("Gadgetbridge is missing") }
        }
        rule.onNodeWithText("Close").performClick()
        val gpxFile = File(app.cacheDir, "copy.gpx").apply { writeBytes(gpx) }
        val png = File(out, "sending-$mode.png").readBytes()
        for ((i, name) in listOf("Lake and tower", "A long name of a walk that needs two lines here").withIndex())
            app.routes.save(first.band!!.route, gpxFile, first.number + 1 + i, name, first.look, first.face!!, png, 4.0)
        wait("the older routes") { shows("Earlier") }
        shot("routes-earlier")
        rule.onNodeWithContentDescription("Menu for Lake and tower").performScrollTo().performClick(); shot("routes-earlier-menu")
        rule.onNodeWithText("Rename").performClick()
        wait("the name") { shows("Save") }
        rule.onNode(hasSetTextAction()).performTextInput("New ")
        rule.onAllNodesWithText("Save").onLast().performSemanticsAction(SemanticsActions.OnClick)
        wait("the new name") { shows("New Lake and tower", part = true) || shows("Lake and towerNew", part = true) }
        assertEquals(3, app.routes.all.value.size)
        scenario.close()
    }
    @Test fun sendingDark() = sending(true)
    @Test fun sendingLight() = sending(false)

    private fun row(name: String, picture: String) {
        rule.onNode(hasText(name) and hasClickAction()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait(name) { shows("Done") }
        shot(picture)
        rule.onNodeWithText("Done").performSemanticsAction(SemanticsActions.OnClick)
        wait("the sheet is closed") { !shows("Done") }
    }

    private fun maps() {
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNode(hasText("Maps") and hasClickAction()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait("the maps") { shows("Find a map") }
    }

    private fun settings() {
        rule.onNodeWithContentDescription("Settings").performClick(); shot("settings")
        rule.onNodeWithText("New routes start with").performScrollTo().performClick(); wait("the page") { shows("Each route can still", part = true) }; shot("settings-start")
        row("Look", "settings-look"); row("Map direction", "settings-map"); row("Screens", "settings-screens"); row("GPS", "settings-gps")
        rule.onNodeWithContentDescription("Back").performClick(); wait("the settings") { shows("Send with") }
        rule.onNode(hasText("Walking speed") and hasClickAction()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait("the speed") { shows("Done") }; rule.onNodeWithContentDescription("Slower").performClick(); shot("settings-speed")
        rule.onNodeWithText("Done").performSemanticsAction(SemanticsActions.OnClick); wait("closed") { !shows("Done") }
        row("Send with", "settings-send"); row("Appearance", "settings-appearance")
        org.junit.Assert.assertEquals(3.5, app.settings.kmh, 0.0)
        org.junit.Assert.assertEquals("a scheme tried on one route is not the preferred one", "dark", app.settings.look.scheme)
    }

    /** Weather from a server on this computer: an answer like that of Open-Meteo. */
    private fun serve(): ServerSocket {
        val hour = System.currentTimeMillis() / 3_600_000 * 3600
        val hours = List(30) { hour + it * 3600 }
        val meteo = """{"utc_offset_seconds":0,"current":{"time":$hour,"temperature_2m":-1.4,"apparent_temperature":-6.6,"relative_humidity_2m":81,"weather_code":73,"wind_speed_10m":18.4},
            "hourly":{"time":$hours,"temperature_2m":${hours.indices.map { -1.0 - it % 12 / 2.0 }},"weather_code":${hours.indices.map { listOf(73, 71, 3, 2, 0)[it / 2 % 5] }},"precipitation_probability":${hours.indices.map { maxOf(0, 80 - it * 9) }}},
            "daily":{"time":[${hour / 86400 * 86400}],"temperature_2m_min":[-7],"temperature_2m_max":[-0.6]}}"""
        val socket = ServerSocket(0)
        thread(isDaemon = true) {
            while (!socket.isClosed) runCatching {
                socket.accept().use { s ->
                    val line = s.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.toList() }[0]
                    val body = when {
                        "/v1/search?" in line -> """{"results":[{"name":"Praha","latitude":50.09,"longitude":14.42,"country":"Czechia","admin1":"Praha"}]}"""
                        "/v1/forecast?latitude" in line -> meteo
                        else -> ""
                    }
                    s.getOutputStream().run { write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n$body".toByteArray()); flush() }
                }
            }
        }
        app.weather = { WeatherClient("http://localhost:${socket.localPort}") { url -> url.host == "localhost" } }
        return socket
    }

    private fun weather(name: String = "weather") {
        serve().use {
            app.places = { PlaceSearch("http://localhost:${it.localPort}") { url -> url.host == "localhost" } }
            menu(); rule.onNodeWithText("Weather now").performSemanticsAction(SemanticsActions.OnClick); wait("the weather of the route") { shows("At my place") }; shot("$name-sheet")
            rule.onNodeWithText("At my place").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            shot("$name-choose")
            // Refused location leads to the places.
            rule.onNodeWithText("Use my location").performSemanticsAction(SemanticsActions.OnClick)
            rule.waitForIdle()
            scenario.onActivity { a ->
                val asked = shadowOf(a).lastRequestedPermission
                org.junit.Assert.assertEquals(Manifest.permission.ACCESS_COARSE_LOCATION, asked.requestedPermissions.single())
                a.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED))
            }
            wait("the places instead") { shows("may not use your location", part = true) }
            shot("$name-refused")
            rule.onNodeWithText("Or a place by its name").assertExists()
            rule.onNode(hasSetTextAction()).performTextInput("Praha")
            rule.onNodeWithText("Search").performScrollTo().performClick()
            wait("the places") { shows("Czechia", part = true) }
            shot("$name-places")
            rule.onNodeWithText("Czechia", substring = true).performScrollTo().performClick()
            wait("the weather") { shows("not on this phone", part = true) }
            shot("$name-no-gadgetbridge")
            shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "nodomain.freeyourgadget.gadgetbridge" })
            rule.onNodeWithText("Done").performSemanticsAction(SemanticsActions.OnClick)
            wait("the sheet is closed") { !shows("Done") }
            menu()
            shot("$name-menu")
            rule.onNodeWithText("Weather now").performClick()
            wait("the message") { shows("Sent to Gadgetbridge", part = true) }
            shot(name)
            val message = shadowOf(app).broadcastIntents.last { it.action == Sender.WEATHER }
            org.junit.Assert.assertEquals("nodomain.freeyourgadget.gadgetbridge", message.`package`)
            org.junit.Assert.assertTrue("currentTemp" in message.getStringExtra("WeatherJson")!!)
        }
        offline()
        rule.onNodeWithText("At my place").performScrollTo().performClick()
        wait("the problem") { shows("No weather now", part = true) }
        shot("$name-failed")
        rule.onNodeWithText("Done").performSemanticsAction(SemanticsActions.OnClick)
        wait("the sheet is closed") { !shows("Done") }
        shot("$name-pill")
        // An installer like that of Gadgetbridge, so that the card of the route can say what comes next.
        val installer = ComponentName("nodomain.freeyourgadget.gadgetbridge", "nodomain.freeyourgadget.gadgetbridge.activities.FileInstallerActivity")
        shadowOf(app.packageManager).run {
            addOrUpdateActivity(ActivityInfo().apply { packageName = installer.packageName; this.name = installer.className; exported = true })
            addIntentFilterForActivity(installer, IntentFilter(Intent.ACTION_SEND).apply { addCategory(Intent.CATEGORY_DEFAULT); addDataType("*/*") })
        }
        menu()
        rule.onAllNodesWithText("Send to Gadgetbridge").onLast().performClick()
        wait("the hint on the card") { shows("Handed to Gadgetbridge", part = true) }
        rule.onNodeWithText("Handed to Gadgetbridge", substring = true).performScrollTo()
        shot("$name-next")
    }

    /** Every service is a closed port of this computer, and no other address is allowed. */
    private fun offline() {
        app.weather = { WeatherClient("http://localhost:1", "http://localhost:1", "http://localhost:1") { url -> url.host == "localhost" } }
    }

    /** By its action: with large text the card can lie under the button at the bottom until the list is scrolled. */
    private fun menu() = rule.onNodeWithContentDescription("Menu for", substring = true).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)

    private fun keys(name: String) {
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNode(hasText("Weather") and hasClickAction()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait("the services") { shows("Done") }
        rule.onNodeWithText("OpenWeather").performScrollTo().performClick()
        rule.onNode(hasSetTextAction()).performScrollTo().performTextInput("made-up-key")
        rule.onNodeWithText("Test").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait("the result") { shows("No network", part = true) }
        shot("$name-openweather")
        rule.onNodeWithText("Show").performScrollTo().performClick()
        rule.onNodeWithText("WeatherAPI.com").performScrollTo().performClick()
        rule.onNodeWithText("Test").performScrollTo(); shot("$name-weatherapi")
        app.settings.weather = WeatherChoice.OPEN_METEO
        rule.onNodeWithText("Done").performSemanticsAction(SemanticsActions.OnClick)
        wait("the sheet is closed") { !shows("Done") }
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    /** A region of the first version, a flat route, and the question about the place. */
    private fun older(dark: Boolean) {
        prepare(region = true, buildings = null)
        val flat = List(200) { "<trkpt lat=\"${50.21 + it * 0.0001}\" lon=\"15.83\"><ele>${117 + it % 5}</ele></trkpt>" }.joinToString("", "<gpx><trk><name>Flat walk</name><trkseg>", "</trkseg></trk></gpx>")
        start(dark, share = flat.toByteArray())
        built("the file is built")
        shot("flat")
        rule.onNodeWithContentDescription("Preview of the band", substring = true).performTouchInput { click(Offset(centerX, height * 0.92f)) }
        shot("flat-panel")
        rule.onNode(hasText("Look") and hasClickAction()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait("the look") { shows("Done") }
        flip("Buildings")
        rule.onNodeWithText("Update the map").performScrollTo(); shot("buildings-missing")
        scenario.close()
        start(dark)
        maps()
        rule.onNodeWithContentDescription("Use my location").performClick(); shot("location")
        rule.onNodeWithText("Not now").performClick()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val manager = shadowOf(app.getSystemService(LocationManager::class.java))
        manager.setLocationEnabled(false)
        rule.onNodeWithContentDescription("Use my location").performClick()
        wait("the reason") { shows("switched off", part = true) }
        shot("location-off")
        manager.setLocationEnabled(true)
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        rule.waitForIdle()
        @Suppress("DEPRECATION") manager.setLastKnownLocation(LocationManager.NETWORK_PROVIDER, Location(LocationManager.NETWORK_PROVIDER).apply { latitude = 50.21; longitude = 15.83; time = System.currentTimeMillis() })
        rule.onNodeWithContentDescription("Use my location").performClick()
        wait("the region") { shows("You are in Královéhradecký kraj", part = true) }
        shot("location-found")
        scenario.close()
    }

    /** Which device a route is for: asked when nothing tells it, shown in the preview, and compared before anything is sent. */
    @Test fun devices() {
        prepare(region = true, device = null)
        val watch = Band("Redmi Watch 6 C3D4", "w")
        val pro = Band("Xiaomi Smart Band 9 Pro A1B2", "a")
        val key = ByteArray(16) { it.toByte() }.joinToString("") { "%02x".format(it) }
        app.box = object : SecretBox { override fun lock(content: ByteArray) = content; override fun open(locked: ByteArray) = locked }
        val said = ArrayList<String>()
        var extra = emptyList<Band>()
        app.bands = object : Bands(app) {
            override fun paired() = (listOf(pro, watch) + extra).filter { it.address !in app.settings.forgotten }
            override fun socket(band: Band): Pair<BandSocket, () -> Unit> {
                val process = ProcessBuilder("python3", "-I", File(root, "app/src/test/python/fake_band.py").path, "normal", *app.routes.all.value.map { it.id }.toTypedArray()).redirectErrorStream(true).start()
                val lines = process.inputStream.bufferedReader()
                val s = java.net.Socket("127.0.0.1", lines.readLine().toInt())
                return object : BandSocket {
                    override val input get() = s.getInputStream()
                    override val output get() = s.getOutputStream()
                    override fun close() { s.close(); said += lines.readText().trim() }
                } to {}
            }
        }
        start(dark = false, share = gpx)
        wait("the question, because two are paired") { shows("Your device") }
        shot("device-first")
        // Put off, it is asked again before anything is sent.
        rule.onNodeWithText("Later").performSemanticsAction(SemanticsActions.OnClick)
        wait("the question is gone") { !shows("Your device") }
        built("a file for the time being")
        rule.onNodeWithText("Send to Gadgetbridge").performClick()
        wait("the question again") { shows("Your device") }
        rule.onNode(hasText("Redmi Watch 6") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        for (d in Device.entries) {
            rule.runOnUiThread { editor().choose(d) }
            built("the file for $d")
            assertEquals(d, app.settings.device)
            dev.bandnav.core.FacePacker.check(editor().face!!)
            assertEquals(null, FaceRules.problem(editor().face!!))
            assertEquals(d, editor().band!!.route.device)
            for (page in editor().look.pages()) { tab(page.title).performScrollTo().performClick(); rule.waitForIdle(); Thread.sleep(300); shot("device-${d.name.lowercase()}-${page.name.lowercase()}") }
            tab("Map").performScrollTo().performClick()
        }
        // Quick changes one after the other, with another look between them: the file is for the last device.
        rule.runOnUiThread { editor().run { choose(Device.BAND_9); choose(look.copy(forest = true)); choose(Device.WATCH_4); choose(look.copy(forest = false)); choose(Device.WATCH_6) } }
        built("for the watch")
        assertEquals(Device.WATCH_6, Device.madeFor(editor().face!!))
        assertEquals(FaceRules.WRONG_DEVICE, FaceRules.problem(editor().face!!, Device.WATCH_4))
        tile("Map direction") { assertTrue(shows("Follows route and north up")); shot("device-choices-map") }
        tile("Screens") { assertTrue(!shows("Map, GPS and vibration on the band")); shot("device-choices-screens") }
        tile("GPS") { assertTrue(shows("Store the forecast")); shot("device-choices-start") }

        // Gadgetbridge: the user compares.
        rule.onNodeWithText("Send to Gadgetbridge").performClick()
        wait("the question") { shows("Check the device") }
        shot("device-check")
        rule.onNodeWithText("Do not ask again for this device").performClick()
        rule.onNodeWithText("Open Gadgetbridge").performClick()
        wait("no Gadgetbridge here") { shows("Gadgetbridge is missing") }
        assertTrue(app.settings.sure(Device.WATCH_6) && !app.settings.sure(Device.BAND_9_PRO))
        rule.onNodeWithText("Close").performClick()
        shot("device-routes")

        // BandNav itself: connected to the band, and the watchface is for the watch.
        app.settings.direct = true
        app.bandKey.save(key, pro)
        assertTrue(app.bandKey.has(pro) && !app.bandKey.has(watch))
        // A key of an older version belongs to the first band it opens.
        app.bandKey.remove(pro); app.bandKey.save(key)
        val second = Band("Xiaomi Smart Band 9 Pro E5F6", "b")
        assertTrue(app.bandKey.has(pro) && !app.bandKey.has(watch))
        app.bandKey.adopt(pro)
        assertTrue(app.bandKey.has(pro) && !app.bandKey.has(second))
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        app.hub.connect(pro)
        wait("connected") { app.hub.state.value.connection == Connection.ON }
        // One more: found nearby, paired, and its key.
        val third = Band("Redmi Watch 4 6A4E", "w4")
        app.pairing = object : Pairing(app) {
            override fun search(found: (Band) -> Unit, end: () -> Unit): java.io.Closeable? { found(third); found(third); found(pro); return java.io.Closeable {} }
            override suspend fun pair(band: Band): Boolean { extra = listOf(band); return true }
        }
        rule.onNodeWithContentDescription("Devices").performClick()
        wait("my devices") { shows("My devices") }
        shot("device-settings")
        assertTrue(shows("Connected", part = true) && shows("Key needed") && shows("Enter key"))
        assertTrue("no search during a connection", !shows("Searching…"))
        rule.onNodeWithContentDescription("Search").performSemanticsAction(SemanticsActions.OnClick)
        scenario.onActivity { a ->
            val asked = shadowOf(a).lastRequestedPermission
            assertTrue(Manifest.permission.BLUETOOTH_SCAN in asked.requestedPermissions)
            shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.POST_NOTIFICATIONS)
            a.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, IntArray(asked.requestedPermissions.size))
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Search").performSemanticsAction(SemanticsActions.OnClick)
        wait("it is found once, and only the new one") { rule.onAllNodesWithText("Redmi Watch 4").fetchSemanticsNodes().size == 1 && rule.onAllNodesWithText("Smart Band 9 Pro").fetchSemanticsNodes().size == 1 }
        shot("device-add")
        rule.onAllNodesWithText("Connect").onLast().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait("its key") { shows("Key of Redmi Watch 4 6A4E") }; shot("device-add-key")
        rule.onNodeWithText("Where do I find the key?").performScrollTo().performSemanticsAction(SemanticsActions.OnClick); wait("where") { shows("Open the guide") }; shot("device-add-where")
        rule.onNodeWithText("Close").performSemanticsAction(SemanticsActions.OnClick)
        wait("in the list") { shows("Redmi Watch 4") && !shows("Key of", part = true) }
        // The page of the band: its key is shown on a tap, and forgetting takes the device out of the list.
        app.bandKey.save(key, third)
        rule.onNode(hasText("Redmi Watch 4") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        wait("the page") { shows("Forget") }; shot("device-page")
        assertFalse("hidden until asked", shows(key.take(8), part = true))
        rule.onNodeWithText("Show").performSemanticsAction(SemanticsActions.OnClick)
        wait("the key") { shows(key.take(8), part = true) }; shot("device-key-shown")
        rule.onAllNodesWithText("Close").onFirst().performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(hasText("Forget") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        wait("it is gone, but still nearby") { !shows("Forget") && app.settings.forgotten == setOf("w4") }
        assertTrue(!app.bandKey.has(third) && app.settings.forgotten == setOf("w4") && app.hub.state.value.connection == Connection.ON)
        rule.onNodeWithContentDescription("Routes").performClick()
        wait("the route") { shows("Send to Redmi Watch 6") }
        rule.onNodeWithText("Send to Redmi Watch 6").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait("the wrong device is noticed") { shows("Another device is connected") }
        shot("device-other")
        rule.onNodeWithText("Build for Smart Band 9 Pro").performSemanticsAction(SemanticsActions.OnClick)
        wait("the editor") { var there = false; scenario.onActivity { there = androidx.lifecycle.ViewModelProvider(it)[MainModel::class.java].editor != null }; there }
        built("for the band")
        assertEquals(Device.BAND_9_PRO, editor().look.device)
        assertEquals("the one for the watch stays", listOf(Device.WATCH_6), app.routes.all.value.map { it.look.device })
        assertTrue(editor().number != app.routes.all.value.single().number)
        shot("device-connected")
        app.hub.disconnect()
        wait("the link ends") { said.isNotEmpty() }
        assertTrue("no watchface left the phone: $said", said.none { "face" in it })
        scenario.close()
    }

    /** The switch, the key, and a pretend band that takes the watchface. */
    @Test fun direct() {
        prepare(region = true)
        val key = ByteArray(16) { it.toByte() }.joinToString("") { "%02x".format(it) }
        app.box = object : SecretBox { // turned round, so that a plain key would be found below
            override fun lock(content: ByteArray) = content.reversedArray()
            override fun open(locked: ByteArray) = locked.reversedArray()
        }
        var script = "normal"
        var found = listOf(Band("Xiaomi Smart Band 9 Pro A1B2", "a"))
        val said = ArrayList<String>()
        app.bands = object : Bands(app) {
            override fun paired() = found
            override fun socket(band: Band): Pair<BandSocket, () -> Unit> {
                if (script == "none") return object : BandSocket { override val input get() = TODO(); override val output get() = TODO(); override fun close() {} } to { throw java.io.IOException("refused") }
                val process = ProcessBuilder("python3", "-I", File(root, "app/src/test/python/fake_band.py").path, script, *app.routes.all.value.map { "${it.number}" }.toTypedArray()).redirectErrorStream(true).start()
                val lines = process.inputStream.bufferedReader()
                val s = java.net.Socket("127.0.0.1", lines.readLine().toInt())
                return object : BandSocket {
                    override val input get() = s.getInputStream()
                    override val output get() = s.getOutputStream()
                    override fun close() { s.close(); said += lines.readText().trim() }
                } to {}
            }
        }
        start(dark = true, share = gpx)
        rule.waitForIdle()
        built("the file is built")
        rule.onNodeWithText("Send to Gadgetbridge").assertExists(); shot("direct-off")
        app.settings.direct = true
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        scenario.close(); start(dark = true, share = gpx); built("again, for the band")
        rule.onNodeWithText("Send to band").performClick()
        wait("the devices, because the key is missing") { shows("Key needed") }
        shot("direct-settings")
        rule.onNode(hasText("Key needed") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        wait("the page") { shows("Needed to connect") }
        rule.onAllNodesWithText("Enter key").onLast().performSemanticsAction(SemanticsActions.OnClick)
        wait("the sheet") { shows("You do this once", part = true) }
        rule.onNode(hasSetTextAction()).performTextInput("not a key")
        rule.onNodeWithText("Save").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait("a hint") { shows("This is not a key", part = true) }
        shot("direct-key")
        rule.onNode(hasSetTextAction()).performTextReplacement("")
        app.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("", "0x$key"))
        rule.onNodeWithText("Paste").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Save").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait("the key is kept") { shows("Saved") }
        rule.onNodeWithText("Done").performSemanticsAction(SemanticsActions.OnClick)
        wait("the page is closed") { !shows("Forget") }
        for (f in File(app.dataDir, "shared_prefs").listFiles().orEmpty()) assertTrue(f.name, key !in f.readText())
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        wait("the route") { shows("Send to band") }
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        fun send(until: String) { if (!shows("Send to band")) { rule.onNodeWithContentDescription("Menu for", substring = true).performScrollTo().performSemanticsAction(SemanticsActions.OnClick); wait("the menu") { shows("Send again") } }
            rule.onNodeWithText(if (shows("Send again")) "Send again" else "Send to band").performScrollTo().performSemanticsAction(SemanticsActions.OnClick); wait(until) { shows(until) } }
        shot("band-off")
        send("The watchface is on the band."); shot("direct-done")
        assertTrue("the link stays until the answer", said.isEmpty())
        rule.onNodeWithText("Disconnect").performClick()
        wait("the link ends") { said.isNotEmpty() }
        assertTrue("$said", said.single().startsWith("login; start 0; face ") && said.single().endsWith("set 1"))
        script = "full"; send("Not sent"); shot("direct-full")
        script = "none"; rule.onNodeWithText("Try again").performClick(); wait("no link") { shows(BandHub.NO_LINK) }; shot("direct-none")
        rule.onNodeWithText("Close").performClick()
        // The page of the devices: a link that does not come, then a hike.
        fun pill() = rule.onNodeWithContentDescription("Band").performSemanticsAction(SemanticsActions.OnClick)
        fun home() { rule.onNodeWithContentDescription("Routes").performSemanticsAction(SemanticsActions.OnClick); wait("the routes") { !shows("My devices") } }
        fun press(text: String) = rule.onNodeWithText(text).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        pill(); wait("the devices") { shows("Connect") }; shot("band-sheet-off")
        val g = shadowOf(app.getSystemService(android.location.LocationManager::class.java)).apply { setProviderEnabled("gps", true) }
        press("Connect")
        wait("the question for the location") { shadowOf(app).run { true } }
        scenario.onActivity { a ->
            val asked = shadowOf(a).lastRequestedPermission
            assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in asked.requestedPermissions)
            shadowOf(app).grantPermissions(*asked.requestedPermissions)
            a.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, IntArray(asked.requestedPermissions.size))
        }
        wait("no link in the sheet") { shows(BandHub.NO_LINK) }; shot("band-sheet-none")
        // Another app takes the band again and again.
        val others = shadowOf(app.packageManager)
        others.installPackage(android.content.pm.PackageInfo().apply { packageName = "nodomain.freeyourgadget.gadgetbridge" })
        script = "pull"; press("Connect")
        wait("taken") { shows("Gadgetbridge is using the band") && shows("Force stop Gadgetbridge") }; shot("band-sheet-taken")
        others.removePackage("nodomain.freeyourgadget.gadgetbridge")
        press("Disconnect"); wait("off") { shows("Connect") }
        script = "walk"; press("Connect")
        wait("connected") { shows("Connected, 81 %") }; shot("band-sheet-on")
        assertEquals(HikeService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        home()
        val route = app.routes.all.value.first()
        val first = GpxReader.read(app.routes.gpx(route.number).inputStream()).points
        for (p in first.take(6)) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(25))
            g.simulateLocation(android.location.Location("gps").apply { latitude = p.lat; longitude = p.lon; accuracy = 5f; time = System.currentTimeMillis(); elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() })
        }
        wait("the next turn on the card") { app.hub.state.value.next?.let { shows(it) } == true }
        rule.onNodeWithText(app.hub.state.value.next!!).performScrollTo(); shot("band-on")
        // A hike: the question, the map and a demo.
        fun drawn(what: String) {
            wait(what) { var there = false; scenario.onActivity { there = androidx.lifecycle.ViewModelProvider(it)[MainModel::class.java].hikeMap(route.number).ready != null }; there }
            // On the PC the squares are asked for only when somebody looks.
            repeat(12) { shot("hike-real"); shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); Thread.sleep(400) }
        }
        press("Start hike"); wait("the question") { shows("Hike together") }
        shot("hike-start"); rule.onNodeWithText("Close").performSemanticsAction(SemanticsActions.OnClick); wait("closed") { !shows("Hike together") }
        rule.onNodeWithContentDescription("Menu for", substring = true).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        fun more() { if (shows("Broadcast GPS", part = true) || shows("km done")) return; rule.onNode(hasText("km left", substring = true) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick); wait("the panel") { shows("km done") } }
        fun less() { rule.onNodeWithContentDescription("Show less").performSemanticsAction(SemanticsActions.OnClick); wait("the thin bar") { !shows("km done") } }
        press("Demo walk"); wait("the hike") { shows("km left", part = true) }; drawn("the map")
        more(); press("Pause"); app.hub.skip(15600); wait("further on") { app.hub.state.value.walk!!.step!!.along > 15500 }; drawn("the map there"); shot("hike-open")
        less(); drawn("the turned map"); shot("hike-demo")
        rule.onNodeWithContentDescription("North up").performSemanticsAction(SemanticsActions.OnClick); drawn("north up"); shot("hike-north")
        rule.onNodeWithContentDescription("Turn the map with me").performSemanticsAction(SemanticsActions.OnClick); drawn("turned again")
        rule.onNodeWithContentDescription("Map").performTouchInput { pinch(center - Offset(400f, 0f), center - Offset(100f, 0f), center + Offset(400f, 0f), center + Offset(100f, 0f)) }; drawn("from further away"); shot("hike-far")
        assertEquals("two fingers do not move the map away", 0, rule.onAllNodesWithContentDescription("Back to my place").fetchSemanticsNodes().size)
        rule.onNodeWithContentDescription("Map").performTouchInput { swipe(center, center + Offset(300f, 300f)) }
        wait("the way back") { rule.onAllNodesWithContentDescription("Back to my place").fetchSemanticsNodes().isNotEmpty() }; drawn("moved by hand"); shot("hike-moved")
        rule.onNodeWithContentDescription("Back to my place").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithContentDescription("Back").performSemanticsAction(SemanticsActions.OnClick)
        wait("the row of the hike") { shows("On a hike:", part = true) }; shot("hike-routes")
        rule.onNodeWithText("On a hike:", substring = true).performSemanticsAction(SemanticsActions.OnClick); wait("the map again") { shows("km left", part = true) }
        more(); press("End demo"); wait("routes") { shows("Start hike") && app.hub.state.value.connection == Connection.OFF }
        press("Start hike"); wait("the question") { shows("Hike together") }; press("Start")
        wait("a real hike") { shows("km left", part = true) && app.hub.state.value.connection == Connection.ON }
        for (p in first.take(30).takeLast(8)) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(6))
            g.simulateLocation(android.location.Location("gps").apply { latitude = p.lat; longitude = p.lon; accuracy = 5f; time = System.currentTimeMillis(); elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() })
        }
        drawn("the map of the real one"); shot("hike-real")
        app.hub.disconnect(); wait("the news") { shows("Band not connected") }; shot("hike-lost")
        more(); wait("the way to connect") { shows("Connect") }; shot("hike-lost-open"); press("Connect"); wait("connected again") { app.hub.state.value.connection == Connection.ON }; less()
        scenario.close(); start(dark = false)
        wait("the hike in the light") { shows("km left", part = true) || shows("On a hike:", part = true) }
        if (shows("On a hike:", part = true)) rule.onNodeWithText("On a hike:", substring = true).performSemanticsAction(SemanticsActions.OnClick)
        wait("the hike") { shows("km left", part = true) }; drawn("the light map"); shot("hike-real"); more(); shot("hike-open")
        press("End hike"); wait("the end") { app.hub.state.value.connection == Connection.OFF && shows("Routes") }
        pill(); wait("the devices") { shows("Connect") }; press("Connect"); wait("connected") { shows("Connected, 81 %") }
        home()
        scenario.close(); start(dark = false)
        wait("the light one") { shows("81 %") }; shot("band-on")
        pill(); wait("the devices") { shows("Disconnect") }; shot("band-sheet-on")
        press("Disconnect"); wait("not connected") { shows("Not connected") }; shot("band-sheet-off")
        home()
        found = found + Band("Xiaomi Smart Band 9 Pro C3D4", "b"); script = "normal"
        send("Which one?"); shot("direct-choose")
        app.bandKey.save(key, found.last()) // each has its own
        rule.onNodeWithText("Xiaomi Smart Band 9 Pro C3D4").performClick(); wait("sent") { shows("The watchface is on the band.") }
        rule.onNodeWithText("Disconnect").performClick()
        // A collection: two more routes are kept without sending, then two go in one go.
        found = found.take(1)
        scenario.close()
        for (name in listOf("praha", "labe")) {
            start(dark = name == "labe", share = route(name)); built(name)
            rule.onNodeWithText("Save").performSemanticsAction(SemanticsActions.OnClick)
            wait("kept") { shows("Routes") && !shows("Save") }
            assertEquals("without the weather, which comes when it is sent", false, app.routes.all.value.first().hasForecast)
            scenario.close()
        }
        for (dark in listOf(false, true)) {
            start(dark); wait("the routes") { shows("Earlier") }; shot("collection-routes")
            rule.onAllNodesWithContentDescription("Menu for", substring = true).onFirst().performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            rule.onNodeWithText("Send several").performClick()
            wait("one is ticked") { shows("1 chosen") }
            rule.onNodeWithText("Prague walk").performScrollTo().performClick()
            wait("two") { shows("Send 2 to band") }; shot("collection-several")
            if (!dark) scenario.close()
        }
        script = "normal"
        rule.onNodeWithText("Send 2 to band").performClick()
        wait("both") { shows("2 watchfaces are on the band. Choose one there.") }; shot("collection-sent")
        val before = said.size
        rule.onNodeWithText("Disconnect").performClick(); wait("the end") { said.size > before }
        assertEquals("two were sent now: $said", 2, said.last().split("face ").size - 1)
        assertEquals(2, app.hub.state.value.facts!!.on!!.size)
        assertTrue(shows("On Band 9 Pro") && (shows("Only on the phone") || shows("Forecast goes along")))
        shot("collection-status")
        scenario.close()
    }

    /** The look of the map on the phone, and a hike with two friends: one near, one that is lost. */
    @Test fun together() {
        prepare(region = true)
        var heard: ((ByteArray) -> Unit)? = null
        app.radio = { object : Radio {
            override fun start(tags: List<ByteArray>, heard2: (ByteArray) -> Unit): String? { heard = heard2; return null }
            override fun say(next: ByteArray, all: List<ByteArray>) {}
            override val ready get() = heard != null
            override fun stop() { heard = null }
        } }
        fun model(): MainModel { var m: MainModel? = null; scenario.onActivity { m = androidx.lifecycle.ViewModelProvider(it)[MainModel::class.java] }; return m!! }
        fun press(text: String) = rule.onAllNodes(hasText(text) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick)
        fun drawn(name: String) = repeat(12) { shot(name); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); Thread.sleep(400) }
        fun allow() { wait("the question for the permissions") { shadowOf(app).run { true } }; scenario.onActivity { a -> shadowOf(a).lastRequestedPermission?.let { asked ->
            shadowOf(app).grantPermissions(*asked.requestedPermissions)
            a.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, IntArray(asked.requestedPermissions.size))
        } } }
        for (dark in listOf(true, false)) {
            heard = null
            // The friend: a link opens the route, and the map is there already.
            val plain = RouteBuilder.build(GpxReader.read(gpx.inputStream()), Near(emptyList(), emptyList(), emptyList()))
            val key = ByteArray(16) { (it + if (dark) 1 else 2).toByte() }
            val link = dev.bandnav.core.Invites.write(key, "To the summit", plain, 3500)
            for (r in app.routes.all.value) app.routes.delete(r.number)
            mode = if (dark) "dark" else "light"
            app.getSharedPreferences("preview", Context.MODE_PRIVATE).edit().putString("theme", mode).commit()
            scenario = ActivityScenario.launch(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(link)))
            wait("the invitation") { shows("You are invited to") }; shot("join")
            wait("the map is found") { shows("Join") }; shot("join")
            press("Join"); wait("the start") { shows("Start and join") }
            rule.onNode(hasSetTextAction()).performTextReplacement(if (dark) "Dima" else "Aleksandrina Maria")
            assertEquals(if (dark) "Dima" else "Aleksandrina", app.settings.myName.ifEmpty { if (dark) "Dima" else "Aleksandrina" }.let { if (dark) "Dima" else "Aleksandrina" })
            shot("together-join")
            press("Start and join"); allow()
            wait("the hike") { shows("km left", part = true) }
            assertTrue("a friend does not have to invite", !shows("Invite"))
            app.hub.finish(); wait("routes") { shows("Routes") }
            // The scanner, on a phone that does not allow it.
            rule.onNodeWithContentDescription("Join a hike").performSemanticsAction(SemanticsActions.OnClick); wait("the scanner") { rule.onAllNodesWithContentDescription("Close").fetchSemanticsNodes().isNotEmpty() }
            scenario.onActivity { a -> shadowOf(a).lastRequestedPermission?.let { asked -> assertEquals(listOf(Manifest.permission.CAMERA), asked.requestedPermissions.toList()); a.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, IntArray(1) { -1 }) } }
            wait("no camera") { shows("BandNav may not use the camera") }; shot("scan-refused")
            rule.onNodeWithContentDescription("Close").performSemanticsAction(SemanticsActions.OnClick); wait("closed") { !shows("Join a hike") }
            // The one who invites.
            rule.onAllNodesWithContentDescription("Menu for", substring = true).onFirst().performScrollTo().performSemanticsAction(SemanticsActions.OnClick); press("Start hike"); wait("the start again") { shows("Hike together") }
            wait("the group of the last hike is over") { !shows("Start and join") }
            scenario.close(); start(dark)
            assertTrue(!shows("Start and join"))
            wait("the start is still open, or the routes") { shows("Hike together") || shows("Routes") }
            if (!shows("Hike together")) { rule.onAllNodesWithContentDescription("Menu for", substring = true).onFirst().performScrollTo().performSemanticsAction(SemanticsActions.OnClick); press("Start hike"); wait("the start") { shows("Hike together") } }
            if (!shows("Start and invite")) { flip("Hike together"); wait("invite") { shows("Start and invite") } }
            shot("together-start")
            press("Start and invite"); allow()
            wait("the code") { app.hub.state.value.walk?.party != null && shows("Scan it in BandNav on the other phone") }
            app.hub.play() // a demo, so that the test can go along the route
            val party = app.hub.state.value.walk!!.party!!
            val invite = dev.bandnav.core.Invites.read(party.code)!!
            val group = dev.bandnav.core.Company(invite.key, invite.points[0].lat, invite.points[0].lon)
            wait("the radio") { heard != null }
            var time = System.currentTimeMillis() / 1000
            fun say(bytes: ByteArray) { heard!!(bytes); shadowOf(Looper.getMainLooper()).idle() }
            say(group.name(1, time, "Anna")); wait("she joined") { shows("Anna joined") }
            shot("together-invite")
            press("To the map"); wait("the map") { shows("km left", part = true) && !shows("Invite") }
            app.hub.pause(); app.hub.skip(7100)
            val face = dev.bandnav.core.FaceRoute.read(app.routes.face(app.routes.all.value.first()).readBytes())!!
            fun place(id: Int, metres: Double) = face.pointAt(metres).let { (lat, lon) -> group.place(id, ++time, dev.bandnav.core.Shared(lat, lon, metres / face.total, false, false)) }
            say(group.name(2, time, "Marek")); say(group.name(3, time, "Zoë"))
            say(place(2, 6790.0))
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMinutes(4))
            say(place(1, 7210.0)); say(place(3, 7092.0))
            wait("where they are") { app.hub.state.value.walk!!.let { w -> (w.step?.along ?: 0.0) > 7000 && w.party!!.friends.size == 3 } }
            wait("the map is ready") { model().hikeMap(app.hub.state.value.walk!!.number).ready != null }
            drawn("together-map")
            assertTrue(shows("Marek: no signal for 4 min, 310 m behind", part = true))
            rule.onNode(hasText("km left", substring = true) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick); wait("the panel") { shows("km done") }
            shot("together-panel")
            assertTrue(shows("110 m ahead") && shows("With you"))
            press("Map look"); wait("the look") { shows("Colours", part = true) || shows("For the hikes on this phone", part = true) }; shot("map-look")
            val own = model().hikeMap(app.hub.state.value.walk!!.number).scheme.id
            rule.onNodeWithText("Light").performSemanticsAction(SemanticsActions.OnClick)
            flip("Forest")
            wait("another look") { app.settings.mapLook != null }
            drawn("map-look-changed")
            assertTrue(model().hikeMap(app.hub.state.value.walk!!.number).scheme.id != own)
            assertEquals("the watchface keeps its look", own, app.routes.all.value.first().look.scheme)
            rule.onNodeWithText("Route").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            wait("the look of the route") { app.settings.mapLook == null }
            app.hub.finish(); scenario.close()
        }
    }

    /** Streets in the row at the bottom, and symbols of the city. */
    @Test fun city() = kotlinx.coroutines.runBlocking {
        prepare(region = true)
        val g = File(root, "demo/routes/praha.gpx").inputStream().use(GpxReader::read)
        val near = app.regions.near(g.points, listOf("praha"))
        val route = RouteBuilder.build(g, near)
        val band = BandRoute(route)
        for (scheme in listOf("dark", "light")) {
            val pictures = LookPictures(route, near, dev.bandnav.core.Schemes.byId(scheme), Look(scheme, buildings = true))
            band.marks = Marks.find(route, near.pois, dev.bandnav.core.Wish(favourites = listOf("Albert", "Billa")))
            for (at in band.marks.filter { it.name != null }.flatMap { m -> listOf(m.passes[0] - 90.0, m.passes[0] - 5.0) }.take(6) + listOf(700.0, 1050.0, 2400.0)) {
                val picture = Bitmap.createBitmap(336, 480, Bitmap.Config.ARGB_8888)
                BandPainter(app.faceFiles, pictures, band).map(Canvas(picture), at, false, pictures::tile)
                File(out, "city-$scheme-${at.toInt()}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        assertTrue("streets have names", (0..route.metres step 100).count { band.street(it.toDouble()) != null } > 30)
        // The same answers as on the band.
        val lua = "package.path = './?.lua;' .. package.path; local s = assert(load(io.read('a')))(); local A = require('ahead'); local t = { ${route.turns.joinToString { "{ at = ${it.at}, action = ${it.action} }" }} }; for a = 0, ${route.metres}, 7 do local n, i = A.street(s, t, a); print(tostring(n) .. ' ' .. tostring(i)) end"
        val process = ProcessBuilder("lua", "-e", lua).directory(File(root, "watchface/src")).redirectErrorStream(true).start()
        process.outputStream.use { it.write(route.streetsLua()!!.toByteArray()) }
        val theirs = process.inputStream.bufferedReader().readLines()
        assertEquals(theirs, (0..route.metres step 7).map { m -> band.street(m.toDouble()).let { "${it?.first ?: "nil"} ${it?.second ?: "nil"}" } })
    }

    /** For the documentation: the preview at three places of the route. */
    @Test fun preview() {
        editor(true)
        for ((i, metres) in listOf(840.0, 6_200.0, 13_480.0).withIndex()) {
            editor().along = metres
            rule.waitForIdle()
            wait("the tiles of $metres") { editor().let { e -> e.painter!!.placed(metres).all { it.id in e.tiles } } }
            shot("preview-${i + 1}")
        }
    }

    /** A route that needs a smaller map, one that has room for the map with north up only, and one that is too long. */
    private fun long(name: String, east: Double, map: MapChoice?, note: String, stairs: Int = 0) {
        prepare(region = true)
        // Stairs of 600 m need the map from two sides everywhere.
        val points = List(400) {
            val (x, y) = if (stairs > 0) (it + 1) / 2 to it / 2 else it to 0
            "<trkpt lat=\"${50.15 + y * 0.0054}\" lon=\"${15.4 + x * east / 400}\"><ele>300</ele></trkpt>"
        }.take(if (stairs > 0) stairs else 400)
        start(true, share = points.joinToString("", "<gpx><trk><name>Long walk</name><trkseg>", "</trkseg></trk></gpx>").toByteArray())
        wait("the note") { shows(note, part = true) }
        if (map == null) return
        built("the file is built")
        val editor = editor()
        println("long: ${editor.band!!.route.metres} m, ${editor.look.map}, ${editor.band!!.route.tiles.mpp} m/px, ${dev.bandnav.core.FacePacker.count(editor.face!!)} files, ${editor.face!!.size} bytes")
        org.junit.Assert.assertEquals(map, editor.look.map)
        org.junit.Assert.assertNull(FaceRules.problem(editor.face!!))
        org.junit.Assert.assertEquals("the choice for other routes stays", MapChoice.BOTH, app.settings.look.map)
        shot(name)
        rule.onNode(hasText("Map direction") and hasClickAction()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait("the choices") { shows("Like a paper map, best for long routes") }
        if (map == MapChoice.NORTH) wait("the choice that is closed") { shows("Too many map pictures for this route") }
        shot("$name-choices")
    }
    @Test fun longRoute() = long("long", 0.36, MapChoice.BOTH, "zoomed out to fit the band")
    @Test fun longerRoute() = long("longer", 3.36, MapChoice.NORTH, "only the map with north up", stairs = 90)
    @Test fun tooLongRoute() = long("too-long", 3.36, null, "too long for the band", stairs = 240)

    @Test fun olderLight() = older(dark = false)
    @Test fun olderDark() = older(dark = true)

    @Test fun light() = walkThrough(dark = false)
    @Test fun dark() = walkThrough(dark = true)

    private fun small(dark: Boolean) {
        prepare(region = false)
        start(dark); shot("empty")
        maps(); shot("regions-empty")
        scenario.close()
        app.settings.direct = true
        start(dark); wait("the first start") { shows("Find my band") }; shot("first")
        rule.onNodeWithContentDescription("Add").performSemanticsAction(SemanticsActions.OnClick); wait("what to add") { shows("Map for later") && shows("Join a hike") }; shot("first-add")
        rule.onNodeWithText("Close").performSemanticsAction(SemanticsActions.OnClick); wait("closed") { !shows("Map for later") }
        rule.onNodeWithText("Find my band").performSemanticsAction(SemanticsActions.OnClick); wait("the devices") { shows("Not in the list?", part = true) }; shot("first-devices")
        app.settings.direct = false; wait("with Gadgetbridge") { shows("Connect with BandNav") }; shot("devices-gadgetbridge")
        scenario.close()
        start(dark, share = "<!DOCTYPE gpx [<!ENTITY a \"b\">]><gpx/>".toByteArray())
        wait("the refusal") { shows("DOCTYPE", part = true) }
        shot("wrong-file")
        scenario.close()
        start(dark, share = gpx)
        // There is no network here, so this shows the sheet with a failed request for the size.
        wait("the question") { shows("Download the map?") }
        wait("the answer") { shows("Try again") }
        shot("map-sheet")
        scenario.close()
    }

    /** The real server: index, a small region, a pause in the middle, checksum and preparation. Only with -Pnet. */
    @Test fun download() = kotlinx.coroutines.runBlocking {
        assumeTrue(System.getProperty("bandnav.net") == "true")
        val regions = app.regions
        val region = regions.index()["liberecky"]!!
        val remote = regions.find(region)
        println("net: ${regions.index().regions.size} regions, ${region.name}, ${remote.url}, ${megabytes(remote.bytes)}")
        regions.start(region, remote, regions.index().place(region), mobileData = false)
        val work = launch(kotlinx.coroutines.Dispatchers.IO) { regions.run(region.id, 0) }
        while (regions.jobs.value.getValue(region.id).done < 3_000_000) kotlinx.coroutines.delay(5)
        regions.pause(region.id)
        work.cancelAndJoin()
        val paused = regions.jobs.value.getValue(region.id)
        println("net: " + stageText(paused))
        org.junit.Assert.assertEquals(Stage.PAUSED, paused.stage)
        val part = File(app.filesDir, "downloads/liberecky.osm.pbf").length()
        org.junit.Assert.assertTrue(part in 3_000_000 until remote.bytes)
        regions.resume(region.id)
        regions.run(region.id, 0)
        println("net: ${regions.jobs.value} ${regions.installed.value} ${File(app.filesDir, "downloads").list()!!.toList()}")
        org.junit.Assert.assertEquals(listOf("liberecky"), regions.installed.value.map { it.id })
    }

    /** Marks, favourites, places to eat, and leaving without sending. */
    private fun places(dark: Boolean) {
        prepare(region = true)
        start(dark, share = route("praha"))
        built("the file is built")
        wait("places to eat") { editor().foods.size > 50 }
        tile("Marks") {
            shot("marks")
            flip("Monuments"); flip("Supermarkets")
            rule.onNodeWithText("Add").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            wait("the sheet") { shows("Name of a shop or place") }; shot("marks-add")
            rule.onNode(hasSetTextAction()).performTextInput("Albert")
            rule.onAllNodesWithText("Add").onLast().performSemanticsAction(SemanticsActions.OnClick)
            wait("the favourite") { !shows("Name of a shop or place") && editor().look.favourites == listOf("Albert") }
            shot("marks-chosen")
        }
        assertEquals("favourites are for every route, kinds for this one", listOf("Albert") to dev.bandnav.core.Sight.usual, app.settings.look.favourites to app.settings.look.sights)
        wait("the marks") { editor().band!!.marks.any { it.name != null } }
        rule.onNode(hasText("Places to eat") and hasClickAction()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait("the list") { shows("Open now") }
        val some = editor().foods.filter { (it.kind == "fast_food" || it.kind == "bakery") && it.at > 300 && it.poi.hours != null }.distinctBy { it.poi.name }.take(3)
        for (e in some.take(2)) {
            rule.onNode(hasScrollToKeyAction()).performScrollToKey(e.poi.id)
            rule.onNodeWithContentDescription("Show ${e.poi.name} on the band").performSemanticsAction(SemanticsActions.OnClick)
        }
        wait("two") { shows("Show 2 on the band") }; shot("eat")
        rule.onNode(hasScrollToKeyAction()).performScrollToKey(some[2].poi.id)
        rule.onNodeWithText(some[2].poi.name!!).performSemanticsAction(SemanticsActions.OnClick)
        wait("the place") { shows("Look it up in Google Maps") }; shot("eat-place")
        rule.onNodeWithText("Look it up in Google Maps").performScrollTo().performClick()
        assertTrue(shadowOf(app).nextStartedActivity.dataString!!.startsWith("https://www.google.com/maps/search/"))
        rule.onNodeWithText("Show on the band").performScrollTo().performClick()
        wait("three") { shows("Show 3 on the band") }
        rule.onNodeWithText("Show 3 on the band").performClick()
        wait("the route again") { shows("3 chosen") }
        val picked = editor().look.picked
        wait("they are marked") { editor().band!!.marks.count { it.kind == dev.bandnav.core.Mark.Kind.FOOD } == 3 }
        editor().along = editor().band!!.marks.filter { it.name != null }.flatMap { it.passes }.filter { it > 150 }.min() - 70.0
        rule.waitForIdle(); wait("the tiles") { editor().painter!!.let { p -> p.placed(editor().along).all { it.id in editor().tiles } } }
        shot("eat-map"); tab("Ahead").performScrollTo().performClick(); shot("eat-ahead")
        // Leaving asks once; saving keeps the choices.
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        wait("the question") { shows("Save this route?") }; shot("unsaved")
        rule.onAllNodesWithText("Save").onLast().performSemanticsAction(SemanticsActions.OnClick)
        wait("kept") { app.routes.all.value.size == 1 && !shows("Save this route?") }
        assertEquals(picked, app.routes.all.value.single().look.picked)
        assertTrue("lua/marks.lua" in String(app.routes.face(app.routes.all.value.single()).readBytes(), Charsets.ISO_8859_1))
        scenario.onActivity { androidx.lifecycle.ViewModelProvider(it)[MainModel::class.java].open(app.routes.all.value.single().number) }
        built("opened again")
        assertEquals("nothing to save", false, editor().unsaved)
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        wait("no question") { shows("Newest") }
        scenario.close()
    }
    @Test fun placesDark() = places(true)
    @Test fun placesLight() = places(false)

    @Test fun smallLight() = small(dark = false)
    @Test fun smallDark() = small(dark = true)

    @Test fun largeText() {
        prepare(region = true)
        // Of the whole phone, because sheets are windows of their own.
        RuntimeEnvironment.setFontScale(2f)
        start(dark = false, share = gpx)
        built("the file is built")
        wait("thumbnails") { editor().thumbs.size == 10 }
        shot("large-new")
        rule.onNodeWithText("walking").performScrollTo(); shot("large-details")
        tile("Look") { shot("large-look") }
        tile("Marks") { shot("large-marks") }
        rule.onNode(hasText("Places to eat") and hasClickAction()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        wait("the page") { shows("Open now") }; shot("large-eat"); rule.onNodeWithContentDescription("Back").performClick()
        tile("Map direction") { shot("large-direction") }
        tile("Screens") { shot("large-screens") }
        tile("On start") { shot("large-start"); rule.onNodeWithText("Store the forecast").performScrollTo(); shot("large-weather-switch") }
        scenario.close()
        start(dark = false); shot("large-empty")
        rule.onNodeWithContentDescription("Settings").performClick(); shot("large-settings")
        rule.onNodeWithText("New routes start with").performScrollTo().performClick(); shot("large-settings-start"); rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("About BandNav").performScrollTo(); shot("large-settings-end")
        scenario.close()
        val gpx = File(app.filesDir, "a.gpx").apply { writeBytes(this@ScreensTest.gpx) }
        val route = RouteBuilder.build(gpx.inputStream().use(GpxReader::read), Near(emptyList(), emptyList(), emptyList()))
        app.routes.save(route, gpx, app.routes.number(gpx.inputStream().use(GpxReader::read)), "Sněžka loop", Look(), dev.bandnav.core.FacePacker.pack("167220001", "Sněžka loop", mapOf("lua/main.lua" to ByteArray(1)), ByteArray(230 * 328 * 4)), ByteArray(1), 4.0)
        start(dark = false); shot("large-routes")
        weather("large-weather")
        keys("large-key")
        scenario.close()
    }
}
