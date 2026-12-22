package com.aqrabmasjid.app

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Driving time and road distance to each mosque (free OSRM service), plus ahead / behind. */
data class RouteInfo(val minutes: Int?, val roadKm: Double?, val ahead: Boolean?)

object RouteTimes {
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // Last answer, reused when you are still near the same place (under 300 m) and it is fresh
    @Volatile private var memo: Triple<Pair<Double, Double>, Long, Map<String, Pair<Int?, Double?>>>? = null
    @Volatile private var memoHeading: Float? = null   // driving direction used for that answer

    /** Get the times ready in the background (no screen). */
    fun warm(lat: Double, lng: Double, list: List<Mosque>) = get(lat, lng, null, list) {}

    /**
     * For the car screen: fastest drive first. While driving, mosques ahead come before mosques behind.
     * No internet / no times: the same list by straight distance, as before.
     */
    fun sortForCar(lat: Double, lng: Double, heading: Float?, list: List<Mosque>, cb: (List<Pair<Mosque, RouteInfo?>>) -> Unit) {
        val top = list.sortedBy { it.distKm }.take(10)
        if (top.isEmpty()) { cb(emptyList()); return }
        get(lat, lng, heading, top, 3000, 4000) { info -> cb(rank(top, info)) }
    }

    fun rank(top: List<Mosque>, info: List<RouteInfo>): List<Pair<Mosque, RouteInfo?>> {
        if (info.none { it.minutes != null }) return top.map { it to null }
        return top.zip(info).sortedWith(
            compareBy<Pair<Mosque, RouteInfo>> { !(it.first.near && it.second.ahead != false) }   // you are at this mosque (not just passed it)
                .thenBy { it.second.ahead == false }
                .thenBy { it.second.minutes ?: Int.MAX_VALUE }
                .thenBy { it.second.roadKm ?: it.first.distKm })
    }

    private class NoRoadException : Exception()

    /** Two directions within 45 degrees, or both unknown. */
    private fun sameWay(a: Float?, b: Float?): Boolean {
        if (a == null || b == null) return a == b
        val d = abs(a - b) % 360
        return minOf(d, 360 - d) <= 45
    }

    private fun fetch(url: String, connectMs: Int, readMs: Int): String {
        val con = URL(url).openConnection() as HttpURLConnection
        try {
            con.connectTimeout = connectMs; con.readTimeout = readMs
            con.setRequestProperty("User-Agent", "AqrabMasjid-Android/1.0")
            if (con.responseCode == 400) throw NoRoadException()
            return con.inputStream.bufferedReader().readText()
        } finally { con.disconnect() }
    }

    /** cb runs on the main thread. Each list item matches the mosque at the same index. */
    fun get(lat: Double, lng: Double, heading: Float?, list: List<Mosque>,
            connectMs: Int = 6000, readMs: Int = 8000, cb: (List<RouteInfo>) -> Unit) {
        val m0 = memo
        if (m0 != null && System.currentTimeMillis() - m0.second < 3 * 60 * 1000 &&
            MosqueRepo.distanceKm(lat, lng, m0.first.first, m0.first.second) < 0.3 &&
            sameWay(heading, memoHeading) &&
            list.all { m0.third.containsKey("${it.lat},${it.lng}") }) {
            cb(list.map { val v = m0.third["${it.lat},${it.lng}"]!!
                RouteInfo(v.first, v.second, heading?.let { h -> isAhead(lat, lng, it.lat, it.lng, h) }) })
            return
        }
        exec.execute {
            var mins: List<Int?> = list.map { null }
            var kms: List<Double?> = list.map { null }
            try {
                val pts = (listOf(lat to lng) + list.map { it.lat to it.lng })
                    .joinToString(";") { "${it.second},${it.first}" }
                val url = "https://router.project-osrm.org/table/v1/driving/$pts?sources=0&annotations=duration,distance"
                // Start on the side of the road we are driving on, so the U-turn is counted
                val side = heading?.let { "&bearings=${Math.round(it) % 360},60" + ";".repeat(list.size) }
                val body = try { fetch(url + (side ?: ""), connectMs, readMs) }
                    catch (e: NoRoadException) { if (side == null) throw e; fetch(url, connectMs, readMs) }
                val o = JSONObject(body)
                if (o.optString("code") == "Ok") {
                    val d = o.getJSONArray("durations").getJSONArray(0)
                    val m = o.getJSONArray("distances").getJSONArray(0)
                    mins = list.indices.map { i ->
                        if (d.isNull(i + 1)) null else maxOf(1, Math.round(d.getDouble(i + 1) / 60.0).toInt())
                    }
                    kms = list.indices.map { i -> if (m.isNull(i + 1)) null else m.getDouble(i + 1) / 1000.0 }
                    memoHeading = heading
                    memo = Triple(lat to lng, System.currentTimeMillis(),
                        list.indices.associate { i -> "${list[i].lat},${list[i].lng}" to (mins[i] to kms[i]) })
                }
            } catch (_: Exception) {
            }
            val out = list.indices.map { i ->
                RouteInfo(mins[i], kms[i], heading?.let { isAhead(lat, lng, list[i].lat, list[i].lng, it) })
            }
            main.post { cb(out) }
        }
    }

    private fun isAhead(lat: Double, lng: Double, lat2: Double, lng2: Double, heading: Float): Boolean {
        val p1 = Math.toRadians(lat); val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lng2 - lng)
        val b = Math.toDegrees(atan2(sin(dl) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)))
        var diff = abs(((b + 360) % 360) - heading)
        if (diff > 180) diff = 360 - diff
        return diff <= 90
    }
}
