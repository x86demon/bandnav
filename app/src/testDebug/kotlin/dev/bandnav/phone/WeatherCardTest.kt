package dev.bandnav.phone

import android.content.Context
import android.content.pm.PackageInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import java.net.ServerSocket
import java.time.LocalDate
import java.time.ZoneId
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.concurrent.thread

/** What the weather card holds, without drawing it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class WeatherCardTest {
    private val app get() = ApplicationProvider.getApplicationContext<BandNavApp>().also { it.air = null } // no real service in a test
    private val socket = ServerSocket(0)
    private var status = "200 OK"
    private var asked = 0

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) runCatching {
                socket.accept().use { s ->
                    s.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.count() }
                    asked++
                    val hour = System.currentTimeMillis() / 3_600_000 * 3600
                    val body = """{"utc_offset_seconds":0,"current":{"time":$hour,"temperature_2m":-1.4,"weather_code":73},"hourly":{"time":[${hour + 3600}],"temperature_2m":[-2],"weather_code":[3]},
                        "daily":{"time":[${hour / 86400 * 86400}],"temperature_2m_min":[-7],"temperature_2m_max":[-0.6]}}"""
                    s.getOutputStream().run { write("HTTP/1.1 $status\r\nConnection: close\r\n\r\n$body".toByteArray()); flush() }
                }
            }
        }
    }

    @After fun close() = socket.close()

    private fun model(): WeatherModel {
        app.weather = { WeatherClient("http://localhost:${socket.localPort}", "http://localhost:${socket.localPort}", "http://localhost:${socket.localPort}") { url -> url.host == "localhost" } }
        app.settings.weather = WeatherChoice.OPEN_METEO
        app.settings.direct = false
        return WeatherModel(app)
    }

    private fun WeatherModel.settle() {
        val end = System.currentTimeMillis() + 10_000
        while (busy) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
            assertTrue("no answer", System.currentTimeMillis() < end)
        }
    }

    private val warsaw = Spot("Warszawa", 52.23, 21.01)

    @Test fun sendsAndRemembers() {
        val card = model()
        assertNull(card.report)
        card.update(warsaw)
        card.settle()
        assertNull("no Gadgetbridge", card.report!!.sent)
        assertEquals("Warszawa" to 73, card.report!!.place to 73)
        assertEquals(601, card.report!!.code)
        assertEquals("Open-Meteo", card.report!!.source)
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "nodomain.freeyourgadget.gadgetbridge" })
        card.update(warsaw)
        card.settle()
        assertNotNull(card.report!!.sent)
        val message = shadowOf(app).broadcastIntents.last { it.action == Sender.WEATHER }.getStringExtra("WeatherJson")!!
        assertEquals("Warszawa", json.parseToJsonElement(message).jsonObject["location"]!!.jsonPrimitive.content)
        // As after a restart of the app.
        val again = WeatherModel(app)
        assertEquals(card.report, again.report)
        assertEquals(warsaw, again.spot)
    }

    @Test fun aRouteDoesNotReplaceTheOwnPlace() {
        val card = model()
        card.update(warsaw)
        card.settle()
        val gpx = File(app.cacheDir, "in.gpx").apply {
            writeText("""<gpx version="1.1"><trk><trkseg><trkpt lat="50.09" lon="14.42"/><trkpt lat="50.10" lon="14.42"/></trkseg></trk></gpx>""")
        }
        val face = dev.bandnav.core.FacePacker.pack("167220001", "x", mapOf("lua/main.lua" to ByteArray(3)), ByteArray(230 * 328 * 4))
        val route = app.routes.save(Hike.route, gpx, 167220001, "Vltava", Look(), face, ByteArray(1), 4.0)
        card.update(route)
        card.settle()
        assertNull(card.problem)
        assertEquals("Vltava", card.report!!.place)
        assertEquals("Update weather goes back to the own place", warsaw, card.spot)
        assertEquals(warsaw, WeatherModel(app).spot)
    }

    @Test fun twoTapsMakeOneRequest() {
        val card = model()
        card.update(warsaw)
        card.update(warsaw)
        card.settle()
        assertEquals(1, asked)
    }

    @Test fun aFailureKeepsTheLastWeather() {
        val card = model()
        card.update(warsaw)
        card.settle()
        val last = card.report
        status = "500 Error"
        card.update(Spot("Praha", 50.09, 14.42))
        card.settle()
        assertEquals(last, card.report)
        assertEquals("The weather service gave no weather. Try again later.", card.problem)
        socket.close()
        card.update(warsaw)
        card.settle()
        assertEquals("No weather now. Check the network and try again.", card.problem)
    }

    @Test fun aChosenServiceWithAKeyIsNotReplaced() {
        val card = model()
        app.settings.weather = WeatherChoice.OPENWEATHER
        card.update(warsaw)
        card.settle()
        assertEquals("Add your OpenWeather key in Settings.", card.problem)
        app.keys[Provider.OPENWEATHER] = " made-up \n key "
        assertEquals("made-upkey", app.keys[Provider.OPENWEATHER])
        status = "401 Unauthorized"
        card.update(warsaw)
        card.settle()
        assertEquals("OpenWeather refused your key. Check it in Settings.", card.problem)
        assertEquals(1, asked)
        assertNull(card.report)
        // The key is in its own file only.
        for (name in listOf("weather", "settings")) assertFalse(app.getSharedPreferences(name, Context.MODE_PRIVATE).all.toString().contains("made-up"))
    }

    @Test fun nothingLeavesInABackup() {
        val file = File(System.getProperty("bandnav.root")!!, "app/src/main/res/xml/no_backup.xml")
        val rules = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        for (way in listOf("cloud-backup", "device-transfer")) {
            val excluded = (rules.getElementsByTagName(way).item(0) as Element).getElementsByTagName("exclude")
            assertTrue((0 until excluded.length).map { (excluded.item(it) as Element).getAttribute("domain") }.containsAll(listOf("root", "file", "sharedpref", "database", "external")))
        }
    }

    @Test fun saysWhenItWasSent() {
        val millis = LocalDate.of(2026, 12, 22).atTime(8, 40).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals("at 08:40", at(millis, LocalDate.of(2026, 12, 22)))
        assertEquals("on 22 Dec at 08:40", at(millis, LocalDate.of(2026, 12, 23)))
    }
}
