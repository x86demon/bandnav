package dev.bandnav.core

import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Where somebody of the group is. share: the part of the route behind them, 0 to 1, because each phone measures the route a little differently. */
public data class Shared(val lat: Double, val lon: Double, val share: Double, val offRoute: Boolean, val finished: Boolean)

/** A message of the group. time in unix seconds: when the place was measured. */
public sealed interface Heard {
    public val id: Int
    public val time: Long

    public class Place(override val id: Int, override val time: Long, public val place: Shared) : Heard
    public class Name(override val id: Int, override val time: Long, public val name: String) : Heard
}

/**
 * Messages between the phones of a group. Each fits into one old Bluetooth advertisement, is encrypted and signed with keys made from the
 * secret of the group, and can be passed on as it is by the others. Strangers see only random bytes, the same two in front during one hike.
 *
 * 2 bytes group, 1 kind, 2 who, 4 when, 13 encrypted, 5 signature.
 */
public class Company(key: ByteArray, private val lat0: Double, private val lon0: Double) {
    private val secret = SecretKeySpec(made(key, "read").copyOf(16), "AES")
    private val seal = SecretKeySpec(made(key, "sign"), "HmacSHA256")
    /** The first bytes of each message, to find those of the group. */
    public val tag: ByteArray = made(key, "find").copyOf(TAG)

    public fun place(id: Int, time: Long, p: Shared): ByteArray {
        fun steps(v: Double) = (v / STEP).roundToInt().coerceIn(-32767, 32767).toShort()
        val body = ByteBuffer.allocate(BODY).putShort(steps(p.lat - lat0)).putShort(steps(p.lon - lon0)).putShort((p.share.coerceIn(0.0, 1.0) * 65535).roundToInt().toShort())
            .put(((if (p.offRoute) 1 else 0) or (if (p.finished) 2 else 0)).toByte())
        return write(PLACE, id, time, body.array())
    }

    public fun name(id: Int, time: Long, name: String): ByteArray = write(NAME, id, time, short(name).toByteArray().copyOf(BODY))

    /** Null for messages of others, damaged ones and those of a newer version. */
    public fun read(message: ByteArray): Heard? {
        if (message.size != SIZE || !message.copyOf(TAG).contentEquals(tag)) return null
        val head = message.copyOf(HEAD + BODY)
        if (!MessageDigest.isEqual(sign(head), message.copyOfRange(HEAD + BODY, SIZE))) return null
        val b = ByteBuffer.wrap(message, TAG, HEAD - TAG)
        val kind = b.get().toInt()
        val id = b.short.toInt() and 0xFFFF
        val time = b.int.toLong() and 0xFFFFFFFFL
        val body = ByteBuffer.wrap(crypt(message.copyOf(HEAD), message.copyOfRange(HEAD, HEAD + BODY)))
        return when (kind) {
            PLACE -> {
                val lat = lat0 + body.short * STEP
                val lon = lon0 + body.short * STEP
                val share = (body.short.toInt() and 0xFFFF) / 65535.0
                val flags = body.get().toInt()
                Heard.Place(id, time, Shared(lat, lon, share, flags and 1 != 0, flags and 2 != 0))
            }
            NAME -> String(body.array().takeWhile { it != 0.toByte() }.toByteArray()).filterNot { it.isISOControl() || it.code == 0xFFFD }.trim().ifEmpty { null }?.let { Heard.Name(id, time, it) }
            else -> null
        }
    }

    private fun write(kind: Int, id: Int, time: Long, body: ByteArray): ByteArray {
        val head = ByteBuffer.allocate(HEAD).put(tag).put(kind.toByte()).putShort(id.toShort()).putInt(time.toInt()).array()
        val open = head + crypt(head, body)
        return open + sign(open)
    }

    /** No two messages of one phone may have the same kind and second: the stream of the cipher would be used twice. */
    private fun crypt(head: ByteArray, body: ByteArray): ByteArray =
        Cipher.getInstance("AES/CTR/NoPadding").run { init(Cipher.ENCRYPT_MODE, secret, IvParameterSpec(head.copyOf(16))); doFinal(body) }

    private fun sign(bytes: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(seal); doFinal(bytes) }.copyOf(SIGN)

    public companion object {
        private const val TAG = 2
        private const val HEAD = 9
        private const val BODY = 13
        private const val SIGN = 5
        public const val SIZE: Int = HEAD + BODY + SIGN
        private const val PLACE = 1
        private const val NAME = 2
        private const val STEP = 2e-5 // degrees, about two metres

        private fun made(key: ByteArray, use: String) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal("BandNav $use".toByteArray()) }

        /** As much of a name as a message holds, never a part of a letter. */
        public fun short(name: String): String {
            val clean = name.filterNot { it.isISOControl() }.trim()
            var end = 0
            while (end < clean.length) {
                val next = end + Character.charCount(clean.codePointAt(end))
                if (clean.substring(0, next).toByteArray().size > BODY) break
                end = next
            }
            return clean.substring(0, end).trim()
        }
    }
}

/** Metres from the start at the place of a friend. The way out and the way back can be one path: then the part of the route that they gave decides. */
public fun FaceRoute.along(place: Shared): Double {
    val px = x(place.lon)
    val py = y(place.lat)
    val about = place.share * total
    val near = (1..at.lastIndex).map { i ->
        val dx = x[i] - x[i - 1]
        val dy = y[i] - y[i - 1]
        val l2 = dx * dx + dy * dy
        val t = if (l2 > 0) (((px - x[i - 1]) * dx + (py - y[i - 1]) * dy) / l2).coerceIn(0.0, 1.0) else 0.0
        hypot(px - x[i - 1] - t * dx, py - y[i - 1] - t * dy) to at[i - 1] + t * (at[i] - at[i - 1])
    }
    val best = near.minOf { it.first }
    return if (best > 100) about else near.filter { it.first <= best + 25 }.minBy { abs(it.second - about) }.second
}
