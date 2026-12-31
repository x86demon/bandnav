package dev.bandnav.phone

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import dev.bandnav.core.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The band pictures of the README, drawn by the preview of the app: ./gradlew :app:testDebugUnitTest --tests '*GalleryTest' -Pshots */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31])
class GalleryTest {
    private val root = File(System.getProperty("bandnav.root")!!)
    private val out = File(root, "build/gallery").apply { mkdirs() }
    private val app get() = ApplicationProvider.getApplicationContext<BandNavApp>()

    private fun band(region: String, name: String, places: List<Double>, picked: Set<String> = emptySet(), buildings: Boolean = false) {
        assumeTrue(System.getProperty("bandnav.shots") == "true")
        val file = File(root, "build/shots-$region")
        if (!file.exists()) RegionShrinker().shrink(File(root, "demo/data/$region.osm.pbf"), file, {}, { false })
        val gpx = File(root, "demo/routes/$name.gpx").inputStream().use(GpxReader::read)
        val near = RegionFile(file).use { it.near(Box.around(gpx.points)) }
        val route = RouteBuilder.build(gpx, near)
        val eat = Places.toEat(route, near.pois).filter { it.poi.name in picked }.map { it.poi.id }.toSet()
        for (id in listOf("dark", "light")) {
            val scheme = Schemes.byId(id)
            val look = Look(buildings = buildings, picked = eat).with(scheme)
            val band = BandRoute(route).apply { marks = Marks.find(route, near.pois, look.wish) }
            val pictures = LookPictures(route, near, scheme, look)
            val painter = BandPainter(app.faceFiles, pictures, band)
            fun save(page: Page, along: Double, title: String) {
                val b = Bitmap.createBitmap(672, 960, Bitmap.Config.ARGB_8888)
                painter.draw(Canvas(b).apply { scale(2f, 2f) }, page, along, look, tile = pictures::tile)
                File(out, "$name-$title-$id.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            for (at in places) save(Page.MAP, at, "map-${at.toInt()}")
            for (page in look.pages() - Page.MAP) save(page, places[0], page.name.lowercase())
        }
    }

    /** The preview of every device, to compare with what the scripts draw. */
    @Test fun devices() {
        assumeTrue(System.getProperty("bandnav.shots") == "true")
        val file = File(root, "build/shots-kralovehradecky")
        if (!file.exists()) RegionShrinker().shrink(File(root, "demo/data/kralovehradecky.osm.pbf"), file, {}, { false })
        val gpx = File(root, "demo/routes/snezka.gpx").inputStream().use(GpxReader::read)
        val near = RegionFile(file).use { it.near(Box.around(gpx.points)) }
        for (device in dev.bandnav.core.Device.entries) {
            val route = RouteBuilder.build(gpx, near, device)
            for (id in listOf("dark", "light")) {
            val look = Look(device = device).with(Schemes.byId(id))
            val pictures = LookPictures(route, near, Schemes.byId(id), look)
            val painter = BandPainter.of(app.faceFiles, pictures, BandRoute(route).apply { marks = Marks.find(route, near.pois, look.wish) })
            for (page in look.pages()) for (panel in listOf(false, true)) if (page == Page.MAP || !panel) {
                val b = Bitmap.createBitmap(device.w * 2, device.h * 2, Bitmap.Config.ARGB_8888)
                painter.draw(Canvas(b).apply { scale(2f, 2f) }, page, if (page == Page.MAP && !panel) 6900.0 else 1400.0, look, panel, pictures::tile)
                File(out, "device-${device.name.lowercase()}-${page.name.lowercase()}${if (panel) "-panel" else ""}-$id.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            }
        }
    }

    @Test fun snezka() = band("kralovehradecky", "snezka", listOf(6250.0, 1400.0, 4400.0, 7150.0, 8350.0, 11150.0, 13600.0, 15050.0))
    @Test fun labe() = band("kralovehradecky", "labe", listOf(5000.0, 1500.0, 8000.0, 10000.0, 14000.0))
    @Test fun praha() = band("praha", "praha", listOf(1060.0, 420.0, 540.0, 1000.0, 1250.0, 2000.0, 3000.0, 4500.0), setOf("Bakeshop", "Good Food", "Krusta Artisan Bakery", "Gold Crown Bageterie"), buildings = true)
}
