package com.aqrabmasjid.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews

/**
 * Home screen widgets (5 shapes and sizes):
 * - NextPrayerWidget: next prayer, adhan + iqama, live countdown, "nearest mosque" button.
 * - DayPrayerWidget: today's five prayers, the coming one highlighted.
 * - MiniPrayerWidget: small box, next prayer + big counter (1x1 to 3x2).
 * - RoundPrayerWidget: a circle with the next prayer + big counter.
 * - StripPrayerWidget: wide light strip, the five prayers in one row.
 * - KhatmaWidget: today's wird and the khatma, tap to open the mushaf where you stopped.
 * Look (style, light/dark, color, text size) comes from WidgetLook, chosen in WidgetLookActivity.
 * The round widget has a progress ring that empties as the time to adhan / iqama runs out.
 * The countdown is a Chronometer, so it ticks by itself without waking the app.
 * The widgets are refreshed at each adhan / iqama (alarm below), and every 30 minutes by Android.
 */
object PrayerWidgets {
    const val ACTION_TICK = "com.aqrabmasjid.app.WIDGET_TICK"
    private const val MIN = 60_000L
    /** Friday: minutes before the Jumuah adhan when the khutbah counter starts. */
    private const val JUMUAH_MIN = 60L

    fun updateAll(c: Context) {
        val app = c.applicationContext
        try {
            L.init(app)
            val wm = AppWidgetManager.getInstance(app)
            val nextIds = wm.getAppWidgetIds(ComponentName(app, NextPrayerWidget::class.java))
            val dayIds = wm.getAppWidgetIds(ComponentName(app, DayPrayerWidget::class.java))
            val miniIds = wm.getAppWidgetIds(ComponentName(app, MiniPrayerWidget::class.java))
            val roundIds = wm.getAppWidgetIds(ComponentName(app, RoundPrayerWidget::class.java))
            val stripIds = wm.getAppWidgetIds(ComponentName(app, StripPrayerWidget::class.java))
            val khIds = wm.getAppWidgetIds(ComponentName(app, KhatmaWidget::class.java))
            if (khIds.isNotEmpty()) wm.updateAppWidget(khIds, khatmaViews(app))
            if (nextIds.isEmpty() && dayIds.isEmpty() && miniIds.isEmpty() && roundIds.isEmpty() && stripIds.isEmpty()) return
            if (nextIds.isNotEmpty()) wm.updateAppWidget(nextIds, nextViews(app))
            if (dayIds.isNotEmpty()) wm.updateAppWidget(dayIds, dayViews(app))
            if (miniIds.isNotEmpty()) wm.updateAppWidget(miniIds, counterViews(app, R.layout.widget_mini, R.id.mRoot, R.id.mLabel, R.id.mName, R.id.mChrono, R.id.mTime))
            if (roundIds.isNotEmpty()) wm.updateAppWidget(roundIds, counterViews(app, R.layout.widget_round, R.id.rRoot, R.id.rLabel, R.id.rName, R.id.rChrono, R.id.rTime))
            if (stripIds.isNotEmpty()) wm.updateAppWidget(stripIds, stripViews(app))
            scheduleTick(app, roundIds.isNotEmpty())
        } catch (_: Exception) {
        }
    }

    /** Only the khatma widget (called by the mushaf page after each page read). */
    fun updateKhatma(c: Context) {
        try {
            val app = c.applicationContext
            val wm = AppWidgetManager.getInstance(app)
            val ids = wm.getAppWidgetIds(ComponentName(app, KhatmaWidget::class.java))
            if (ids.isNotEmpty()) wm.updateAppWidget(ids, khatmaViews(app))
        } catch (_: Exception) {
        }
    }

    /** What the widgets show now. */
    private class Now(
        val label: String, val name: String, val adhan: Long, val iqama: Long,
        val countTo: Long?, val countLabel: String, val prayer: Prayer, val nextChange: Long
    )

    private fun now(c: Context): Now? {
        val (lat, lng) = Prefs.location(c) ?: return null
        val now = System.currentTimeMillis()
        val st = PrayerCalc.status(c, lat, lng, now)
        val t = st.time
        return if (!st.isCurrent) {
            // Friday: the khutbah starts with the Jumuah adhan
            Now(L.t("الصلاة القادمة", "Next prayer"), t.pname, t.adhan, t.iqama,
                t.adhan, if (t.isJumuah) L.t("متبقي للخطبة", "to khutbah") else L.t("متبقي للأذان", "to adhan"),
                t.prayer, t.adhan)
        } else if (t.iqama > now) {
            Now(L.t("دخل وقت صلاة", "It is now time for"), t.pname, t.adhan, t.iqama,
                t.iqama, L.t("تبقى على الإقامة", "to iqama"), t.prayer, t.iqama)
        } else {
            Now(L.t("أقيمت الصلاة", "Prayer has started"), t.pname, t.adhan, t.iqama,
                null, "", t.prayer, maxOf(t.adhan, t.iqama) + 10 * MIN)
        }
    }

