package dev.bandnav.phone

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Line icons on a 24 x 24 grid, all with the same round stroke. */
object Icons {
    val back = icon("M19 12H5M11 6l-6 6 6 6")
    val more = icon("M12 5h.01M12 12h.01M12 19h.01", 3f)
    val info = icon("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 11v5M12 7.8h.01")
    val map = icon("M9 4L3 6.5V20l6-2.5 6 2.5 6-2.5V4l-6 2.5zM9 4v13.5M15 6.5V20")
    val download = icon("M12 4v11M7 10.5l5 5 5-5M5 20h14")
    val pause = icon("M9 5.5v13M15 5.5v13", 2.6f)
    val play = icon("M8 5l11 7-11 7z")
    val lock = icon("M12 15a3.500 3.500 0 1 0-7 0a3.500 3.500 0 1 0 7 0M11 12.500L19.500 4M16.500 7l2.500 2.500")
    val trash = icon("M4 7h16M9 7V4h6v3M6.5 7l1 13h9l1-13")
    val refresh = icon("M20 11a8 8 0 0 0-14.5-3.5L4 9M4 4v5h5M4 13a8 8 0 0 0 14.5 3.5L20 15M20 20v-5h-5")
    val search = icon("M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0-13M15.5 15.5L20 20")
    val band = icon("M8.5 6.5h7a1.5 1.5 0 0 1 1.5 1.5v8a1.5 1.5 0 0 1-1.5 1.5h-7A1.5 1.5 0 0 1 7 16V8a1.5 1.5 0 0 1 1.5-1.5zM9 6.5L9.6 3h4.8l.6 3.5M9 17.5l.6 3.5h4.8l.6-3.5")
    val bandOff = icon("M8.500 6.500h7a1.500 1.500 0 0 1 1.500 1.500v8a1.500 1.500 0 0 1-1.500 1.500h-7A1.500 1.500 0 0 1 7 16V8a1.500 1.500 0 0 1 1.500-1.500zM9 6.500L9.600 3h4.800l.6 3.500M9 17.500l.6 3.500h4.800l.6-3.500M3.500 20.500l17-17")
    val save = icon("M13.5 3H6.5A1.5 1.5 0 0 0 5 4.500v15A1.5 1.5 0 0 0 6.500 21h11a1.500 1.500 0 0 0 1.500-1.500V8.500zM13.500 3v5.500H19M12 11.500v5.500M9.500 14.700l2.500 2.500 2.500-2.500")
    val pencil = icon("M4 20l1-4.500L16 4.500l3.500 3.500L8.500 19zM13.500 7l3.500 3.500")
    val check = icon("M5 12.500l4.500 4.500L19 7.500", 2.600f)
    val warning = icon("M12 4l9 16H3zM12 10v4.500M12 17.300h.01")
    val folder = icon("M3 18.500v-12.500h6.500l2 2.500H21v10zM3 18.500h18")
    val flag = icon("M6 21V4M6 4.500h11.500l-2.500 4l2.500 4H6")
    val food = icon("M7 3v18M4 3v4.500a3 3 0 0 0 6 0V3M16.500 21v-7h-2.500V7c0-2 1-3.500 2.500-4z")
    val share = icon("M12 15V4M8 7.500l4-4 4 4M6 11.500v8h12v-8")
    val people = icon("M9 5a3 3 0 1 0 0 6a3 3 0 1 0 0-6M3 19.500c0-3.500 2.500-5.500 6-5.500s6 2 6 5.500M16 5.300a3 3 0 0 1 0 5.400M17.500 14.300c2.200.7 3.500 2.500 3.500 5.200")
    val hills = icon("M2.500 19L9 6.500l4.500 8.500 2.500-4L21.500 19z")
    val scan = icon("M4 8.500V5.500A1.500 1.500 0 0 1 5.500 4h3M15.500 4h3A1.500 1.500 0 0 1 20 5.500v3M20 15.500v3a1.500 1.500 0 0 1-1.500 1.500h-3M8.500 20h-3A1.500 1.500 0 0 1 4 18.500v-3M8.500 8.500h2.500v2.500H8.500zM15.300 8.700h.01M8.700 15.300h.01M13.500 13.500h2v2")
    val chevron = icon("M9 5.500l6.500 6.500L9 18.500")
    val phone = icon("M8 3h8a1.500 1.500 0 0 1 1.500 1.500v15A1.500 1.500 0 0 1 16 21H8a1.500 1.500 0 0 1-1.500-1.500v-15A1.500 1.500 0 0 1 8 3zM11 18h2")
    val close = icon("M6 6l12 12M18 6L6 18")
    val settings = icon("M4 7h7M17 7h3M4 17h3M13 17h7M14 4.500a2.500 2.500 0 1 0 0 5a2.500 2.500 0 1 0 0-5M10 14.500a2.500 2.500 0 1 0 0 5a2.500 2.500 0 1 0 0-5")
    val compass = icon("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M15.500 8.500l-2 5l-5 2l2-5z", 2f)
    val target = icon("M12 5.500a6.500 6.500 0 1 0 0 13a6.500 6.500 0 1 0 0-13M12 2.500v3M12 18.500v3M2.500 12h3M18.500 12h3M12 12h.01", 2.200f)
    val minus = icon("M6 12h12", 2.600f)
    val plus = icon("M6 12h12M12 6v12", 2.600f)

