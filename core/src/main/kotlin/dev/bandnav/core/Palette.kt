package dev.bandnav.core

/**
 * The best few colours for a picture. Map pictures have a handful of flat colours and many mixtures at the edges of lines,
 * so the set of colours is split where it varies most, and flat colours are kept exactly.
 */
internal class Palette private constructor(val colours: IntArray, private val indexOf: Map<Int, Int>) {
    fun index(argb: Int): Int = indexOf.getValue(argb and RGB)

    /** Colours from..to of the histogram with their sums, to split where the error is largest. */
    private class Group(private val colours: IntArray, private val counts: IntArray, val from: Int, val to: Int) {
        private val mean = DoubleArray(3)
        private val axis: Int
        val error: Double

        init {
            val spread = DoubleArray(3)
            val weight = (from until to).sumOf { counts[it].toDouble() }
            for (a in 0..2) {
                for (i in from until to) mean[a] += counts[i] * channel(colours[i], a) / weight
                for (i in from until to) spread[a] += counts[i] * (channel(colours[i], a) - mean[a]).let { it * it }
            }
            axis = (0..2).maxBy { spread[it] }
            error = spread.sum()
        }

        fun split(): List<Group> {
            val order = (from until to).sortedBy { channel(colours[it], axis) }
            val low = order.count { channel(colours[it], axis) <= mean[axis] }.coerceIn(1, order.size - 1)
            val c = order.map { colours[it] }
            val n = order.map { counts[it] }
            for (i in c.indices) { colours[from + i] = c[i]; counts[from + i] = n[i] }
            return listOf(Group(colours, counts, from, from + low), Group(colours, counts, from + low, to))
        }

        fun colour(): Int {
            val common = (from until to).maxBy { counts[it] }
            val total = (from until to).sumOf { counts[it].toLong() }
            if (counts[common] * 2L > total) return colours[common]
            return mean.fold(0) { c, v -> (c shl 8) or (v + 0.5).toInt() }
        }
    }

    companion object {
        private const val RGB = 0xFFFFFF
        private const val INVISIBLE = 3000.0 // squared error of a group in the whole picture; more colours only make the file larger

        fun of(argb: IntArray, limit: Int): Palette {
            val sorted = IntArray(argb.size) { argb[it] and RGB }.apply { sort() }
            val colours = sorted.distinct().toIntArray()
            val counts = IntArray(colours.size)
            var k = 0
            for (c in sorted) { if (c != colours[k]) k++; counts[k]++ }
            if (colours.size <= limit) return Palette(colours, colours.indices.associateBy { colours[it] })

            val groups = arrayListOf(Group(colours, counts, 0, colours.size))
            while (groups.size < limit) {
                val worst = groups.indices.maxBy { groups[it].error }
                if (groups[worst].error <= INVISIBLE) break
                groups += groups.removeAt(worst).split()
            }
            val palette = groups.map { it.colour() }.toIntArray()
            return Palette(palette, colours.asList().associateWith { c -> palette.indices.minBy { distance(palette[it], c) } })
        }

        private fun channel(c: Int, axis: Int) = (c shr (16 - 8 * axis)) and 255
        private fun distance(a: Int, b: Int) = (0..2).sumOf { (channel(a, it) - channel(b, it)).let { d -> d * d } }
    }
}