    private fun openApp(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 401, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** One tap: Google Maps opens straight on the mosques around the user (search "مسجد"). */
    private fun openMosques(c: Context): PendingIntent {
        val geo = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode("مسجد")))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val maps = Intent(geo).setPackage("com.google.android.apps.maps")
        val i = if (maps.resolveActivity(c.packageManager) != null) maps else geo
        return PendingIntent.getActivity(c, 402, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun setChrono(v: RemoteViews, id: Int, target: Long?) {
        if (target == null) { v.setViewVisibility(id, View.GONE); return }
        v.setViewVisibility(id, View.VISIBLE)
        val base = SystemClock.elapsedRealtime() + (target - System.currentTimeMillis())
        v.setChronometer(id, base, null, true)
        v.setChronometerCountDown(id, true)
    }

    /** Colors of the chosen look: main text, soft text, accent (counters and labels). */
    private fun paint(v: RemoteViews, c: Context, main: IntArray = intArrayOf(), soft: IntArray = intArrayOf(), acc: IntArray = intArrayOf()) {
        val p = WidgetLook.pal(c)
        main.forEach { v.setTextColor(it, p.main) }
        soft.forEach { v.setTextColor(it, p.soft) }
        acc.forEach { v.setTextColor(it, p.accent) }
    }

    private fun num(n: Int): String = java.text.NumberFormat.getIntegerInstance(L.locale).format(n)

    private fun size(v: RemoteViews, c: Context, id: Int, base: Float) =
        v.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, WidgetLook.sp(c, base))