    val sun = icon("M12 7.500a4.500 4.500 0 1 0 0 9a4.500 4.500 0 1 0 0-9M12 2.500v1.500M12 20v1.500M2.500 12h1.500M20 12h1.500M5.300 5.300l1 1M17.700 17.700l1 1M5.300 18.700l1-1M17.700 6.300l1-1")
    val moon = icon("M19.500 14.500a8 8 0 1 1-10-10a6.500 6.500 0 0 0 10 10")
    val sunCloud = icon("M7.500 19.500h9a3.500 3.500 0 0 0 .3-7a5 5 0 0 0-9.600 1.200a3 3 0 0 0 .3 5.800M4.300 11.500a4 4 0 0 1 6-4.600M7.500 2.500v1M2 8l.9.300M12.700 4.300l-.7.700")
    val cloud = icon("M7 18.500h10a4 4 0 0 0 .4-8a5.800 5.800 0 0 0-11.200 1.300a3.400 3.400 0 0 0 .8 6.700")
    val rain = icon("M7 14.500h10a3.700 3.700 0 0 0 .4-7.400a5.600 5.600 0 0 0-10.900 1.300a3.100 3.100 0 0 0 .5 6.100M8.500 18l-1 2.500M12.500 18l-1 2.500M16.500 18l-1 2.500")
    val snow = icon("M7 14.500h10a3.700 3.700 0 0 0 .4-7.400a5.600 5.600 0 0 0-10.900 1.300a3.100 3.100 0 0 0 .5 6.100M8 18.500h.01M12 18.500h.01M16 18.500h.01M10 21.300h.01M14 21.300h.01", 2.200f)
    val storm = icon("M7 14.500h10a3.700 3.700 0 0 0 .4-7.400a5.600 5.600 0 0 0-10.900 1.300a3.100 3.100 0 0 0 .5 6.100M12.800 16l-2.300 3h3l-2.300 3")
    val fog = icon("M4 8h12M8 12h12M4 16h10M17.500 16h2.500M19 8h1M4 12h1")

    fun sky(code: Int, night: Boolean): ImageVector = when (code) {
        in 200..299 -> storm
        511 -> snow
        in 300..599 -> rain
        in 600..699 -> snow
        in 700..799 -> fog
        800, 801 -> if (night) moon else sun
        802, 803 -> if (night) cloud else sunCloud
        else -> cloud
    }

    private fun icon(path: String, width: Float = 2f): ImageVector = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        .build()
}
