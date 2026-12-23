package dev.bandnav.core

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import javax.xml.parsers.SAXParserFactory

public data class GpxPoint(val lat: Double, val lon: Double, val ele: Double?)

public data class Gpx(val name: String?, val points: List<GpxPoint>)

/** The message is a sentence for the user. */
public class GpxException(message: String, cause: Throwable? = null) : Exception(message, cause)

public object GpxReader {
    private const val MAX_BYTES = 50_000_000L
    private const val MAX_POINTS = 200_000
    private const val MAX_TEXT = 1_000

    /** Reads track and route points in the order of the file; several segments become one route. */
    public fun read(input: InputStream): Gpx {
        val handler = Handler()
        try {
            val reader = SAXParserFactory.newInstance().newSAXParser().xmlReader
            // The one way to notice a DOCTYPE that works both on Android and on the JVM.
            reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
            reader.contentHandler = handler
            reader.errorHandler = handler
            reader.entityResolver = handler
            reader.parse(InputSource(Limited(input)))
        } catch (e: Refused) {
            throw e.reason
        } catch (e: SAXException) {
            throw GpxException(if (handler.isGpx) DAMAGED else NOT_GPX, e)
        } catch (e: TooLarge) {
            throw GpxException("This GPX file is too large.", e)
        } catch (e: IOException) {
            throw GpxException("The file could not be read.", e)
        }
        val points = handler.points
        if (points.isEmpty()) throw GpxException("This GPX file has no route in it.")
        if (points.all { it.lat == points[0].lat && it.lon == points[0].lon })
            throw GpxException("This GPX file has only one point. A route needs at least two.")
        return Gpx(listOf("trk", "rte", "metadata").firstNotNullOfOrNull { handler.names[it] }, points)
    }

    private const val NOT_GPX = "This is not a GPX file."
    private const val DAMAGED = "This GPX file is damaged or not complete."

    private class Refused(val reason: GpxException) : SAXException(reason)

    private class TooLarge : IOException()

    private class Limited(input: InputStream) : FilterInputStream(input) {
        private var left = MAX_BYTES
        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count(it) }
        private fun count(n: Int) { left -= n; if (left < 0) throw TooLarge() }
    }

    private class Handler : DefaultHandler2() {
        val points = ArrayList<GpxPoint>()
        val names = HashMap<String, String>()
        var isGpx = false
        private val path = ArrayList<String>()
        private val text = StringBuilder()
        private var lat = 0.0
        private var lon = 0.0
        private var ele: Double? = null

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            val tag = (if (localName.isNullOrEmpty()) qName.orEmpty() else localName).substringAfterLast(':')
            if (path.isEmpty()) {
                if (tag != "gpx") refuse(NOT_GPX)
                isGpx = true
            }
            if (path.size > 100) refuse(DAMAGED)
            path += tag
            text.setLength(0)
            if (tag == "trkpt" || tag == "rtept") {
                if (points.size >= MAX_POINTS) refuse("This GPX file has too many points.")
                lat = coordinate(attributes.getValue("lat"), 90.0)
                lon = coordinate(attributes.getValue("lon"), 180.0)
                ele = null
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.append(ch, start, minOf(length, MAX_TEXT - text.length))
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val tag = path.removeAt(path.lastIndex)
            val parent = path.lastOrNull()
            when {
                tag == "trkpt" || tag == "rtept" -> points += GpxPoint(lat, lon, ele)
                tag == "ele" && (parent == "trkpt" || parent == "rtept") -> ele = number(text.toString())
                tag == "name" && parent != null -> text.trim().toString().ifEmpty { null }?.let { names.putIfAbsent(parent, it) }
            }
            text.setLength(0)
        }

        override fun startDTD(name: String?, publicId: String?, systemId: String?): Unit =
            refuse("This file has a DOCTYPE. BandNav does not open such files.")

        override fun resolveEntity(name: String?, publicId: String?, baseURI: String?, systemId: String?): InputSource =
            refuse("This file points to other files. BandNav does not open such files.")

        private fun refuse(message: String): Nothing = throw Refused(GpxException(message))

        // toDouble also takes "1.5f" and "NaN", which are not GPX.
        private fun number(s: String?) =
            s?.trim()?.takeIf { it.isNotEmpty() && (it.last().isDigit() || it.last() == '.') }?.toDoubleOrNull()?.takeIf { it.isFinite() }

        private fun coordinate(s: String?, limit: Double) =
            number(s)?.takeIf { it in -limit..limit } ?: refuse("This GPX file has a point without a valid position.")
    }
}
