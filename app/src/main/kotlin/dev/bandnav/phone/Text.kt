package dev.bandnav.phone

import dev.bandnav.core.FacePacker
import dev.bandnav.core.Trail
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

fun megabytes(bytes: Long): String = when {
    bytes < 950_000 -> "${(bytes / 1000.0).roundToInt()} KB"
    bytes < 9_950_000 -> "%.1f MB".format(Locale.ENGLISH, bytes / 1e6)
    bytes < 995_000_000 -> "${(bytes / 1e6).roundToInt()} MB"
    else -> "%.1f GB".format(Locale.ENGLISH, bytes / 1e9)
}

fun kilometres(metres: Int): String = BandRoute.oneDigit(metres / 1000.0)

fun walkingTime(seconds: Int): String {
    val m = maxOf(1, (seconds / 60.0).roundToInt())
    return if (m < 60) "$m min" else "%d h %02d".format(m / 60, m % 60)
}

private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
fun day(millis: Long): String = DAY.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

val Trail.title: String get() = if (this == Trail.NONE) "No marks" else name.lowercase().replaceFirstChar { it.uppercase() }

/** A name the watchface file can hold: one line, no invisible characters, at most 63 bytes. */
fun cleanName(name: String): String = FacePacker.trimName(name.map { if (it.isISOControl()) ' ' else it }.joinToString(""))

fun bytesLeft(name: String): Int = FacePacker.NAME_BYTES - name.toByteArray().size

/** The name of the file. Letters, digits, spaces and dashes only, so it can never point to another folder. */
fun fileName(name: String): String {
    val safe = StringBuilder()
    for (c in name.codePoints().toArray()) if (Character.isLetterOrDigit(c)) safe.appendCodePoint(c) else safe.append(if (c == '-'.code) '-' else ' ')
    return safe.trim().replace(Regex(" +"), " ").let { it.substring(0, it.offsetByCodePoints(0, minOf(40, it.codePointCount(0, it.length)))) }.trim().ifEmpty { "Hike" } + ".face"
}
