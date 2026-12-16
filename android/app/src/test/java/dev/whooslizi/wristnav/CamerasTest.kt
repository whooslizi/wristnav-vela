package dev.whooslizi.wristnav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CamerasTest {
    private val overpass = """
        {"elements":[
          {"type":"node","id":1,"lat":10.0,"lon":106.0,"tags":{"highway":"speed_camera","maxspeed":"60","direction":"N"}},
          {"type":"node","id":2,"lat":10.1,"lon":106.1,"tags":{"enforcement":"traffic_signals"}},
          {"type":"node","id":3,"lat":10.2,"lon":106.2},
          {"type":"node","id":4,"lat":10.3,"lon":106.3,"tags":{"highway":"traffic_signals"}},
          {"type":"relation","id":9,"tags":{"type":"enforcement","enforcement":"maxspeed","maxspeed":"30 mph"},
           "members":[{"type":"node","ref":3,"role":"device"},{"type":"node","ref":4,"role":"from"}]}
        ]}
    """.trimIndent()

    @Test fun parsesNodesAndRelations() {
        val cams = Osm.parse(overpass).associateBy { it.id }
        assertEquals(3, cams.size)
        assertEquals(Camera(1, 10.0, 106.0, "speed", 60, 0.0), cams[1])
        assertEquals("red", cams[2]!!.kind)
        assertEquals(48, cams[3]!!.limit) // from the relation, mph → km/h
    }

    @Test fun tagHelpers() {
        assertEquals(50, Osm.maxspeed("50"))
        assertNull(Osm.maxspeed("signals"))
        assertEquals(90.0, Osm.direction("90")!!, 0.0)
        assertEquals(225.0, Osm.direction("sw")!!, 0.0)
        assertNull(Osm.direction("forward"))
    }

    // A camera ~200 m north of the origin.
    private val north = Camera(1, 10.0018, 106.0, "speed", 60, null)

    @Test fun matchesOnlyCamerasAhead() {
        val m = CameraMatcher(listOf(north))
        val a = m.update(10.0, 106.0, 0.0)!!
        assertEquals("osm:1", a.id)
        assertEquals(200.0, a.dist.toDouble(), 5.0)
        assertNull(CameraMatcher(listOf(north)).update(10.0, 106.0, 180.0)) // driving away
        assertNull(CameraMatcher(listOf(north)).update(9.99, 106.0, 0.0)) // too far
    }

    @Test fun respectsCameraDirectionAndKeepsLastHeading() {
        assertNull(CameraMatcher(listOf(north.copy(dir = 180.0))).update(10.0, 106.0, 0.0))
        val m = CameraMatcher(listOf(north))
        assertNull(m.update(10.0, 106.0, null)) // no heading yet
        m.update(10.0, 106.0, 0.0)
        assertEquals("osm:1", m.update(10.0005, 106.0, null)?.id) // stopped at a light: heading kept
    }
}
