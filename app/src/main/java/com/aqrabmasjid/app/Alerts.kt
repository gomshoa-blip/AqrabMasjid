package com.aqrabmasjid.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarPendingIntent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.aqrabmasjid.app.car.MasjidCarAppService

/**
 * Two alerts per prayer: at adhan, and 10 minutes later for iqama (not for Jumuah).
 * Only the next alert is scheduled; when it fires, the one after it is scheduled.
 */
object Alerts {
    /** App name first, so a smart watch (e.g. Huawei) shows which app sent the alert. */
    /** Modern look (19 Dec): no app name and no emoji at the start of the title. */
    fun brand(s: String): String = s.dropWhile { !it.isLetterOrDigit() }.trim()
    // New channel id: Android does not allow changing the sound of an existing channel
    const val CHANNEL = "prayer_soft_v5"
    /** Adhan / iqama alert (own id, so it pops up as new; 300 is the quiet countdown) */
    const val ALERT_ID = 301
    private const val LIVE_UNTIL = "live_until"

    /**
     * 28 Dec 2026: only the newest alert stays, older ones are removed so they do not pile up.
     * Kept: a counter that is still running (to the adhan, iqama or Fajr), and an alert shown in the
     * same minute (phone + watch alerts come together). Radio, Quran and other services are not touched.
     */
    fun onlyLatest(c: Context, keep: Int) {
        try {
            val now = System.currentTimeMillis()
            for (s in c.getSystemService(NotificationManager::class.java).activeNotifications) {
                val old = s.id == ALERT_ID || s.id in 310..350   // 300 = countdown to adhan, it ends by itself
                if (!old || s.id == keep || now - s.postTime < 60_000) continue
                if (s.notification.extras.getLong(LIVE_UNTIL) > now) continue
                // Adhan voice (320) and dhikr counter (340) are running services with the same numbers
                if (s.notification.flags and (android.app.Notification.FLAG_FOREGROUND_SERVICE or android.app.Notification.FLAG_ONGOING_EVENT) != 0) continue
                NotificationManagerCompat.from(c).cancel(s.id)
            }
        } catch (_: Exception) {}
    }
    const val PRE_CHANNEL = "prayer_count_v2"   // 16 Dec 2026: high importance (v1 was LOW and hidden on some phones)
    /** Smart watch: vibration only, no sound. Long buzz at adhan, short buzz near iqama. */
    const val WATCH_ADHAN_CH = "prayer_watch_adhan_v1"
    const val WATCH_NEAR_CH = "prayer_watch_near_v1"
    private const val OLD_CHANNEL = "prayer_alerts"
    const val ACTION_SHOW_MOSQUES = "com.aqrabmasjid.app.SHOW_MOSQUES"
    private const val MIN = 60_000L
    /** Minutes before adhan when the countdown notification appears. */
    const val PRE_MIN = 60

    /** Alert sound the user picks. Android fixes the sound per channel, so each choice has its own channel. */
    enum class Tone(val channel: String, val ar: String, val en: String, val raw: Int?) {
        // Short takbeer from Masjid Al-Haram (Wikimedia Commons, CC)
        TAKBEER("prayer_takbeer_v1", "🕋 تكبير الحرم (الله أكبر)", "🕋 Haram takbeer (Allahu Akbar)", R.raw.takbeer_makkah),
        // DEFAULT everywhere since 30 Dec 2026: one short soft ring (people found the beeps scary, like a siren)
        RING("prayer_ring_v1", "رنّة هادئة", "Soft ring", R.raw.soft_ring),
        SOFT("prayer_soft_v5", "نغمة هادئة", "Soft chime", R.raw.prayer_chime),
        BELL("prayer_bell_v5", "جرس (نغمتين)", "Bell (two notes)", R.raw.prayer_bell),
        BELL1("prayer_bell1_v5", "جرس واحد", "Single bell", R.raw.tone_bell1),
        CHIME3("prayer_chime3_v5", "ثلاث نغمات صاعدة", "Three rising chimes", R.raw.tone_chime3),
        WOOD("prayer_wood_v5", "نغمة خشبية", "Wooden tones", R.raw.tone_wood),
        DIGITAL("prayer_digital_v5", "تنبيه رقمي", "Digital beep", R.raw.tone_digital),
        // Plain beeps, no music (old-phone style): 1 beep before adhan, 2 at adhan, 3 after adhan, 4 at iqama
        BEEPS("prayer_beep1_v2", "صفارة تصاعدية (1-2-3-4)", "Plain beeps (1-2-3-4)", R.raw.tone_beep1),
        // 22 Dec 2026: the two voice recordings were removed; who had chosen them gets the main sound
        // Full adhan in a muezzin's voice (played by AdhanService; the alert itself only vibrates)
        ADHAN("prayer_adhan_v5", "🕌 الأذان بصوت المؤذن", "🕌 Full adhan (muezzin)", null),
        VIBRATE("prayer_vibrate_v5", "اهتزاز فقط", "Vibrate only", null),
        SILENT("prayer_silent_v5", "صامت (بدون صوت واهتزاز)", "Silent", null),
        // A sound the user picked from the phone. Its channel id changes with each new sound.
        CUSTOM("", "نغمة من جهازي", "From my phone", null);
        val label: String get() = L.t(ar, en)
    }

