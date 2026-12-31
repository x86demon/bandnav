package dev.bandnav.phone

import dev.bandnav.core.Device
import dev.bandnav.core.Device.*
import dev.bandnav.core.Gps
import dev.bandnav.core.MapChoice
import org.junit.Assert.*
import org.junit.Test

class DevicesTest {
    @Test fun theDeviceOfANewRoute() {
        val all = Device.entries
        assertEquals("the connected one comes first", WATCH_6 to Reason.CONNECTED, deviceFor(WATCH_6, BAND_9, listOf(BAND_9_PRO), all))
        assertEquals("then the last choice", BAND_9 to Reason.CHOSEN, deviceFor(null, BAND_9, listOf(BAND_9_PRO), all))
        assertEquals("then the only one", BAND_9_PRO to Reason.ONLY, deviceFor(null, null, listOf(BAND_9_PRO, BAND_9_PRO), all))
        assertNull("two are a question", deviceFor(null, null, listOf(BAND_9_PRO, BAND_9), all))
        assertNull("none is a question too", deviceFor(null, null, emptyList(), all))
        val public = listOf(BAND_9_PRO)
        assertEquals("no question where there is no choice", BAND_9_PRO to Reason.ONLY, deviceFor(WATCH_6, BAND_9, emptyList(), public))
    }

    @Test fun aLookMovesToAnotherDevice() {
        val pro = Look("light", overview = false)
        val narrow = pro.on(BAND_9)
        assertEquals(listOf("Map", "Next turn", "Climb", "Ahead", "Trip"), narrow.pages().map { it.title })
        assertEquals(listOf(MapChoice.ROUTE, false, true, Gps.PHONE, Gps.PHONE), listOf(narrow.map, narrow.vibrates, narrow.weather, narrow.source, narrow.setup.gps))
        assertFalse(narrow.setup.screens.settings)
        assertEquals("and back", pro, narrow.on(BAND_9_PRO))
        assertEquals(listOf("Map", "Next turn", "Ahead", "Trip", "Settings"), narrow.on(WATCH_6).pages().map { it.title })
        assertEquals("switched on by hand it stays, and the band keeps its own answer", listOf(true, false), pro.vibrating(false).on(BAND_9).vibrating(true).on(WATCH_6).let { listOf(it.vibrates, it.on(BAND_9_PRO).vibrates) })
        assertEquals(MapChoice.NORTH, pro.copy(map = MapChoice.NORTH).on(WATCH_4).map)
        assertEquals("known to work there", listOf(true, false), listOf(pro.on(WATCH_4).vibrates, pro.on(WATCH_6).vibrates))
        assertEquals("both maps where there is a button for them", listOf(MapChoice.BOTH, MapChoice.BOTH, MapChoice.ROUTE), listOf(WATCH_4, WATCH_6, BAND_10).map { pro.on(it).map })
        assertEquals(MapChoice.BOTH, pro.on(WATCH_4).copy(map = MapChoice.BOTH).on(BAND_9_PRO).map)
        assertEquals("All 5", Look().on(BAND_10).screensText())
        assertEquals("All 6", Look().screensText())
    }

    @Test fun olderRoutesAreForTheBand9Pro() {
        assertEquals(BAND_9_PRO, json.decodeFromString<Look>("""{"scheme":"osm"}""").device)
        val watch = Look(device = WATCH_4)
        assertEquals(watch, json.decodeFromString<Look>(json.encodeToString(watch)))
    }

    @Test fun namesOfBands() {
        assertEquals(listOf(BAND_9_PRO, BAND_10, null), listOf("Xiaomi Smart Band 9 Pro A1B2", "Xiaomi Smart Band 10 00aa", "Speaker").map { Band(it, "x").device })
    }
}
