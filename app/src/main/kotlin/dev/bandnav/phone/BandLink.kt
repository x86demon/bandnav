package dev.bandnav.phone

import dev.bandnav.core.PlaceValues
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.roundToInt

/** What the band tells about itself. free and total are null when it does not say. */
class BandInfo(val battery: Int?, val charging: Boolean, val free: Long?, val total: Long?)

/** A watchface on the band; on is the one it shows. */
class BandFace(val id: String, val on: Boolean)

/** The band said no, with a sentence for the user. */
class BandRefused(message: String) : IOException(message)

/**
 * Talks to the band over an open link, without another app. No Android classes here, so it is tested against a pretend band.
 * One request at a time: each waits for the band on the calling thread, and whoever calls closes the link when nothing moves any more.
 * A thread of its own reads what the band sends, also when nobody asks; ended is called there when the link breaks.
 * There are two versions of the packets, and the band says which one it speaks. In the first one, of a Redmi Watch 4, nothing is confirmed.
 * The protocol follows Gadgetbridge (AGPL-3.0): XiaomiSppPacketV1/V2, XiaomiAuthService, XiaomiWatchfaceService, XiaomiDataUploadService, XiaomiWeatherService.
 */
class BandLink(input: InputStream, private val out: OutputStream, private val secret: ByteArray, private val ended: () -> Unit = {}, private val alive: () -> Unit = {}) {
    private val input = DataInputStream(input)
    private val nonce = ByteArray(16).also(SecureRandom()::nextBytes)
    private var rxKey = ByteArray(0)
    private var txKey = ByteArray(0)
    // Only for the first version of the packets: what the encryption starts with, and how many messages were encrypted.
    private var rxSalt = ByteArray(0)
    private var txSalt = ByteArray(0)
    private var sealed = 0
    /** Of the packets. Null: the band has not said it yet. */
    var version: Int? = null
        private set
    private val old get() = version == 1
    private var number = 0
    private var open = false
    private var first: String? = null // the name under which the place of BandNav leads the list
    private val unacked = ArrayDeque<ByteArray>()
    private val answers = ArrayDeque<Fields>()
    // Guards everything above; the reader tells when something has changed.
    private val lock = ReentrantLock()
    private val news = lock.newCondition()
    private var broken: IOException? = null

    private fun <T : Any> until(ready: () -> T?): T = lock.withLock {
        var got = ready()
        while (got == null) {
            broken?.let { throw it }
            news.await()
            got = ready()
        }
        got
    }

    /** After login(). progress goes from 0 to 1. Returns false when the watchface is on the band but could not be chosen there. */
    fun install(id: String, face: ByteArray, info: BandInfo, progress: (Float) -> Unit = {}): Boolean {
        fresh()
        if (info.free != null && info.free < face.size && faces().none { it.id == id }) throw BandRefused(full(info, face.size))
        progress(0f)
        var status = start(id, face.size)
        if (status == INSTALLED) {
            // The same route sent again: the new file takes the place of the old one.
            command(message(4, 2, 6, bytes(2, id.toByteArray())))
            if (answer(4, 2).sub(6).number(4) != 1L) throw BandRefused("The band keeps the old watchface of this route. Choose another watchface on the band, then send again.")
            status = start(id, face.size)
        }
        if (status != 0L) throw BandRefused(reason(status, info, face.size))
        upload(face, progress)
        repeat(TRIES) {
            if (choose(id)) return true
            Thread.sleep(700) // it may still be unpacking
        }
        return false
    }

    /** Shows this watchface. When the band shows it already and its screen is dark, the screen goes on; with the screen on nothing happens. */
    fun choose(id: String): Boolean {
        fresh()
        command(message(4, 1, 6, bytes(2, id.toByteArray())))
        return answer(4, 1).sub(6).number(4) == 1L
    }

    fun faces(): List<BandFace> {
        fresh()
        command(join(number(1, 4), number(2, 0)))
        return answer(4, 0).sub(6).sub(1).all(1).map { Fields(it).run { BandFace(data(1).decodeToString(), number(3) == 1L) } }
    }

