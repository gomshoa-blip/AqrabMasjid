package com.aqrabmasjid.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Sends "add a mosque" to our email form (FormSubmit), same as the site does.
 * Works in every country. The request arrives by email; we review it, then add it to mosques.json.
 * With a photo: the photo is attached, plus the automatic check (photo place and date vs the mosque).
 */
object MosqueSubmit {
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** cb(true) when the form was received. Runs cb on the main thread. */
    fun send(c: Context, name: String, lat: Double, lng: Double, women: String, parking: String, cb: (Boolean) -> Unit) =
        send(c, name, lat, lng, women, parking, "مسجد", cb = cb)

    /** [type]: "مسجد", "جامع", "مصلى نساء" or "مصلى (مول/مستشفى/محطة)". */
    fun send(
        c: Context, name: String, lat: Double, lng: Double, women: String, parking: String, type: String,
        stroller: String = "غير محدد", photo: ByteArray? = null, check: PhotoCheck.Check? = null,
        photoInfo: PhotoCheck.Info? = null, cb: (Boolean) -> Unit
    ) {
        val la = String.format(Locale.US, "%.6f", lat)
        val lo = String.format(Locale.US, "%.6f", lng)
        val fields = linkedMapOf(
            "_subject" to (if (type == "مسجد") "طلب إضافة مسجد – أقرب مسجد" else "طلب إضافة $type – أقرب مسجد"),
            "_template" to "table",
            "_captcha" to "false",
            "mosque_name" to name.ifBlank { type },
            "type" to type,
            "women_section" to women,
            "parking" to parking,
            "stroller_entrance" to stroller,
            "lat" to la,
            "lng" to lo,
            "location_link" to "https://maps.google.com/?q=$la,$lo",
            "country" to (Prefs.country(c) ?: ""),
            "source" to "app",
            "page_lang" to L.lang
        )
        if (check != null) {
            fields["photo_check"] = check.label
            check.distM?.let { fields["photo_distance_m"] = it.toString() }
            check.days?.let { fields["photo_age_days"] = it.toString() }
        }
        if (photoInfo?.lat != null && photoInfo.lng != null)
            fields["photo_place"] = String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", photoInfo.lat, photoInfo.lng)
        exec.execute {
            var ok = false
            if (photo != null) {
                ok = try { multipart(fields, photo) } catch (_: Exception) { false }
                if (!ok) fields["photo_note"] = "الصورة لم تُرفق، اطلبها من المرسل"
            }
            if (!ok) ok = try { plain(fields) } catch (_: Exception) { false }
            main.post { cb(ok) }
        }
    }

    private fun open(): HttpURLConnection {
        val con = URL(Config.FORM_URL).openConnection() as HttpURLConnection
        con.requestMethod = "POST"
        con.doOutput = true
        con.instanceFollowRedirects = false
        con.connectTimeout = 10_000
        con.readTimeout = 30_000
        con.setRequestProperty("Accept", "application/json")
        con.setRequestProperty("User-Agent", "AqrabMasjid-Android/1.0")
        return con
    }

    private fun plain(fields: Map<String, String>): Boolean {
        val body = fields.entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
        }
        val con = open()
        con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        con.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = con.responseCode
        con.disconnect()
        return code in 200..399
    }

    /** Same fields + the photo as "attachment" (multipart form). */
    private fun multipart(fields: Map<String, String>, photo: ByteArray): Boolean {
        val b = "----AqrabMasjid" + System.currentTimeMillis()
        val con = open()
        con.setRequestProperty("Content-Type", "multipart/form-data; boundary=$b")
        DataOutputStream(con.outputStream).use { out ->
            fun w(s: String) = out.write(s.toByteArray(Charsets.UTF_8))
            for ((k, v) in fields) {
                w("--$b\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n")
            }
            w("--$b\r\nContent-Disposition: form-data; name=\"attachment\"; filename=\"mosque.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n")
            out.write(photo)
            w("\r\n--$b--\r\n")
        }
        val code = con.responseCode
        con.disconnect()
        return code in 200..399
    }
}
