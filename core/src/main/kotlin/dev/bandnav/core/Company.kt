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
    /** Everything it says, to pass it on. */
    public val plain: ByteArray

    public class Place(override val id: Int, override val time: Long, override val plain: ByteArray, public val place: Shared) : Heard
    public class Name(override val id: Int, override val time: Long, override val plain: ByteArray, public val name: String) : Heard
}

/**
 * Messages between the phones of a group. Each fits into one old Bluetooth advertisement, is encrypted and signed with keys made from the
 * secret of the group. The others pass it on: they write it again for the time of now. Strangers see only random bytes. The two in front
 * find the group and are others every quarter of an hour, so nobody can follow one mark for a whole hike. now is always in unix seconds.
 *
 * 2 bytes group, 5 signature, then encrypted: 1 kind, 2 who, 4 when, 13 what.
 */
public class Company(key: ByteArray, private val lat0: Double, private val lon0: Double) {
    private val secret = SecretKeySpec(made(key, "read").copyOf(16), "AES")
    private val seal = SecretKeySpec(made(key, "sign"), "HmacSHA256")
    private val mark = SecretKeySpec(made(key, "find"), "HmacSHA256")

    /** The first bytes of each message to listen for: also of the quarters before and after, because clocks differ a little. */
    public fun tags(now: Long): List<ByteArray> = around(now).map(::tag)

    public fun place(id: Int, time: Long, p: Shared, now: Long = time): ByteArray {
        fun steps(v: Double) = (v / STEP).roundToInt().coerceIn(-32767, 32767).toShort()
        val body = ByteBuffer.allocate(BODY).putShort(steps(p.lat - lat0)).putShort(steps(p.lon - lon0)).putShort((p.share.coerceIn(0.0, 1.0) * 65535).roundToInt().toShort())
            .put(((if (p.offRoute) 1 else 0) or (if (p.finished) 2 else 0)).toByte())
        return seal(plain(PLACE, id, time, body.array()), now)
    }

    public fun name(id: Int, time: Long, name: String, now: Long = time): ByteArray = seal(plain(NAME, id, time, short(name).toByteArray().copyOf(BODY)), now)

    /** The same message of somebody else once more. It keeps the time when it was true. */
    public fun again(message: Heard, now: Long): ByteArray = seal(message.plain, now)

    /** Null for messages of others, damaged ones, those of a newer version and those sent long ago. */
    public fun read(message: ByteArray, now: Long): Heard? {
        if (message.size != SIZE) return null
        for (q in around(now)) {
            if (!message.copyOf(TAG).contentEquals(tag(q))) continue
            val sign = message.copyOfRange(TAG, HEAD)
            val plain = crypt(q, sign, message.copyOfRange(HEAD, SIZE))
            if (MessageDigest.isEqual(sign, sign(q, plain))) return heard(plain)
        }
        return null
    }

    private fun heard(plain: ByteArray): Heard? {
        val b = ByteBuffer.wrap(plain)
        val kind = b.get().toInt()
        val id = b.short.toInt() and 0xFFFF
        val time = b.int.toLong() and 0xFFFFFFFFL
        return when (kind) {
            PLACE -> {
                val lat = lat0 + b.short * STEP
                val lon = lon0 + b.short * STEP
                val share = (b.short.toInt() and 0xFFFF) / 65535.0
                val flags = b.get().toInt()
                Heard.Place(id, time, plain, Shared(lat, lon, share, flags and 1 != 0, flags and 2 != 0))
            }
            NAME -> String(plain.drop(plain.size - BODY).takeWhile { it != 0.toByte() }.toByteArray()).filterNot { it.isISOControl() || it.code == 0xFFFD }.trim().ifEmpty { null }?.let { Heard.Name(id, time, plain, it) }
            else -> null
        }
    }

    private fun plain(kind: Int, id: Int, time: Long, body: ByteArray) = ByteBuffer.allocate(SIZE - HEAD).put(kind.toByte()).putShort(id.toShort()).putInt(time.toInt()).put(body).array()

    private fun seal(plain: ByteArray, now: Long): ByteArray {
        val q = quarter(now)
        val sign = sign(q, plain)
        return tag(q) + sign + crypt(q, sign, plain)
    }

    private fun around(now: Long) = quarter(now).let { listOf(it, it - 1, it + 1) }
    private fun tag(q: Long) = Mac.getInstance("HmacSHA256").run { init(mark); doFinal(ByteBuffer.allocate(8).putLong(q).array()) }.copyOf(TAG)

    /** The stream of the cipher begins with the signature, so it is another one for each message, and nobody has to count messages. */
    private fun crypt(q: Long, sign: ByteArray, bytes: ByteArray): ByteArray =
        Cipher.getInstance("AES/CTR/NoPadding").run { init(Cipher.ENCRYPT_MODE, secret, IvParameterSpec(ByteBuffer.allocate(16).putLong(q).put(sign).array())); doFinal(bytes) }

    private fun sign(q: Long, plain: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(seal); update(ByteBuffer.allocate(8).putLong(q).array()); doFinal(plain) }.copyOf(SIGN)

    public companion object {
        private const val TAG = 2
        private const val SIGN = 5
        private const val HEAD = TAG + SIGN
        private const val BODY = 13
        public const val SIZE: Int = HEAD + 7 + BODY
        private const val QUARTER = 900L

        /** The marks of the group change when this number does. */
        public fun quarter(now: Long): Long = now / QUARTER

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
