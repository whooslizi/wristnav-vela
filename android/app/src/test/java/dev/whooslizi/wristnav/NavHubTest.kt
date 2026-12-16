package dev.whooslizi.wristnav

import org.junit.Assert.assertEquals
import org.junit.Test

class NavHubTest {
    private fun pick(setting: String, mod: Boolean = false, gmaps: Boolean = false, waze: Boolean = false, modUnavailable: Boolean = false) =
        NavHub.pickMode(setting, mod, gmaps, waze, modUnavailable)

    @Test fun autoPrefersWazeModThenMapsThenStockWaze() {
        assertEquals(Mode.WAZE_MOD, pick("auto", mod = true, gmaps = true, waze = true))
        assertEquals(Mode.GMAPS, pick("auto", gmaps = true, waze = true, modUnavailable = true))
        assertEquals(Mode.WAZE_OSM, pick("auto", waze = true, modUnavailable = true))
        assertEquals(Mode.NONE, pick("auto", waze = true)) // Waze Mod open but not navigating, or not answered yet
        assertEquals(Mode.NONE, pick("auto"))
    }

    @Test fun cameraAlertsOffDropsTheCameraOnlyMode() {
        assertEquals(Mode.NONE, NavHub.pickMode("auto", false, false, true, true, cameraAlerts = false))
        assertEquals(Mode.GMAPS, NavHub.pickMode("auto", false, true, false, false, cameraAlerts = false))
    }

    @Test fun settingRestrictsSource() {
        assertEquals(Mode.NONE, pick("waze", gmaps = true))
        assertEquals(Mode.NONE, pick("gmaps", mod = true, waze = true))
        assertEquals(Mode.GMAPS, pick("gmaps", gmaps = true, waze = true))
    }

    @Test fun wazeTurnCodes() {
        assertEquals("roundabout", WazeModClient.arrow(19))
        assertEquals("unknown", WazeModClient.arrow(99))
        assertEquals("police", WazeModClient.kind(1))
        assertEquals(null, WazeModClient.kind(6))
    }
}
