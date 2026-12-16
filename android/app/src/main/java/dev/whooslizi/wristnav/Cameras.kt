package dev.whooslizi.wristnav

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A fixed enforcement camera from OpenStreetMap. [dir] is the direction it watches (degrees), when tagged. */
data class Camera(val id: Long, val lat: Double, val lon: Double, val kind: String, val limit: Int?, val dir: Double?)

/** OpenStreetMap download + parsing. Data © OpenStreetMap contributors, ODbL. */
object Osm {
    private const val OVERPASS = "https://overpass-api.de/api/interpreter"

    fun query(lat: Double, lon: Double, radiusM: Int): String {
        val a = "around:$radiusM,$lat,$lon"
        return """
            [out:json][timeout:120];
            (node($a)[highway=speed_camera]; node($a)[enforcement];)->.n;
            relation($a)[type=enforcement]->.r;
            node(r.r:"device")->.d;
            (.n; .d; .r;);
            out body;
        """.trimIndent()
    }

    fun download(lat: Double, lon: Double, radiusM: Int): List<Camera> {
        val conn = URI(OVERPASS).toURL().openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 20_000
            conn.readTimeout = 150_000
            conn.setRequestProperty("User-Agent", "WristNav/1.0 (Android)")
            conn.outputStream.use { it.write(("data=" + URLEncoder.encode(query(lat, lon, radiusM), "UTF-8")).toByteArray()) }
            check(conn.responseCode == 200) { "Overpass HTTP ${conn.responseCode}" }
            return parse(conn.inputStream.bufferedReader().readText())
        } finally {
            conn.disconnect()
        }
    }

    fun parse(json: String): List<Camera> {
        val elements = JSONObject(json).getJSONArray("elements")
        val nodes = HashMap<Long, JSONObject>()
        val relations = ArrayList<JSONObject>()
        for (i in 0 until elements.length()) {
            val e = elements.getJSONObject(i)
            when (e.optString("type")) {
                "node" -> nodes[e.getLong("id")] = e
                "relation" -> relations.add(e)
            }
        }
        val out = LinkedHashMap<Long, Camera>()
        for ((id, n) in nodes) {
            val tags = n.optJSONObject("tags") ?: continue
            val kind = kindOf(tags.optString("enforcement"), tags.optString("highway")) ?: continue
            out[id] = Camera(id, n.getDouble("lat"), n.getDouble("lon"), kind, maxspeed(tags.optString("maxspeed")), direction(tags.optString("direction")))
        }
        for (r in relations) {
            val tags = r.optJSONObject("tags") ?: continue
            val kind = kindOf(tags.optString("enforcement"), "") ?: continue
            val members = r.optJSONArray("members") ?: continue
            for (i in 0 until members.length()) {
                val m = members.getJSONObject(i)
                if (m.optString("type") != "node" || m.optString("role") != "device") continue
                val n = nodes[m.getLong("ref")] ?: continue
                val ntags = n.optJSONObject("tags")
                val limit = maxspeed(tags.optString("maxspeed")) ?: maxspeed(ntags?.optString("maxspeed").orEmpty())
                out[n.getLong("id")] = Camera(n.getLong("id"), n.getDouble("lat"), n.getDouble("lon"), kind, limit, direction(ntags?.optString("direction").orEmpty()))
            }
        }
        return out.values.toList()
    }

    private fun kindOf(enforcement: String, highway: String): String? = when {
        enforcement == "traffic_signals" -> "red"
        enforcement == "maxspeed" || enforcement == "average_speed" -> "speed"
        highway == "speed_camera" && enforcement.isEmpty() -> "speed"
        else -> null
    }

    /** "50" → 50, "30 mph" → 48 (km/h). Anything else → null. */
    fun maxspeed(v: String): Int? {
        val m = Regex("""^(\d+)\s*(mph)?$""").find(v.trim()) ?: return null
        val n = m.groupValues[1].toInt()
        return if (m.groupValues[2].isEmpty()) n else (n * 1.609344).roundToInt()
    }

    private val CARDINAL = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")

    /** "90" or "E" → 90.0; ranges, "forward", "backward" → null (we can't use them without the way geometry). */
    fun direction(v: String): Double? {
        val t = v.trim().uppercase()
        t.toDoubleOrNull()?.let { return it }
        val i = CARDINAL.indexOf(t)
        return if (i >= 0) i * 22.5 else null
    }
}

object CameraStore {
    private fun file(ctx: Context) = File(ctx.filesDir, "cameras.tsv")

    fun save(ctx: Context, cams: List<Camera>) {
        val tmp = File(ctx.filesDir, "cameras.tsv.tmp")
        tmp.writeText(cams.joinToString("\n") { "${it.id}\t${it.lat}\t${it.lon}\t${it.kind}\t${it.limit ?: ""}\t${it.dir ?: ""}" })
        tmp.renameTo(file(ctx))
    }

    fun load(ctx: Context): List<Camera> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size < 6) return@mapNotNull null
            Camera(p[0].toLong(), p[1].toDouble(), p[2].toDouble(), p[3], p[4].toIntOrNull(), p[5].toDoubleOrNull())
        }
    }
}

/**
 * Finds the nearest camera ahead. A camera counts when it is within [RANGE_M], its bearing from us is within
 * [AHEAD_DEG] of our heading, and (if tagged) it watches our direction of travel.
 * shortcut: linear scan with a lat/lon box filter; fine for a few thousand cameras, add a grid if regions grow.
 */
class CameraMatcher(private val cams: List<Camera>) {
    private var heading: Double? = null

    /** [bearing] is null when GPS has no reliable heading (stopped or slow); the last one is kept. */
    fun update(lat: Double, lon: Double, bearing: Double?): Alert? {
        if (bearing != null) heading = bearing
        val h = heading ?: return null
        val box = RANGE_M / 111_000.0
        val lonBox = box / cos(Math.toRadians(lat)).coerceAtLeast(0.1)
        var best: Camera? = null
        var bestD = Double.MAX_VALUE
        for (c in cams) {
            if (abs(c.lat - lat) > box || abs(c.lon - lon) > lonBox) continue
            val d = distance(lat, lon, c.lat, c.lon)
            if (d > RANGE_M || d >= bestD) continue
            if (angleDiff(bearing(lat, lon, c.lat, c.lon), h) > AHEAD_DEG) continue
            if (c.dir != null && angleDiff(c.dir, h) > FACING_DEG) continue
            best = c
            bestD = d
        }
        return best?.let { Alert(it.kind, bestD.roundToInt(), it.limit, "osm", "osm:${it.id}") }
    }

    companion object {
        const val RANGE_M = 400.0
        const val AHEAD_DEG = 30.0
        const val FACING_DEG = 45.0

        fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
            return 6_371_000.0 * 2 * atan2(sqrt(a), sqrt(1 - a))
        }

        fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val p1 = Math.toRadians(lat1)
            val p2 = Math.toRadians(lat2)
            val dl = Math.toRadians(lon2 - lon1)
            val y = sin(dl) * cos(p2)
            val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
            return (Math.toDegrees(atan2(y, x)) + 360) % 360
        }

        fun angleDiff(a: Double, b: Double): Double {
            val d = abs(a - b) % 360
            return if (d > 180) 360 - d else d
        }
    }
}