    /** A place as the weather of now, for a watchface that takes its GPS from the phone. The band does not say what it does with it. */
    fun place(v: PlaceValues, now: Long) {
        placeFirst(PLACE_NAME)
        fresh()
        val head = join(bytes(1, clock(now)), bytes(2, ByteArray(0)), bytes(3, PLACE_NAME.toByteArray()), bytes(4, PLACE.toByteArray()), number(5, 0))
        fun value(unit: String, n: Int) = join(bytes(1, unit.toByteArray()), signed(2, n))
        fun range(from: Int, to: Int) = join(signed(1, from), signed(2, to))
        command(message(10, 0, 12, bytes(1, join(
            bytes(1, head), number(2, 0), bytes(3, value(CELSIUS, v.temp)), bytes(4, value("%", v.humidity)), bytes(5, value("0", 0)),
            bytes(6, value("", v.uv)), bytes(7, value("Unknown", v.air)), bytes(8, ByteArray(0)), byteArrayOf(0x4d, 0, 0, 0, 0),
        ))))
        // With the weather of now alone, a watchface that is open gets nothing new. One day of forecast makes the band tell it.
        val day = bytes(1, join(bytes(1, value("Unknown", v.air)), bytes(2, range(0, 0)), bytes(3, range(20, 0)), bytes(4, CELSIUS.toByteArray()), bytes(5, join(bytes(1, ByteArray(0)), bytes(2, ByteArray(0))))))
        command(message(10, 1, 12, bytes(2, join(bytes(1, head), bytes(2, day)))))
        until { if (unacked.isEmpty()) true else null }
    }

    /** Where the watch is, more or less: its GPS finds the satellites sooner with that. There is no answer. */
    fun here(lat: Double, lon: Double, now: Long) {
        command(message(16, 2, 18, bytes(3, join(number(1, now), double(2, lon), double(3, lat)))))
        until { if (unacked.isEmpty()) true else null }
    }

    /** What the band said about its list of places, for the log. No names. */
    var placesFound: String? = null
        private set

    /**
     * Watchfaces get the weather of the first place in the list of the band, so the place of BandNav has to be there. The others stay behind it.
     * Once for each connection and name.
     */
    private fun placeFirst(name: String) {
        if (first == name) return
        first = name
        fresh()
        fun entry(code: ByteArray, name: ByteArray) = join(bytes(1, code), bytes(2, name))
        val mine = entry(PLACE.toByteArray(), name.toByteArray())
        command(join(number(1, 10), number(2, 5)))
        val reply = answerWithin(3000) { it.number(1, -1) == 10L && it.number(2) == 5L }
        val list = reply?.sub(12)?.sub(4)?.all(1).orEmpty().map(::Fields)
        val at = list.indexOfFirst { it.data(1).decodeToString() == PLACE }
        placesFound = if (reply == null) "no answer" else "status ${reply.number(100)}, ${list.size} places, ours at $at, ${list.count { it.data(1).decodeToString() == PLACE }} times"
        if (at < 0) command(message(10, 7, 12, bytes(5, mine)))
        if (reply == null || reply.number(100) != 0L) return // a band with one place only
        val others = list.filter { it.data(1).decodeToString() != PLACE }.distinctBy { it.data(1).decodeToString() }
        command(message(10, 6, 12, bytes(4, join(bytes(1, mine), *others.map { bytes(1, entry(it.data(1), it.data(2))) }.toTypedArray()))))
    }

