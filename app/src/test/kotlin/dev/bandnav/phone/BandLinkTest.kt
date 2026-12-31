package dev.bandnav.phone

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.net.Socket
import java.util.Random

/** Sends a watchface to a pretend band that checks every step with its own code: src/test/python/fake_band.py. */
class BandLinkTest {
    private val key = ByteArray(16) { it.toByte() }
    private val face = ByteArray(412_345).also(Random(7)::nextBytes)

    private class Result(val done: Boolean?, val error: Exception?, val band: String, val steps: List<Float>, val info: BandInfo?)

    private fun send(mode: String, secret: ByteArray = key): Result {
        val script = File(System.getProperty("bandnav.root")!!, "app/src/test/python/fake_band.py")
        val process = ProcessBuilder("python3", "-I", script.path, mode).redirectErrorStream(true).start()
        try {
            val said = process.inputStream.bufferedReader()
            val port = said.readLine().let { it.toIntOrNull() ?: throw AssertionError(it + said.readText()) }
            val steps = ArrayList<Float>()
            var done: Boolean? = null
            var error: Exception? = null
            var info: BandInfo? = null
            Socket("127.0.0.1", port).use { s ->
                s.soTimeout = 15_000
                try { done = BandLink(s.getInputStream(), s.getOutputStream(), secret).run { login(); install("167000001", face, info().also { info = it }, steps::add) } } catch (e: Exception) { error = e }
            }
            return Result(done, error, said.readText().trim(), steps, info)
        } finally {
            process.destroy()
        }
    }

    @Test fun installsAndChooses() {
        val r = send("normal")
        assertEquals("login; start 0; face 412345; set 1", r.band)
        assertNull(r.error)
        assertEquals(true, r.done)
        assertEquals(r.steps.sorted(), r.steps)
        assertEquals(0f, r.steps.first())
        assertEquals(1f, r.steps.last())
        assertEquals(81, r.info!!.battery)
        assertEquals(9_500_000L, r.info.free)
        assertEquals(15_000_000L, r.info.total)
        assertFalse(r.info.charging)
    }

    /** A Redmi Watch 4 speaks the first version of the protocol: other packets, other encryption, and nothing is confirmed. */
    @Test fun theOldProtocol() {
        val r = send("old-normal")
        assertNull("${r.error}", r.error)
        assertEquals("login; start 0; face 412345; set 1", r.band)
        assertEquals(true, r.done)
        assertEquals(1f, r.steps.last())
        assertEquals(81, r.info!!.battery)
        assertEquals("login; start 2; delete; start 0; face 412345; set 1", send("old-installed").band)
        val wrong = send("old-normal", ByteArray(16))
        assertTrue("${wrong.error}", "key does not fit" in wrong.error!!.message!!)
        assertEquals("a watch that does not say its version", "login; start 0; face 412345; set 1", send("mute-normal").band)
    }

    @Test fun replacesTheOldOne() = assertEquals("login; start 2; delete; start 0; face 412345; set 1", send("installed").band)

    @Test fun goesOnWhereItStoppedAndWaitsForTheBand() {
        val r = send("slow")
        assertEquals("login; start 0; face 412345; set 0; set 0; set 1", r.band)
        assertEquals(true, r.done)
        assertNull("it does not say", r.info!!.free)
    }

    @Test fun refusals() {
        for ((mode, text) in listOf("keeps" to "Choose another watchface", "full" to "is full: this watchface needs", "low" to "battery", "many" to "too many", "busy" to "is busy", "nospace" to "are free")) {
            val r = send(mode)
            assertTrue("$mode: ${r.error}", r.error is BandRefused && text in r.error.message!!)
            assertFalse(r.band, "face" in r.band || "Error" in r.band)
            if (mode == "nospace") assertEquals("nothing begins", "login", r.band)
        }
        val wrong = send("normal", ByteArray(16))
        assertTrue("${wrong.error}", "key does not fit" in wrong.error!!.message!!)
        assertEquals("nothing after a wrong key", "", wrong.band)
    }

    /** What happens on a hike: questions, weather below zero, waking, and a link that breaks while nobody asks. */
    @Test fun staysConnected() = walk("walk")
    @Test fun staysConnectedWithTheOldProtocol() = walk("old-walk")

    private fun walk(mode: String) {
        val process = ProcessBuilder("python3", "-I", File(System.getProperty("bandnav.root")!!, "app/src/test/python/fake_band.py").path, mode).redirectErrorStream(true).start()
        val said = process.inputStream.bufferedReader()
        val ended = java.util.concurrent.CountDownLatch(1)
        try {
            val s = Socket("127.0.0.1", said.readLine().toInt())
            val link = BandLink(s.getInputStream(), s.getOutputStream(), key, ended::countDown)
            link.login()
            assertEquals(81, link.info().battery)
            link.here(12.5, -34.25, 1_800_000_000L) // somewhere in the sea
            assertEquals(listOf("365" to false, "167000001" to true), link.faces().map { it.id to it.on })
            assertTrue(link.choose("167000001"))
            assertFalse("not there", link.choose("167000009"))
            assertTrue(link.choose("167000001"))
            val hour = 1_800_000_000L
            link.weather(Weather(Provider.OPEN_METEO, Moment(hour, -7.4, code = 601, wind = 20.0, direction = 270, pressure = 1013.0), Day(-12.0, -3.0, 601, sunrise = hour, sunset = hour + 30_000), List(30) { Moment(hour + it * 3600L, -it.toDouble(), code = 804) }, List(2) { Day(-20.0 - it, 1.0, 800) }), "Śnieżka", hour)
            assertEquals("asked again after a pause", 2, link.faces().size)
            assertEquals(1, ended.count)
            s.close()
            assertTrue("the end is told", ended.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertThrows(java.io.IOException::class.java) { link.faces() }
            assertEquals("login; here 12.5000 -34.2500; wake; set 0; wake; weather -7; days -12 -20 -21; hours" + (0 until 23).joinToString("") { " ${-it}" }, said.readText().trim())
        } finally {
            process.destroy()
        }
    }

    @Test fun rubbishAndSilence() {
        for (junk in listOf(ByteArray(0), ByteArray(5000) { 0xa5.toByte() }, ByteArray(9000).also(Random(3)::nextBytes)))
            assertThrows(EOFException::class.java) { BandLink(junk.inputStream(), ByteArrayOutputStream(), key).login() }
    }

    @Test fun keysAsPeopleCopyThem() {
        val text = key.joinToString("") { "%02x".format(it) }
        for (t in listOf(text, "0x$text", " ${text.uppercase()}\n", text.chunked(4).joinToString(" "))) assertArrayEquals(t, key, BandLink.key(t))
        for (t in listOf("", text.dropLast(1), text + "0", text.dropLast(1) + "g", "0x" + text.dropLast(2))) assertNull(t, BandLink.key(t))
        assertEquals(0xBB3D, BandLink.crc("123456789".toByteArray()))
    }
}
