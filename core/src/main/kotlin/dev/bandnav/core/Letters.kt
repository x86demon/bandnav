package dev.bandnav.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer

/** A picture with transparency, one ARGB value for each pixel. */
public class Picture(public val w: Int, public val h: Int, public val argb: IntArray) {
    init { require(argb.size == w * h) { "wrong picture size" } }
}

/** Reads PNG files and writes text. The phone and the tests on a PC do it each in their own way. */
public interface Pen {
    public fun read(png: ByteArray): Picture
    /** The width of a text without any space around it. */
    public fun width(text: String, size: Int): Float
    /** The text on a clear ground: it begins 1 pixel from the left, and its base line is at the given height. */
    public fun write(text: String, size: Int, colour: Int, w: Int, h: Int, base: Int): Picture
}

/** Pictures as the Redmi Watch 4 reads them: up to 256 colours, then runs of equal bytes. */
public object Rle {
    public fun encode(p: Picture): ByteArray {
        val pixels = few(p.argb)
        val colours = pixels.distinct().sorted()
        val index = colours.withIndex().associate { it.value to it.index }
        val raw = ByteBuffer.allocate(COLOURS * 4 + pixels.size).order(ByteOrder.LITTLE_ENDIAN)
        for (c in colours) raw.putInt(c)
        raw.moveTo(COLOURS * 4)
        for (c in pixels) raw.put(index.getValue(c).toByte())
        val out = ByteArrayOutputStream()
        val head = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt(10 or (p.w shl 10) or (p.h shl 21)).putInt(0x5AA521E0).putInt((raw.capacity() shl 4) or 1)
        out.write(head.array())
        pack(raw.array(), out)
        return out.toByteArray()
    }

    /** A run of 3 and more: its length and the byte. Others: 128 + how many, and the bytes. */
    private fun pack(raw: ByteArray, out: ByteArrayOutputStream) {
        fun run(from: Int): Int { var n = 1; while (n < 127 && from + n < raw.size && raw[from + n] == raw[from]) n++; return n }
        var i = 0
        while (i < raw.size) {
            val n = run(i)
            if (n >= 3) { out.write(n); out.write(raw[i].toInt()); i += n; continue }
            var j = i
            while (j < raw.size && j - i < 127 && run(j) < 3) j++
            out.write(128 or (j - i))
            out.write(raw, i, j - i)
            i = j
        }
    }

    /** Icons have soft edges in several colours; small differences in them cannot be seen. */
    private fun few(argb: IntArray): IntArray {
        var now = IntArray(argb.size) { if (argb[it] ushr 24 == 0) 0 else argb[it] }
        var keep = 0xFF
        while (now.asSequence().distinct().take(COLOURS + 1).count() > COLOURS) {
            keep = keep shl 1 and 0xFF
            val mask = keep * 0x01010101
            now = IntArray(argb.size) { if (argb[it] ushr 24 == 0) 0 else argb[it] and mask }
        }
        return now
    }

    private const val COLOURS = 256
}

/**
 * Small pictures side by side in a few files, for a device that takes only so many files. letters.lua shows a part of one.
 * A file is not much larger in memory than a tile of the map, because the device unpacks all of it.
 */
internal object Sheets {
    /** Larger ones stay alone: only one of them is seen at a time. */
    private const val LARGE = 128 * 128
    private const val PIXELS = 56_000
    private const val WIDTH = 1_800 // the format has 11 bits for it

    /** Which pictures stand together: letters of one size and colour, icons of one kind. */
    private fun group(name: String) = when {
        name.startsWith("word") -> "word"
        name[0].isDigit() -> name.substringBeforeLast('_')
        name[0] in "ic" -> "i"
        name[0] in "sd" -> "s"
        else -> name.substring(0, 1)
    }

