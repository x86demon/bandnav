package dev.bandnav.phone

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import androidx.test.core.app.ApplicationProvider
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The launcher icon as a launcher cuts it: the middle 72 of the 108 units. Only with -Pshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31])
class IconTest {
    @Test fun draw() {
        assumeTrue(System.getProperty("bandnav.shots") == "true")
        val app = ApplicationProvider.getApplicationContext<BandNavApp>()
        fun icon(size: Int, round: Float, mono: Boolean): Bitmap {
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.clipPath(Path().apply { addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * round, size * round, Path.Direction.CW) })
            val whole = size * 108 / 72
            val edge = (size - whole) / 2
            if (mono) canvas.drawColor(Color.rgb(0x2E, 0x31, 0x2F))
            for (id in if (mono) listOf(R.drawable.icon_mono) else listOf(R.drawable.icon_ground, R.drawable.icon_sign)) {
                val d = app.getDrawable(id)!!.mutate()
                if (mono) d.setColorFilter(Color.rgb(0xC8, 0xE6, 0xD2), PorterDuff.Mode.SRC_IN)
                d.setBounds(edge, edge, edge + whole, edge + whole)
                d.draw(canvas)
            }
            return out
        }
        val sheet = Bitmap.createBitmap(900, 420, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.WHITE)
        val paint = Paint()
        for ((column, shape) in listOf(0.5f to false, 0.25f to false, 0.5f to true).withIndex()) {
            val (round, mono) = shape
            canvas.drawBitmap(icon(264, round, mono), 24f + column * 294, 24f, paint)
            canvas.drawBitmap(icon(48, round, mono), 132f + column * 294, 330f, paint)
        }
        val file = File(System.getProperty("bandnav.root")!!, "build/shots/icon.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
