package dev.bandnav.phone

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** The message is a sentence for the user. */
class DownloadException(message: String) : Exception(message)

/** The file changed on the server since the download began. */
class ChangedException : Exception()

/** The server answered with an error. The message never has the address, which can carry a token. */
class HttpException(val code: Int, val body: String = "") : IOException("HTTP $code")

/** One version of a file on the server. */
class Remote(val url: String, val bytes: Long, val etag: String?, val md5: String)

/** Requests carry the name of the file and "BandNav/1.0", nothing else. */
class Downloader(private val allowed: (URL) -> Boolean = { it.protocol == "https" && it.host == HOST && it.port in setOf(-1, 443) }) {
    @Volatile private var current: HttpURLConnection? = null

    @Volatile private var aborted = false

    /** Ends a request that waits for the network, and refuses new ones. */
    fun abort() { aborted = true; current?.disconnect() }

    fun text(url: String, limit: Int, headers: Map<String, String> = emptyMap()): String = open(url, headers = headers + ("Accept-Encoding" to "gzip")).use2 { c ->
        if (c.responseCode != 200) throw HttpException(c.responseCode, runCatching { c.errorStream?.let { c.read(it, 2000) } }.getOrNull().orEmpty())
        c.read(c.inputStream, limit)
    }

    private fun HttpURLConnection.read(from: InputStream, limit: Int): String = (if (contentEncoding == "gzip") GZIPInputStream(from) else from).use { input ->
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 14)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            bytes.write(buffer, 0, n)
            if (bytes.size() > limit) throw IOException("the answer is too long")
        }
        String(bytes.toByteArray())
    }

    /** Follows "latest" to the file of that day, so that a download can go on tomorrow. */
    fun find(url: String): Remote {
        val c = open(url, "HEAD")
        try {
            if (c.responseCode != 200 || c.contentLengthLong <= 0) throw HttpException(c.responseCode)
            val found = c.url.toString()
            val md5 = text("$found.md5", 1000).trim().substringBefore(' ').lowercase()
            if (!md5.matches(Regex("[0-9a-f]{32}"))) throw DownloadException("The checksum of this region is missing. Try again later.")
            return Remote(found, c.contentLengthLong, c.getHeaderField("ETag"), md5)
        } finally {
            c.disconnect()
        }
    }

    /** Goes on where part ends. Throws IOException when the connection is lost; then part keeps what has arrived. */
    fun fetch(remote: Remote, part: File, progress: (Long) -> Unit, cancelled: () -> Boolean) {
        if (part.length() > remote.bytes) part.delete()
        val from = part.length()
        if (from == remote.bytes) return
        open(remote.url, from = from, etag = remote.etag).use2 { c ->
            val append = when (c.responseCode) {
                206 -> if (c.getHeaderField("Content-Range")?.startsWith("bytes $from-") == true) true else throw IOException("wrong range")
                200 -> false
                404, 410, 412, 416 -> throw ChangedException()
                else -> throw HttpException(c.responseCode)
            }
            if (!append && c.contentLengthLong != remote.bytes) throw ChangedException()
            var done = if (append) from else 0
            FileOutputStream(part, append).use { out ->
                c.inputStream.use { input ->
                    val buffer = ByteArray(1 shl 16)
                    while (!cancelled()) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (done + n > remote.bytes) throw ChangedException()
                        out.write(buffer, 0, n)
                        done += n
                        progress(done)
                    }
                }
            }
            if (!cancelled() && done < remote.bytes) throw IOException("the connection ended early")
        }
    }

    private fun <T> HttpURLConnection.use2(work: (HttpURLConnection) -> T): T = try {
        work(this)
    } finally {
        current = null
        disconnect()
    }

    private fun open(url: String, method: String = "GET", from: Long = 0, etag: String? = null, headers: Map<String, String> = emptyMap()): HttpURLConnection {
        var at = URL(url)
        repeat(5) {
            if (!allowed(at)) throw IOException("not an allowed address")
            val c = at.openConnection() as HttpURLConnection
            current = c
            if (aborted) throw IOException("stopped")
            c.instanceFollowRedirects = false
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "BandNav/1.0")
            c.setRequestProperty("Accept-Encoding", "identity")
            for ((k, v) in headers) c.setRequestProperty(k, v)
            if (from > 0) {
                c.setRequestProperty("Range", "bytes=$from-")
                if (etag != null) c.setRequestProperty("If-Range", etag)
            }
            if (c.responseCode !in setOf(301, 302, 303, 307, 308)) return c
            val next = c.getHeaderField("Location") ?: throw IOException("a redirect without an address")
            c.disconnect()
            at = URL(at, next)
        }
        throw IOException("too many redirects")
    }

    companion object {
        const val HOST = "download.geofabrik.de"
        const val INDEX = "https://$HOST/index-v1.json"
    }
}

fun md5(file: File, cancelled: () -> Boolean): String {
    val digest = MessageDigest.getInstance("MD5")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 18)
        while (!cancelled()) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
