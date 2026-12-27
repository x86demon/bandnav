package dev.bandnav.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.CRC32
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** What a friend needs for a hike together: the secret of the group and the route. */
public class Invite(public val key: ByteArray, public val name: String, public val points: List<GpxPoint>) {
    public fun gpx(): String = buildString {
        fun safe(s: String) = s.filterNot { it.isISOControl() }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"BandNav\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><name>").append(safe(name)).append("</name><trkseg>\n")
        for (p in points) append("<trkpt lat=\"${decimal(p.lat, 5)}\" lon=\"${decimal(p.lon, 5)}\">${p.ele?.let { "<ele>${decimal(it, 1)}</ele>" }.orEmpty()}</trkpt>\n")
        append("</trkseg></trk></gpx>\n")
    }
}

/**
 * An invitation as a link. Everything stands behind the #, a part that a browser never sends to the server.
 * The line of the route is made simpler until the link is short enough for a code on the screen.
 */
public object Invites {
    public const val PAGE: String = "https://x86demon.github.io/bandnav/join/#"
    public const val KEY_BYTES: Int = 16
    private const val VERSION = 2 // 1: the groups of the first test version, which speak another way
    private const val HEIGHTS = 48
    private const val MOST_POINTS = 5000
    private val CODE = Regex("[A-Za-z0-9_-]{40,}")

    public fun write(key: ByteArray, name: String, route: RouteModel, longest: Int): String {
        require(key.size == KEY_BYTES)
        var link = ""
        for (metres in listOf(1.5, 2.0, 3.0, 4.0, 6.0, 8.0, 11.0, 15.0, 20.0, 30.0, 45.0, 70.0, 100.0)) {
            link = PAGE + Base64.getUrlEncoder().withoutPadding().encodeToString(pack(key, name, route, metres))
            if (link.length <= longest) break
        }
        return link
    }

    private fun pack(key: ByteArray, name: String, route: RouteModel, metres: Double): ByteArray {
        val out = ByteArrayOutputStream()
        fun number(v: Long) { var n = v; while (n > 127) { out.write((n and 127 or 128).toInt()); n = n ushr 7 }; out.write(n.toInt()) }
        fun signed(v: Long) = number(v shl 1 xor (v shr 63))
        out.write(VERSION)
        out.write(key)
        val title = FacePacker.trimName(name).toByteArray()
        number(title.size.toLong())
        out.write(title)
        val path = route.path
        val kept = simplify(path.points, metres)
        number(kept.size.toLong())
        var lat = 0L
        var lon = 0L
        for (i in kept) {
            val p = path.points[i]
            val nextLat = ((route.ground.lat0 + p.y / Ground.KY) * 1e5).roundToLong()
            val nextLon = ((route.ground.lon0 + p.x / route.ground.kx) * 1e5).roundToLong()
            signed(nextLat - lat); signed(nextLon - lon)
            lat = nextLat; lon = nextLon
        }
        if (path.ele.any { it == null }) number(0) else {
            number(HEIGHTS.toLong())
            var h = 0
            for (i in 0 until HEIGHTS) path.height(path.total * i / (HEIGHTS - 1)).roundToInt().let { signed((it - h).toLong()); h = it }
        }
        return out.toByteArray() + check(out.toByteArray())
    }

    /** Finds the invitation in a link or in a whole message. Null when there is none, or a damaged one. */
    public fun read(text: String): Invite? = CODE.findAll(text.take(200_000)).firstNotNullOfOrNull { found ->
        val bytes = try { Base64.getUrlDecoder().decode(found.value) } catch (e: IllegalArgumentException) { return@firstNotNullOfOrNull null }
        if (bytes.size < 30 || bytes[0].toInt() != VERSION) null else {
            val body = bytes.copyOf(bytes.size - 2)
            if (!check(body).contentEquals(bytes.copyOfRange(bytes.size - 2, bytes.size))) null else unpack(body)
        }
    }

    private fun unpack(bytes: ByteArray): Invite? = try {
        val wire = Wire(bytes).apply { open(bytes, 1 + KEY_BYTES, bytes.size) }
        fun count(most: Int) = wire.varint().also { if (it < 0 || it > most) throw damaged() }.toInt()
        val size = count(FacePacker.NAME_BYTES)
        if (size > bytes.size - wire.pos) throw damaged()
        val name = String(bytes, wire.bytes(size), size).filterNot { it.isISOControl() }.ifBlank { "Hike" }
        var lat = 0L
        var lon = 0L
        val line = List(count(MOST_POINTS)) { lat += wire.zigzag(); lon += wire.zigzag(); GpxPoint(lat / 1e5, lon / 1e5, null) }
        var h = 0L
        val heights = List(count(1000)) { h += wire.zigzag(); h.toDouble() }
        val invite = Invite(bytes.copyOfRange(1, 1 + KEY_BYTES), name, if (heights.size < 2) line else climbed(line, heights))
        // The same rules as for a file: at least two places, all of them on the earth.
        GpxReader.read(ByteArrayInputStream(invite.gpx().toByteArray()))
        invite
    } catch (e: RegionException) {
        null
    } catch (e: GpxException) {
        null
    }

    /** Heights belong to equal parts of the way, so places are added where a height is known. */
    private fun climbed(line: List<GpxPoint>, heights: List<Double>): List<GpxPoint> {
        if (line.size < 2) return line
        val ground = Ground(line[0].lat, line[0].lon)
        val spots = line.map { ground.pos(it.lat, it.lon) }
        val at = DoubleArray(line.size)
        for (i in 1 until line.size) at[i] = at[i - 1] + spots[i - 1].to(spots[i])
        val total = at.last()
        if (total <= 0) return line
        fun height(s: Double): Double {
            val k = (s / total * (heights.size - 1)).coerceIn(0.0, heights.size - 1.0)
            val i = minOf(k.toInt(), heights.size - 2)
            return heights[i] + (heights[i + 1] - heights[i]) * (k - i)
        }
        val out = ArrayList<GpxPoint>()
        var next = 1
        for (i in line.indices) {
            while (i > 0 && next < heights.size - 1 && total * next / (heights.size - 1) < at[i]) {
                val s = total * next++ / (heights.size - 1)
                val k = (s - at[i - 1]) / (at[i] - at[i - 1])
                if (k in 0.01..0.99) out += GpxPoint(line[i - 1].lat + (line[i].lat - line[i - 1].lat) * k, line[i - 1].lon + (line[i].lon - line[i - 1].lon) * k, height(s))
            }
            out += line[i].copy(ele = height(at[i]))
        }
        return out
    }

    private fun check(bytes: ByteArray): ByteArray = CRC32().apply { update(bytes) }.value.let { byteArrayOf((it shr 8).toByte(), it.toByte()) }
}
