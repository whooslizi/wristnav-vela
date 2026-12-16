package dev.whooslizi.wristnav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Sample texts are assumed formats, not captured from a phone yet (see GmapsParser's shortcut note).
class GmapsParserTest {
    @Test fun englishTurn() {
        val s = GmapsParser.parse("200 m", "Turn right onto Main St", "12 min · 5.4 km · 2:32 PM ETA", "")!!
        assertEquals("right", s.arrow)
        assertEquals(200, s.dist)
        assertEquals("Main St", s.street)
        assertEquals("14:32", s.eta)
        assertEquals(5400, s.remainDist)
        assertEquals(720, s.remainTime)
    }

    @Test fun vietnameseTurn() {
        val s = GmapsParser.parse("1,2 km", "Rẽ trái vào Nguyễn Huệ", "1 giờ 5 phút · 40 km · 15:10", "")!!
        assertEquals("left", s.arrow)
        assertEquals(1200, s.dist)
        assertEquals("Nguyễn Huệ", s.street)
        assertEquals(3900, s.remainTime)
        assertEquals("15:10", s.eta)
    }

    @Test fun specificPhrasesWin() {
        assertEquals("sharp_left", GmapsParser.parse("50 m", "Sharp left", "", "")!!.arrow)
        assertEquals("slight_right", GmapsParser.parse("50 m", "Slight right toward Exit 4", "", "")!!.arrow)
        assertEquals("uturn_left", GmapsParser.parse("50 m", "Make a U-turn", "", "")!!.arrow)
        assertEquals("fork_left", GmapsParser.parse("1 km", "Keep left", "", "")!!.arrow)
        val r = GmapsParser.parse("300 m", "At the roundabout, take the 2nd exit", "", "")!!
        assertEquals("roundabout", r.arrow)
        assertEquals(2, r.exit)
    }

    @Test fun plainStreetText() {
        val s = GmapsParser.parse("400 ft", "Hai Bà Trưng", "", "")!!
        assertEquals(122, s.dist)
        assertEquals("Hai Bà Trưng", s.street)
        assertEquals("unknown", s.arrow)
    }

    @Test fun minutesAreNotMetres() {
        assertNull(GmapsParser.meters("13 min"))
        assertEquals(1609, GmapsParser.meters("1 mi"))
    }

    @Test fun nothingNavLike() {
        assertNull(GmapsParser.parse("", "", "", ""))
        assertNull(GmapsParser.parse("Google Maps", "Downloading offline map", "", ""))
    }
}
