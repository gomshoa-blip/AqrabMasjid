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
 * Home screen widgets (3 shapes and sizes):
 * - NextPrayerWidget: two halves — one prayer (name, adhan, iqama, countdown that moves from
 *   adhan to iqama by itself) and a big «أقرب مسجد» button with distance and driving time inside.
 * - DayPrayerWidget: today's five prayers, the coming one highlighted.
 * - MiniPrayerWidget: small box, next prayer + big counter (1x1 to 3x2).
 * - StripPrayerWidget: wide light strip, the five prayers in one row.
 * Look (style, light/dark, color, text size) comes from WidgetLook, chosen in WidgetLookActivity.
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
            val stripIds = wm.getAppWidgetIds(ComponentName(app, StripPrayerWidget::class.java))
            if (nextIds.isEmpty() && dayIds.isEmpty() && miniIds.isEmpty() && stripIds.isEmpty()) return
            if (nextIds.isNotEmpty()) {
                wm.updateAppWidget(nextIds, nextViews(app))
                refreshNearest(app)
            }
            if (dayIds.isNotEmpty()) wm.updateAppWidget(dayIds, dayViews(app))
            if (miniIds.isNotEmpty()) wm.updateAppWidget(miniIds, counterViews(app, R.layout.widget_mini, R.id.mRoot, R.id.mLabel, R.id.mName, R.id.mChrono, R.id.mTime))
            if (stripIds.isNotEmpty()) wm.updateAppWidget(stripIds, stripViews(app))
            scheduleTick(app)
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
                t.adhan, if (t.isJumuah) L.t("متبقي على الخطبة", "Time left to khutbah") else L.t("متبقي على الأذان", "Time left to adhan"),
                t.prayer, t.adhan)
        } else if (t.iqama > now) {
            Now(L.t("دخل وقت صلاة", "It is now time for"), t.pname, t.adhan, t.iqama,
                t.iqama, L.t("تبقى على الإقامة", "Time left to iqama"), t.prayer, t.iqama)
        } else {
            Now(L.t("أقيمت الصلاة", "Prayer has started"), t.pname, t.adhan, t.iqama,
                null, "", t.prayer, maxOf(t.adhan, t.iqama) + 10 * MIN)
        }
    }

    private fun openApp(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 401, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** One tap: the «أقرب مسجد» page (mosques sorted by driving minutes; tap one to open Google Maps). */
    private fun openMosques(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 402, Intent(c, MosquesActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /**
     * Keeps the distance / time in the widget button fresh without opening the app:
     * at most every 20 minutes, look up the mosques near the saved place and the fastest one by car.
     */
    @Volatile private var searching = false
    private fun refreshNearest(c: Context) {
        val loc = Prefs.location(c) ?: return
        if (searching || Prefs.nearestRoute(c, loc.first, loc.second) != null) return
        if (System.currentTimeMillis() - Prefs.widgetSearchTime(c) < 20 * MIN) return
        Prefs.setWidgetSearchTime(c)
        searching = true
        try {
            MosqueRepo.nearby(c, loc.first, loc.second) { result ->
                if (result.isNullOrEmpty()) { searching = false; return@nearby }
                val top = result.take(10)
                RouteTimes.get(loc.first, loc.second, null, top) { info ->
                    searching = false
                    val best = top.zip(info).minWithOrNull(MosqueRepo.rank<RouteInfo> { it.minutes }) ?: return@get
                    Prefs.saveNearest(c, best.first)
                    Prefs.saveNearestRoute(c, loc.first, loc.second, best.second.minutes, best.second.roadKm)
                    updateAll(c)
                }
            }
        } catch (_: Exception) { searching = false }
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


    private fun size(v: RemoteViews, c: Context, id: Int, base: Float) =
        v.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, WidgetLook.sp(c, base))

    fun nextViews(c: Context): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_next)
        v.setInt(R.id.wRoot, "setBackgroundResource", WidgetLook.bg(c))
        paint(v, c, main = intArrayOf(R.id.wName, R.id.wAdhan))
        size(v, c, R.id.wChrono, 26f)
        v.setOnClickPendingIntent(R.id.wPrayer, openApp(c))
        v.setOnClickPendingIntent(R.id.wGo, openMosques(c))
        v.setTextViewText(R.id.wGoTitle, L.t("أقرب مسجد", "Nearest mosque"))
        nearestInButton(v, c)
        val n = now(c)
        if (n == null) {
            v.setTextViewText(R.id.wName, L.t("أقرب مسجد", "Aqrab Masjid"))
            v.setTextViewText(R.id.wAdhan, L.t("افتح التطبيق لتحديد موقعك", "Open the app to set your location"))
            v.setViewVisibility(R.id.wLeftLabel, View.GONE)
            v.setViewVisibility(R.id.wChrono, View.GONE)
            return v
        }
        v.setTextViewText(R.id.wName, n.name)
        v.setTextViewText(R.id.wAdhan, L.t("الأذان ${PrayerCalc.fmtTime(n.adhan)}", "Adhan ${PrayerCalc.fmtTime(n.adhan)}"))
        v.setViewVisibility(R.id.wLeftLabel, View.VISIBLE)
        // Before adhan: counts to the adhan (main color). After adhan: counts to the iqama (red).
        // After the iqama: «أقيمت الصلاة» for 10 minutes, then the next prayer.
        val pal = WidgetLook.pal(c)
        val toIqama = n.countTo != null && n.countTo == n.iqama && n.adhan <= System.currentTimeMillis()
        val color = if (toIqama) 0xFFFF8A80.toInt() else pal.main   // light red: easy to see on green
        v.setTextColor(R.id.wLeftLabel, color)
        v.setTextColor(R.id.wChrono, color)
        v.setTextViewText(R.id.wLeftLabel, if (n.countTo != null) n.countLabel else n.label)
        setChrono(v, R.id.wChrono, n.countTo)
        return v
    }

    /** Nearest mosque in the yellow half: car cell (drive time, road km) and walk cell (walk time, km).
     *  Tap car = drive directions, tap walk = walking directions. */
    private fun nearestInButton(v: RemoteViews, c: Context) {
        val loc = Prefs.location(c)
        val m = Prefs.nearest(c)
        v.setOnClickPendingIntent(R.id.wGoTitle, openMosques(c))
        if (loc == null || m == null) {
            v.setTextViewText(R.id.wCarMin, L.t("اضغط", "Tap")); v.setTextViewText(R.id.wCarDist, L.t("للبحث", "to search"))
            v.setTextViewText(R.id.wWalkMin, ""); v.setTextViewText(R.id.wWalkDist, "")
            v.setOnClickPendingIntent(R.id.wCar, openMosques(c)); v.setOnClickPendingIntent(R.id.wWalk, openMosques(c))
            return
        }
        val route = Prefs.nearestRoute(c, loc.first, loc.second)
        val km = route?.second ?: m.distKm
        // No road time yet: rough guess from the straight distance (about 30 km/h in town)
        val car = route?.first ?: maxOf(1, Math.round(m.distKm * 1.3 / 30.0 * 60).toInt())
        val walkKm = m.distKm * 1.2            // streets are not straight lines
        val walk = maxOf(1, Math.round(walkKm * 1000 / 80).toInt())   // about 80 m per minute
        fun mins(n: Int) = L.t("$n ${if (n in 3..10) "دقائق" else "دقيقة"}", "$n min")
        v.setTextViewText(R.id.wCarMin, (if (route?.first == null) "≈ " else "") + mins(car))
        v.setTextViewText(R.id.wCarDist, MosqueRepo.fmtDistance(km))
        v.setTextViewText(R.id.wWalkMin, mins(walk))
        v.setTextViewText(R.id.wWalkDist, MosqueRepo.fmtDistance(walkKm))
        v.setOnClickPendingIntent(R.id.wCar, nav(c, m, false))
        v.setOnClickPendingIntent(R.id.wWalk, nav(c, m, true))
    }

    // Car / walk: open our list, get a FRESH location, then go to the nearest mosque from where you are now.
    // (The mosque saved in the widget can be from an old place, e.g. home, and send you very far.)
    private fun nav(c: Context, m: Mosque, walk: Boolean): PendingIntent = PendingIntent.getActivity(
        c, if (walk) 404 else 403,
        Intent(c, MosquesActivity::class.java)
            .putExtra(MosquesActivity.EXTRA_GO_FIRST, !m.near)
            .putExtra(MosquesActivity.EXTRA_WALK, walk)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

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
     * Small widget: the same big counter as the app.
     * Red in the last 30 min before adhan (counts down), green for 30 min after adhan (counts up).
     */
    private fun counterViews(c: Context, layout: Int, root: Int, label: Int, name: Int, chrono: Int, time: Int): RemoteViews {
        val v = RemoteViews(c.packageName, layout)
        v.setOnClickPendingIntent(root, openApp(c))
        v.setInt(root, "setBackgroundResource", WidgetLook.bg(c))
        paint(v, c, main = intArrayOf(name), soft = intArrayOf(time), acc = intArrayOf(label, chrono))
        size(v, c, chrono, 22f)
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

    /** Refresh the widgets at the next change (adhan, iqama, end of prayer). */
    private fun scheduleTick(c: Context) {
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


class StripPrayerWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, wm: AppWidgetManager, ids: IntArray) = PrayerWidgets.updateAll(c)
}

