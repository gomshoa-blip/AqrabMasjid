package com.aqrabmasjid.app

import android.content.Context

/**
 * Temperature next to each prayer, 7 days back to 7 days ahead (free Open-Meteo, no key).
 * Mode: "c" (default), "f", or "off". Hourly forecast is kept for 3 hours.
 */
object Weather {
    private const val P = "weather"
    @Volatile var ver = 0
    private var hours: LongArray = LongArray(0)
    private var temps: DoubleArray = DoubleArray(0)
    @Volatile private var loading = false

    fun mode(c: Context): String = c.getSharedPreferences(P, Context.MODE_PRIVATE).getString("mode", "c") ?: "c"
    fun setMode(c: Context, m: String) { c.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putString("mode", m).apply(); ver++ }

    /** "24°C" for the hour of [t], or "" if off / not loaded. */
    fun at(c: Context, t: Long): String {
        val m = mode(c)
        if (m == "off") return ""
        if (hours.isEmpty()) load(c)
        if (hours.isEmpty()) return ""
        val s = t / 1000
        var best = -1; var bd = Long.MAX_VALUE
        for (i in hours.indices) { val d = Math.abs(hours[i] - s); if (d < bd) { bd = d; best = i } }
        if (best < 0 || bd > 3600 || temps[best].isNaN()) return ""
        val v = temps[best].let { if (m == "f") it * 9 / 5 + 32 else it }
        // Left-to-right marks: without them Arabic lines show it reversed, "C°21"
        return "\u200E" + L.latin(Math.round(v).toString()) + "°" + (if (m == "f") "F" else "C") + "\u200E"
    }

    private fun load(c: Context) {
        val sp = c.getSharedPreferences(P, Context.MODE_PRIVATE)
        parse(sp.getString("json", null))
    }

    private fun parse(j: String?) {
        if (j == null) return
        try {
            val h = org.json.JSONObject(j).getJSONObject("hourly")
            val tt = h.getJSONArray("time"); val vv = h.getJSONArray("temperature_2m")
            val n = minOf(tt.length(), vv.length())
            val a = LongArray(n); val b = DoubleArray(n)
            for (i in 0 until n) { a[i] = tt.getLong(i); b[i] = vv.optDouble(i, Double.NaN) }
            hours = a; temps = b
        } catch (_: Exception) {}
    }

    /** Download again when older than 3 hours or the place moved; then [done] on a background thread. */
    fun refresh(c: Context, lat: Double, lng: Double, done: () -> Unit) {
        if (mode(c) == "off" || loading) return
        val sp = c.getSharedPreferences(P, Context.MODE_PRIVATE)
        val key = String.format(java.util.Locale.US, "%.2f,%.2f,7d", lat, lng)
        if (sp.getString("key", "") == key && System.currentTimeMillis() - sp.getLong("at", 0) < 3 * 3600_000L && hours.isNotEmpty()) return
        loading = true
        Thread {
            try {
                val u = java.net.URL(String.format(java.util.Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&hourly=temperature_2m&timeformat=unixtime&past_days=8&forecast_days=9", lat, lng))
                val con = (u.openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 8000 }
                val j = con.inputStream.bufferedReader().use { it.readText() }
                parse(j)
                sp.edit().putString("json", j).putString("key", key).putLong("at", System.currentTimeMillis()).apply()
                ver++
                done()
            } catch (_: Exception) {
            } finally { loading = false }
        }.start()
    }
}
