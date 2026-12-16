package dev.whooslizi.wristnav

import android.app.Notification
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/** Watches Google Maps' navigation notification and whether Waze is open. Bound by the system once access is granted. */
class NavListener : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private var waze: WazeModClient? = null
    private var gmapsKey: String? = null
    private val clearGmaps = Runnable {
        NavHub.gmaps = null
        NavHub.update(this)
    }

    override fun onListenerConnected() {
        activeNotifications?.forEach { onNotificationPosted(it) }
    }

    override fun onListenerDisconnected() {
        stopWaze()
        handler.removeCallbacks(clearGmaps)
        NavHub.gmaps = null
        NavHub.update(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        when (sbn.packageName) {
            GMAPS -> onGmaps(sbn)
            WazeModClient.WAZE -> if (isOngoing(sbn) && !NavHub.wazeRunning) {
                NavHub.wazeRunning = true
                startWaze()
                NavHub.update(this)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        when (sbn.packageName) {
            // Maps briefly removes and re-posts its notification while rerouting.
            GMAPS -> if (sbn.key == gmapsKey) handler.postDelayed(clearGmaps, GMAPS_GRACE_MS)
            WazeModClient.WAZE -> if (activeNotifications?.none { it.packageName == WazeModClient.WAZE && isOngoing(it) } != false) {
                NavHub.wazeRunning = false
                stopWaze()
                NavHub.update(this)
            }
        }
    }

    private fun onGmaps(sbn: StatusBarNotification) {
        if (!isNav(sbn)) return
        val n = sbn.notification
        val e = n.extras
        fun str(key: String) = e.getCharSequence(key)?.toString().orEmpty()
        val title = str(Notification.EXTRA_TITLE).ifEmpty { str(Notification.EXTRA_TITLE_BIG) }
        val text = str(Notification.EXTRA_TEXT)
        val sub = str(Notification.EXTRA_SUB_TEXT).ifEmpty { str(Notification.EXTRA_INFO_TEXT) }
        val big = str(Notification.EXTRA_BIG_TEXT)
        if (Prefs.logNotifications(this)) {
            val icon = (n.getLargeIcon()?.loadDrawable(this) as? BitmapDrawable)?.bitmap?.let { b ->
                IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }.contentHashCode()
            }
            Log.i(CAPTURE_TAG, "title=[$title] text=[$text] sub=[$sub] big=[$big] iconHash=$icon")
        }
        val state = GmapsParser.parse(title, text, sub, big) ?: return
        handler.removeCallbacks(clearGmaps)
        gmapsKey = sbn.key
        NavHub.gmaps = state
        NavHub.update(this)
    }

    private fun startWaze() {
        val client = waze ?: WazeModClient(
            this,
            onStatus = { status ->
                NavHub.wazeModStatus = status
                if (status != WazeModClient.Status.ACTIVE) NavHub.wazeMod = null
                NavHub.update(this)
            },
            onSnapshot = { b ->
                NavHub.wazeMod = WazeModClient.toState(b)
                NavHub.update(this)
            },
        ).also { waze = it }
        client.bind()
    }

    private fun stopWaze() {
        waze?.unbind()
        waze = null
        NavHub.wazeMod = null
        NavHub.wazeModStatus = null
    }

    private fun isNav(sbn: StatusBarNotification) =
        sbn.notification.category == Notification.CATEGORY_NAVIGATION || isOngoing(sbn)

    private fun isOngoing(sbn: StatusBarNotification) = sbn.notification.flags and Notification.FLAG_ONGOING_EVENT != 0

    companion object {
        private const val GMAPS = "com.google.android.apps.maps"
        private const val GMAPS_GRACE_MS = 10_000L
        const val CAPTURE_TAG = "WristNavCapture"
    }
}