    fun files(pictures: Map<String, Picture>): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        val at = ArrayList<String>()
        var n = 0
        val (small, large) = pictures.entries.partition { it.value.w * it.value.h < LARGE }
        for ((name, p) in large) out["$name.rle"] = Rle.encode(p)
        // Words of one height together, so that no space is lost.
        for (all in small.groupBy { group(it.key).let { g -> if (g == "word") g + it.value.h else g } }.values) {
            var rest = all
            while (rest.isNotEmpty()) {
                val h = rest.maxOf { it.value.h }
                var w = 0
                val now = rest.takeWhile { w += it.value.w; w == it.value.w || w <= WIDTH && w * h <= PIXELS }
                val full = now.sumOf { it.value.w }
                val sheet = IntArray(full * h)
                var x = 0
                n++
                for ((name, p) in now) {
                    for (y in 0 until p.h) p.argb.copyInto(sheet, y * full + x, y * p.w, (y + 1) * p.w)
                    at += "[\"$name\"] = { $n, $x, ${p.w}, ${p.h} }"
                    x += p.w
                }
                out["s$n.rle"] = Rle.encode(Picture(full, h, sheet))
                rest = rest.drop(now.size)
            }
        }
        out["sheets.lua"] = at.joinToString("", "return {\n", "}\n") { "  $it,\n" }.toByteArray()
        return out
    }
}

/** The letters of a device that cannot write, as pictures. letters.lua puts them together. */
internal object Letters {
    private const val NUMBERS = "0123456789.:%/-kmh"
    /** Letters of a distance. */
    private const val FAR = "0123456789.km"
    private val ALL = (33..126).map { it.toChar() }.filter { it !in "#$<=>@[\\]^_`{|}~" }.joinToString("")
    /** Stands for the sign of a degree, which has two bytes in a script. */
    private val DEGREE = 127.toChar()
    private val SIZES = listOf(20, 24, 28, 38, 48)

    /** Words that never change: size, which of the colours, and the words. A * stands for each trail. */
    private val WORDS = listOf(
        Triple(20, "faint", "Map|GPS"),
        Triple(28, "faint", "Follows route|North up|From phone"),
        Triple(28, "text", "Follows route|North up|From phone|Always on|Screen on|On|Off"),
        Triple(20, "muted", "Finish|back to the trail|climb left|descent left|height|battery|average|walked|Vibration|Tap here for the map|No marks|Red trail|Blue trail|Green trail|Yellow trail|Black trail|Turn|Top|Hut|Peak|Pass|Viewpoint|Waterfall|Spring|Shelter"),
        Triple(24, "muted", "Straight on|Turn left|Turn right|Slightly left|Slightly right|Turn back|Finish|then|Arrive"),
        Triple(24, "text", "Viewpoint|Waterfall|Spring|Shelter|here|Open the map|Straight on|Turn left|Turn right|Slightly left|Slightly right|Turn back|Finish|Red trail|Blue trail|Green trail|Yellow trail|Black trail|No marks"),
        Triple(28, "text", "Red trail|Blue trail|Green trail|Yellow trail|Black trail|No marks"),
        Triple(28, "alert", "Off route"),
        Triple(24, "alert", "Test version|Stopped last time|Map error"),
        Triple(20, "unit", "km|m|km/h|%"),
    )

