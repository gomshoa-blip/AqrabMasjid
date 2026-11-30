package com.aqrabmasjid.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Add a mosque with a photo: read where and when the photo was taken (EXIF),
 * compare it with the mosque location, and make a small copy to send.
 */
object PhotoCheck {
    data class Info(val lat: Double?, val lng: Double?, val time: Long?)

    /** Place and date from the photo. Asks for the original file, so the place is not removed. */
    fun read(c: Context, uri: Uri): Info {
        val tries = ArrayList<Uri>()
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val media = try { MediaStore.getMediaUri(c, uri) } catch (_: Exception) { null } ?: uri
                tries += MediaStore.setRequireOriginal(media)
            } catch (_: Exception) {}
        }
        tries += uri
        for (u in tries) {
            try {
                c.contentResolver.openInputStream(u)?.use { input ->
                    val ex = ExifInterface(input)
                    val ll = FloatArray(2)
                    @Suppress("DEPRECATION")
                    val hasLl = ex.getLatLong(ll) && !(ll[0] == 0f && ll[1] == 0f)
                    val d = ex.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: ex.getAttribute(ExifInterface.TAG_DATETIME)
                    val t = d?.let { runCatching { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(it)?.time }.getOrNull() }
                    val info = Info(if (hasLl) ll[0].toDouble() else null, if (hasLl) ll[1].toDouble() else null, t)
                    if (info.lat != null || u == tries.last()) return info
                }
            } catch (_: Exception) {}
        }
        return Info(null, null, null)
    }

    /** Result for the email and the screen. [km] = distance to the mosque location. */
    data class Check(val label: String, val text: String, val distM: Int?, val days: Int?)

    fun check(info: Info?, lat: Double?, lng: Double?): Check? {
        if (info == null) return null
        val days = info.time?.let { ((System.currentTimeMillis() - it) / 86_400_000L).toInt().coerceAtLeast(0) }
        if (info.lat == null || info.lng == null)
            return Check("بدون موقع – يحتاج مراجعة", L.t("ℹ️ الصورة بدون موقع. نرسلها ونتحقق منها يدويًا.",
                "ℹ️ The photo has no location. We send it and check it by hand."), null, days)
        if (lat == null || lng == null)
            return Check("فيها موقع", L.t("✅ في الصورة موقع وتاريخ", "✅ The photo has a place and date"), null, days)
        val m = (MosqueRepo.distanceKm(lat, lng, info.lat, info.lng) * 1000).toInt()
        return when {
            m > 250 -> Check("بعيدة عن الموقع", L.t("⚠️ الصورة ملتقطة على بعد $m م من موقعك الآن.", "⚠️ The photo was taken $m m from where you are."), m, days)
            days != null && days > 60 -> Check("قديمة", L.t("⚠️ الصورة قديمة ($days يوم). الأفضل صورة جديدة.", "⚠️ The photo is old ($days days). A new photo is better."), m, days)
            else -> Check("مطابقة", L.t("✅ الصورة مطابقة: على بعد $m م", "✅ Photo matches: $m m away"), m, days)
        }
    }

    /** Small JPEG (max 1600 px) for the email. Null if the photo cannot be read. */
    fun smallJpeg(c: Context, uri: Uri): ByteArray? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 1600) s *= 2
        val bmp = c.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s })
        }
        bmp?.let { b ->
            val k = minOf(1f, 1600f / maxOf(b.width, b.height))
            val small = if (k < 1f) Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) else b
            ByteArrayOutputStream().use { out -> small.compress(Bitmap.CompressFormat.JPEG, 82, out); out.toByteArray() }
        }
    } catch (_: Throwable) { null }
}
