package dev.bandnav.phone

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import kotlin.concurrent.thread

class DownloaderTest {
    private val content = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val asked = ArrayList<String>()
    private var answer: (String) -> Pair<String, ByteArray> = { "404 Not Found" to ByteArray(0) }
    private val socket = ServerSocket(0)
    private val base = "http://localhost:${socket.localPort}"
    private val part = File.createTempFile("part", ".pbf").apply { delete() }
    private val downloader = Downloader { it.host == "localhost" }

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) runCatching {
                socket.accept().use { s ->
                    val lines = s.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.toList() }
                    val request = lines.joinToString("\n")
                    synchronized(asked) { asked += request }
                    val (head, body) = answer(request)
                    s.getOutputStream().run { write("HTTP/1.1 $head\r\nConnection: close\r\n\r\n".toByteArray()); if (!request.startsWith("HEAD")) write(body); flush() }
                }
            }
        }
    }

    @After fun close() { socket.close(); part.delete() }

    private fun fetch(cancelled: () -> Boolean = { false }) = downloader.fetch(Remote("$base/a.pbf", content.size.toLong(), "\"1\"", ""), part, {}, cancelled)

    @Test fun followsLatestToTheFileOfTheDay() {
        val sum = "0123456789abcdef0123456789abcdef"
        answer = { r ->
            if ("/latest.pbf" in r) "307 Temporary Redirect\r\nLocation: /day.pbf" to ByteArray(0)
            else if (".md5" in r) "200 OK\r\nContent-Length: 45" to "$sum  latest.pbf\n".toByteArray()
            else "200 OK\r\nETag: \"7\"\r\nContent-Length: 1234" to ByteArray(0)
        }
        val r = downloader.find("$base/latest.pbf")
        assertEquals(listOf("$base/day.pbf", 1234L, "\"7\"", sum), listOf(r.url, r.bytes, r.etag, r.md5))
        // Nothing about the phone or the user goes out.
        val names = asked.flatMap { it.lines().drop(1) }.map { it.substringBefore(':') }.toSet()
        assertEquals(setOf("User-Agent", "Accept-Encoding", "Host", "Connection", "Accept"), names)
        assertTrue(asked.all { "User-Agent: BandNav/1.0" in it })
    }

    @Test fun goesOnAfterABrokenConnection() {
        answer = { "200 OK\r\nContent-Length: ${content.size}" to content.copyOf(100_000) }
        assertThrows(IOException::class.java) { fetch() }
        assertEquals(100_000L, part.length())
        answer = { "206 Partial Content\r\nContent-Range: bytes 100000-299999/300000" to content.copyOfRange(100_000, 300_000) }
        fetch()
        assertTrue("Range: bytes=100000-" in asked.last() && "If-Range: \"1\"" in asked.last())
        assertArrayEquals(content, part.readBytes())
        val before = asked.size
        fetch() // complete, so nothing is asked
        assertEquals(before, asked.size)
    }

    @Test fun startsAgainWhenTheFileChanged() {
        part.writeBytes(ByteArray(1000))
        answer = { "200 OK\r\nContent-Length: ${content.size}" to content }
        fetch()
        assertArrayEquals(content, part.readBytes())
        part.writeBytes(ByteArray(1000))
        answer = { "200 OK\r\nContent-Length: 5" to ByteArray(5) }
        assertThrows(ChangedException::class.java) { fetch() }
        answer = { "404 Not Found" to ByteArray(0) }
        assertThrows(ChangedException::class.java) { fetch() }
    }

    @Test fun stopsWhenCancelled() {
        answer = { "200 OK\r\nContent-Length: ${content.size}" to content }
        fetch { part.length() > 0 }
        assertTrue(part.length() in 1 until content.size)
    }

    @Test fun onlyGeofabrikOverHttps() {
        val real = Downloader()
        for (url in listOf("http://download.geofabrik.de/x", "https://example.org/x", "https://download.geofabrik.de.example.org/x"))
            assertThrows(url, IOException::class.java) { real.text(url, 10) }
        answer = { "302 Found\r\nLocation: http://127.0.0.1:${socket.localPort}/x" to ByteArray(0) }
        assertThrows(IOException::class.java) { downloader.text("$base/x", 10) }
        answer = { "200 OK" to ByteArray(100) }
        assertThrows(IOException::class.java) { downloader.text("$base/x", 10) }
    }
}
