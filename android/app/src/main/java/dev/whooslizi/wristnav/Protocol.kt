package dev.whooslizi.wristnav

import org.json.JSONObject

enum class Source(val wire: String) { WAZE("waze"), GMAPS("gmaps") }

/** One camera/police alert ahead. [id] is stable for the same physical alert, so vibrations fire once per pass. */
data class Alert(val kind: String, val dist: Int, val limit: Int?, val src: String, val id: String)

/** Everything the band screen shows. Null fields are unknown and left out of the message. */
data class NavState(
    val src: Source,
    val arrow: String? = null,
    val dist: Int? = null,
    val exit: Int? = null,
    val street: String? = null,
    val eta: String? = null,
    val remainDist: Int? = null,
    val remainTime: Int? = null,
    val alert: Alert? = null,
)

/** Message encoding, see docs/protocol.md. */
object Protocol {
    const val VERSION = 1
    const val MAX_BYTES = 240

    fun nav(s: NavState, vib: String?): String {
        var street = s.street.orEmpty()
        while (true) {
            val json = navJson(s, street, vib).toString()
            if (json.toByteArray().size <= MAX_BYTES || street.isEmpty()) return json
            street = street.dropLast(1).trimEnd()
        }
    }

    fun end(): String = JSONObject().put("v", VERSION).put("type", "end").toString()

    /** The `type` of a band → phone message, or null if it isn't one of ours. */
    fun bandType(bytes: ByteArray): String? =
        runCatching { JSONObject(String(bytes)).optString("type").ifEmpty { null } }.getOrNull()

    private fun navJson(s: NavState, street: String, vib: String?): JSONObject {
        val o = JSONObject().put("v", VERSION).put("type", "nav").put("src", s.src.wire)
        s.arrow?.let { o.put("arrow", it) }
        s.dist?.let { o.put("dist", it) }
        s.exit?.let { o.put("exit", it) }
        if (street.isNotEmpty()) o.put("street", street)
        s.eta?.let { o.put("eta", it) }
        if (s.remainDist != null || s.remainTime != null) {
            o.put("remain", JSONObject().apply {
                s.remainDist?.let { put("dist", it) }
                s.remainTime?.let { put("time", it) }
            })
        }
        s.alert?.let { a ->
            o.put("alert", JSONObject().put("kind", a.kind).put("dist", a.dist).put("src", a.src).apply {
                a.limit?.let { put("limit", it) }
            })
        }
        vib?.let { o.put("vib", it) }
        return o
    }
}

/**
 * Decides when the band vibrates: once per threshold per manoeuvre/alert.
 * Camera vibrations win over turn vibrations when both are due in the same update.
 */
class VibPlanner(private val turn1: Int, private val turn2: Int) {
    private var turnKey: String? = null
    private var turnFired = 0
    private var lastTurnDist = Int.MAX_VALUE
    private var camKey: String? = null
    private var camFired = 0
    private var lastCamDist = Int.MAX_VALUE

    fun next(s: NavState): String? {
        val d = s.dist
        val key = "${s.arrow}|${s.street}"
        // A new manoeuvre, or the distance jumping back up (Maps moved on to the next turn with the same text).
        if (key != turnKey || (d != null && d > lastTurnDist + 50)) {
            turnKey = key
            turnFired = 0
        }
        lastTurnDist = d ?: Int.MAX_VALUE
        val turnLevel = when {
            d == null || s.arrow == null -> 0
            d <= turn2 -> 2
            d <= turn1 -> 1
            else -> 0
        }

        val a = s.alert
        if (a?.id != camKey || (a != null && a.dist > lastCamDist + 100)) {
            camKey = a?.id
            camFired = 0
        }
        lastCamDist = a?.dist ?: Int.MAX_VALUE
        val camLevel = when {
            a == null -> 0
            a.dist <= CAM2_M -> 2
            a.dist <= CAM1_M -> 1
            else -> 0
        }

        if (camLevel > camFired) {
            camFired = camLevel
            turnFired = maxOf(turnFired, turnLevel)
            return "cam$camLevel"
        }
        if (turnLevel > turnFired) {
            turnFired = turnLevel
            return "turn$turnLevel"
        }
        return null
    }

    companion object {
        const val CAM1_M = 300
        const val CAM2_M = 100
        private val RANK = listOf("turn1", "turn2", "cam1", "cam2")

        /** The stronger of two pending vibrations. */
        fun stronger(a: String?, b: String?): String? = if (RANK.indexOf(a) >= RANK.indexOf(b)) a else b
    }
}
