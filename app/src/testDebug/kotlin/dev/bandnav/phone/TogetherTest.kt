package dev.bandnav.phone

import android.Manifest
import android.bluetooth.BluetoothManager
import androidx.test.core.app.ApplicationProvider
import com.google.zxing.BinaryBitmap
import com.google.zxing.LuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import dev.bandnav.core.Company
import dev.bandnav.core.FacePacker
import dev.bandnav.core.FaceRoute
import dev.bandnav.core.Follower
import dev.bandnav.core.Invites
import dev.bandnav.core.Shared
import dev.bandnav.core.TrailmapLua
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Phones of a group with a pretend radio and a made-up clock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class TogetherTest {
    private val key = ByteArray(16) { it.toByte() }
    private val face = FaceRoute.read(FacePacker.pack("167220001", "x", mapOf("lua/main.lua" to ByteArray(3), "lua/trailmap.lua" to TrailmapLua.write(Hike.route).toByteArray()), ByteArray(230 * 328 * 4)))!!
    private val first = Hike.route.ground.let { it.lat0 to it.lon0 }
    private var clock = 1_800_000_000_000L
    /** Who hears whom. */
    private var hears: (Phone, Phone) -> Boolean = { _, _ -> true }
    private val phones = ArrayList<Phone>()

    private inner class Phone(val name: String, id: Int, key: ByteArray = this@TogetherTest.key, val long: Boolean = false) : Radio {
        var tags = emptyList<ByteArray>()
        var starts = 0
        val sent = ArrayList<ByteArray>()
        var heard: ((ByteArray) -> Unit)? = null
        var trouble: String? = null
        var friends = emptyList<Friend>()
        var problem: String? = null
        var said = 0
        val follower = Follower(face)
        val team = Team(this, Together(key, name), first, face, id, { clock }, { clock - 1_700_000_000_000L }) { f, p -> friends = f; problem = p }.also { phones += this }
        override val ready get() = heard != null
        override fun start(tags: List<ByteArray>, heard: (ByteArray) -> Unit): String? { starts++; if (trouble == null) { this.tags = tags; this.heard = heard }; return trouble }
        override fun say(next: ByteArray, all: List<ByteArray>) {
            said++; sent += next
            assertEquals(27, next.size)
            assertTrue(all.size <= 7)
            for (p in phones) if (p !== this && hears(this, p) && p.tags.any { it.contentEquals(next.copyOf(2)) }) p.heard?.invoke(if (long && p.long) all.fold(ByteArray(0)) { a, b -> a + b } else next)
        }
        override fun stop() { heard = null }
        fun at(s: Double) { val (lat, lon) = face.pointAt(s); team.at(lat, lon, follower.next(lat, lon)) }
        fun sees(who: String) = friends.find { it.name == who }
    }

    private fun wait(seconds: Int) = repeat(seconds) { clock += 1000; if (clock / 1000 % 5 == 0L) for (p in phones) p.team.tick() }

    @Test fun theySeeEachOther() {
        val a = Phone("Anna", 1)
        val m = Phone("Marek", 2)
        val x = Phone("Stranger", 3, ByteArray(16) { 77 })
        wait(30)
        assertEquals("the names come before a place", listOf("Marek"), a.friends.map { it.name })
        assertEquals("Looking for the place", a.friends[0].where(100.0))
        assertEquals(emptyList<Friend>(), x.friends)
        for (i in 0..12) { a.at(300.0 + 10 * i); m.at(100.0 + 10 * i); x.at(500.0); wait(5) }
        assertEquals("200 m behind", a.sees("Marek")!!.where(a.follower.next(face.pointAt(420.0).first, face.pointAt(420.0).second).along))
        assertEquals("200 m ahead", m.sees("Anna")!!.where(220.0))
        assertEquals(1, a.friends.size)
        assertEquals(2, passed(a.friends, 200)); assertEquals(1, passed(a.friends, 300))
        // Out of reach, and back.
        hears = { _, _ -> false }
        wait(190)
        val now = clock - 1_700_000_000_000L
        assertTrue(a.sees("Marek")!!.silent(now))
        assertEquals(m.sees("Anna")!!.along!!, 420.0, 5.0)
        hears = { _, _ -> true }
        m.at(300.0); wait(12)
        assertFalse(a.sees("Marek")!!.silent(clock - 1_700_000_000_000L))
        m.team.stop()
        val before = m.said
        m.team.tick(); m.at(310.0)
        assertEquals("nothing after the end", before, m.said)
    }

    @Test fun theMiddleOnePassesItOn() {
        for (long in listOf(false, true)) {
            phones.clear()
            val row = listOf("Anna", "Bea", "Cyril", "Dan").mapIndexed { i, n -> Phone(n, i + 1, long = long) }
            hears = { from, to -> Math.abs(row.indexOf(from) - row.indexOf(to)) == 1 }
            for (i in 0..40) { row.forEachIndexed { k, p -> p.at(1000.0 + 5 * i - 60 * k) }; wait(5) }
            for (p in row) assertEquals("${p.name} $long", row.size - 1, p.friends.count { it.along != null && it.name != null })
            // Nobody keeps the old places of somebody who is gone alive by passing them round.
            val seen = row[0].sees("Dan")!!
            assertFalse(seen.silent(clock - 1_700_000_000_000L))
            hears = { from, to -> Math.abs(row.indexOf(from) - row.indexOf(to)) == 1 && from.name != "Dan" }
            wait(500)
            assertTrue(row[0].sees("Dan")!!.silent(clock - 1_700_000_000_000L))
            assertTrue(row[2].sees("Dan")!!.silent(clock - 1_700_000_000_000L))
        }
    }

    @Test fun aLongLine() {
        for (long in listOf(false, true)) {
            phones.clear()
            val row = (1..8).map { Phone("P$it", it, long = long) }
            hears = { from, to -> Math.abs(row.indexOf(from) - row.indexOf(to)) == 1 }
            for (i in 0..180) { row.forEachIndexed { k, p -> p.at(1000.0 + 5 * i - 60 * k) }; wait(5) }
            val ages = row[0].friends.sortedBy { it.id }.map { (clock - 1_700_000_000_000L - it.at) / 1000 }
            println("long $long: seconds old, near to far: $ages")
            for (p in row) assertEquals("${p.name} $long", 7, p.friends.count { it.along != null && it.name != null })
        }
    }

    @Test fun anOldPlaceStaysOld() {
        val a = Phone("Anna", 1)
        val b = Phone("Bea", 2)
        val c = Phone("Cyril", 3)
        fun now() = clock - 1_700_000_000_000L
        // Cyril is out of reach of Anna, and stops. Bea comes to Anna later.
        hears = { from, to -> setOf(from, to) == setOf(b, c) }
        c.at(500.0); b.at(480.0); wait(60)
        hears = { _, _ -> false }
        wait(100)
        hears = { from, to -> setOf(from, to) == setOf(a, b) }
        b.at(490.0); wait(60)
        val age = now() - a.friends.single { it.id == 3 }.at
        assertTrue("the place is from the time when Cyril was there: $age", age in 200_000..225_000)
        assertTrue(a.friends.single { it.id == 3 }.silent(now()))
        assertFalse(a.sees("Bea")!!.silent(now()))
        // Recorded and sent again by somebody else half an hour later.
        val tape = c.sent.toList()
        phones.remove(b); phones.remove(c)
        val seen = a.friends.single { it.id == 3 }.at
        wait(1800)
        for (m in tape) a.heard!!(m)
        assertEquals(seen, a.friends.single { it.id == 3 }.at)
    }

    @Test fun newMarksEveryQuarter() {
        val a = Phone("Anna", 1)
        val b = Phone("Bea", 2)
        for (i in 0..720) { a.at(100.0 + i); b.at(50.0 + i); wait(5); if (i > 20) assertFalse("$i", a.sees("Bea")!!.silent(clock - 1_700_000_000_000L)) }
        assertTrue("${a.starts}", a.starts in 4..6)
        assertTrue(a.sent.map { it.copyOf(2).toList() }.toSet().size in 4..6)
    }

    @Test fun bluetoothComesLater() {
        val a = Phone("Anna", 1)
        val b = Phone("Bea", 2).apply { trouble = "Bluetooth is off" }
        a.at(100.0); b.at(50.0); wait(10)
        assertEquals("Bluetooth is off", b.problem)
        b.trouble = null
        b.at(60.0); wait(40)
        assertNull(b.problem)
        assertEquals("40 m ahead", b.sees("Anna")!!.where(60.0))
    }

    @Test fun aCameraReadsTheCode() {
        val link = Invites.write(key, "Three trails", Hike.route, 800)
        val dots = qr(link)
        println("${link.length} letters, ${dots.width} dots")
        val scale = 3
        val edge = 4
        val side = (dots.width + 2 * edge) * scale
        val light = ByteArray(side * side) { val x = it % side / scale - edge; val y = it / side / scale - edge; if (x in 0 until dots.width && y in 0 until dots.height && dots[x, y].toInt() == 1) 0 else -1 }
        val picture = object : LuminanceSource(side, side) {
            override fun getRow(y: Int, row: ByteArray?) = light.copyOfRange(y * side, (y + 1) * side)
            override fun getMatrix() = light
        }
        assertEquals(link, QRCodeReader().decode(BinaryBitmap(HybridBinarizer(picture))).text)
    }

    @Test fun theRealRadioTellsWhatIsMissing() {
        val app = ApplicationProvider.getApplicationContext<BandNavApp>()
        val radio = BleRadio(app)
        assertEquals(BandHub.NO_PERMISSION, radio.start(listOf(ByteArray(2))) {})
        assertFalse(radio.ready)
        shadowOf(app).grantPermissions(*BleRadio.PERMISSIONS.toTypedArray(), Manifest.permission.BLUETOOTH_CONNECT)
        val adapter = app.getSystemService(BluetoothManager::class.java).adapter
        shadowOf(adapter).setEnabled(false)
        assertTrue(radio.start(listOf(ByteArray(2))) {}!!.startsWith("Bluetooth is off"))
        shadowOf(adapter).setEnabled(true)
        val company = Company(key, first.first, first.second)
        assertNull(radio.start(company.tags(5)) {})
        assertTrue(radio.ready)
        val message = company.place(1, 5, Shared(50.0, 15.0, 0.1, false, false))
        radio.say(message, listOf(message, message))
        radio.stop()
        assertFalse(radio.ready)
    }
}
