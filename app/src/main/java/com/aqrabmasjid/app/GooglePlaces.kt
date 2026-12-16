package com.aqrabmasjid.app

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors

/**
 * Nearest mosques from Google (Places API, Nearby Search), for the Android Auto list only.
 * Free use is 5,000 searches a month for ALL users together. The real limit is the daily quota set
 * in Google Cloud (160 a day): over it Google answers 429 and we use the free list (MosqueRepo).
 * Google results are never saved on the phone (Google rules).
 */
object GooglePlaces {
    /** One phone can not use up the share of everyone. */
    private const val MAX_PER_PHONE_DAY = 10
    private val exec = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())

    /** Google's quota day starts at midnight Pacific time. */
    private fun quotaDay() = SimpleDateFormat("yyyyMMdd", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("America/Los_Angeles") }.format(Date())

    /** Callback on the main thread. Google first; the free list if there is no key, no quota or any error. */
    fun nearby(c: Context, lat: Double, lng: Double, cb: (List<Mosque>?) -> Unit) {
        val app = c.applicationContext
        val sp = app.getSharedPreferences("gplaces", Context.MODE_PRIVATE)
        val day = quotaDay()
        val used = if (sp.getString("day", null) == day) sp.getInt("used", 0) else 0
        if (BuildConfig.PLACES_KEY.isEmpty() || used >= MAX_PER_PHONE_DAY) {
            MosqueRepo.nearby(app, lat, lng, cb); return
        }
        sp.edit().putString("day", day).putInt("used", used + 1).apply()
        exec.execute {
            val list = try { search(app, lat, lng) } catch (e: QuotaException) {
                // Finished for today: do not ask again until tomorrow
                sp.edit().putString("day", day).putInt("used", MAX_PER_PHONE_DAY).apply(); null
            } catch (_: Exception) { null }
            main.post { if (list.isNullOrEmpty()) MosqueRepo.nearby(app, lat, lng, cb) else cb(list) }
        }
    }

    private class QuotaException : Exception()

    private fun search(c: Context, lat: Double, lng: Double): List<Mosque> {
        val body = JSONObject()
            .put("includedTypes", JSONArray().put("mosque"))
            .put("maxResultCount", 10)
            .put("rankPreference", "DISTANCE")
            .put("languageCode", if (L.t("ar", "en") == "ar") "ar" else "en")
            .put("locationRestriction", JSONObject().put("circle", JSONObject()
                .put("center", JSONObject().put("latitude", lat).put("longitude", lng))
                .put("radius", 10000.0)))
        val con = URL("https://places.googleapis.com/v1/places:searchNearby").openConnection() as HttpURLConnection
        try {
            con.requestMethod = "POST"
            con.connectTimeout = 5000
            con.readTimeout = 6000
            con.doOutput = true
            con.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            con.setRequestProperty("X-Goog-Api-Key", BuildConfig.PLACES_KEY)
            // Only these two fields: more fields cost more
            con.setRequestProperty("X-Goog-FieldMask", "places.displayName,places.location")
            // The key works only from our app
            con.setRequestProperty("X-Android-Package", c.packageName)
            certSha1(c)?.let { con.setRequestProperty("X-Android-Cert", it) }
            con.outputStream.use { it.write(body.toString().toByteArray()) }
            if (con.responseCode == 429) throw QuotaException()
            if (con.responseCode != 200) throw Exception("HTTP ${con.responseCode}")
            val arr = JSONObject(con.inputStream.bufferedReader().readText()).optJSONArray("places") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val p = arr.getJSONObject(i)
                val loc = p.optJSONObject("location") ?: return@mapNotNull null
                val la = loc.optDouble("latitude"); val lo = loc.optDouble("longitude")
                if (la.isNaN() || lo.isNaN()) return@mapNotNull null
                val name = p.optJSONObject("displayName")?.optString("text")?.takeIf { it.isNotBlank() } ?: "مسجد"
                Mosque(name, la, lo, MosqueRepo.distanceKm(lat, lng, la, lo), kind = MosqueRepo.kindOf(name, null))
            }.sortedBy { it.distKm }
        } finally {
            con.disconnect()
        }
    }

    /** SHA-1 of the app's signing key, as Google wants it (hex, no colons). */
    @Suppress("DEPRECATION")
    private fun certSha1(c: Context): String? = try {
        val sig = if (Build.VERSION.SDK_INT >= 28)
            c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners?.firstOrNull()
        else c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
        sig?.let { s -> MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02X".format(it) } }
    } catch (_: Exception) { null }
}
