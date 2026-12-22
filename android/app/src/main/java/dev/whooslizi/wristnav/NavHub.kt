package dev.whooslizi.wristnav

import android.content.Context
import android.content.Intent
import android.util.Log

/** Where the session's turns (and cameras) come from. */
enum class Mode { NONE, WAZE_MOD, GMAPS, WAZE_OSM }

object Prefs {
    const val SOURCE_AUTO = "auto"
    const val SOURCE_WAZE = "waze"
    const val SOURCE_GMAPS = "gmaps"

    private fun sp(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun source(ctx: Context): String = sp(ctx).getString("source", SOURCE_AUTO) ?: SOURCE_AUTO
    fun turn1(ctx: Context): Int = sp(ctx).getInt("turn1", 200)
    fun turn2(ctx: Context): Int = sp(ctx).getInt("turn2", 50)
    fun logNotifications(ctx: Context): Boolean = sp(ctx).getBoolean("log", false)
    fun transport(ctx: Context): String = sp(ctx).getString("transport", TRANSPORT_GADGETBRIDGE) ?: TRANSPORT_GADGETBRIDGE
    fun gadgetbridgeMac(ctx: Context): String = sp(ctx).getString("gb_mac", "") ?: ""
    fun cameraAlerts(ctx: Context): Boolean = sp(ctx).getBoolean("cams", true)

    const val TRANSPORT_MI_FITNESS = "mifitness"
    const val TRANSPORT_GADGETBRIDGE = "gadgetbridge"

    fun set(ctx: Context, source: String, turn1: Int, turn2: Int, log: Boolean, transport: String, gbMac: String, cams: Boolean) =
        sp(ctx).edit().putString("source", source).putInt("turn1", turn1).putInt("turn2", turn2).putBoolean("log", log)
            .putString("transport", transport).putString("gb_mac", gbMac).putBoolean("cams", cams).apply()
}

/**
 * Inputs from the notification listener and Waze Mod, and the one place that starts/stops a navigation session.
 * Main thread only.
 */
object NavHub {
    var gmaps: NavState? = null
    var wazeRunning = false
    var wazeMod: NavState? = null
    var wazeModStatus: WazeModClient.Status? = null
    var mode = Mode.NONE
        private set
    var service: NavService? = null

    fun update(ctx: Context) {
        val modUnavailable = wazeModStatus != null && wazeModStatus != WazeModClient.Status.ACTIVE
        mode = pickMode(Prefs.source(ctx), wazeMod != null, gmaps != null, wazeRunning, modUnavailable, Prefs.cameraAlerts(ctx))
        val svc = service
        when {
            mode == Mode.NONE -> svc?.stopSelf()
            svc != null -> svc.refresh()
            else -> try {
                ctx.startForegroundService(Intent(ctx, NavService::class.java))
            } catch (e: IllegalStateException) {
                // ForegroundServiceStartNotAllowedException on Android 12+ if the system didn't exempt us.
                Log.e("NavHub", "can't start navigation service", e)
            }
        }
    }

    /** [wazeModUnavailable]: we know the mod isn't usable (stock Waze, no consent, disconnected), not just "not answered yet". */
    fun pickMode(
        setting: String, wazeModNav: Boolean, gmapsNav: Boolean, wazeRunning: Boolean, wazeModUnavailable: Boolean,
        cameraAlerts: Boolean = true,
    ): Mode {
        val wazeOk = setting != Prefs.SOURCE_GMAPS
        val gmapsOk = setting != Prefs.SOURCE_WAZE
        return when {
            wazeOk && wazeModNav -> Mode.WAZE_MOD
            gmapsOk && gmapsNav -> Mode.GMAPS
            // Stock Waze: no turns, only OSM cameras while it's open, so nothing to show with camera alerts off.
            wazeOk && wazeRunning && wazeModUnavailable && cameraAlerts -> Mode.WAZE_OSM
            else -> Mode.NONE
        }
    }
}
