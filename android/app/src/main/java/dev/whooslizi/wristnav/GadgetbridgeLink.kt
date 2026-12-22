package dev.whooslizi.wristnav

import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Phone → band messages through Gadgetbridge's Intent API (Gadgetbridge PR #7204), for users without Mi Fitness.
 * Gadgetbridge opens the band app before every message, so there's no launch step. Band → phone isn't supported
 * yet (PR #7250), so `hello`/`bye` never arrive. The user must enable the Intent API for the band in Gadgetbridge.
 * Gadgetbridge drops refused messages silently: its own log says why, ours only shows what we sent.
 */
class GadgetbridgeLink(ctx: Context, private val mac: String) : Link {
    private val app = ctx.applicationContext
    private var target: String? = null

    override fun start() {
        target = installedPackage(app)
        Log.i(TAG, "start: device=$mac valid=${isMac(mac)} gadgetbridge=${target ?: "not installed"} appId=${app.packageName}")
    }

    override fun send(json: String) {
        val pkg = target ?: installedPackage(app).also { target = it }
        if (!isMac(mac) || pkg == null) {
            Log.w(TAG, "not sent: " + if (pkg == null) "Gadgetbridge isn't installed" else "no valid band MAC set")
            return
        }
        app.sendBroadcast(
            Intent(ACTION).setPackage(pkg)
                .putExtra("device", mac)
                .putExtra("appId", app.packageName) // the band app's package is the same, by design
                .putExtra("payload", json)
        )
        Log.i(TAG, "sent to $pkg: $json")
    }

    override fun stop() {}

    companion object {
        private const val TAG = "GadgetbridgeLink"
        // Release, then nightly builds (their applicationIdSuffix values in Gadgetbridge's build.gradle.kts).
        val PACKAGES = listOf(
            "nodomain.freeyourgadget.gadgetbridge",
            "nodomain.freeyourgadget.gadgetbridge.nightly",
            "nodomain.freeyourgadget.gadgetbridge.nightly_nopebble",
        )
        private const val ACTION = "nodomain.freeyourgadget.gadgetbridge.command.SEND_WATCH_APP_MESSAGE"
        private val MAC = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")

        fun isMac(s: String) = MAC.matches(s)

        /** The first installed Gadgetbridge build, or null. */
        fun installedPackage(ctx: Context): String? =
            PACKAGES.firstOrNull { runCatching { ctx.packageManager.getPackageInfo(it, 0) }.isSuccess }

        /** "aa-bb-cc-dd-ee-ff" or "aabbccddeeff" → "AA:BB:CC:DD:EE:FF"; anything else is returned trimmed and upper-cased. */
        fun normalizeMac(s: String): String {
            val hex = s.trim().uppercase().replace(Regex("[^0-9A-F]"), "")
            return if (hex.length == 12) hex.chunked(2).joinToString(":") else s.trim().uppercase()
        }
    }
}
