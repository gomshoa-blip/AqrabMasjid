package com.aqrabmasjid.app

import android.app.Activity
import android.content.Context

/**
 * After prayer, only when the user is at a mosque (≤ 80 m), up to 45 min after adhan:
 * ask once per mosque for 1–5 stars. "Stop asking" turns it off. The answer is emailed to the
 * app email (FormSubmit, no account) and counted in Google Analytics.
 */
object MosqueRate {
    private const val P = "mrate"
    private var shownThisRun = false

    fun maybeAsk(a: Activity, lat: Double, lng: Double, adhans: List<Long>) {
        if (shownThisRun || a.isFinishing) return
        val sp = a.getSharedPreferences(P, Context.MODE_PRIVATE)
        if (sp.getBoolean("stop", false)) return
        val now = System.currentTimeMillis()
        if (adhans.none { now - it in 10 * 60_000L..45 * 60_000L }) return
        val m = Prefs.nearest(a) ?: return
        if (MosqueRepo.distanceKm(lat, lng, m.lat, m.lng) > 0.08) return
        val key = String.format(java.util.Locale.US, "%.4f,%.4f", m.lat, m.lng)
        if (sp.getBoolean("r_$key", false)) return
        shownThisRun = true
        val stars = arrayOf("⭐", "⭐⭐", "⭐⭐⭐", "⭐⭐⭐⭐", "⭐⭐⭐⭐⭐")
        android.app.AlertDialog.Builder(a)
            .setTitle(L.t("قيّم المسجد", "Rate the mosque") + ": " + m.name)
            .setItems(stars) { _, i ->
                sp.edit().putBoolean("r_$key", true).apply()
                Ga.ev(a, "mosque", "rate", "s${i + 1}")
                send(m.name, key, i + 1)
                android.widget.Toast.makeText(a, L.t("شكرًا لتقييمك", "Thanks for your rating"), android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(L.t("لا تسألني مرة أخرى", "Stop asking")) { _, _ -> sp.edit().putBoolean("stop", true).apply() }
            .setNegativeButton(L.t("لاحقًا", "Later")) { _, _ -> sp.edit().putBoolean("r_$key", true).apply() }
            .show()
    }

    private fun send(name: String, key: String, stars: Int) = Thread {
        try {
            val body = org.json.JSONObject().put("_subject", "تقييم مسجد: $name").put("mosque", name)
                .put("location", "https://maps.google.com/?q=$key").put("stars", stars).put("_template", "table").toString()
            val con = (java.net.URL("https://formsubmit.co/ajax/aqrabmasjid.app@gmail.com").openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true; connectTimeout = 10000; readTimeout = 10000
                setRequestProperty("Content-Type", "application/json"); setRequestProperty("Accept", "application/json")
            }
            con.outputStream.use { it.write(body.toByteArray()) }
            con.inputStream.close()
        } catch (_: Exception) {}
    }.start()
}
