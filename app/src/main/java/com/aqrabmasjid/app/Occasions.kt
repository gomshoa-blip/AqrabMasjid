package com.aqrabmasjid.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Calendar

/**
 * Islamic occasions (from the Hijri date, with the user's fix):
 * Ramadan, last ten nights, the two Eids, first ten of Dhul-Hijjah, Arafah, Ashura,
 * white days (13–15), Monday and Thursday. Countdown on the calendar page,
 * and a reminder the evening before (8 PM).
 */
object Occasions {
    private const val DAY = 86_400_000L
    data class Occ(val id: String, val title: String, val note: String)

    /** Occasions on the day [millis] (noon). */
    fun on(millis: Long): List<Occ> {
        val (_, m, d) = PrayerCalc.hijri(millis)
        val out = mutableListOf<Occ>()
        if (m == 9 && d == 1) out += Occ("ramadan", L.t("🌙 أول رمضان", "🌙 First day of Ramadan"), L.t("«من صام رمضان إيمانًا واحتسابًا غفر له ما تقدم من ذنبه» متفق عليه", "Whoever fasts Ramadan with faith and hope, his past sins are forgiven (Bukhari, Muslim)"))
        if (m == 9 && d >= 21 && d % 2 == 1) out += Occ("qadr", L.t("✨ ليلة ${d} من رمضان (من الوتر)", "✨ Night $d of Ramadan (odd night)"), L.t("«تحروا ليلة القدر في الوتر من العشر الأواخر» رواه البخاري", "Seek Laylat al-Qadr in the odd nights of the last ten (Bukhari)"))
        if (m == 10 && d == 1) out += Occ("fitr", L.t("🎉 عيد الفطر", "🎉 Eid al-Fitr"), L.t("تقبل الله منا ومنكم. لا تنس زكاة الفطر قبل الصلاة", "May Allah accept from us and you. Give Zakat al-Fitr before the prayer"))
        if (m == 12 && d == 1) out += Occ("hijja", L.t("🕋 أول عشر ذي الحجة", "🕋 First ten days of Dhul-Hijjah"), L.t("«ما من أيام العمل الصالح فيها أحب إلى الله من هذه الأيام» رواه البخاري", "No days are good deeds more loved by Allah than these (Bukhari)"))
        if (m == 12 && d == 9) out += Occ("arafah", L.t("🤲 يوم عرفة", "🤲 Day of Arafah"), L.t("صيام يوم عرفة يكفّر السنة الماضية والباقية. رواه مسلم", "Fasting Arafah expiates the past and coming year (Muslim)"))
        if (m == 12 && d == 10) out += Occ("adha", L.t("🎉 عيد الأضحى", "🎉 Eid al-Adha"), L.t("تقبل الله منا ومنكم", "May Allah accept from us and you"))
        if (m == 1 && d == 9) out += Occ("tasua", L.t("📿 تاسوعاء", "📿 Tasu'a (9 Muharram)"), L.t("يستحب صيامه مع عاشوراء", "Recommended to fast it with Ashura"))
        if (m == 1 && d == 10) out += Occ("ashura", L.t("📿 يوم عاشوراء", "📿 Day of Ashura"), L.t("صيام عاشوراء يكفّر السنة الماضية. رواه مسلم", "Fasting Ashura expiates the past year (Muslim)"))
        // White days; not 13 Dhul-Hijjah (days of Tashreeq, no fasting)
        if (d in 13..15 && m != 9 && !(m == 12 && d == 13)) out += Occ("white", L.t("⚪ الأيام البيض ($d)", "⚪ White days ($d)"), L.t("صيام ثلاثة أيام من كل شهر صيام الدهر كله. متفق عليه", "Fasting three days each month is like fasting all year (Bukhari, Muslim)"))
        val dow = Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.DAY_OF_WEEK)
        if ((dow == Calendar.MONDAY || dow == Calendar.THURSDAY) && m != 9 && !(m == 10 && d == 1) && !(m == 12 && d in 10..13))
            out += Occ("monthu", L.t(if (dow == Calendar.MONDAY) "📅 صيام الإثنين" else "📅 صيام الخميس", if (dow == Calendar.MONDAY) "📅 Monday fast" else "📅 Thursday fast"), L.t("«تعرض الأعمال يوم الإثنين والخميس، فأحب أن يعرض عملي وأنا صائم» رواه الترمذي", "Deeds are shown on Monday and Thursday; I love mine shown while fasting (Tirmidhi)"))
        return out
    }

    /** Next date of each occasion (one row each), with days left. */
    fun upcoming(): List<Pair<Occ, Int>> {
        val today = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }.timeInMillis
        val seen = LinkedHashMap<String, Pair<Occ, Int>>()
        for (i in 0..400) for (o in on(today + i * DAY)) if (o.id != "monthu" && o.id !in seen) seen[o.id] = o to i
        return seen.values.sortedBy { it.second }
    }

    private fun sp(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)
    fun remindOn(c: Context) = sp(c).getBoolean("occ_on", true)
    fun setRemind(c: Context, v: Boolean) = sp(c).edit().putBoolean("occ_on", v).apply()
    /** Monday/Thursday every week: off by default (many alerts). */
    fun monThuOn(c: Context) = false // reminder removed 10 Dec 2026 (user request)
    fun setMonThu(c: Context, v: Boolean) = sp(c).edit().putBoolean("occ_monthu", v).apply()

    /** Alarms: 8 PM for tomorrow's occasions; 9 PM (separate switch) for Monday/Thursday fasting. */
    fun schedule(c: Context) {
        val app = c.applicationContext
        val am = app.getSystemService(AlarmManager::class.java)
        fun at(h: Int) = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis() + 2_000) add(Calendar.DAY_OF_MONTH, 1)
        }.timeInMillis
        val pi = PendingIntent.getBroadcast(app, 102, Intent(app, OccasionReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.cancel(pi)
        if (remindOn(app)) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at(20), pi)
        val pm = PendingIntent.getBroadcast(app, 103, Intent(app, OccasionReceiver::class.java).putExtra("monthu", true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.cancel(pm)
        if (monThuOn(app)) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at(21), pm)
    }

    fun notifyTomorrow(c: Context, monThu: Boolean = false) {
        L.init(c)
        val list = on(System.currentTimeMillis() + DAY).filter { if (monThu) it.id == "monthu" && monThuOn(c) else it.id != "monthu" }
        if (list.isEmpty()) return
        Alerts.createChannel(c)
        val title = list.joinToString(" · ") { it.title } + L.t(" (غدًا)", " (tomorrow)")
        val text = list.joinToString("\n") { it.note }
        val open = PendingIntent.getActivity(c, 205, Intent(c, CalendarActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, Alerts.channelFor(c))
            .setSmallIcon(R.drawable.ic_stat_mosque)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open).setAutoCancel(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .build()
        try { NotificationManagerCompat.from(c).notify(if (monThu) 321 else 320, n); Alerts.onlyLatest(c, if (monThu) 321 else 320) } catch (_: SecurityException) {}
    }
}

class OccasionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Occasions.notifyTomorrow(c, i.getBooleanExtra("monthu", false))
        Occasions.schedule(c)
    }
}
