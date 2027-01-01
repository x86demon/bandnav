package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Random

class ScratchTest {
    private val folder: File = Files.createTempDirectory("scratch").toFile().also { it.deleteOnExit() }

    private fun sorted(values: LongArray): LongArray = Scratch(File(folder, "a")).use { scratch ->
        val all = SortedLongs(scratch)
        for (v in values) all.add(v)
        val out = LongArray(values.size)
        var n = 0
        all.each { out[n++] = it }
        assertEquals(values.size, n)
        out
    }

    @Test fun sortsMoreThanOneRun() {
        val random = Random(5)
        for (count in intArrayOf(0, 1, 4096, 4097, 5_000_000)) {
            val values = LongArray(count) { random.nextLong() ushr if (it % 3 == 0) 45 else 1 } // many equal ones, and very large ones
            assertArrayEquals(values.sortedArray(), sorted(values))
        }
    }

    @Test fun nothingIsLeftBehind() {
        Scratch(File(folder, "b")).use { scratch ->
            val a = scratch.file()
            val b = scratch.file().zeros(100_000).mapped()
            Appender(a).use { it.int(-7); it.int(1 shl 30) }
            assertEquals(0, folder.list()!!.size)
            val read = a.mapped()
            assertEquals(-7, read.getInt(0))
            assertEquals(1 shl 30, read.getInt(4))
            assertTrue(b.limit() >= 100_000 && b.getInt(99_996) == 0)
        }
    }

    @Test fun knowsSharedAndMissingNodes() {
        Scratch(File(folder, "c")).use { scratch ->
            val ids = NodeIds(scratch)
            for (id in 1L..1000) ids.add(id * 7)
            ids.add(70)
            val table = ids.toTable()
            for (id in 1L..1000) if (id != 5L) table.put(id * 7, (id - 500).toInt() * 1_000_000, (500 - id).toInt())
            assertEquals(-1, table.find(35)) // its place never came
            assertEquals(-1, table.find(36))
            for (id in longArrayOf(1, 10, 500, 1000)) {
                val i = table.find(id * 7)
                assertEquals((id - 500).toInt() * 1_000_000, table.lat(i))
                assertEquals((500 - id).toInt(), table.lon(i))
                assertEquals(if (id == 10L) 70L else 0L, table.sharedId(i))
            }
        }
    }
}
