package dev.whooslizi.wristnav

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.Log
import java.util.Calendar

/**
 * Client for the Waze Mod data API: a raw Binder protocol exported by a modified com.waze build.
 * Interface facts come from VietNav's WazeModClient (github.com/phucdt1234/Vietnav-companion-app, MIT);
 * see docs/research.md §2. Stock Waze doesn't export this service.
 */
class WazeModClient(
    private val ctx: Context,
    private val onStatus: (Status) -> Unit,
    private val onSnapshot: (Bundle) -> Unit,
) {
    enum class Status { NOT_INSTALLED, NEEDS_CONSENT, ACTIVE, DISCONNECTED }

    private val main = Handler(Looper.getMainLooper())
    private var remote: IBinder? = null
    private var bound = false

    private val listener = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            when (code) {
                TX_ON_UPDATE -> {
                    data.enforceInterface(LISTENER_DESCRIPTOR)
                    data.readInt() // has-value flag before the Bundle
                    val b = data.readBundle(WazeModClient::class.java.classLoader) ?: return true
                    main.post { onSnapshot(b) }
                }
                TX_ON_REVOKED -> main.post { onStatus(Status.NEEDS_CONSENT) }
                else -> return super.onTransact(code, data, reply, flags)
            }
            return true
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            remote = service
            register()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            remote = null
            onStatus(Status.DISCONNECTED)
        }
    }

    fun bind() {
        if (bound) return register()
        val intent = Intent(BIND_ACTION).setPackage(WAZE)
        if (ctx.packageManager.resolveService(intent, 0) == null) return onStatus(Status.NOT_INSTALLED)
        bound = runCatching { ctx.bindService(intent, connection, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!bound) onStatus(Status.NOT_INSTALLED)
    }

    fun unbind() {
        if (!bound) return
        transact(TX_UNREGISTER)
        runCatching { ctx.unbindService(connection) }
        bound = false
        remote = null
    }

    private fun register() {
        when (transact(TX_REGISTER)) {
            null -> onStatus(Status.ACTIVE)
            is SecurityException -> onStatus(Status.NEEDS_CONSENT)
            else -> onStatus(Status.DISCONNECTED)
        }
    }

    /** Returns null on success, or the failure. */
    private fun transact(code: Int): Exception? {
        val binder = remote ?: return IllegalStateException("not connected")
        val req = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            req.writeInterfaceToken(DESCRIPTOR)
            req.writeStrongBinder(listener)
            binder.transact(code, req, reply, 0)
            reply.readException()
            null
        } catch (e: Exception) {
            Log.w(TAG, "transact $code failed", e)
            e
        } finally {
            req.recycle()
            reply.recycle()
        }
    }

    companion object {
        private const val TAG = "WazeMod"
        const val WAZE = "com.waze"
        const val BIND_ACTION = "com.wazemod.api.action.BIND"
        const val REQUEST_ACCESS_ACTION = "com.wazemod.api.action.REQUEST_ACCESS"
        private const val DESCRIPTOR = "com.wazemod.api.IWazeModData"
        private const val LISTENER_DESCRIPTOR = "com.wazemod.api.IWazeModListener"
        private const val TX_REGISTER = 4
        private const val TX_UNREGISTER = 5
        private const val TX_ON_UPDATE = 2
        private const val TX_ON_REVOKED = 3

        /** Snapshot → screen state, or null when Waze isn't navigating. */
        fun toState(b: Bundle): NavState? {
            if (!b.getBoolean("navigating", false)) return null
            val dist = b.getInt("turn_distance_m", -1)
            val minutes = b.getInt("eta_minutes", -1)
            return NavState(
                src = Source.WAZE,
                arrow = arrow(b.getInt("turn", 0)),
                dist = dist.takeIf { it >= 0 },
                exit = b.getInt("roundabout_exit", 0).takeIf { it > 0 },
                street = b.getString("next_street")?.ifBlank { null } ?: b.getString("current_street")?.ifBlank { null },
                eta = b.getString("eta_clock")?.ifBlank { null } ?: minutes.takeIf { it >= 0 }?.let(::clockIn),
                remainTime = minutes.takeIf { it >= 0 }?.let { it * 60 },
                alert = alert(b),
            )
        }

        /** Waze Mod `turn` code → protocol arrow (codes as used by VietNav). */
        fun arrow(turn: Int): String = when (turn) {
            1 -> "straight"
            2 -> "left"
            3 -> "right"
            4 -> "fork_left"
            5 -> "fork_right"
            6 -> "slight_left"
            7 -> "slight_right"
            8 -> "uturn_left"
            10, 11, 12, 19, 20 -> "roundabout"
            13, 15 -> "ramp_left"
            14, 16 -> "ramp_right"
            17 -> "arrive"
            else -> "unknown"
        }

        /** Waze alert class → protocol kind; other alert classes (hazards, traffic) aren't shown on the band. */
        fun kind(cls: Int): String? = when (cls) {
            1 -> "police"
            2, 40, 41, 42, 43, 44, 45, 46 -> "speed"
            3 -> "red"
            else -> null
        }

        private fun alert(b: Bundle): Alert? {
            @Suppress("DEPRECATION")
            val alerts = b.getParcelableArray("alerts") ?: return null
            var best: Alert? = null
            for (e in alerts) {
                if (e !is Bundle) continue
                val cls = if (e.containsKey("type")) e.getInt("type") else e.getInt("class")
                val kind = kind(cls) ?: continue
                val d = e.getInt("distance_m", -1)
                if (d < 0 || d > 1000) continue
                // Waze gives no alert id; VibPlanner also resets when the distance jumps back up.
                if (best == null || d < best.dist) best = Alert(kind, d, null, "waze", "waze:$kind")
            }
            return best
        }

        private fun clockIn(minutes: Int): String {
            val c = Calendar.getInstance().apply { add(Calendar.MINUTE, minutes) }
            return "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        }
    }
}
