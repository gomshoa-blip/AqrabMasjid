package com.aqrabmasjid.app

import android.content.Context

/** Every day the phone has internet (no internet = tries again at the next chance): takes the newest official Umm Al-Qura minutes from our site (the site syncs with the official service every day),
 *  so alerts and widgets stay right with no app update. No internet or a broken file: the last good copy stays. */
object UqSync {
    @Volatile private var busy = false

    fun run(c: Context, done: () -> Unit = {}) {
        val app = c.applicationContext
        val sp = app.getSharedPreferences("aqrab", Context.MODE_PRIVATE)
        if (busy || Math.abs(System.currentTimeMillis() - sp.getLong("uq_at", 0)) < 12 * 3600_000L) { done(); return }
        busy = true
        Thread {
            try {
                val con = (java.net.URL(Config.SITE_URL + "/uq-fix-1.txt").openConnection() as java.net.HttpURLConnection)
                    .apply { connectTimeout = 6000; readTimeout = 6000; useCaches = false }
                val s = if (con.responseCode == 200) con.inputStream.bufferedReader().use { it.readText() }.trim() else ""
                if (PrayerCalc.readFix(s) != null) {
                    val new = s != sp.getString("uq_fix", null)
                    sp.edit().putString("uq_fix", s).putLong("uq_at", System.currentTimeMillis()).apply()
                    if (new) {
                        PrayerCalc.useFix(s)
                        android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { Alerts.scheduleNext(app); PrayerWidgets.updateAll(app) } }
                    }
                }
            } catch (_: Exception) {
            } finally { busy = false; done() }
        }.start()
    }
}
