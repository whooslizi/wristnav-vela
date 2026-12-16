package dev.whooslizi.wristnav

import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Phone → band messages through Gadgetbridge's Intent API (Gadgetbridge PR #7204), for users without Mi Fitness.
 * Gadgetbridge opens the band app before every message, so there's no launch step. Band → phone isn't supported
 * yet (PR #7250), so `hello`/`bye` never arrive. The user must enable the Intent API for the band in Gadgetbridge.
 */
class GadgetbridgeLink(ctx: Context, private val mac: String) : Link {
    private val app = ctx.applicationContext

    override fun start() {
        if (!isMac(mac)) Log.w(TAG, "no valid band MAC set for Gadgetbridge")
    }

    override fun send(json: String) {
        if (!isMac(mac)) return
        app.sendBroadcast(
            Intent(ACTION).setPackage(PACKAGE)
                .putExtra("device", mac)
                .putExtra("appId", app.packageName) // the band app's package is the same, by design
                .putExtra("payload", json)
        )
    }

    override fun stop() {}

    companion object {
        private const val TAG = "GadgetbridgeLink"
        const val PACKAGE = "nodomain.freeyourgadget.gadgetbridge"
        private const val ACTION = "nodomain.freeyourgadget.gadgetbridge.command.SEND_WATCH_APP_MESSAGE"
        private val MAC = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")

        fun isMac(s: String) = MAC.matches(s)

        /** "aa-bb-cc-dd-ee-ff" or "aabbccddeeff" → "AA:BB:CC:DD:EE:FF"; anything else is returned trimmed and upper-cased. */
        fun normalizeMac(s: String): String {
            val hex = s.trim().uppercase().replace(Regex("[^0-9A-F]"), "")
            return if (hex.length == 12) hex.chunked(2).joinToString(":") else s.trim().uppercase()
        }
    }
}
