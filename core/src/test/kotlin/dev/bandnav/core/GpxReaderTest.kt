package dev.bandnav.core

import org.junit.Assert.*
import org.junit.Test

class GpxReaderTest {
    private fun read(xml: String) = GpxReader.read(xml.byteInputStream())
    private fun gpx(body: String) = read("<?xml version=\"1.0\"?><gpx xmlns=\"http://www.topografix.com/GPX/1/1\" version=\"1.1\">$body</gpx>")
    private fun refused(message: String, read: () -> Unit) {
        val e = assertThrows(GpxException::class.java) { read() }
        assertTrue(e.message, message in e.message!!)
    }

    private val two = "<trkpt lat='50.1' lon='15.1'/><trkpt lat='50.2' lon='15.2'/>"

    @Test fun joinsSegmentsInOrder() {
        val g = gpx("<trk><name> Izery &amp; more </name><trkseg><trkpt lat='50' lon='15'><ele>1.5e2</ele></trkpt></trkseg><trkseg><trkpt lat='5.01E1' lon='15'/></trkseg></trk>")
        assertEquals("Izery & more", g.name)
        assertEquals(listOf(GpxPoint(50.0, 15.0, 150.0), GpxPoint(50.1, 15.0, null)), g.points)
    }

    @Test fun readsRoutePoints() = assertEquals(2, gpx("<rte><rtept lat='50' lon='15'/><rtept lat='51' lon='-15.5'/></rte>").points.size)

    @Test fun takesTheNameOfTheTrackBeforeOthers() {
        val wpt = "<wpt lat='1' lon='1'><name>Hut</name></wpt>"
        assertEquals("T", gpx("<metadata><name>M</name></metadata>$wpt<trk><name>T</name><trkseg>$two</trkseg></trk>").name)
        assertEquals("M", gpx("<metadata><name>M</name></metadata>$wpt<trk><trkseg>$two</trkseg></trk>").name)
        assertNull(gpx("$wpt<trk><name> </name><trkseg>$two</trkseg></trk>").name)
    }

    @Test fun readsPrefixedTags() =
        assertEquals(2, read("<g:gpx xmlns:g='x'><g:trk><g:trkseg><g:trkpt lat='1' lon='1'/><g:trkpt lat='2' lon='1'/></g:trkseg></g:trk></g:gpx>").points.size)

    @Test fun badHeightsCountAsMissing() =
        assertEquals(listOf(null, null, null), gpx(listOf("", "NaN", "12f").withIndex().joinToString("") { (i, e) -> "<rtept lat='1$i' lon='1'><ele>$e</ele></rtept>" }).points.map { it.ele })

    @Test fun explainsWhatIsWrong() {
        refused("no route") { gpx("") }
        refused("only one point") { gpx("<trkpt lat='50' lon='15'/>") }
        refused("only one point") { gpx("<trkpt lat='50' lon='15'/><trkpt lat='50' lon='15'/>") }
        refused("not a GPX") { read("<kml/>") }
        refused("not a GPX") { read("hello") }
        refused("not a GPX") { read("") }
        refused("not complete") { read("<gpx><trk><trkseg>$two<trkpt lat='50.3'") }
        for (bad in listOf("lat='91' lon='15'", "lat='x' lon='15'", "lon='15'", "lat='NaN' lon='15'")) refused("valid position") { gpx("<trkpt $bad/>") }
    }

    @Test fun refusesDoctypeAndEntities() {
        refused("DOCTYPE") { read("<!DOCTYPE gpx [<!ENTITY a 'aaaa'>]><gpx><trk><name>&a;</name></trk></gpx>") }
        refused("DOCTYPE") { read("<!DOCTYPE gpx SYSTEM 'file:///etc/hostname'><gpx/>") }
        refused("DOCTYPE") { read("<!DOCTYPE gpx [<!ENTITY a SYSTEM 'file:///etc/hostname'>]><gpx>&a;</gpx>") }
    }

    @Test fun refusesTooManyPoints() = refused("too many") { read("<gpx>" + "<trkpt lat='1' lon='1'/>".repeat(200_001)) }
}