    fun nextViews(c: Context): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_next)
        v.setInt(R.id.wRoot, "setBackgroundResource", WidgetLook.bg(c))
        paint(v, c, main = intArrayOf(R.id.wName, R.id.wTimes, R.id.wClock),
            soft = intArrayOf(R.id.wDay, R.id.wGreg),
            acc = intArrayOf(R.id.wLabel, R.id.wLeftLabel, R.id.wChrono, R.id.wHijri))
        size(v, c, R.id.wChrono, 30f)
        v.setOnClickPendingIntent(R.id.wRoot, openApp(c))
        v.setOnClickPendingIntent(R.id.wGo, openMosques(c))
        v.setTextViewText(R.id.wGo, L.t("🕌 أقرب مسجد", "🕌 Nearest mosque"))
        // Day, Hijri and Gregorian dates (the clock is a TextClock and ticks by itself)
        val nowMs = System.currentTimeMillis()
        v.setTextViewText(R.id.wDay, java.text.SimpleDateFormat("EEEE", L.locale).format(java.util.Date(nowMs)))
        v.setTextViewText(R.id.wHijri, PrayerCalc.hijriText(nowMs))
        v.setTextViewText(R.id.wGreg, java.text.SimpleDateFormat("d MMMM yyyy", L.locale).format(java.util.Date(nowMs)))
        val n = now(c)
        if (n == null) {
            v.setTextViewText(R.id.wLabel, L.t("أقرب مسجد", "Aqrab Masjid"))
            v.setTextViewText(R.id.wName, L.t("أقرب مسجد", "Aqrab Masjid"))
            v.setTextViewText(R.id.wTimes, L.t("افتح التطبيق لتحديد موقعك", "Open the app to set your location"))
            v.setViewVisibility(R.id.wLeftRow, View.GONE)
            return v
        }
        v.setTextViewText(R.id.wLabel, n.label)
        v.setTextViewText(R.id.wName, n.name)
        v.setTextViewText(R.id.wTimes, L.t(
            "الأذان ${PrayerCalc.fmtTime(n.adhan)} · الإقامة ${PrayerCalc.fmtTime(n.iqama)}",
            "Adhan ${PrayerCalc.fmtTime(n.adhan)} · Iqama ${PrayerCalc.fmtTime(n.iqama)}"))
        if (n.countTo != null) {
            v.setViewVisibility(R.id.wLeftRow, View.VISIBLE)
            v.setTextViewText(R.id.wLeftLabel, n.countLabel)
        } else v.setViewVisibility(R.id.wLeftRow, View.GONE)
        setChrono(v, R.id.wChrono, n.countTo)
        return v
    }

    private val rowIds = intArrayOf(R.id.dRow0, R.id.dRow1, R.id.dRow2, R.id.dRow3, R.id.dRow4)
    private val nameIds = intArrayOf(R.id.dName0, R.id.dName1, R.id.dName2, R.id.dName3, R.id.dName4)
    private val adhanIds = intArrayOf(R.id.dAdhan0, R.id.dAdhan1, R.id.dAdhan2, R.id.dAdhan3, R.id.dAdhan4)
    private val iqamaIds = intArrayOf(R.id.dIqama0, R.id.dIqama1, R.id.dIqama2, R.id.dIqama3, R.id.dIqama4)

    private fun dayViews(c: Context): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_day)
        v.setInt(R.id.dRoot, "setBackgroundResource", WidgetLook.bg(c))
        paint(v, c, main = nameIds + adhanIds + intArrayOf(R.id.dHead), soft = iqamaIds + intArrayOf(R.id.dSub),
            acc = intArrayOf(R.id.dChrono))
        for (id in nameIds + adhanIds + iqamaIds) size(v, c, id, 17f)
        size(v, c, R.id.dHead, 20f); size(v, c, R.id.dChrono, 20f)
        v.setOnClickPendingIntent(R.id.dRoot, openApp(c))
        v.setOnClickPendingIntent(R.id.dGo, openMosques(c))
        v.setTextViewText(R.id.dGo, L.t("🕌  خذني لأقرب مسجد", "🕌  Take me to nearest mosque"))
        val loc = Prefs.location(c)
        val n = now(c)
        if (loc == null || n == null) {
            v.setTextViewText(R.id.dHead, L.t("افتح التطبيق لتحديد موقعك", "Open the app to set your location"))
            v.setViewVisibility(R.id.dChrono, View.GONE)
            return v
        }
        v.setTextViewText(R.id.dHead, if (n.countTo != null) "${n.name} · ${n.countLabel}" else "${n.name} · ${n.label}")
        setChrono(v, R.id.dChrono, n.countTo)
        val nowMs = System.currentTimeMillis()
        v.setTextViewText(R.id.dSub, PrayerCalc.hijriText(nowMs))
        // The day of the shown prayer (after Isha it is tomorrow's Fajr, so tomorrow's times)
        val list = PrayerCalc.day(c, loc.first, loc.second, n.adhan).list
        for ((i, p) in list.withIndex()) {
            if (i > 4) break
            v.setTextViewText(nameIds[i], p.pname)
            v.setTextViewText(adhanIds[i], PrayerCalc.fmtTime(p.adhan))
            v.setTextViewText(iqamaIds[i], PrayerCalc.fmtTime(p.iqama))
            v.setInt(rowIds[i], "setBackgroundResource",
                if (p.prayer == n.prayer) WidgetLook.rowOn(c) else R.drawable.widget_row_off)
        }
        return v
    }

    /**
     * Small and round widgets: the same big counter as the app.
     * Red in the last 30 min before adhan (counts down), green for 30 min after adhan (counts up).
     */
    private fun counterViews(c: Context, layout: Int, root: Int, label: Int, name: Int, chrono: Int, time: Int): RemoteViews {
        val v = RemoteViews(c.packageName, layout)
        v.setOnClickPendingIntent(root, openApp(c))
        val round = layout == R.layout.widget_round
        v.setInt(root, "setBackgroundResource", if (round) WidgetLook.roundBg(c) else WidgetLook.bg(c))
        paint(v, c, main = intArrayOf(name), soft = intArrayOf(time), acc = intArrayOf(label, chrono))
        size(v, c, chrono, 22f)
        if (round) v.setViewVisibility(R.id.rRing, View.GONE)
        val loc = Prefs.location(c)
        if (loc == null) {
            v.setTextViewText(label, L.t("أقرب مسجد", "Aqrab Masjid"))
            v.setTextViewText(name, "🕌")
            v.setTextViewText(time, L.t("افتح التطبيق", "Open the app"))
            v.setViewVisibility(chrono, View.GONE)
            return v
        }
        val now = System.currentTimeMillis()
        val st = PrayerCalc.status(c, loc.first, loc.second, now)
        val t = st.time
        v.setTextViewText(name, t.pname)
        v.setViewVisibility(chrono, View.VISIBLE)
        val yellow = WidgetLook.pal(c).accent; val red = yellow; val green = yellow; val gold = yellow
        // Round widget: the ring shows the time left (last 60 min before adhan, then adhan to iqama)
        if (round) {
            val frac = when {
                !st.isCurrent && t.adhan - now <= 60L * MIN -> (t.adhan - now) / (60f * MIN)
                st.isCurrent && t.iqama > now -> (t.iqama - now).toFloat() / maxOf(1L, t.iqama - t.adhan)
                st.isCurrent -> 0f
                else -> 1f
            }
            v.setImageViewBitmap(R.id.rRing, WidgetLook.ring(c, frac))
            v.setViewVisibility(R.id.rRing, View.VISIBLE)
        }
        val base = SystemClock.elapsedRealtime() + (t.adhan - now)
        if (!st.isCurrent) {
            // The counter starts 60 min before adhan (Friday: counts to the start of the khutbah)
            val soon = t.adhan - now <= 60L * MIN
            v.setTextViewText(label, when {
                soon && t.isJumuah -> L.t("باقي على الخطبة", "Time left to khutbah")
                else -> L.t("الصلاة القادمة", "Next prayer")
            })
            v.setChronometer(chrono, base, null, true)
            v.setChronometerCountDown(chrono, true)
            v.setTextColor(chrono, if (soon) red else gold)
            v.setTextColor(label, if (soon) red else gold)
            v.setTextViewText(time, L.t("الأذان ${PrayerCalc.fmtTime(t.adhan)}", "Adhan ${PrayerCalc.fmtTime(t.adhan)}"))
        } else if (t.iqama > now) {
            // After adhan: counts down to the iqama
            v.setTextViewText(label, if (t.isJumuah) L.t("بدأت الخطبة", "Khutbah started") else L.t("دخل وقت صلاة", "It is now time for"))
            v.setChronometer(chrono, SystemClock.elapsedRealtime() + (t.iqama - now), null, true)
            v.setChronometerCountDown(chrono, true)
            v.setTextColor(chrono, green)
            v.setTextColor(label, green)
            v.setTextViewText(time, if (t.isJumuah) L.t("خطبة الجمعة", "Jumuah khutbah")
                else L.t("الإقامة ${PrayerCalc.fmtTime(t.iqama)}", "Iqama ${PrayerCalc.fmtTime(t.iqama)}"))
        } else {
            v.setTextViewText(label, L.t("أقيمت الصلاة", "Prayer has started"))
            v.setTextColor(label, gold)
            v.setViewVisibility(chrono, View.GONE)
            v.setTextViewText(time, L.t("الإقامة ${PrayerCalc.fmtTime(t.iqama)}", "Iqama ${PrayerCalc.fmtTime(t.iqama)}"))
        }
        return v
    }

    private val sColIds = intArrayOf(R.id.sCol0, R.id.sCol1, R.id.sCol2, R.id.sCol3, R.id.sCol4)
    private val sNameIds = intArrayOf(R.id.sName0, R.id.sName1, R.id.sName2, R.id.sName3, R.id.sName4)
    private val sTimeIds = intArrayOf(R.id.sTime0, R.id.sTime1, R.id.sTime2, R.id.sTime3, R.id.sTime4)

    /** Wide light strip: the five prayers in one row, the coming one in green. */
    private fun stripViews(c: Context): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_strip)
        v.setInt(R.id.sRoot, "setBackgroundResource", WidgetLook.bg(c))
        val pal = WidgetLook.pal(c)
        v.setOnClickPendingIntent(R.id.sRoot, openApp(c))
        val loc = Prefs.location(c)
        val n = now(c)
        if (loc == null || n == null) {
            v.setTextViewText(sNameIds[2], L.t("افتح التطبيق", "Open the app"))
            return v
        }
        val list = PrayerCalc.day(c, loc.first, loc.second, n.adhan).list
        for ((i, p) in list.withIndex()) {
            if (i > 4) break
            val on = p.prayer == n.prayer
            v.setTextViewText(sNameIds[i], p.pname)
            v.setTextViewText(sTimeIds[i], PrayerCalc.fmtTime(p.adhan))
            v.setInt(sColIds[i], "setBackgroundResource", if (on) R.drawable.widget_strip_on else R.drawable.widget_row_off)
            v.setTextColor(sNameIds[i], if (on) 0xFFFFFFFF.toInt() else pal.main)
            v.setTextColor(sTimeIds[i], if (on) 0xFFF6D46B.toInt() else pal.accent)
        }
        return v
    }

    /** Khatma widget: data sent by the mushaf page (QuranActivity → WidgetLook prefs "kh_*"). */
    fun khatmaViews(c: Context): RemoteViews {
        L.init(c.applicationContext)
        val v = RemoteViews(c.packageName, R.layout.widget_khatma)
        v.setInt(R.id.kRoot, "setBackgroundResource", WidgetLook.bg(c))
        paint(v, c, main = intArrayOf(R.id.kPct, R.id.kLeft), soft = intArrayOf(R.id.kKh), acc = intArrayOf(R.id.kTitle))
        size(v, c, R.id.kLeft, 13f); size(v, c, R.id.kKh, 12f)
        val k = Khatma.read(c)
        val open = PendingIntent.getActivity(
            c, 404, Intent(c, QuranActivity::class.java).putExtra("page", k.page)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        v.setOnClickPendingIntent(R.id.kRoot, open)
        v.setOnClickPendingIntent(R.id.kGo, open)
        v.setTextViewText(R.id.kGo, L.t("▶ أكمل من صفحة ${num(k.page)}", "▶ Continue from page ${k.page}"))
        v.setTextViewText(R.id.kKh, L.t("الختمة ${num(k.khPct)}٪ · ختمات ${num(k.done)}", "Khatma ${k.khPct}% · done ${k.done}"))
        if (k.n <= 0) {
            v.setTextViewText(R.id.kPct, L.t("الختمة ${num(k.khPct)}٪", "${k.khPct}%"))
            v.setProgressBar(R.id.kBar, 100, k.khPct, false)
            v.setTextViewText(R.id.kLeft, L.t("اختر وردك اليومي من المصحف", "Pick your daily wird in the mushaf"))
            return v
        }
        val pct = minOf(100, k.today * 100 / k.n)
        v.setTextViewText(R.id.kPct, L.t("${num(pct)}٪", "$pct%"))
        v.setProgressBar(R.id.kBar, 100, pct, false)
        val left = maxOf(0, k.n - k.today)
        v.setTextViewText(R.id.kLeft, when {
            left == 0 && k.behind == 0 -> L.t("✅ أتممت وردك اليوم", "✅ Today's wird is done")
            left == 0 -> L.t("فاتك ${num(k.behind)} صفحة من الأيام الماضية", "${k.behind} pages missed on past days")
            k.behind > 0 -> L.t("باقي ${num(left)} صفحة اليوم + ${num(k.behind)} فاتت", "$left pages left today + ${k.behind} missed")
            else -> L.t("باقي ${num(left)} من ${num(k.n)} صفحات اليوم", "$left of ${k.n} pages left today")
        })
        return v
    }

    /** Refresh the widgets at the next change (adhan, iqama, end of prayer). */
    private fun scheduleTick(c: Context, ring: Boolean = false) {
        val n = now(c) ?: return
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            c, 403, Intent(c, NextPrayerWidget::class.java).setAction(ACTION_TICK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val nowMs = System.currentTimeMillis()
        val jumuah = PrayerTime(n.prayer, n.adhan, n.iqama).isJumuah
        val red = n.adhan - 60L * MIN
        val change = if (red > nowMs && red < n.nextChange) red else n.nextChange
        var at = maxOf(change + 2_000, nowMs + 60_000)
        // The ring moves: refresh every 5 minutes while it counts (last 60 min before adhan, until iqama)
        val counting = (n.adhan - nowMs in 1..60L * MIN) || (nowMs >= n.adhan && n.iqama > nowMs)
        if (ring && counting) at = minOf(at, nowMs + 5 * MIN)
        try {
            if (Alerts.canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC, at, pi)
        } catch (_: Exception) {
        }
    }
}

class NextPrayerWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, wm: AppWidgetManager, ids: IntArray) = PrayerWidgets.updateAll(c)
    override fun onReceive(c: Context, i: Intent) {
        super.onReceive(c, i)
        if (i.action == PrayerWidgets.ACTION_TICK) PrayerWidgets.updateAll(c)
    }
}

class DayPrayerWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, wm: AppWidgetManager, ids: IntArray) = PrayerWidgets.updateAll(c)
}

class MiniPrayerWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, wm: AppWidgetManager, ids: IntArray) = PrayerWidgets.updateAll(c)
}

class RoundPrayerWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, wm: AppWidgetManager, ids: IntArray) = PrayerWidgets.updateAll(c)
}

class StripPrayerWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, wm: AppWidgetManager, ids: IntArray) = PrayerWidgets.updateAll(c)
}

class KhatmaWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, wm: AppWidgetManager, ids: IntArray) = PrayerWidgets.updateAll(c)
}
