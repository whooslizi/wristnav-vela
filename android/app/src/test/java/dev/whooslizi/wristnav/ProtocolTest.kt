package dev.whooslizi.wristnav

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    private val full = NavState(
        Source.GMAPS, arrow = "right", dist = 180, street = "Nguyễn Huệ", eta = "14:32",
        remainDist = 5400, remainTime = 780, alert = Alert("speed", 290, 60, "osm", "osm:1"),
    )

    @Test fun navMessageMatchesSpec() {
        val o = JSONObject(Protocol.nav(full, "cam1"))
        assertEquals(1, o.getInt("v"))
        assertEquals("nav", o.getString("type"))
        assertEquals("Nguyễn Huệ", o.getString("street"))
        assertEquals(780, o.getJSONObject("remain").getInt("time"))
        assertEquals(60, o.getJSONObject("alert").getInt("limit"))
        assertEquals("cam1", o.getString("vib"))
    }

    @Test fun unknownFieldsAreLeftOut() {
        val o = JSONObject(Protocol.nav(NavState(Source.WAZE), null))
        assertFalse(o.has("arrow"))
        assertFalse(o.has("remain"))
        assertFalse(o.has("vib"))
    }

    @Test fun longStreetIsShortenedToFit() {
        val json = Protocol.nav(full.copy(street = "Đường Nguyễn Văn Linh ".repeat(10)), "cam2")
        assertTrue(json.toByteArray().size <= Protocol.MAX_BYTES)
        assertTrue(JSONObject(json).getString("street").startsWith("Đường"))
    }

    @Test fun bandType() {
        assertEquals("hello", Protocol.bandType("""{"v":1,"type":"hello"}""".toByteArray()))
        assertNull(Protocol.bandType("junk".toByteArray()))
    }

    @Test fun turnVibrationsFireOncePerThreshold() {
        val p = VibPlanner(200, 50)
        val turn = NavState(Source.GMAPS, arrow = "left", street = "A")
        assertNull(p.next(turn.copy(dist = 400)))
        assertEquals("turn1", p.next(turn.copy(dist = 190)))
        assertNull(p.next(turn.copy(dist = 120)))
        assertEquals("turn2", p.next(turn.copy(dist = 40)))
        assertNull(p.next(turn.copy(dist = 10)))
        // Next manoeuvre starts over.
        assertEquals("turn1", p.next(turn.copy(arrow = "right", dist = 150)))
    }

    @Test fun cameraWinsAndRepeatsForANewCamera() {
        val p = VibPlanner(200, 50)
        val s = NavState(Source.WAZE, arrow = "left", dist = 150, alert = Alert("speed", 280, null, "waze", "waze:speed"))
        assertEquals("cam1", p.next(s))
        assertNull(p.next(s)) // the turn1 that was due at the same time is swallowed
        assertEquals("cam2", p.next(s.copy(alert = s.alert!!.copy(dist = 90))))
        // Same id, distance jumps back up: a second camera of the same kind.
        assertEquals("cam1", p.next(s.copy(alert = s.alert.copy(dist = 290))))
    }

    @Test fun strongerVibration() {
        assertEquals("cam1", VibPlanner.stronger("turn2", "cam1"))
        assertEquals("turn1", VibPlanner.stronger(null, "turn1"))
    }
}