    /** The pictures by name, and the script glyphs.lua. */
    fun make(theme: Theme, pen: Pen): Pair<Map<String, Picture>, ByteArray> {
        val files = LinkedHashMap<String, Picture>()
        val base = listOf("text" to theme.text, "muted" to theme.muted, "alert" to theme.alert, "unit" to theme.unit, "faint" to theme.faint)
        val trails = theme.trails.map { it.key.key to it.value }
        val colours = (base + trails).map { it.second }.distinct()
        fun number(c: Int) = colours.indexOf(c) + 1
        fun picture(text: String, size: Int, colour: Int, w: Int) = pen.write(shown(text), size, colour, w, size * 4 / 3 + 2, size * 11 / 10)
        fun advance(text: String, size: Int) = Math.round(pen.width(shown(text), size))

        val sets = linkedMapOf<Pair<Int, Int>, String>()
        fun add(size: Int, colour: Int, letters: String) { sets.merge(size to colour, letters) { a, b -> (a + b).toSet().joinToString("") } }
        // The letters of one size and colour share a file. A letter that is missing here has another colour.
        add(24, theme.text, ALL); add(24, theme.muted, "$FAR:-h"); add(24, theme.alert, ALL)
        add(20, theme.muted, "$ALL$DEGREE"); add(20, theme.alert, ALL)
        add(28, theme.text, NUMBERS); add(28, theme.muted, FAR)
        add(38, theme.text, "0123456789-$DEGREE")
        add(48, theme.text, "$FAR:-"); add(48, theme.muted, FAR)
        for ((key, letters) in sets) for (c in letters) {
            val (size, colour) = key
            files["${size}_${number(colour)}_${c.code}"] = picture("$c", size, colour, advance("$c", size) + 2)
        }
        val words = ArrayList<String>()
        fun word(text: String, size: Int, colour: Int) {
            val w = advance(text, size)
            words += "[\"${size}_${number(colour)}_$text\"] = { ${words.size}, $w }"
            files["word${words.size - 1}"] = picture(text, size, colour, w + 2)
        }
        for ((size, colour, all) in WORDS) for (text in all.split('|')) word(text, size, base.toMap().getValue(colour))
        for ((name, colour) in trails) word(if (name == "none") "No marks" else name.replaceFirstChar { it.uppercase() } + " trail", 20, colour)
        val lua = listOf(
            "sizes = { ${SIZES.joinToString()} }", "main = \"24_${number(theme.text)}\"",
            "theme = { bg = \"${hex(theme.bg)}\", text = \"${hex(theme.text)}\", muted = \"${hex(theme.muted)}\", alert = \"${hex(theme.alert)}\", card = \"${hex(theme.card)}\" }",
            "colours = { ${colours.joinToString { "[\"${hex(it)}\"] = ${number(it)}" }} }",
            "wide = { ${SIZES.joinToString { s -> "[$s] = { ${(ALL + DEGREE).map { c -> "[${c.code}] = ${advance("$c", s)}" }.joinToString()} }" }} }",
            "has = { ${sets.entries.joinToString { (k, v) -> "[\"${k.first}_${number(k.second)}\"] = ${TrailmapLua.quoted(v)}" }} }",
            "words = { ${words.joinToString()} }",
        )
        return files to lua.joinToString("", "return {\n", "}\n") { "  $it,\n" }.toByteArray()
    }

    private fun shown(text: String) = text.replace(DEGREE, '°')

    /** The same text in plain Latin letters: "Luční bouda" becomes "Lucni bouda". Works on a whole script, where such letters are only in names. */
    fun plain(text: String): String {
        val out = StringBuilder()
        for (c in Normalizer.normalize(text, Normalizer.Form.NFD)) {
            if (c.code < 128) out.append(c)
            else if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) out.append(OTHERS[c.lowercaseChar()]?.let { if (c.isUpperCase()) it.replaceFirstChar { f -> f.uppercase() } else it } ?: PLAIN[c] ?: "")
        }
        return out.toString()
    }

    private val PLAIN = mapOf('–' to "-", '—' to "-", '’' to "'", '‘' to "'", 'ʼ' to "'", '„' to "'", '“' to "'", '”' to "'", '…' to "...", ' ' to " ")
    // Cyrillic й and ї lose their marks before this.
    private val OTHERS = mapOf(
        'ł' to "l", 'đ' to "d", 'ø' to "o", 'ß' to "ss", 'æ' to "ae", 'œ' to "oe", 'ı' to "i", 'þ' to "th", 'ð' to "d", 'ħ' to "h",
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'ґ' to "g", 'д' to "d", 'е' to "e", 'є' to "ie", 'ж' to "zh", 'з' to "z", 'и' to "y", 'і' to "i", 'к' to "k", 'л' to "l", 'м' to "m",
        'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y",
        'ь' to "", 'э' to "e", 'ю' to "iu", 'я' to "ia",
        'α' to "a", 'β' to "v", 'γ' to "g", 'δ' to "d", 'ε' to "e", 'ζ' to "z", 'η' to "i", 'θ' to "th", 'ι' to "i", 'κ' to "k", 'λ' to "l", 'μ' to "m", 'ν' to "n", 'ξ' to "x", 'ο' to "o",
        'π' to "p", 'ρ' to "r", 'σ' to "s", 'ς' to "s", 'τ' to "t", 'υ' to "y", 'φ' to "f", 'χ' to "ch", 'ψ' to "ps", 'ω' to "o",
    )
}
