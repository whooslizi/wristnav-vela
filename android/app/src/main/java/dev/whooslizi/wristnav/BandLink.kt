package dev.whooslizi.wristnav

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.xiaomi.xms.wearable.Wearable
import com.xiaomi.xms.wearable.auth.Permission
import com.xiaomi.xms.wearable.node.Node
import java.util.concurrent.Executor

/** How the phone reaches the band app. See docs/protocol.md "Transports". */
interface Link {
    fun start()
    fun send(json: String)
    fun stop()
}

/** The transport chosen in settings. [onBandMessage] only fires on Mi Fitness (Gadgetbridge is phone → band only). */
fun bandLink(ctx: Context, onBandMessage: (String) -> Unit): Link =
    if (Prefs.transport(ctx) == Prefs.TRANSPORT_GADGETBRIDGE) GadgetbridgeLink(ctx, Prefs.gadgetbridgeMac(ctx))
    else BandLink(ctx, onBandMessage)

/**
 * Phone ↔ band messaging through Xiaomi's wearable SDK (Mi Fitness must be installed and paired).
 * All callbacks run on the main thread.
 */
class BandLink(ctx: Context, private val onBandMessage: (String) -> Unit) : Link {
    private val app = ctx.applicationContext
    private val nodeApi = Wearable.getNodeApi(app)
    private val messageApi = Wearable.getMessageApi(app)
    private val main = Handler(Looper.getMainLooper())
    private val mainExec = MAIN
    private var node: Node? = null
    private var listening = false
    private var launchTries = 0
    private var helloSeen = false

    /** Registers for band messages and opens the band app (messages to a closed app are dropped). */
    override fun start() {
        helloSeen = false
        launchTries = 0
        withNode { n ->
            listen(n)
            nodeApi.isWearAppInstalled(n.id)
                .addOnSuccessListener(mainExec) { installed -> if (installed) launch(n) else Log.w(TAG, "WristNav isn't installed on the band") }
                .addOnFailureListener(mainExec) { Log.w(TAG, "isWearAppInstalled failed", it) }
        }
    }

    override fun send(json: String) = withNode { n ->
        messageApi.sendMessage(n.id, json.toByteArray())
            .addOnSuccessListener(mainExec) { Log.i(TAG, "sent to ${n.name ?: n.id}: $json") }
            .addOnFailureListener(mainExec) {
                Log.w(TAG, "send failed", it)
                node = null // re-resolve next time, the band may have reconnected
            }
    }

    override fun stop() {
        main.removeCallbacksAndMessages(null)
        node?.let { if (listening) messageApi.removeListener(it.id) }
        listening = false
    }

    private fun launch(n: Node) {
        if (helloSeen || launchTries >= LAUNCH_TRIES) return
        launchTries++
        Log.i(TAG, "opening WristNav on ${n.name ?: n.id} (try $launchTries)")
        nodeApi.launchWearApp(n.id, LAUNCH_PATH).addOnFailureListener(mainExec) { Log.w(TAG, "launch failed", it) }
        main.postDelayed({ launch(n) }, LAUNCH_RETRY_MS)
    }

    private fun listen(n: Node) {
        if (listening) return
        messageApi.addListener(n.id) { _, bytes ->
            main.post {
                val type = Protocol.bandType(bytes) ?: return@post
                Log.i(TAG, "band says: $type")
                if (type == "hello") helloSeen = true
                onBandMessage(type)
            }
        }.addOnSuccessListener(mainExec) { listening = true }
            .addOnFailureListener(mainExec) { Log.w(TAG, "addListener failed", it) }
    }

    private fun withNode(block: (Node) -> Unit) {
        node?.let { return block(it) }
        nodeApi.connectedNodes
            .addOnSuccessListener(mainExec) { nodes ->
                val n = nodes.firstOrNull()
                if (n == null) {
                    Log.w(TAG, "no band connected")
                    return@addOnSuccessListener
                }
                node = n
                block(n)
            }
            .addOnFailureListener(mainExec) { Log.w(TAG, "getConnectedNodes failed", it) }
    }

    companion object {
        private const val TAG = "BandLink"
        private const val LAUNCH_PATH = "/pages/index"
        private const val LAUNCH_TRIES = 3
        private const val LAUNCH_RETRY_MS = 5_000L
        private val MAIN = Executor { Handler(Looper.getMainLooper()).post(it) } // Context.mainExecutor needs API 28

        /** Reports the paired band and whether we may message it: (name or null, permission granted). */
        fun status(ctx: Context, cb: (String?, Boolean) -> Unit) {
            val exec = MAIN
            Wearable.getNodeApi(ctx).connectedNodes
                .addOnSuccessListener(exec) { nodes ->
                    val n = nodes.firstOrNull() ?: return@addOnSuccessListener cb(null, false)
                    Wearable.getAuthApi(ctx).checkPermission(n.id, Permission.DEVICE_MANAGER)
                        .addOnSuccessListener(exec) { cb(n.name ?: n.id, it) }
                        .addOnFailureListener(exec) { cb(n.name ?: n.id, false) }
                }
                .addOnFailureListener(exec) { cb(null, false) }
        }

        /** Asks the user, through Mi Fitness, to let WristNav message the band. */
        fun requestPermission(ctx: Context, done: () -> Unit) {
            val exec = MAIN
            Wearable.getNodeApi(ctx).connectedNodes.addOnSuccessListener(exec) { nodes ->
                val n = nodes.firstOrNull() ?: return@addOnSuccessListener done()
                Wearable.getAuthApi(ctx).requestPermission(n.id, Permission.DEVICE_MANAGER)
                    .addOnSuccessListener(exec) { done() }
                    .addOnFailureListener(exec) { done() }
            }.addOnFailureListener(exec) { done() }
        }
    }
}
