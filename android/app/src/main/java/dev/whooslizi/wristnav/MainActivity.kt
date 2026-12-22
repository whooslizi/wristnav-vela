package dev.whooslizi.wristnav

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.content.res.ColorStateList
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var status: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)

        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        }
        button(R.id.btn_notif) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        button(R.id.btn_location) { requestLocation() }
        button(R.id.btn_band) { BandLink.requestPermission(this) { refreshStatus() } }
        button(R.id.btn_battery) { openBatterySettings() }
        button(R.id.btn_waze) { requestWazeConsent() }
        button(R.id.btn_cameras) { downloadCameras() }
        button(R.id.btn_test) { sendTest() }
        button(R.id.btn_log) { startActivity(Intent(this, LogActivity::class.java)) }
        loadSettings()
        showTransport()
        findViewById<RadioGroup>(R.id.transport).setOnCheckedChangeListener { _, _ ->
            saveSettings()
            showTransport()
            refreshStatus()
        }
    }

    /** The Mi Fitness permission button means nothing with Gadgetbridge, and the MAC field nothing without it. */
    private fun showTransport() {
        val gb = findViewById<RadioGroup>(R.id.transport).checkedRadioButtonId == R.id.tr_gadgetbridge
        findViewById<Button>(R.id.btn_band).visibility = if (gb) View.GONE else View.VISIBLE
        findViewById<EditText>(R.id.gb_mac).visibility = if (gb) View.VISIBLE else View.GONE
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onPause() {
        saveSettings()
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        // Background location is a second, separate request (Android sends the user to Settings for it).
        if (requestCode == REQ_LOCATION && granted(Manifest.permission.ACCESS_FINE_LOCATION) &&
            Build.VERSION.SDK_INT >= 29 && !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        ) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), REQ_BG_LOCATION)
        }
        refreshStatus()
    }

    private fun refreshStatus() {
        val listenerOn = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(ComponentName(this, NavListener::class.java).flattenToString()) == true
        val loc = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val bgLoc = Build.VERSION.SDK_INT < 29 || granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        val battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        val cameras = CameraStore.load(this).size
        // null = informational, no right or wrong
        val rows = mutableListOf<Pair<String, Boolean?>>(
            getString(R.string.st_notif, mark(listenerOn)) to listenerOn,
            getString(R.string.st_location, mark(loc), mark(bgLoc)) to (loc && bgLoc),
            getString(R.string.st_battery, mark(battery)) to battery,
            getString(R.string.st_waze, wazeText()) to when (NavHub.wazeModStatus) {
                WazeModClient.Status.ACTIVE -> true
                WazeModClient.Status.NEEDS_CONSENT -> false
                else -> null
            },
            getString(R.string.st_cameras, cameras) to (if (cameras > 0) true else null),
        )
        if (isXiaomi()) rows += getString(R.string.st_xiaomi_hint) to null
        if (Build.MANUFACTURER.lowercase() in setOf("vivo", "iqoo")) rows += getString(R.string.st_vivo_hint) to null
        if (Prefs.transport(this) == Prefs.TRANSPORT_GADGETBRIDGE) {
            val gbInstalled = GadgetbridgeLink.installedPackage(this) != null
            val mac = Prefs.gadgetbridgeMac(this)
            val macOk = GadgetbridgeLink.isMac(mac)
            val band = getString(R.string.st_band_gb, if (macOk) mac else getString(R.string.gb_no_mac), mark(gbInstalled))
            return showStatus(listOf(band to (gbInstalled && macOk)) + rows)
        }
        showStatus(rows)
        BandLink.status(this) { name, allowed ->
            val band = if (name == null) getString(R.string.st_band_none) to false else getString(R.string.st_band, name, mark(allowed)) to allowed
            showStatus(listOf(band) + rows)
        }
    }

    private fun showStatus(rows: List<Pair<String, Boolean?>>) {
        status.removeAllViews()
        for ((text, ok) in rows) {
            val color = getColor(when (ok) { true -> R.color.ok; false -> R.color.bad; null -> R.color.info })
            status.addView(TextView(this, null, 0, R.style.StatusRow).apply {
                this.text = text
                setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.dot, 0, 0, 0)
                compoundDrawableTintList = ColorStateList.valueOf(color)
            })
        }
    }

    private fun wazeText(): String = when (NavHub.wazeModStatus) {
        WazeModClient.Status.ACTIVE -> getString(R.string.waze_active)
        WazeModClient.Status.NEEDS_CONSENT -> getString(R.string.waze_consent)
        WazeModClient.Status.NOT_INSTALLED -> getString(R.string.waze_stock)
        WazeModClient.Status.DISCONNECTED, null -> getString(R.string.waze_unknown)
    }

    private fun requestLocation() {
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
        } else if (Build.VERSION.SDK_INT >= 29 && !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), REQ_BG_LOCATION)
        }
    }

    /** Battery exemption first; once granted, the Xiaomi autostart screen (or app details elsewhere). */
    private fun openBatterySettings() {
        val pm = getSystemService(PowerManager::class.java)
        val intents = buildList {
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                add(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            }
            if (isXiaomi()) {
                add(Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")))
            }
            add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        for (i in intents) {
            try {
                return startActivity(i)
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
    }

    private fun requestWazeConsent() {
        try {
            // The mod identifies the caller through the result request, so this must be ForResult.
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(WazeModClient.REQUEST_ACCESS_ACTION).setPackage(WazeModClient.WAZE), REQ_WAZE)
        } catch (_: ActivityNotFoundException) {
            toast(R.string.waze_stock)
        }
    }

    private fun downloadCameras() {
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) return requestLocation()
        val lm = getSystemService(LocationManager::class.java)
        val loc = try {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        } catch (_: SecurityException) {
            null
        } ?: return toast(R.string.cams_no_location)
        toast(R.string.cams_downloading)
        Thread {
            val result = runCatching { Osm.download(loc.latitude, loc.longitude, CAMERA_RADIUS_M) }
            result.getOrNull()?.let { CameraStore.save(this, it) }
            main.post {
                result.fold(
                    { Toast.makeText(this, getString(R.string.cams_done, it.size), Toast.LENGTH_LONG).show() },
                    { Toast.makeText(this, getString(R.string.cams_failed, it.message), Toast.LENGTH_LONG).show() },
                )
                refreshStatus()
            }
        }.start()
    }

    /** Opens the band app and shows a sample screen for a few seconds, to check the install. */
    private fun sendTest() {
        if (NavHub.service != null) return toast(R.string.test_busy)
        saveSettings() // settings are otherwise saved in onPause, so a just-picked transport would be ignored
        lateinit var link: Link
        val sample = NavState(
            Source.GMAPS, arrow = "right", dist = 180, street = getString(R.string.test_street),
            eta = "14:32", remainDist = 5400, remainTime = 780, alert = Alert("speed", 290, 60, "osm", "test"),
        )
        Log.i(TAG, "test screen via ${Prefs.transport(this)}")
        link = bandLink(this) { type -> if (type == "hello") link.send(Protocol.nav(sample, "turn1")) }
        link.start()
        main.postDelayed({ link.send(Protocol.nav(sample, "turn1")) }, 4_000)
        main.postDelayed({
            link.send(Protocol.end())
            main.postDelayed({ link.stop() }, 1_000)
        }, 12_000)
        toast(R.string.test_sent)
    }

    private fun loadSettings() {
        findViewById<RadioGroup>(R.id.source).check(
            when (Prefs.source(this)) {
                Prefs.SOURCE_WAZE -> R.id.src_waze
                Prefs.SOURCE_GMAPS -> R.id.src_gmaps
                else -> R.id.src_auto
            }
        )
        findViewById<EditText>(R.id.turn1).setText(Prefs.turn1(this).toString())
        findViewById<EditText>(R.id.turn2).setText(Prefs.turn2(this).toString())
        findViewById<CompoundButton>(R.id.log).isChecked = Prefs.logNotifications(this)
        findViewById<RadioGroup>(R.id.transport).check(
            if (Prefs.transport(this) == Prefs.TRANSPORT_GADGETBRIDGE) R.id.tr_gadgetbridge else R.id.tr_mifitness
        )
        findViewById<EditText>(R.id.gb_mac).setText(Prefs.gadgetbridgeMac(this))
        findViewById<CompoundButton>(R.id.cams).isChecked = Prefs.cameraAlerts(this)
    }

    private fun saveSettings() {
        val source = when (findViewById<RadioGroup>(R.id.source).checkedRadioButtonId) {
            R.id.src_waze -> Prefs.SOURCE_WAZE
            R.id.src_gmaps -> Prefs.SOURCE_GMAPS
            else -> Prefs.SOURCE_AUTO
        }
        fun meters(id: Int, fallback: Int) = findViewById<EditText>(id).text.toString().toIntOrNull()?.coerceIn(10, 2000) ?: fallback
        val transport = if (findViewById<RadioGroup>(R.id.transport).checkedRadioButtonId == R.id.tr_gadgetbridge) {
            Prefs.TRANSPORT_GADGETBRIDGE
        } else {
            Prefs.TRANSPORT_MI_FITNESS
        }
        val mac = GadgetbridgeLink.normalizeMac(findViewById<EditText>(R.id.gb_mac).text.toString())
        Prefs.set(this, source, meters(R.id.turn1, 200), meters(R.id.turn2, 50), findViewById<CompoundButton>(R.id.log).isChecked, transport, mac,
            findViewById<CompoundButton>(R.id.cams).isChecked)
    }

    private fun button(id: Int, action: () -> Unit) = findViewById<Button>(id).setOnClickListener { action() }
    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private fun mark(ok: Boolean) = if (ok) "✓" else "✗"
    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()
    private fun isXiaomi() = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")

    companion object {
        private const val TAG = "MainActivity"
        private const val REQ_NOTIF = 1
        private const val REQ_LOCATION = 2
        private const val REQ_BG_LOCATION = 3
        private const val REQ_WAZE = 4
        private const val CAMERA_RADIUS_M = 150_000
    }
}
