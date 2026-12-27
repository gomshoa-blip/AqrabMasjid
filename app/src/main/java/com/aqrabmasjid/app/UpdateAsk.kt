package com.aqrabmasjid.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.install.model.UpdateAvailability

/**
 * «يوجد تحديث جديد»: a normal message (never forced) when Google Play has a newer version for this phone.
 * Same rules as the iPhone (UpdatePrompt.swift). Works only for an app installed from Google Play.
 * "Later" or "Update": quiet for 7 days. The calm moment is chosen by [StoreRate].
 */
object UpdateAsk {
    private const val HOUR = 60 * 60_000L
    private const val CHECK_GAP = 6 * HOUR
    private const val ASK_GAP = 7 * 24 * HOUR

    private fun sp(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)

    fun due(c: Context): Boolean {
        val p = sp(c)
        val now = System.currentTimeMillis()
        return now - p.getLong("upd_check", 0L) > CHECK_GAP && now - p.getLong("upd_ask", 0L) > ASK_GAP
    }

    /** Ask Google Play; show the message if there is an update, else run [none]. */
    fun check(a: Activity, none: () -> Unit) {
        AppUpdateManagerFactory.create(a.applicationContext).appUpdateInfo.addOnCompleteListener { t ->
            if (a.isFinishing || !a.hasWindowFocus()) return@addOnCompleteListener
            if (t.isSuccessful) sp(a).edit().putLong("upd_check", System.currentTimeMillis()).apply()
            if (t.isSuccessful && t.result.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE) runCatching { show(a) }
            else none()
        }
    }

    private fun show(a: Activity) {
        val x = TEXT[L.lang] ?: TEXT.getValue("en")
        AlertDialog.Builder(a).setTitle(x[0]).setMessage(x[1])
            .setPositiveButton(x[2]) { _, _ -> Ga.ev(a, "update", "update", "tap"); openStore(a) }
            .setNegativeButton(x[3]) { _, _ -> Ga.ev(a, "update", "later", "tap") }
            .show()
        sp(a).edit().putLong("upd_ask", System.currentTimeMillis()).apply()
    }

    private fun openStore(a: Activity) {
        val id = a.packageName
        runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")).setPackage("com.android.vending")) }
            .onFailure { runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id"))) } }
    }

    /** Title, message, update, later. Same texts in UpdatePrompt.swift. */
    private val TEXT = mapOf(
        "ar" to arrayOf("يوجد تحديث جديد", "نزلت نسخة أحدث من «أقرب مسجد». حدّث التطبيق لتحصل على آخر التحسينات.", "تحديث", "لاحقًا"),
        "en" to arrayOf("New update available", "A newer version of Aqrab Masjid is out. Update the app to get the latest improvements.", "Update", "Later"),
        "ur" to arrayOf("نیا اپ ڈیٹ دستیاب ہے", "«أقرب مسجد» کا نیا ورژن آ گیا ہے۔ تازہ ترین بہتری کے لیے ایپ اپ ڈیٹ کریں۔", "اپ ڈیٹ کریں", "بعد میں"),
        "id" to arrayOf("Pembaruan baru tersedia", "Versi baru Aqrab Masjid sudah ada. Perbarui aplikasi untuk mendapatkan perbaikan terbaru.", "Perbarui", "Nanti"),
        "bn" to arrayOf("নতুন আপডেট এসেছে", "Aqrab Masjid-এর নতুন সংস্করণ এসেছে। সর্বশেষ উন্নতি পেতে অ্যাপটি আপডেট করুন।", "আপডেট করুন", "পরে"),
        "tr" to arrayOf("Yeni güncelleme var", "Aqrab Masjid'in yeni sürümü çıktı. Son iyileştirmeler için uygulamayı güncelleyin.", "Güncelle", "Sonra"),
        "fr" to arrayOf("Nouvelle mise à jour disponible", "Une nouvelle version d'Aqrab Masjid est sortie. Mettez l'application à jour pour profiter des dernières améliorations.", "Mettre à jour", "Plus tard"),
        "it" to arrayOf("Nuovo aggiornamento disponibile", "È uscita una nuova versione di Aqrab Masjid. Aggiorna l'app per avere gli ultimi miglioramenti.", "Aggiorna", "Più tardi"),
        "es" to arrayOf("Nueva actualización disponible", "Hay una versión nueva de Aqrab Masjid. Actualice la aplicación para tener las últimas mejoras.", "Actualizar", "Más tarde"),
        "ru" to arrayOf("Доступно обновление", "Вышла новая версия Aqrab Masjid. Обновите приложение, чтобы получить последние улучшения.", "Обновить", "Позже"),
        "sw" to arrayOf("Sasisho jipya lipo", "Toleo jipya la Aqrab Masjid limetoka. Sasisha programu upate maboresho mapya.", "Sasisha", "Baadaye"),
        "fa" to arrayOf("به‌روزرسانی جدید موجود است", "نسخهٔ تازهٔ «أقرب مسجد» آمده است. برای دریافت آخرین بهبودها برنامه را به‌روز کنید.", "به‌روزرسانی", "بعداً"),
        "ms" to arrayOf("Kemas kini baharu tersedia", "Versi baharu Aqrab Masjid sudah ada. Kemas kini aplikasi untuk mendapatkan penambahbaikan terkini.", "Kemas kini", "Nanti"),
        "ha" to arrayOf("Akwai sabon sabuntawa", "Sabuwar sigar Aqrab Masjid ta fito. Sabunta manhajar don samun sabbin gyare-gyare.", "Sabunta", "Daga baya"),
        "fil" to arrayOf("May bagong update", "May mas bagong bersyon ng Aqrab Masjid. I-update ang app para makuha ang mga pinakabagong pagpapahusay.", "I-update", "Mamaya"),
    )
}