    fun createChannel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel(OLD_CHANNEL)
        // Old channels (they showed a number on the app icon)
        for (old in listOf("prayer_gong_v1", "prayer_alerts_v2", "prayer_bell_v1", "prayer_bell1_v1", "prayer_chime3_v1",
                "prayer_wood_v1", "prayer_digital_v1", "prayer_vibrate_v1", "prayer_silent_v1",
                "prayer_soft_v3", "prayer_bell_v3", "prayer_bell1_v3", "prayer_chime3_v3", "prayer_wood_v3",
                "prayer_digital_v3", "prayer_vibrate_v3", "prayer_silent_v3", "prayer_pre_v1",
                // 18 Dec: v4 / beep v1 replaced by new channels made at HIGH importance, so the alert
                // pops up on top of the screen (Android can not raise an old channel that was lowered)
                "prayer_soft_v4", "prayer_bell_v4", "prayer_bell1_v4", "prayer_chime3_v4", "prayer_wood_v4",
                "prayer_digital_v4", "prayer_adhan_v4", "prayer_vibrate_v4", "prayer_silent_v4",
                "prayer_voice_pre_v1", "prayer_voice_iqama_v1", "prayer_beep1_v1", "prayer_beep2_v1", "prayer_beep3_v1", "prayer_beep4_v1"))
            nm.deleteNotificationChannel(old)
        // Countdown to adhan: HIGH importance (always shown in the bar and lock screen), but no sound or vibration
        nm.createNotificationChannel(NotificationChannel(PRE_CHANNEL, L.t("العد التنازلي للأذان", "Countdown to adhan"),
            NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false); setShowBadge(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC })
        for ((id, name, pat) in listOf(
                Triple(WATCH_ADHAN_CH, L.t("الساعة الذكية - دخول الوقت", "Smart watch - prayer time"), longArrayOf(0, 600, 300, 600, 300, 600)),
                Triple(WATCH_NEAR_CH, L.t("الساعة الذكية - قرب الإقامة", "Smart watch - iqama soon"), longArrayOf(0, 200, 150, 200)))) {
            nm.createNotificationChannel(NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply {
                description = L.t("اهتزاز صامت بدون صوت، يظهر في الساعة المربوطة بالجوال", "Silent vibration, shown on the watch paired with the phone")
                setSound(null, null); enableVibration(true); vibrationPattern = pat; setShowBadge(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            })
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        // The user's own sound
        val cu = customUri(c)
        var cid = sp(c).getString("custom_ch", null)
        if (cid != null && !cid.endsWith("_ls")) {   // made before badges were off / before lock screen was public
            nm.deleteNotificationChannel(cid)
            cid = "prayer_custom_" + System.currentTimeMillis() + "_ls"
            sp(c).edit().putString("custom_ch", cid).apply()
        }
        if (cu != null && cid != null) {
            val ch = NotificationChannel(cid, L.t("تنبيه الصلاة - نغمة من جهازي", "Prayer alerts - my sound"), NotificationManager.IMPORTANCE_HIGH)
            ch.setShowBadge(false)
            ch.lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            ch.setSound(cu, attrs)
            ch.enableVibration(true)
            ch.vibrationPattern = longArrayOf(0, 250, 150, 250)
            nm.createNotificationChannel(ch)
        }
        // Plain beeps: one channel per count (Android fixes the sound per channel)
        for ((n, raw) in listOf(2 to R.raw.tone_beep2, 3 to R.raw.tone_beep3, 4 to R.raw.tone_beep4)) {
            val ch = NotificationChannel("prayer_beep${n}_v2", L.t("تنبيه الصلاة - $n صفارات", "Prayer alerts - $n beeps"), NotificationManager.IMPORTANCE_HIGH)
            ch.setShowBadge(false)
            ch.lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            ch.setSound(soundUri(c, raw), attrs)
            ch.enableVibration(true)
            ch.vibrationPattern = longArrayOf(0, 250, 150, 250)
            nm.createNotificationChannel(ch)
        }
        for (t in Tone.values()) {
            if (t == Tone.CUSTOM) continue
            val ch = NotificationChannel(t.channel, L.t("تنبيه الصلاة - ${t.ar}", "Prayer alerts - ${t.en}"),
                if (t == Tone.SILENT) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_HIGH)
            ch.description = L.t("تنبيه قبل الأذان، وعند الأذان، وبعده بـ 7 دقائق، وعند الإقامة", "Alert before adhan, at adhan, 7 minutes later, and at iqama")
            ch.setShowBadge(false)
            // Show the whole alert on the lock screen
            ch.lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            ch.setBypassDnd(false)
            if (t.raw != null) ch.setSound(soundUri(c, t.raw), attrs) else ch.setSound(null, null)
            ch.enableVibration(t != Tone.SILENT)
            if (t != Tone.SILENT) ch.vibrationPattern = longArrayOf(0, 250, 150, 250)
            nm.createNotificationChannel(ch)
        }
    }

    private fun sp(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)

    fun customUri(c: Context): Uri? = sp(c).getString("custom_uri", null)?.let { Uri.parse(it) }
    fun customName(c: Context): String? = sp(c).getString("custom_name", null)

    /** Save a sound the user picked, and make a new channel for it (Android can't change a channel's sound). */
    fun setCustom(c: Context, uri: Uri, name: String) {
        val nm = c.getSystemService(NotificationManager::class.java)
        sp(c).getString("custom_ch", null)?.let { nm.deleteNotificationChannel(it) }
        sp(c).edit()
            .putString("custom_uri", uri.toString())
            .putString("custom_name", name)
            .putString("custom_ch", "prayer_custom_" + System.currentTimeMillis() + "_ls")
            .putString("tone", Tone.CUSTOM.name)
            .apply()
        createChannel(c)
    }

    /** Channel to post the alert on, for the sound the user picked. */
    fun channelFor(c: Context, atAdhan: Boolean = false, t: Tone = tone(c), beeps: Int = 1): String {
        val beepCh = if (beeps in 2..4) "prayer_beep${beeps}_v2" else Tone.BEEPS.channel
        if (t == Tone.BEEPS) return beepCh
        // Full adhan: only the adhan alert uses it; the other alerts use the default ring
        if (t == Tone.ADHAN) return if (atAdhan) Tone.ADHAN.channel else Tone.RING.channel
        if (t == Tone.CUSTOM) {
            val id = sp(c).getString("custom_ch", null)
            if (id != null && customUri(c) != null) return id
            return Tone.RING.channel
        }
        return t.channel
    }

    fun soundUri(c: Context, raw: Int): Uri = Uri.parse("android.resource://${c.packageName}/$raw")

    fun tone(c: Context): Tone =
        runCatching { Tone.valueOf(c.getSharedPreferences("aqrab", Context.MODE_PRIVATE).getString("tone", "RING")!!) }.getOrDefault(Tone.RING)

    fun setTone(c: Context, t: Tone) =
        c.getSharedPreferences("aqrab", Context.MODE_PRIVATE).edit().putString("tone", t.name).apply()

    /**
     * Notification body like the "Al-Moazin" app: Hijri date on top, a big live countdown
     * next to the prayer and its adhan time, and the iqama (or a note) under it.
     * [target] is the time the countdown goes to; [left] says what it counts to.
     */
    private fun countdownViews(c: Context, prayer: Prayer, adhan: Long, target: Long, left: String, sub: String, head: String? = null, small: Boolean = false): android.widget.RemoteViews {
        // small = closed notification (48dp only): smaller text, so the countdown is not cut
        val v = android.widget.RemoteViews(c.packageName, if (small) R.layout.notif_countdown_small else R.layout.notif_countdown)
        val now = System.currentTimeMillis()
        // Clean alert: no date line, only prayer, countdown and one short line
        v.setTextViewText(R.id.nDate, left)
        v.setViewVisibility(R.id.nDate, android.view.View.GONE)
        v.setTextViewText(R.id.nPrayer, head ?: "${pn(prayer, adhan)} ${PrayerCalc.fmtTime(adhan)}")
        v.setTextViewText(R.id.nSub, sub)
        val base = android.os.SystemClock.elapsedRealtime() + (target - now)
        v.setChronometer(R.id.nChrono, base, null, true)
        v.setChronometerCountDown(R.id.nChrono, true)
        return v
    }

    /** Closed alert after the adhan: the iqama countdown on one side, the dua for entering the mosque under the title. */
    private fun duaRow(c: Context, head: String, iqama: Long, dua: String = "«اللهم افتح لي أبواب رحمتك»") =
        android.widget.RemoteViews(c.packageName, R.layout.notif_countdown_row).also { v ->
            v.setTextViewText(R.id.nPrayer, head)
            v.setTextViewText(R.id.nSub, dua)
            v.setTextColor(R.id.nChrono, android.graphics.Color.parseColor("#E53935"))
            v.setChronometer(R.id.nChrono, android.os.SystemClock.elapsedRealtime() + (iqama - System.currentTimeMillis()), null, true)
            v.setChronometerCountDown(R.id.nChrono, true)
        }

    /** Countdown to adhan: prayer and its time, «متبقي على الأذان», and the big countdown beside them. Open ([iqama] given): bigger, with the iqama time. */
    private fun preRow(c: Context, prayer: Prayer, adhan: Long, iqama: Long? = null): android.widget.RemoteViews {
        val v = android.widget.RemoteViews(c.packageName, R.layout.notif_countdown_row)
        v.setTextViewText(R.id.nPrayer, "${pn(prayer, adhan)} ${PrayerCalc.fmtTime(adhan)}")
        v.setTextViewText(R.id.nSub, L.t("متبقي على الأذان", "Time to adhan") +
            (iqama?.let { "\n" + L.t("الإقامة ${PrayerCalc.fmtTime(it)}", "Iqama ${PrayerCalc.fmtTime(it)}") } ?: ""))
        if (iqama != null) {
            v.setInt(R.id.nSub, "setMaxLines", 2)
            v.setTextViewTextSize(R.id.nPrayer, android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            v.setTextViewTextSize(R.id.nSub, android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            v.setTextViewTextSize(R.id.nChrono, android.util.TypedValue.COMPLEX_UNIT_SP, 22f)
        }
        v.setChronometer(R.id.nChrono, android.os.SystemClock.elapsedRealtime() + (adhan - System.currentTimeMillis()), null, true)
        v.setChronometerCountDown(R.id.nChrono, true)
        return v
    }

    /**
     * 30 minutes before adhan: a quiet notification with a live countdown to the adhan.
     * At adhan it is replaced by the adhan alert, whose countdown goes on to the iqama.
     */
    /** Put the countdown back after the user swiped it (until the adhan). */
    fun repost(c: Context, prayer: Prayer, adhan: Long, iqama: Long) {
        if (System.currentTimeMillis() >= adhan - 2_000) return
        L.init(c); createChannel(c); showPre(c, prayer, adhan, iqama, sound = false)
    }

    /** The user changed «تثبيت العداد في الأعلى»: redraw the countdown if it is showing now (never an adhan alert). */
    fun refreshCountdown(c: Context) {
        try {
            val x = c.getSystemService(NotificationManager::class.java).activeNotifications
                .firstOrNull { it.id == 300 }?.notification?.extras ?: return
            val pr = x.getString("cd_prayer")?.let { runCatching { Prayer.valueOf(it) }.getOrNull() } ?: return
            repost(c, pr, x.getLong("cd_adhan"), x.getLong("cd_iqama"))
        } catch (_: Exception) {}
    }

    private fun showPre(c: Context, prayer: Prayer, adhan: Long, iqama: Long, sound: Boolean = true, t: Tone = tone(c), voice: Boolean = false) {
        val now = System.currentTimeMillis()
        if (adhan <= now) return
        val open = PendingIntent.getActivity(
            c, 202, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // At the chosen time it rings once with the user's tone; opened later (app start) it stays quiet
        val n = NotificationCompat.Builder(c, if (voice) Tone.ADHAN.channel else if (sound) channelFor(c, false, t) else PRE_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_mosque).setLargeIcon(null as android.graphics.Bitmap?)   // quiet countdown: one logo is enough, more room for the clock
            .setColor(0xFF0B3D2E.toInt())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentTitle(Alerts.brand(L.t("${pn(prayer, adhan)} · الأذان ${PrayerCalc.fmtTime(adhan)}", "${pn(prayer, adhan)} · Adhan ${PrayerCalc.fmtTime(adhan)}")))
            .setContentText(L.t("الإقامة ${PrayerCalc.fmtTime(iqama)}", "Iqama ${PrayerCalc.fmtTime(iqama)}"))
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setSilent(!sound)
            .setLocalOnly(!sound)   // quiet countdown stays on the phone; the watch gets only the real alerts
            .setNumber(0)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setTimeoutAfter(adhan - now + 3_000)   // gone at adhan, so it never counts below zero (-00:24)
            // 16 Dec 2026: high importance and can not be removed until adhan
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(Prefs.cdPin(c)).setAutoCancel(false)
            // Android 14+ lets users swipe even ongoing alerts: if swiped, put it back at once (quietly)
            // (only when the user keeps it pinned)
            .setDeleteIntent(if (!Prefs.cdPin(c)) null else PendingIntent.getBroadcast(c, 203,
                Intent(c, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_REPOST)
                    .putExtra("prayer", prayer.name).putExtra("adhan", adhan).putExtra("iqama", iqama),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .addExtras(android.os.Bundle().apply {
                putString("cd_prayer", prayer.name); putLong("cd_adhan", adhan); putLong("cd_iqama", iqama)
            })
            // 17 Dec 2026: always our own big countdown. The Android 16 "Live Update" does not allow own layouts,
            // so there the countdown was only a small grey system clock stuck to the title.
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(preRow(c, prayer, adhan))
            .setCustomBigContentView(preRow(c, prayer, adhan, iqama))
            .build()
        try {
            if (sound) NotificationManagerCompat.from(c).cancel(300)   // new alert pops up; quiet updates stay quiet
            NotificationManagerCompat.from(c).notify(300, n)
            if (sound) onlyLatest(c, 300)
        } catch (_: SecurityException) {}
    }

    /** Prayer name for alerts: "الجمعة" on Friday instead of "الظهر". */
    private fun pn(p: Prayer, adhan: Long): String = PrayerTime(p, adhan, adhan).pname

    /** Friday Dhuhr = Jumuah: there is a khutbah, so no iqama alert. */
    private fun isJumuah(t: PrayerTime): Boolean {
        if (t.prayer != Prayer.DHUHR) return false
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = t.adhan }
        return cal.get(java.util.Calendar.DAY_OF_WEEK) == java.util.Calendar.FRIDAY
    }

    fun canExact(c: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun scheduleNext(c: Context) {
        val app = c.applicationContext
        L.init(app)   // also sets the Hijri fix and the clock of a city chosen by hand (the app may be closed)
        val am = app.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            app, 100, Intent(app, AlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.cancel(pi)
        Silent.schedule(app)   // auto silent mode has its own alarm
        Occasions.schedule(app)   // evening reminder for tomorrow's occasions
        Rewards.schedule(app)   // section 16: gentle rewards reminders
        Gentle.schedule(app)    // gentle reminders: daily, Duha, last hour of Friday, last third of the night
        if (!Prefs.alertsOn(app)) return
        val (lat, lng) = Prefs.location(app) ?: return

        val now = System.currentTimeMillis()
        data class Ev(val at: Long, val type: String, val t: PrayerTime)
        val events = PrayerCalc.around(app, lat, lng, now).flatMap {
            val p = it.prayer
            val evs = mutableListOf<Ev>()
            // Silent live countdown in the notification bar (60 min before adhan by default)
            if (Prefs.cdOn(app, p)) evs += Ev(it.adhan - Prefs.cdMin(app, p) * MIN, "count", it)
            if (Prefs.alOn(app, Prefs.Sec.PRE, p)) evs += Ev(it.adhan - Prefs.alMin(app, Prefs.Sec.PRE, p) * MIN, "pre", it)
            if (Prefs.alOn(app, Prefs.Sec.ADHAN, p)) evs += Ev(it.adhan, "adhan", it)
            // After adhan: "iqama in X min"; then at the iqama time (no fixed iqama on Friday)
            if (!isJumuah(it)) {
                val after = it.adhan + Prefs.alMin(app, Prefs.Sec.AFTER, p) * MIN
                if (Prefs.alOn(app, Prefs.Sec.AFTER, p) && after > it.adhan && after < it.iqama - MIN) evs += Ev(after, "after", it)
                if (Prefs.alOn(app, Prefs.Sec.IQAMA, p) && it.iqama > it.adhan) evs += Ev(it.iqama, "iqama", it)
                if (Prefs.alOn(app, Prefs.Sec.OUT, p)) evs += Ev(it.iqama + Prefs.alMin(app, Prefs.Sec.OUT, p) * MIN, "out", it)
            }
            // Smart watch: silent buzz at adhan (if the adhan alert is off or silent), and N minutes before iqama
            if (Prefs.watchOn(app)) {
                val adhanBuzz = Prefs.alOn(app, Prefs.Sec.ADHAN, p) && (Prefs.alTone(app, Prefs.Sec.ADHAN, p) ?: tone(app)) != Tone.SILENT
                if (Prefs.watchAdhan(app) && !adhanBuzz) evs += Ev(it.adhan, "watch_adhan", it)
                val near = it.iqama - Prefs.watchNearMin(app) * MIN
                // Skip if another alert of this prayer already buzzes within a minute of it
                if (Prefs.watchNear(app) && !isJumuah(it) && near > it.adhan + MIN &&
                    evs.none { e -> e.type != "pre" && e.type != "out" && kotlin.math.abs(e.at - near) < MIN })
                    evs += Ev(near, "watch_near", it)
            }
            // Dua after the adhan (optional, 3 minutes after it by default). Here and not in Gentle: it needs the exact minute
            if (Gentle.xOn(app, "adua")) evs += Ev(it.adhan + Gentle.xMin(app, "adua") * MIN, "adua", it)
            // Suhoor alert before Fajr (all year, time chosen by the user)
            if (it.prayer == Prayer.FAJR && Prefs.suhoorOn(app))
                evs += Ev(it.adhan - Prefs.suhoorMin(app) * MIN, "suhoor", it)
            // Friday: read Surat Al-Kahf (9:00 AM), and go early for the khutbah (1 hour before adhan)
            if (isJumuah(it)) {
                val nine = java.util.Calendar.getInstance().apply {
                    timeInMillis = it.adhan
                    set(java.util.Calendar.HOUR_OF_DAY, 9); set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                }.timeInMillis
                if (nine < it.adhan - 60 * MIN) evs += Ev(nine, "kahf", it)
                evs += Ev(it.adhan - 60 * MIN, "early", it)
            }
            evs
        }
        // Already inside the 30 minutes before adhan (app just opened): show the countdown now
        // (11 Dec 2026) not again if it is already showing — opening the app must not send a new alert to the watch
        events.firstOrNull { (it.type == "pre" || it.type == "count") && now >= it.at && now < it.t.adhan }?.let {
            val shown = try { (app.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager)
                .activeNotifications.any { n -> n.id == 300 } } catch (_: Exception) { false }
            if (!shown) { L.init(app); createChannel(app); showPre(app, it.t.prayer, it.t.adhan, it.t.iqama, sound = false) }
        }
        val next = events.filter { it.at > now + 5_000 }.minByOrNull { it.at } ?: return

        // Everything due at that same time goes together (e.g. Friday: the countdown and «بكّر إلى المسجد» are both
        // 60 min before adhan). The quiet countdown comes first, so the alert with sound replaces it.
        val batch = events.filter { it.at in next.at..next.at + 5_000 }.sortedBy { if (it.type == "count") 0 else 1 }
        val intent = Intent(app, AlarmReceiver::class.java)
            .putExtra("evs", batch.map { "${it.type}|${it.t.prayer.name}|${it.t.adhan}|${it.t.iqama}" }.toTypedArray())
        val pending = PendingIntent.getBroadcast(
            app, 100, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (canExact(app)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at, pending)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at, pending)
    }

    /** Friday reminders: Surat Al-Kahf in the morning, and going early to the mosque before Jumuah. */
    private fun showFriday(c: Context, type: String, adhan: Long) {
        val kahf = type == "kahf"
        val title = if (kahf) L.t("📖 الجمعة: لا تنسَ سورة الكهف", "📖 Friday: don't forget Surat Al-Kahf")
                    else L.t("🕌 الجمعة: بكّر إلى المسجد", "🕌 Friday: go early to the mosque")
        val text = if (kahf)
            L.t("«من قرأ سورة الكهف في يوم الجمعة أضاء له من النور ما بين الجمعتين» رواه الحاكم والبيهقي\nاضغط لفتح سورة الكهف",
                "Reading Surat Al-Kahf on Friday gives light until the next Friday (Al-Hakim, Al-Bayhaqi).\nTap to open Surat Al-Kahf")
        else
            L.t("«إذا كان يوم الجمعة وقفت الملائكة على باب المسجد يكتبون الأول فالأول» متفق عليه\nأذان الجمعة ${PrayerCalc.fmtTime(adhan)}",
                "On Friday, the angels stand at the mosque door writing who comes first (Bukhari, Muslim).\nJumuah adhan ${PrayerCalc.fmtTime(adhan)}")
        val open = if (kahf) Intent(c, QuranActivity::class.java).putExtra("page", 293)
                   else Intent(c, MainActivity::class.java)
        val pending = PendingIntent.getActivity(c, if (kahf) 203 else 204, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, channelFor(c))
            .setSmallIcon(R.drawable.ic_stat_mosque).setLargeIcon(null as android.graphics.Bitmap?).setColor(0xFF0B3D2E.toInt())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentTitle(Alerts.brand(title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setTimeoutAfter(if (kahf) 6 * 60 * MIN else 60 * MIN)
            .build()
        try { NotificationManagerCompat.from(c).notify(if (kahf) 310 else 311, n); onlyLatest(c, if (kahf) 310 else 311) } catch (_: SecurityException) {}
    }

    /** Watch: big short text and a "go to the nearest mosque" button that opens the app on the phone. */
    private fun watchExt(c: Context, open: PendingIntent) = NotificationCompat.WearableExtender()
        .addAction(NotificationCompat.Action.Builder(R.drawable.ic_stat_mosque, L.t("🕌 أقرب مسجد", "🕌 Nearest mosque"), open).build())

    /** Smart watch alert: vibration only, no sound. Shown on the phone too, and mirrored to the paired watch. */
    private fun showWatch(c: Context, near: Boolean, prayer: Prayer, adhan: Long, iqama: Long) {
        val now = System.currentTimeMillis()
        val left = ((iqama - now + 30_000) / MIN).toInt().coerceAtLeast(1)
        val title = if (near) L.t("⌚ إقامة ${pn(prayer, adhan)} بعد $left د", "⌚ ${pn(prayer, adhan)} iqama in $left min")
                    else L.t("🕌 دخل وقت ${pn(prayer, adhan)}", "🕌 ${pn(prayer, adhan)} time")
        val text = if (near) L.t("الإقامة ${PrayerCalc.fmtTime(iqama)}", "Iqama ${PrayerCalc.fmtTime(iqama)}")
                   else L.t("الأذان ${PrayerCalc.fmtTime(adhan)} · الإقامة ${PrayerCalc.fmtTime(iqama)}", "Adhan ${PrayerCalc.fmtTime(adhan)} · Iqama ${PrayerCalc.fmtTime(iqama)}")
        val open = PendingIntent.getActivity(c, 206, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, if (near) WATCH_NEAR_CH else WATCH_ADHAN_CH)
            .setSmallIcon(R.drawable.ic_stat_mosque).setLargeIcon(null as android.graphics.Bitmap?).setColor(0xFF0B3D2E.toInt())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentTitle(Alerts.brand(title))
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setSilent(false)
            .setLocalOnly(false)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .extend(watchExt(c, open))
            .setTimeoutAfter(if (near) (iqama - now + 2 * MIN).coerceAtLeast(MIN) else 15 * MIN)
            .build()
        try { NotificationManagerCompat.from(c).notify(322, n); onlyLatest(c, 322) } catch (_: SecurityException) {}
    }

    /** After prayer: dua for leaving the mosque. */
    private fun showOut(c: Context, t: Tone, voice: Boolean) {
        val text = L.t("«اللهم إني أسألك من فضلك»", "«اللهم إني أسألك من فضلك»\nO Allah, I ask You of Your bounty")
        val open = PendingIntent.getActivity(c, 208, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, if (voice) Tone.ADHAN.channel else channelFor(c, false, t))
            .setSmallIcon(R.drawable.ic_stat_mosque).setColor(0xFF0B3D2E.toInt())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentTitle(brand(L.t("دعاء الخروج من المسجد", "Dua when leaving the mosque")))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setTimeoutAfter(20 * MIN)
            .build()
        try { NotificationManagerCompat.from(c).notify(323, n); onlyLatest(c, 323) } catch (_: SecurityException) {}
    }

    /** Dua after the adhan (Sahih al-Bukhari 614). Quiet while the full adhan voice is still playing. */
    private fun showAdhanDua(c: Context) {
        val dua = "«اللهم ربَّ هذه الدعوة التامة، والصلاة القائمة، آتِ محمدًا الوسيلة والفضيلة، وابعثه مقامًا محمودًا الذي وعدته»"
        val text = if (L.lang == "ar") "$dua رواه البخاري" else if (L.lang == "en") "$dua\nO Allah, Lord of this perfect call and the prayer to be performed, grant Muhammad the station of nearness and the excellence, and raise him to the praised station You promised him (Bukhari)" else dua
        val open = PendingIntent.getActivity(c, 209, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, if (Adhan.playing) channelFor(c, false, Tone.SILENT) else channelFor(c))
            .setSmallIcon(R.drawable.ic_stat_mosque).setColor(0xFF0B3D2E.toInt())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentTitle(brand(L.t("دعاء الأذان", "Dua after the adhan")))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setTimeoutAfter(15 * MIN)
            .build()
        try { NotificationManagerCompat.from(c).notify(324, n); onlyLatest(c, 324) } catch (_: SecurityException) {}
    }

    /** Ramadan: time for suhoor, Fajr adhan at … */
    private fun showSuhoor(c: Context, fajr: Long) {
        val title = L.t("🌙 السحور: أذان الفجر ${PrayerCalc.fmtTime(fajr)}", "🌙 Suhoor: Fajr adhan at ${PrayerCalc.fmtTime(fajr)}")
        val text = L.t("«تسحّروا فإن في السحور بركة» متفق عليه", "“Eat suhoor, for in suhoor there is blessing” (Bukhari, Muslim)")
        val open = PendingIntent.getActivity(c, 205, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, channelFor(c))
            .setSmallIcon(R.drawable.ic_stat_mosque).setLargeIcon(null as android.graphics.Bitmap?).setColor(0xFF0B3D2E.toInt())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentTitle(Alerts.brand(title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setWhen(fajr).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            .setTimeoutAfter(fajr - System.currentTimeMillis() + 60_000)
            .addExtras(android.os.Bundle().apply { putLong(LIVE_UNTIL, fajr) })
            .build()
        try { NotificationManagerCompat.from(c).notify(312, n); onlyLatest(c, 312) } catch (_: SecurityException) {}
    }

    fun show(c: Context, type0: String, prayer: Prayer, adhan: Long, iqama: Long) {
        // Sound chosen for this prayer and this part of the alerts page
        val sec = when (type0) { "pre" -> Prefs.Sec.PRE; "adhan" -> Prefs.Sec.ADHAN; "after" -> Prefs.Sec.AFTER; "out" -> Prefs.Sec.OUT; else -> Prefs.Sec.IQAMA }
        val t = Prefs.alTone(c, sec, prayer) ?: tone(c)
        val type = if (type0 == "after") "iqama" else type0
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        L.init(c)
        createChannel(c)
        if (type0 != "count") BeepMute.restore(c)   // the dhikr mic turned the sounds off: this alert must be heard
        if (type0 == "count") { showPre(c, prayer, adhan, iqama, sound = false); return }
        // The user's own sound from the phone: we play it, and the alert itself only vibrates
        fun own(title: String) = t == Tone.CUSTOM && Own.start(c, sec, prayer, title)
        if (type == "pre") {
            showPre(c, prayer, adhan, iqama, t = t, voice = adhan > System.currentTimeMillis() && own(L.t("${pn(prayer, adhan)} · الأذان ${PrayerCalc.fmtTime(adhan)}", "${pn(prayer, adhan)} · Adhan ${PrayerCalc.fmtTime(adhan)}")))
            return
        }
        if (type == "kahf" || type == "early") { showFriday(c, type, adhan); return }
        if (type == "out") { showOut(c, t, own(L.t("دعاء الخروج من المسجد", "Dua when leaving the mosque"))); return }
        if (type == "adua") { showAdhanDua(c); return }
        if (type == "suhoor") { showSuhoor(c, adhan); return }
        if (type == "watch_adhan" || type == "watch_near") { showWatch(c, type == "watch_near", prayer, adhan, iqama); return }

        val title = if (type == "iqama") {
            val left = ((iqama - System.currentTimeMillis()) / MIN).toInt()
            if (left > 0) L.t("إقامة ${pn(prayer, adhan)} بعد $left ${if (left in 3..10) "دقائق" else "دقيقة"}", "${pn(prayer, adhan)} iqama in $left min") else L.t("حان وقت إقامة ${pn(prayer, adhan)}", "Time for ${pn(prayer, adhan)} iqama")
        } else L.t("حان الآن وقت أذان ${pn(prayer, adhan)}", "It is time for ${pn(prayer, adhan)} adhan")
        // Phone alert: a short reminder for this prayer + iqama time
        // Ramadan Maghrib: iftar dua first
        val iftar = type == "adhan" && prayer == Prayer.MAGHRIB && PrayerCalc.isRamadan(adhan)
        // The alert after the adhan (7 min later) carries the dua for entering the mosque (25 Dec 2026)
        val phoneText = when {
            type0 == "after" -> L.t("دعاء دخول المسجد: «اللهم افتح لي أبواب رحمتك»", "Entering the mosque: «اللهم افتح لي أبواب رحمتك»")
            iftar -> L.t("🌙 دعاء الإفطار: «ذهب الظمأ، وابتلّت العروق، وثبت الأجر إن شاء الله» رواه أبو داود",
                "🌙 Iftar dua: “The thirst is gone, the veins are moist, and the reward is sure, if Allah wills” (Abu Dawud)") +
                L.t("\nالإقامة ${PrayerCalc.fmtTime(iqama)}", "\nIqama ${PrayerCalc.fmtTime(iqama)}")
            else -> null
        }
        val text = buildString {
            // No mosque name: our free list misses some mosques and the saved one can be old.
            // Google Maps opens on tap and knows far more mosques.
            append(L.t("اضغط لأقرب مسجد", "Tap for the nearest mosque"))
            append(L.t(" · الإقامة ${PrayerCalc.fmtTime(iqama)}", " · Iqama ${PrayerCalc.fmtTime(iqama)}"))
        }

        // Tap on the car screen -> opens the mosques list in Android Auto
        val carIntent = Intent(ACTION_SHOW_MOSQUES)
            .setComponent(ComponentName(c, MasjidCarAppService::class.java))
        val carPending = CarPendingIntent.getCarApp(
            c, 200, carIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Friday Dhuhr = Jumuah: a khutbah, no fixed iqama, so no countdown
        val now = System.currentTimeMillis()
        val jumuah = prayer == Prayer.DHUHR &&
            java.util.Calendar.getInstance().apply { timeInMillis = adhan }.get(java.util.Calendar.DAY_OF_WEEK) == java.util.Calendar.FRIDAY
        val countdown = !jumuah && iqama > now
        // Tap on the phone -> Google Maps when the alert says «اضغط لأقرب مسجد», else the app
        val toMaps = phoneText == null && !countdown
        val phonePending = PendingIntent.getActivity(
            c, if (toMaps) 207 else 201,
            if (toMaps) Intent(c, VoiceActivity::class.java).putExtra("f", "mosque").putExtra("src", "alert")
            else Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val car = CarAppExtender.Builder()
            .setContentTitle(Alerts.brand(title))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_mosque)
            .setContentIntent(carPending)
            .setImportance(NotificationManager.IMPORTANCE_HIGH)
            .addAction(R.drawable.ic_stat_mosque, L.t("خذني لأقرب مسجد", "Take me to nearest mosque"), carPending)
            .build()

        // Full adhan voice: start it; if it can not play (no saved voice, phone on silent) use the default beeps
        val adhanVoice = type == "adhan" && t == Tone.ADHAN &&
            Adhan.start(c, prayer, L.t("أذان ${pn(prayer, adhan)}", "Adhan: ${pn(prayer, adhan)}"))
        val beeps = when (type0) { "adhan" -> 2; "after" -> 3; "iqama" -> 4; else -> 1 }
        val ch = if (own(title)) Tone.ADHAN.channel else channelFor(c, adhanVoice, t, beeps)
        val nb = NotificationCompat.Builder(c, ch)
            .setSmallIcon(R.drawable.ic_stat_mosque).setLargeIcon(null as android.graphics.Bitmap?).setColor(0xFF0B3D2E.toInt())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentTitle(Alerts.brand(title))
            .setContentText(phoneText ?: text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(phoneText ?: text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(phonePending)
            .setAutoCancel(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .extend(car)
            .extend(watchExt(c, phonePending))

        // Live countdown to iqama (the clock in the alert counts down by itself).
        if (countdown) {
            // «تبقى على إقامة صلاة الفجر» and a red mm:ss counter; the alert after the adhan also has the dua under it
            val head = L.t("تبقى على إقامة صلاة ${pn(prayer, adhan)}", "${pn(prayer, adhan)} iqama in")
            nb.setShowWhen(false)
                .setContentTitle(brand(head)).setContentText(if (type0 == "after" || iftar) phoneText else null).setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .also {
                    fun view(small: Boolean) = countdownViews(c, prayer, adhan, iqama, "", "", head, small).also { v ->
                        v.setViewVisibility(R.id.nSub, android.view.View.GONE)
                        v.setTextColor(R.id.nChrono, android.graphics.Color.parseColor("#E53935"))
                        v.setChronometer(R.id.nChrono, android.os.SystemClock.elapsedRealtime() + (iqama - now), L.t("%s دقيقة", "%s min"), true)
                        v.setChronometerCountDown(R.id.nChrono, true)
                    }
                    if (type0 == "after") {
                        it.setCustomContentView(duaRow(c, L.t("إقامة ${pn(prayer, adhan)} بعد", "${pn(prayer, adhan)} iqama in"), iqama))
                        it.setCustomBigContentView(view(false).also { v ->
                            v.setViewVisibility(R.id.nSub, android.view.View.VISIBLE)
                            v.setInt(R.id.nSub, "setMaxLines", 2)
                            v.setTextViewText(R.id.nSub, phoneText) })
                    } else if (iftar) {
                        // Ramadan Maghrib: the iftar dua under the iqama countdown
                        it.setCustomContentView(duaRow(c, L.t("إقامة ${pn(prayer, adhan)} بعد", "${pn(prayer, adhan)} iqama in"), iqama, "«ذهب الظمأ وابتلّت العروق وثبت الأجر إن شاء الله»"))
                        it.setCustomBigContentView(view(false).also { v ->
                            v.setViewVisibility(R.id.nSub, android.view.View.VISIBLE)
                            v.setInt(R.id.nSub, "setMaxLines", 4)
                            v.setTextViewText(R.id.nSub, phoneText) })
                    } else {
                        it.setCustomContentView(view(true))
                        it.setCustomBigContentView(view(false))
                    }
                }
                // Remove the alert a few minutes after iqama
                .setTimeoutAfter(iqama - now + 5 * MIN)
                .addExtras(android.os.Bundle().apply { putLong(LIVE_UNTIL, iqama) })
        } else {
            nb.setTimeoutAfter(40 * MIN)
        }
        // Strong alert (instead of full screen): top priority, alarm type, a clear close button,
        // and the screen lights up for a few seconds so the alert is seen
        val closePi = PendingIntent.getBroadcast(c, 330, Intent(c, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_CLOSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nb.setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .addAction(R.drawable.ic_close, L.t("إغلاق", "Close"), closePi)
        if (type == "adhan" || type == "iqama") try {
            val pm = c.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
            if (!pm.isInteractive) {
                @Suppress("DEPRECATION")
                pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "aqrab:alert").acquire(8_000L)
            }
        } catch (_: Exception) {}
        val n = nb.build()

        try {
            // Post as a NEW alert with its own id (not an update of the quiet countdown 300),
            // so Android shows it as a pop-up on top of the screen
            NotificationManagerCompat.from(c).cancel(300)
            NotificationManagerCompat.from(c).cancel(ALERT_ID)
            NotificationManagerCompat.from(c).notify(ALERT_ID, n)
            onlyLatest(c, ALERT_ID)
        } catch (_: SecurityException) {
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_CLOSE = "com.aqrabmasjid.app.ALERT_CLOSE"
        const val ACTION_REPOST = "com.aqrabmasjid.app.COUNT_REPOST"
    }
    override fun onReceive(c: Context, i: Intent) {
        // «إغلاق» on the prayer alert: remove it and stop the adhan voice
        if (i.action == ACTION_CLOSE) {
            Ga.ev(c, "alert", "close", "tap")
            try { NotificationManagerCompat.from(c).cancel(300); NotificationManagerCompat.from(c).cancel(Alerts.ALERT_ID) } catch (_: Exception) {}
            Adhan.stop(c); return
        }
        if (i.action == ACTION_REPOST) {
            val pr = i.getStringExtra("prayer")?.let { runCatching { Prayer.valueOf(it) }.getOrNull() } ?: return
            Alerts.repost(c, pr, i.getLongExtra("adhan", 0), i.getLongExtra("iqama", 0)); return
        }
        L.init(c)
        for (e in i.getStringArrayExtra("evs").orEmpty()) {
            val p = e.split("|")
            val prayer = runCatching { Prayer.valueOf(p[1]) }.getOrNull() ?: continue
            Alerts.show(c, p[0], prayer, p[2].toLongOrNull() ?: continue, p[3].toLongOrNull() ?: continue)
            Ga.ev(c, "alert", p[0], "shown")
            if (p[0] == "adhan") runCatching { RateAsk.onAdhan(c) }
        }
        Alerts.scheduleNext(c)
        PrayerWidgets.updateAll(c)
        runCatching { CalendarExport.refreshIfDue(c) }
        val wait = goAsync(); UqSync.run(c) { runCatching { wait?.finish() } }   // app not opened for days: still the newest official times
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        // Phone just started: Android 15+ does not allow sound services from here. Only set an alarm;
        // AlarmReceiver then plans the prayer alerts and refreshes the widgets.
        if (i.action == Intent.ACTION_BOOT_COMPLETED) {
            val pi = PendingIntent.getBroadcast(c, 104, Intent(c, AlarmReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val am = c.getSystemService(AlarmManager::class.java)
            val at = System.currentTimeMillis() + 2_000
            try {
                if (Alerts.canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } catch (_: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
            return
        }
        Alerts.scheduleNext(c)
        PrayerWidgets.updateAll(c)
        runCatching { CalendarExport.refreshIfDue(c) }
    }
}
