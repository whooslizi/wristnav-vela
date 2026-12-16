package dev.whooslizi.wristnav

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Runs only while a navigation session is active: keeps the process alive, sends state to the band
 * (rate-limited per docs/protocol.md) and, when the source has no cameras, matches OSM cameras against GPS.
 */
class NavService : Service(), LocationListener {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var band: Link
    private lateinit var planner: VibPlanner
    private lateinit var matcher: CameraMatcher
    private var gpsOn = false
    private var osmAlert: Alert? = null
    private var bandClosed = false

    private var pending: NavState? = null
    private var pendingVib: String? = null
    private var lastSentJson: String? = null
    private var lastSentKey: String? = null
    private var lastSentAt = 0L
    private val flushRunnable = Runnable { flush() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        goForeground()
        planner = VibPlanner(Prefs.turn1(this), Prefs.turn2(this))
        matcher = CameraMatcher(CameraStore.load(this))
        band = bandLink(this, ::onBandMessage)
        NavHub.service = this
        band.start()
        refresh()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onDestroy() {
        NavHub.service = null
        handler.removeCallbacks(flushRunnable)
        setGps(false)
        if (!bandClosed) band.send(Protocol.end())
        // Give the SDK a moment to deliver "end" before dropping the listener.
        handler.postDelayed({ band.stop() }, 1_000)
        super.onDestroy()
    }

    /** Re-reads NavHub and publishes the current state. */
    fun refresh() {
        val mode = NavHub.mode
        val cams = Prefs.cameraAlerts(this)
        val useOsm = cams && (mode == Mode.GMAPS || mode == Mode.WAZE_OSM)
        setGps(useOsm)
        if (!useOsm) osmAlert = null
        val base = when (mode) {
            Mode.WAZE_MOD -> NavHub.wazeMod
            Mode.GMAPS -> NavHub.gmaps
            Mode.WAZE_OSM -> NavState(Source.WAZE)
            Mode.NONE -> null.also { stopSelf() } // navigation ended before this service finished starting
        } ?: return
        publish(
            when {
                !cams -> base.copy(alert = null)
                useOsm -> base.copy(alert = osmAlert)
                else -> base
            }
        )
    }

    override fun onLocationChanged(loc: Location) {
        val heading = if (loc.hasBearing() && loc.speed > MIN_HEADING_SPEED) loc.bearing.toDouble() else null
        osmAlert = matcher.update(loc.latitude, loc.longitude, heading)
        refresh()
    }

    private fun onBandMessage(type: String) {
        when (type) {
            "hello" -> {
                bandClosed = false
                lastSentJson = null
                flush()
            }
            "bye" -> bandClosed = true
        }
    }

    private fun publish(s: NavState) {
        pending = s
        planner.next(s)?.let { pendingVib = VibPlanner.stronger(pendingVib, it) }
        val urgent = pendingVib != null || key(s) != lastSentKey
        val wait = lastSentAt + (if (urgent) MIN_GAP_MS else PERIOD_MS) - SystemClock.elapsedRealtime()
        handler.removeCallbacks(flushRunnable)
        if (wait <= 0) flush() else handler.postDelayed(flushRunnable, wait)
    }

    private fun flush() {
        val s = pending ?: return
        if (bandClosed) return
        val json = Protocol.nav(s, pendingVib)
        if (json == lastSentJson) return
        band.send(json)
        lastSentJson = json
        lastSentKey = key(s)
        lastSentAt = SystemClock.elapsedRealtime()
        pendingVib = null
    }

    private fun key(s: NavState) = "${s.arrow}|${s.street}|${s.alert?.kind}"

    private fun hasLocation() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun setGps(on: Boolean) {
        if (on == gpsOn) return
        val lm = getSystemService(LocationManager::class.java)
        if (on) {
            if (!hasLocation()) return
            try {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, this, Looper.getMainLooper())
                gpsOn = true
            } catch (e: SecurityException) {
                Log.w(TAG, "no location access", e)
            }
        } else {
            lm.removeUpdates(this)
            gpsOn = false
        }
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.channel_nav), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(R.string.notif_running))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return startForeground(NOTIF_ID, n)
        val device = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        try {
            startForeground(NOTIF_ID, n, if (hasLocation()) device or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else device)
        } catch (e: SecurityException) {
            // Location type refused (e.g. started from the background without "Allow all the time"): run without GPS.
            Log.w(TAG, "location foreground type refused", e)
            startForeground(NOTIF_ID, n, device)
        }
    }

    companion object {
        private const val TAG = "NavService"
        private const val CHANNEL = "nav"
        private const val NOTIF_ID = 1
        private const val MIN_GAP_MS = 250L
        private const val PERIOD_MS = 1_000L
        private const val MIN_HEADING_SPEED = 2f // m/s; below this GPS bearing is noise
    }
}
