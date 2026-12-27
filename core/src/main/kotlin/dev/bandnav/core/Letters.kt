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

/** The letters of a device that cannot write, as pictures. letters.lua puts them together. */
internal object Letters {
    private const val NUMBERS = "0123456789.:%/-kmh"
    private val ALL = (33..126).map { it.toChar() }.filter { it !in "#$<=>@[\\]^_`{|}~" }.joinToString("")
    private val SIZES = listOf(20, 24, 28, 48)

    /** Words that never change: size, which of the colours, and the words. A * stands for each trail. */
    private val WORDS = listOf(
        Triple(20, "muted", "Straight on|Turn left|Turn right|Slightly left|Slightly right|Turn back|Finish|then|back to the trail|climb left|battery|average|No marks|Red trail|Blue trail|Green trail|Yellow trail|Black trail|Turn|Top|Hut|Peak|Pass|Viewpoint|Waterfall|Spring|Shelter|km|m|km/h|%"),
        Triple(24, "muted", "Straight on|Turn left|Turn right|Slightly left|Slightly right|Turn back|Finish|then|Arrive"),
        Triple(24, "text", "for the phone|start a hike|Viewpoint|Waterfall|Spring|Shelter|here|Open the map|Straight on|Turn left|Turn right|Slightly left|Slightly right|Turn back|Finish|Red trail|Blue trail|Green trail|Yellow trail|Black trail|No marks"),
        Triple(28, "text", "Red trail|Blue trail|Green trail|Yellow trail|Black trail|No marks"),
        Triple(28, "alert", "Off route|Phone GPS off|Waiting|Phone lost|Route is far"),
        Triple(24, "alert", "Test version|Stopped last time|Map error"),
        Triple(20, "unit", "km|m|km/h|%"),
    )

    fun files(theme: Theme, pen: Pen): Map<String, ByteArray> {
        val files = LinkedHashMap<String, ByteArray>()
        val base = listOf("text" to theme.text, "muted" to theme.muted, "alert" to theme.alert, "unit" to theme.unit)
        val trails = theme.trails.map { it.key.key to it.value }
        val colours = (base + trails).map { it.second }.distinct()
        fun number(c: Int) = colours.indexOf(c) + 1
        fun picture(text: String, size: Int, colour: Int, w: Int) = Rle.encode(pen.write(text, size, colour, w, size * 4 / 3 + 2, size * 11 / 10))
        fun advance(text: String, size: Int) = Math.round(pen.width(text, size))

        val sets = linkedMapOf<Pair<Int, Int>, String>()
        fun add(size: Int, colour: Int, letters: String) { sets.merge(size to colour, letters) { a, b -> (a + b).toSet().joinToString("") } }
        add(24, theme.text, ALL)
        add(20, theme.muted, ALL)
        for (c in listOf(theme.text, theme.muted)) { add(28, c, NUMBERS); add(48, c, NUMBERS); add(24, c, NUMBERS) }
        add(24, theme.alert, NUMBERS)
        for ((key, letters) in sets) for (c in letters) {
            val (size, colour) = key
            files["${size}_${number(colour)}_${c.code}.rle"] = picture("$c", size, colour, advance("$c", size) + 2)
        }
        val words = ArrayList<String>()
        fun word(text: String, size: Int, colour: Int) {
            val w = advance(text, size)
            words += "[\"${size}_${number(colour)}_$text\"] = { ${words.size}, $w }"
            files["word${words.size - 1}.rle"] = picture(text, size, colour, w + 2)
        }
        for ((size, colour, all) in WORDS) for (text in all.split('|')) word(text, size, base.toMap().getValue(colour))
        for ((name, colour) in trails) word(if (name == "none") "No marks" else name.replaceFirstChar { it.uppercase() } + " trail", 20, colour)
        val lua = listOf(
            "sizes = { ${SIZES.joinToString()} }", "main = \"24_${number(theme.text)}\"",
            "theme = { bg = \"${hex(theme.bg)}\", text = \"${hex(theme.text)}\", muted = \"${hex(theme.muted)}\", alert = \"${hex(theme.alert)}\", card = \"${hex(theme.card)}\" }",
            "colours = { ${colours.joinToString { "[\"${hex(it)}\"] = ${number(it)}" }} }",
            "wide = { ${SIZES.joinToString { s -> "[$s] = { ${ALL.map { c -> "[${c.code}] = ${advance("$c", s)}" }.joinToString()} }" }} }",
            "has = { ${sets.entries.joinToString { (k, v) -> "[\"${k.first}_${number(k.second)}\"] = ${TrailmapLua.quoted(v)}" }} }",
            "words = { ${words.joinToString()} }",
        )
        files["glyphs.lua"] = lua.joinToString("", "return {\n", "}\n") { "  $it,\n" }.toByteArray()
        return files
    }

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