    /** The weather of now, the next days and hours. current: false while a place is sent as the weather of now. The band does not say what it does with it. */
    fun weather(w: Weather, place: String, now: Long, current: Boolean = true) {
        val name = shortName(place)
        // Always the same place for the band, so that its list does not grow with every hike.
        placeFirst(name)
        fresh()
        val head = join(bytes(1, clock(now)), bytes(2, ByteArray(0)), bytes(3, name.toByteArray()), bytes(4, PLACE.toByteArray()), number(5, 1))
        fun value(unit: String, v: Number?) = join(bytes(1, unit.toByteArray()), signed(2, v?.toDouble()?.roundToInt() ?: 0))
        fun range(from: Int, to: Int) = join(signed(1, from), signed(2, to))
        fun wind(m: Double?, direction: Int?) = value("${direction ?: 0}", m?.let(::beaufort))
        fun air(index: Int?) = value(index?.let(Air::name) ?: "Unknown", index ?: 0)
        val pressure = ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).put(0x4d).putFloat(((w.now.pressure ?: 0.0) * 100).toFloat()).array()
        val sky = bandSky(w.now.code)
        if (current) command(message(10, 0, 12, bytes(1, join(
            bytes(1, head), number(2, sky.toLong()), bytes(3, value(CELSIUS, w.now.temp)), bytes(4, value("%", w.now.humidity)), bytes(5, wind(w.now.wind, w.now.direction)),
            bytes(6, value("", w.now.uv)), bytes(7, air(w.now.aqi)), bytes(8, ByteArray(0)), pressure,
        ))))
        fun day(d: Day, code: Int) = bytes(1, join(
            bytes(1, air(d.aqi)), bytes(2, range(code, code)), bytes(3, range(d.high.roundToInt(), d.low.roundToInt())), bytes(4, CELSIUS.toByteArray()),
            bytes(5, join(bytes(1, d.sunrise?.let(::clock) ?: ByteArray(0)), bytes(2, d.sunset?.let(::clock) ?: ByteArray(0)))),
        ))
        val days = listOf(day(w.today, sky)) + w.days.take(6).takeWhile { it.code != null }.map { day(it, bandSky(it.code)) }
        command(message(10, 1, 12, bytes(2, join(bytes(1, head), bytes(2, join(*days.toTypedArray()))))))
        val hours = w.hours.take(23).takeWhile { it.code != null }.map {
            bytes(1, join(bytes(1, air(it.aqi)), bytes(2, range(0, bandSky(it.code))), bytes(3, range(0, it.temp.roundToInt())), bytes(4, CELSIUS.toByteArray()), bytes(6, wind(it.wind, it.direction))))
        }
        if (hours.isNotEmpty()) command(message(10, 2, 12, bytes(2, join(bytes(1, head), bytes(2, join(*hours.toTypedArray()))))))
        until { if (unacked.isEmpty()) true else null }
    }

    /** An older band may not know the question about space, but every band answers the one about the battery, and in this order. */
    fun info(): BandInfo {
        fresh()
        command(join(number(1, 2), number(2, 62)))
        command(join(number(1, 2), number(2, 1)))
        var free: Long? = null
        var size: Long? = null
        while (true) {
            val a = answer { it.number(1) == 2L && it.number(2) in listOf(1L, 62L) }
            if (a.number(2) == 1L) return a.sub(4).sub(2).sub(1).run { BandInfo(number(1, -1).toInt().takeIf { it in 0..100 }, number(2) == 1L, free, size) }
            val s = a.sub(4).sub(44)
            val total = s.number(2)
            // Below a megabyte in total it must be another unit.
            if (total > 1_000_000 && s.number(1) in 0..total) { free = total - s.number(1); size = total }
        }
    }

    private fun start(id: String, size: Int): Long {
        command(message(4, 4, 6, bytes(6, join(bytes(1, id.toByteArray()), number(2, size.toLong())))))
        return answer(4, 4).sub(6).number(5)
    }

    private fun upload(face: ByteArray, progress: (Float) -> Unit) {
        val md5 = MessageDigest.getInstance("MD5").digest(face)
        command(message(22, 0, 24, bytes(1, join(number(1, FACE.toLong()), bytes(2, md5), number(3, face.size.toLong())))))
        val ready = answer(22, 0).sub(24).sub(2)
        if (ready.number(2) != 0L) throw BandRefused(reason(ready.number(2), null, face.size))
        val from = ready.number(4).toInt()
        val part = ready.number(5, if (old) 2048 else 4096).toInt() - if (old) 4 else 6 // without the heads of the packet and of the part
        if (from !in 0..face.size || part !in 16..60_000) throw BandRefused(ODD)
        val head = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN).put(0).put(FACE.toByte()).put(md5).putInt(face.size).array()
        val content = join(head, face.copyOfRange(from, face.size))
        val sum = CRC32().apply { update(content) }.value.toInt()
        val all = join(content, ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(sum).array())
        val parts = ceil(all.size / part.toDouble()).toInt()
        if (parts > 0xffff) throw BandRefused(ODD)
        for (i in 0 until parts) {
            // As Gadgetbridge does, more than the band announces: it takes them as fast as it can.
            until { if (unacked.size < AHEAD) true else null }
            data(DATA, PLAIN, join(short(parts), short(i + 1), all.copyOfRange(i * part, minOf(all.size, (i + 1) * part))))
            progress((i + 1f - waiting()).coerceAtLeast(0f) / parts)
        }
        var left = waiting()
        while (left > 0) { val before = left; left = until { unacked.size.takeIf { it < before } }; progress((parts - left).toFloat() / parts) }
    }

    // Login

    /** First of all, once. */
    fun login() {
        thread(isDaemon = true, name = "band") {
            var end: IOException? = null
            while (end == null) try { read() } catch (e: IOException) { end = e } catch (e: RuntimeException) { end = IOException(e) }
            lock.withLock { broken = end; news.signalAll() }
            ended()
        }
        // The question for the version in the old packet format, as Gadgetbridge sends it.
        write(byteArrayOf(0xba.toByte(), 0xdc.toByte(), 0xfe.toByte(), 0, 0xc0.toByte(), 3, 0, 0, 0, 0, 0xef.toByte()))
        lock.withLock {
            var left = 5_000_000_000L
            while (version == null && left > 0) { broken?.let { throw it }; left = news.awaitNanos(left) }
            if (version == null) version = 1 // as Gadgetbridge takes it
        }
        if (!old) until { if (open) true else null }
        data(COMMAND, PLAIN, message(1, 26, 3, bytes(30, bytes(1, nonce))))
        val first = answer(1, 26).sub(3).sub(31)
        val theirs = first.data(1)
        if (theirs.isEmpty()) throw BandRefused(KEY)
        val keys = keys(secret, nonce, theirs)
        lock.withLock { rxKey = keys.copyOfRange(0, 16); txKey = keys.copyOfRange(16, 32); rxSalt = keys.copyOfRange(32, 36); txSalt = keys.copyOfRange(36, 40) }
        if (!MessageDigest.isEqual(hmac(rxKey, join(theirs, nonce)), first.data(2))) throw BandRefused(KEY)
        val api = ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).put(0x15).putFloat(33f).array()
        val info = join(number(1, 0), api, bytes(3, "Phone".toByteArray()), number(4, 224), bytes(5, "EN".toByteArray()))
        val step = join(bytes(1, hmac(txKey, join(nonce, theirs))), bytes(2, ccm(txKey, salted(txSalt, 0), info)))
        data(COMMAND, PLAIN, message(1, 27, 3, bytes(32, step)))
        answer(1, 27)
    }

    // Packets

    private fun command(content: ByteArray) = data(COMMAND, SECRET, content)

    private fun data(channel: Int, op: Int, content: ByteArray) = lock.withLock {
        if (old) return oldData(channel, op, content)
        val frame = frame(3, number, join(byteArrayOf(channel.toByte(), op.toByte()), if (op == SECRET) ctr(txKey, content) else content))
        number = number + 1 and 0xff
        unacked += frame
        write(frame)
    }

    private fun oldData(channel: Int, op: Int, content: ByteArray) {
        val body = when {
            channel == DATA -> ccm(txKey, salted(txSalt, 0), content)
            op == SECRET -> { sealed++; join(short(sealed), ccm(txKey, salted(txSalt, sealed), content)) }
            else -> content
        }
        val kind = if (channel == DATA || op == SECRET) 1 else 2
        write(join(byteArrayOf(0xba.toByte(), 0xdc.toByte(), 0xfe.toByte(), if (channel == DATA) 5 else 2, 0x80.toByte()), short(body.size + 3), byteArrayOf(2, number.toByte(), kind.toByte()), body, byteArrayOf(0xef.toByte())))
        number = number + 1 and 0xff
        // The band says nothing while a file arrives; a link that takes the next part is alive.
        if (channel == DATA) alive()
    }

    private fun answer(type: Long, sub: Long) = answer { it.number(1, -1) == type && it.number(2) == sub }

    private fun answer(wanted: (Fields) -> Boolean): Fields = until {
        var found: Fields? = null
        while (found == null && answers.isNotEmpty()) found = answers.removeFirst().takeIf(wanted)
        found
    }

    /** For questions that not every band answers. */
    private fun answerWithin(ms: Long, wanted: (Fields) -> Boolean): Fields? = lock.withLock {
        var left = ms * 1_000_000
        while (true) {
            while (answers.isNotEmpty()) answers.removeFirst().takeIf(wanted)?.let { return it }
            broken?.let { throw it }
            if (left <= 0) return null
            left = news.awaitNanos(left)
        }
        @Suppress("UNREACHABLE_CODE") null
    }

    /** What came before a question is no answer to it. */
    private fun fresh() = lock.withLock { answers.clear() }
    private fun waiting() = lock.withLock { unacked.size }

    /** Takes one packet from the band. */
    private fun read() {
        var a = input.readUnsignedByte()
        while (true) {
            val b = input.readUnsignedByte()
            if (a == 0xba && b == 0xdc) return oldPacket()
            if (a == 0xa5 && b == 0xa5) return packet()
            a = b
        }
    }

    /** The version always comes in the old format. */
    private fun oldPacket() {
        if (input.readUnsignedByte() != 0xfe) return
        val channel = input.readUnsignedByte()
        input.readUnsignedByte()
        val body = ByteArray(short()).also(input::readFully)
        if (input.readUnsignedByte() != 0xef || body.size < 3) return
        val content = body.copyOfRange(3, body.size)
        alive()
        lock.withLock {
            if (channel == 0 && version == null) {
                version = if (content.isNotEmpty() && content[0] >= 2) 2 else 1
                if (!old) write(frame(2, 0, SESSION))
            } else if (channel == 1 && old) keep(if (body[2].toInt() == 1 && rxKey.isNotEmpty()) unlock(rxKey, salted(rxSalt, 0), content) else content)
            news.signalAll()
        }
    }

    private fun keep(content: ByteArray) {
        answers += Fields(content)
        if (answers.size > 50) answers.removeFirst() // nobody asks for a long time
    }

    private fun packet() {
        val type = input.readUnsignedByte() and 0xf
        val of = input.readUnsignedByte()
        val length = short()
        val sum = short()
        val body = ByteArray(length).also(input::readFully)
        if (crc(body) != sum) return // the band sends it again
        alive()
        lock.withLock { take(type, of, body); news.signalAll() }
    }

    private fun take(type: Int, of: Int, body: ByteArray) {
        when (type) {
            0 -> { acked(of - 1 and 0xff); unacked.toList().forEach(::write) } // one got lost: everything from there again
            1 -> acked(of)
            2 -> open = true
            3 -> {
                write(frame(1, of, ByteArray(0)))
                if (body.size >= 2 && body[0].toInt() and 0xf == COMMAND) {
                    val content = body.copyOfRange(2, body.size)
                    keep(if (body[1].toInt() == SECRET && rxKey.isNotEmpty()) ctr(rxKey, content) else content)
                }
            }
        }
    }

    private fun acked(of: Int) {
        val i = unacked.indexOfFirst { it[3].toInt() and 0xff == of }
        repeat(i + 1) { unacked.removeFirst() }
    }

    private fun short() = input.readUnsignedByte() or (input.readUnsignedByte() shl 8)
    private fun write(data: ByteArray) { out.write(data); out.flush() }

    /** One message, read as far as it makes sense. */
    private class Fields(private val d: ByteArray) {
        private val numbers = HashMap<Int, Long>()
        private val blocks = HashMap<Int, MutableList<ByteArray>>()
        private var at = 0

        init {
            while (at < d.size) {
                val tag = next()
                val field = (tag ushr 3).toInt()
                when ((tag and 7).toInt()) {
                    0 -> numbers.putIfAbsent(field, next())
                    1 -> at += 8
                    2 -> { val n = next(); if (n !in 0..(d.size - at).toLong()) break; blocks.getOrPut(field) { ArrayList() } += d.copyOfRange(at, at + n.toInt()); at += n.toInt() }
                    5 -> at += 4
                    else -> break
                }
            }
        }

        private fun next(): Long {
            var v = 0L
            var shift = 0
            while (at < d.size && shift < 64) { val b = d[at++].toLong(); v = v or (b and 127 shl shift); if (b >= 0) break; shift += 7 }
            return v
        }

        fun number(field: Int, none: Long = 0) = numbers[field] ?: none
        fun all(field: Int): List<ByteArray> = blocks[field].orEmpty()
        fun data(field: Int) = all(field).firstOrNull() ?: ByteArray(0)
        fun sub(field: Int) = Fields(data(field))
    }

    companion object {
        private const val COMMAND = 1
        private const val DATA = 2
        private const val PLAIN = 1
        private const val SECRET = 2
        private const val FACE = 16
        private const val INSTALLED = 2L
        private const val TRIES = 6
        private const val AHEAD = 48
        private const val PLACE = "accu:167167"
        private const val PLACE_NAME = "BandNav"
        private const val CELSIUS = "℃"
        private const val KEY = "The key does not fit this band. Check it in Devices."
        private const val ODD = "The band answered in a way BandNav does not know. Send with Gadgetbridge instead."
        // Version 1.0.0, packets up to 64512 bytes, 32 at a time, 10 seconds to answer.
        private val SESSION = byteArrayOf(1, 1, 3, 0, 1, 0, 0, 2, 2, 0, 0, 0xfc.toByte(), 3, 2, 0, 0x20, 0, 4, 2, 0, 0x10, 0x27)

        private fun full(info: BandInfo?, size: Int) = "The band is full: this watchface needs ${megabytes(size.toLong())}" + (info?.free?.takeIf { it < size }?.let { ", ${megabytes(it)} are free" } ?: "") + ". Remove a watchface you do not need, then send again."

        /** Why the band says no: PrepareStatus of its protocol. */
        private fun reason(status: Long, info: BandInfo?, size: Int) = when (status) {
            1L -> "The band is busy. Wait a moment, then send again."
            3L -> full(info, size)
            4L -> "The battery of the band is too low. Charge it, then send again."
            7L -> "The band has too many watchfaces. Remove one you do not need, then send again."
            else -> "The band does not take this watchface (reason $status). Restart the band, then send again."
        }

        private fun clock(time: Long) = Instant.ofEpochSecond(time).atZone(ZoneId.systemDefault()).format(TIME).toByteArray()
        private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")
        private fun beaufort(kmh: Double) = (kmh / 3.6 / 0.836).coerceAtLeast(0.0).pow(2 / 3.0).roundToInt().coerceAtMost(12)

        /** The codes of Xiaomi bands for those of OpenWeatherMap: XiaomiWeatherConditions in Gadgetbridge. A code above 33 can crash a band. */
        internal fun bandSky(code: Int?): Int = when (code) {
            in 200..299 -> 4
            in 300..399, 500 -> 7
            501 -> 8
            502 -> 10
            503 -> 11
            504 -> 12
            511 -> 19
            520, 521 -> 3
            in 500..599 -> 9
            600 -> 14
            601 -> 15
            602, 620, 621 -> 16
            611, 612, 613 -> 6
            615, 616 -> 13
            622 -> 17
            751 -> 20
            761, 762, 771 -> 29
            781 -> 30
            in 700..799 -> 18
            801, 802, 803 -> 1
            804 -> 2
            else -> 0
        }

        /** The key as people copy it: 32 digits of 0-9 and a-f, often after 0x. Null when it is something else. */
        fun key(text: String): ByteArray? {
            val s = text.filterNot { it.isWhitespace() }.removePrefix("0x").removePrefix("0X")
            if (s.length != 32 || s.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
            return ByteArray(16) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
        }

        private fun frame(type: Int, number: Int, body: ByteArray) =
            join(byteArrayOf(0xa5.toByte(), 0xa5.toByte(), type.toByte(), number.toByte()), short(body.size), short(crc(body)), body)

        private fun short(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())

        /** CRC-16/ARC */
        fun crc(data: ByteArray): Int {
            var crc = 0
            for (b in data) {
                crc = crc xor (b.toInt() and 0xff)
                repeat(8) { crc = if (crc and 1 != 0) crc ushr 1 xor 0xa001 else crc ushr 1 }
            }
            return crc
        }

        private fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

        private fun keys(secret: ByteArray, mine: ByteArray, theirs: ByteArray): ByteArray {
            val key = hmac(join(mine, theirs), secret)
            val name = "miwear-auth".toByteArray()
            val first = hmac(key, name + 1.toByte())
            return first + hmac(key, first + name + 2.toByte())
        }

        private fun ctr(key: ByteArray, data: ByteArray): ByteArray =
            Cipher.getInstance("AES/CTR/NoPadding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(key)); doFinal(data) }

        private fun salted(salt: ByteArray, count: Int) = join(salt, ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(0).putInt(count).array())

        /** Opens what ccm() made. The tag is not compared: some devices send a wrong one, as Gadgetbridge knows, and the new packets have none. */
        private fun unlock(key: ByteArray, nonce: ByteArray, data: ByteArray): ByteArray =
            if (data.size < 4) data else ccm(key, nonce, data.copyOf(data.size - 4)).copyOf(data.size - 4)

        /** AES-CCM with a 12 byte nonce and a 4 byte tag. Android has no CCM of its own. */
        private fun ccm(key: ByteArray, nonce: ByteArray, data: ByteArray): ByteArray {
            val aes = Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES")) }
            fun block(first: Int, i: Int) = join(byteArrayOf(first.toByte()), nonce, byteArrayOf((i shr 16).toByte(), (i shr 8).toByte(), i.toByte()))
            fun xor(a: ByteArray, b: ByteArray) = ByteArray(minOf(a.size, b.size)) { (a[it].toInt() xor b[it].toInt()).toByte() }
            var tag = aes.doFinal(block(0x0a, data.size))
            val text = ByteArrayOutputStream()
            for ((i, at) in data.indices.step(16).withIndex()) {
                val part = data.copyOfRange(at, minOf(at + 16, data.size))
                tag = aes.doFinal(xor(tag, part.copyOf(16)))
                text.write(xor(part, aes.doFinal(block(2, i + 1))))
            }
            return join(text.toByteArray(), xor(tag, aes.doFinal(block(2, 0))).copyOf(4))
        }

        // Messages (protocol buffers)

        private fun join(vararg parts: ByteArray) = ByteArrayOutputStream().apply { for (p in parts) write(p, 0, p.size) }.toByteArray()
        private fun varint(value: Long) = ByteArrayOutputStream().apply {
            var v = value
            while (v > 127) { write((v and 127 or 128).toInt()); v = v ushr 7 }
            write(v.toInt())
        }.toByteArray()
        private fun number(field: Int, v: Long) = join(varint(field.toLong() shl 3), varint(v))
        private fun double(field: Int, v: Double) = join(varint(field.toLong() shl 3 or 1), ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(v).array())
        private fun signed(field: Int, v: Int) = number(field, ((v shl 1) xor (v shr 31)).toLong() and 0xffffffffL)
        private fun bytes(field: Int, v: ByteArray) = join(varint(field.toLong() shl 3 or 2), varint(v.size.toLong()), v)
        private fun message(type: Long, sub: Long, field: Int, v: ByteArray) = join(number(1, type), number(2, sub), bytes(field, v))
    }
}
