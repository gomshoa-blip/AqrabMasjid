package com.aqrabmasjid.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Calendar

/**
 * Section 16: الأجور الربانية. The page and the day log live on the site (/rewards/, localStorage in the WebView).
 * The app only keeps the gentle reminders: evening log (user time), Friday morning (go early), Sunnah after Dhuhr.
 * All off by default.
 */
object Rewards {
    private const val MIN = 60_000L
    private fun sp(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)
    fun evOn(c: Context) = sp(c).getBoolean("rw_ev", false)
    fun evTime(c: Context) = sp(c).getString("rw_evt", "21:00") ?: "21:00"
    fun friOn(c: Context) = sp(c).getBoolean("rw_fri", false)
    fun rawOn(c: Context) = sp(c).getBoolean("rw_raw", false)
    fun save(c: Context, ev: Boolean, evt: String, fri: Boolean, raw: Boolean) {
        val t = if (Regex("\\d\\d:\\d\\d").matches(evt)) evt else "21:00"
        sp(c).edit().putBoolean("rw_ev", ev).putString("rw_evt", t).putBoolean("rw_fri", fri).putBoolean("rw_raw", raw).apply()
        schedule(c)
    }

    private fun pi(c: Context, kind: String, code: Int) = PendingIntent.getBroadcast(c, code,
        Intent(c, RewardsReceiver::class.java).putExtra("k", kind),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun schedule(c: Context) {
        val app = c.applicationContext
        val am = app.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        val ev = pi(app, "ev", 110); val fr = pi(app, "fri", 111); val rw = pi(app, "raw", 112)
        am.cancel(ev); am.cancel(fr); am.cancel(rw)
        if (evOn(app)) {
            val (h, m) = evTime(app).split(":").map { it.toInt() }
            val at = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= now + 2_000) add(Calendar.DAY_OF_MONTH, 1)
            }.timeInMillis
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, ev)
        }
        if (friOn(app)) {
            val at = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 8); set(Calendar.MINUTE, 30); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                while (get(Calendar.DAY_OF_WEEK) != Calendar.FRIDAY || timeInMillis <= now + 2_000) add(Calendar.DAY_OF_MONTH, 1)
            }.timeInMillis
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fr)
        }
        if (rawOn(app)) {
            val (lat, lng) = Prefs.location(app) ?: return
            val t = PrayerCalc.upcoming(app, lat, lng, now - 60 * MIN)
                .firstOrNull { it.prayer == Prayer.DHUHR && it.adhan + 25 * MIN > now + 2_000 } ?: return
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.adhan + 25 * MIN, rw)
        }
    }

    fun notify(c: Context, kind: String) {
        L.init(c)
        val (title, text) = when (kind) {
            "fri" -> L.t("🕌 بكّر إلى الجمعة", "🕌 Go early to Jumuah") to
                L.t("من راح في الساعة الأولى فكأنما قرّب بدنة. اغتسل، والبس أحسن ثيابك، واقرأ سورة الكهف.",
                    "Who goes in the first hour is as if he offered a camel. Take a bath, wear your best, read Surah Al-Kahf.")
            "raw" -> L.t("🤲 السنن الرواتب", "🤲 Sunnah prayers") to
                L.t("12 ركعة في اليوم والليلة: بيت في الجنة. لا تنسَ ركعتين بعد الظهر.",
                    "12 rak'ahs a day: a house in Paradise. Don't forget 2 after Dhuhr.")
            else -> L.t("🌿 سجّل أجور يومك", "🌿 Log today's rewards") to
                L.t("دقيقة واحدة: صلواتك في المسجد، الرواتب، القرآن، الأذكار.",
                    "One minute: prayers in the mosque, Sunnah, Quran, adhkar.")
        }
        Alerts.createChannel(c)
        val open = PendingIntent.getActivity(c, 206, Intent(c, RewardsActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, Alerts.channelFor(c))
            .setSmallIcon(R.drawable.ic_stat_mosque)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open).setAutoCancel(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .build()
        try { NotificationManagerCompat.from(c).notify(330 + kind.length, n); Alerts.onlyLatest(c, 330 + kind.length) } catch (_: SecurityException) {}
    }
}

class RewardsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Rewards.notify(c, i.getStringExtra("k") ?: "ev")
        Rewards.schedule(c)
    }
}

/** Section 16: rewards page (site /rewards/). Reminder choices come back through window.App.setRw. */
class RewardsActivity : Activity() {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(Look.wrap(base)) }
    private lateinit var web: WebView

    inner class Bridge {
        @JavascriptInterface
        fun setRw(ev: Boolean, evt: String, fri: Boolean, raw: Boolean) {
            Rewards.save(this@RewardsActivity, ev, evt, fri, raw)
            Ga.ev(this@RewardsActivity, "rewards", "reminders", "set")
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        web = WebView(this)
        // Same look as the app: light, dark, or the phone's choice
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        web.setBackgroundColor(Color.parseColor(if (night) "#0B100D" else "#F7F5EF"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(), "App")
        web.webViewClient = object : OfflineClient(this@RewardsActivity) {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                if (u.host == Uri.parse(Config.SITE_URL).host && u.path?.startsWith("/rewards") == true) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                return true
            }
        }
        setContentView(web)
        val b = { v: Boolean -> if (v) "1" else "0" }
        web.openSite(Config.SITE_URL + "/rewards/?app=1&theme=" + (if (night) "dark" else "light") + "&lang=" + (if (L.en) "en" else "ar") +
            "&ev=" + b(Rewards.evOn(this)) + "&evt=" + Rewards.evTime(this) +
            "&fri=" + b(Rewards.friOn(this)) + "&raw=" + b(Rewards.rawOn(this)))
    }

    override fun onDestroy() { web.destroy(); super.onDestroy() }
}
