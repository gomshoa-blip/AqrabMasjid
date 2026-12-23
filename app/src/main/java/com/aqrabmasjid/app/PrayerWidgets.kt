package com.aqrabmasjid.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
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
 * - RadioWidget: the last radio station the user chose, with a play / stop button.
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
            updateRadio(app)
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
            for (id in miniIds) {
                val wide = isWide(wm, id)
                val v = counterViews(app, if (wide) R.layout.widget_mini_wide else R.layout.widget_mini,
                    R.id.mRoot, R.id.mLabel, R.id.mName, R.id.mChrono, R.id.mTime)
                // Title row = 1.35 of 5.95 parts of the height (widget_mini_wide): the letters must fit it, else their bottom is cut
                if (wide) v.setTextViewTextSize(R.id.mTitle, TypedValue.COMPLEX_UNIT_DIP,
                    ((wm.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) - 16) * 1.35f / 5.95f / 1.45f).coerceIn(9f, 17f))
                wm.updateAppWidget(id, v)
            }
            if (stripIds.isNotEmpty()) wm.updateAppWidget(stripIds, stripViews(app))
            scheduleTick(app)
        } catch (_: Exception) {
        }
    }

    /** True when the user made this widget much wider than high: the wide layout fills it with bigger letters. */
    private fun isWide(wm: AppWidgetManager, id: Int): Boolean {
        val o = wm.getAppWidgetOptions(id) ?: return false
        val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)    // size when the phone is upright
        val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        return w >= 200 && w >= h * 1.3f
    }

    /** Radio widget: called at every change of the radio, so the button and the text are always right. */
    fun updateRadio(c: Context) {
        try {
            val app = c.applicationContext
            val wm = AppWidgetManager.getInstance(app)
            for (id in wm.getAppWidgetIds(ComponentName(app, RadioWidget::class.java)))
                wm.updateAppWidget(id, radioViews(app, isWide(wm, id),
                    wm.getAppWidgetOptions(id)?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 0))
        } catch (_: Exception) {
        }
    }

    /** Station name on the widget: the Quran radio says «إذاعة» above the name. */
    private fun radioName(st: RadioService.Station): String =
        if (st.id == "quran") L.t("إذاعة\nالقرآن الكريم", "Holy Quran Radio – Saudi Arabia").substringBefore(" – ") else st.short

    /** Biggest size (dp) for the app name beside the logo that still fits in [room] dp. */
    private fun titleSize(text: String, room: Float, max: Float): Float {
        val p = android.graphics.Paint().apply { typeface = android.graphics.Typeface.DEFAULT_BOLD; textSize = 100f }
        return (room / (p.measureText(text) / 100f) * 0.95f).coerceIn(10f, max)
    }

    private fun radioViews(c: Context, wide: Boolean, widthDp: Int): RemoteViews {
        val v = RemoteViews(c.packageName, if (wide) R.layout.widget_radio else R.layout.widget_radio_small)
        v.setInt(R.id.rRoot, "setBackgroundResource", WidgetLook.bg(c))
        paint(v, c, main = intArrayOf(R.id.rTitle, R.id.rName), acc = intArrayOf(R.id.rStatus))
        val on = RadioService.current != null && !RadioService.paused
        val st = RadioService.station(RadioService.current) ?: RadioService.station(RadioService.last(c)) ?: RadioService.STATIONS[0]
        val title = L.t("أقرب مسجد", "Aqrab Masjid")
        v.setTextViewText(R.id.rTitle, title)
        // Small app name at the top: logo + gap = 28dp (wide) / 23dp (small), see the two layouts
        val w = if (widthDp > 0) widthDp.toFloat() else if (wide) 250f else 110f
        val size = if (wide) titleSize(title, (w - 38f) * 1.6f / 2.6f - 28f, 16f) else titleSize(title, w - 20f - 23f, 13f)
        v.setTextViewTextSize(R.id.rTitle, TypedValue.COMPLEX_UNIT_DIP, size)
        v.setTextViewText(R.id.rName, radioName(st))
        // Radio off: no status line, so the station name and the button get its place
        val status = RadioService.statusText()
        v.setTextViewText(R.id.rStatus, status)
        v.setViewVisibility(R.id.rStatus, if (status.isEmpty()) View.GONE else View.VISIBLE)
        v.setImageViewResource(R.id.rIcon, if (on) R.drawable.ic_stop else R.drawable.ic_play)
        v.setContentDescription(R.id.rIcon, if (on) L.t("إيقاف", "Stop") else L.t("تشغيل", "Play"))
        v.setOnClickPendingIntent(R.id.rRoot, openApp(c))
        v.setOnClickPendingIntent(R.id.rPlay, PendingIntent.getForegroundService(
            c, 420, Intent(c, RadioService::class.java).setAction(RadioService.ACTION_WIDGET),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        return v
    }

    /** What the widgets show now. */
    private class Now(
        val label: String, val name: String, val adhan: Long, val iqama: Long,
        val countTo: Long?, val countLabel: String, val prayer: Prayer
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
                t.prayer)
        } else if (t.iqama > now) {
            Now(L.t("دخل وقت صلاة", "It is now time for"), t.pname, t.adhan, t.iqama,
                t.iqama, L.t("تبقى على إقامة صلاة ${t.pname}", "Time left to iqama"), t.prayer)
        } else {
            Now(L.t("أقيمت الصلاة", "Prayer has started"), t.pname, t.adhan, t.iqama,
                null, "", t.prayer)
        }
    }

    private fun openApp(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 401, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** One tap: Google Maps searches «مسجد» near the phone. */
    private fun openMosques(c: Context): PendingIntent = mapsSearch(c, 402)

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
        paint(v, c, main = intArrayOf(R.id.wTop, R.id.wName, R.id.wAdhan))
        size(v, c, R.id.wChrono, 26f)
        v.setOnClickPendingIntent(R.id.wPrayer, openApp(c))
        v.setOnClickPendingIntent(R.id.wGo, openMosques(c))
        v.setTextViewText(R.id.wGoTitle, L.t("أقرب مسجد", "Nearest mosque"))
        nearestInButton(v, c)
        val n = now(c)
        if (n == null) {
            v.setViewVisibility(R.id.wTop, View.GONE)
            v.setTextViewText(R.id.wName, L.t("أقرب مسجد", "Aqrab Masjid"))
            v.setTextViewText(R.id.wAdhan, L.t("افتح التطبيق لتحديد موقعك", "Open the app to set your location"))
            v.setViewVisibility(R.id.wLeftLabel, View.GONE)
            v.setViewVisibility(R.id.wChrono, View.GONE)
            return v
        }
        v.setViewVisibility(R.id.wTop, View.VISIBLE)   // it was hidden while the place was not known
        // In the 10 minutes after the iqama the line below says «أقيمت الصلاة», so no «الصلاة القادمة» on top
        v.setTextViewText(R.id.wTop, if (n.countTo == null) "" else L.t("الصلاة القادمة", "Next prayer"))
        v.setTextViewText(R.id.wName, n.name)
        // Before the adhan: adhan time. After the adhan: iqama time.
        val timeLine = if (n.adhan <= System.currentTimeMillis())
            L.t("الإقامة ${PrayerCalc.fmtTime(n.iqama)}", "Iqama ${PrayerCalc.fmtTime(n.iqama)}")
        else L.t("الأذان ${PrayerCalc.fmtTime(n.adhan)}", "Adhan ${PrayerCalc.fmtTime(n.adhan)}")
        val temp = Weather.at(c, n.adhan)
        v.setTextViewText(R.id.wAdhan, if (temp.isEmpty()) timeLine else "$timeLine  ·  \u2066$temp\u2069")
        v.setViewVisibility(R.id.wLeftLabel, View.VISIBLE)
        // Before adhan: counts to the adhan (main color). After adhan: counts to the iqama (red).
        // After the iqama: «أقيمت الصلاة» for 10 minutes, then the next prayer.
        val pal = WidgetLook.pal(c)
        val toIqama = n.countTo != null && n.countTo == n.iqama && n.adhan <= System.currentTimeMillis()
        // Green look: white, light red for iqama. White look: dark text, dark red (white was not readable, 23 Dec 2026)
        val color = if (!toIqama) pal.main else if (WidgetLook.dark(c)) 0xFFFF8A80.toInt() else 0xFFC62828.toInt()
        v.setTextColor(R.id.wLeftLabel, color)
        v.setTextColor(R.id.wChrono, color)
        v.setTextViewText(R.id.wLeftLabel, if (n.countTo != null) n.countLabel else n.label)
        setChrono(v, R.id.wChrono, n.countTo)
        return v
    }

    /** Yellow half: one search button opens Google Maps searching «مسجد» near the phone.
     *  Free way: Google knows far more mosques than the free map (a mosque missing there
     *  sent a user 2.9 km away while he was inside another mosque). */
    private fun nearestInButton(v: RemoteViews, c: Context) {
        v.setOnClickPendingIntent(R.id.wGoTitle, mapsSearch(c, 405))
        // One general search (no car / walk): the whole yellow half opens it
        v.setTextViewText(R.id.wSearch, L.t("أقرب مسجد", "Nearest mosque"))
        v.setOnClickPendingIntent(R.id.wSearch, mapsSearch(c, 403))
        v.setOnClickPendingIntent(R.id.wGo, mapsSearch(c, 404))
    }

    private fun mapsSearch(c: Context, code: Int): PendingIntent = PendingIntent.getActivity(
        c, code,
        Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode("مسجد")))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Hijri and Gregorian date of today in one line. */
    private fun dates(): String {
        val now = System.currentTimeMillis()
        val g = L.latin(java.text.SimpleDateFormat("d MMMM yyyy", L.locale).format(java.util.Date(now))) + L.t(" م", "")
        return PrayerCalc.hijriText(now) + "  ·  " + g
    }

    /** 23 Dec 2026: a prayer stays marked in the tables for 1 hour from its adhan (Maghrib 40 min), and never less than to its iqama. */
    private fun markEnd(p: PrayerTime): Long =
        maxOf(p.adhan + (if (p.prayer == Prayer.MAGHRIB) 40 else 60) * MIN, p.iqama)

    /** The prayer to mark in today's table. Isha stays marked until midnight, then Fajr. */
    private fun marked(c: Context, loc: Pair<Double, Double>, list: List<PrayerTime>, now: Long): Prayer? {
        // Far north: yesterday's Isha can be after midnight
        val late = PrayerCalc.day(c, loc.first, loc.second, now - 24 * 60 * MIN).list.lastOrNull()
        if (late != null && sameDay(late.adhan, now) && now < markEnd(late)) return late.prayer
        val i = list.indexOfLast { it.adhan <= now }
        if (i < 0) return list.firstOrNull()?.prayer
        return if (i == list.lastIndex || now < markEnd(list[i])) list[i].prayer else list[i + 1].prayer
    }

    private val rowIds = intArrayOf(R.id.dRow0, R.id.dRow1, R.id.dRow2, R.id.dRow3, R.id.dRow4)
    private val nameIds = intArrayOf(R.id.dName0, R.id.dName1, R.id.dName2, R.id.dName3, R.id.dName4)
    private val adhanIds = intArrayOf(R.id.dAdhan0, R.id.dAdhan1, R.id.dAdhan2, R.id.dAdhan3, R.id.dAdhan4)
    private val iqamaIds = intArrayOf(R.id.dIqama0, R.id.dIqama1, R.id.dIqama2, R.id.dIqama3, R.id.dIqama4)

    private fun dayViews(c: Context): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_day)
        v.setInt(R.id.dRoot, "setBackgroundResource", WidgetLook.bg(c))
        paint(v, c, main = nameIds + adhanIds + intArrayOf(R.id.dTitle), soft = iqamaIds + intArrayOf(R.id.dDate, R.id.dHName, R.id.dHAdhan, R.id.dHIqama),
            acc = intArrayOf())
        for (id in nameIds + adhanIds + iqamaIds) size(v, c, id, 17f)
        v.setTextViewText(R.id.dTitle, L.t("أقرب مسجد", "Aqrab Masjid"))
        v.setTextViewText(R.id.dHName, L.t("الصلاة", "Prayer"))
        v.setTextViewText(R.id.dHAdhan, L.t("الأذان", "Adhan"))
        v.setTextViewText(R.id.dHIqama, L.t("الإقامة", "Iqama"))
        v.setOnClickPendingIntent(R.id.dRoot, openApp(c))
        v.setOnClickPendingIntent(R.id.dGo, openMosques(c))
        v.setTextViewText(R.id.dGo, L.t("🕌  خذني لأقرب مسجد", "🕌  Take me to nearest mosque"))
        val loc = Prefs.location(c)
        val n = now(c)
        if (loc == null || n == null) {
            v.setTextViewText(R.id.dDate, L.t("افتح التطبيق لتحديد موقعك", "Open the app to set your location"))
            return v
        }
        v.setTextViewText(R.id.dDate, dates())
        // 20 Dec 2026: after Isha keep today's times with Isha marked until midnight, then tomorrow's Fajr
        val nowMs = System.currentTimeMillis()
        val list = PrayerCalc.day(c, loc.first, loc.second, nowMs).list
        val mark = marked(c, loc, list, nowMs)
        for ((i, p) in list.withIndex()) {
            if (i > 4) break
            v.setTextViewText(nameIds[i], p.pname)
            v.setTextViewText(adhanIds[i], PrayerCalc.fmtTime(p.adhan))
            v.setTextViewText(iqamaIds[i], PrayerCalc.fmtTime(p.iqama))
            v.setInt(rowIds[i], "setBackgroundResource",
                if (p.prayer == mark) WidgetLook.rowOn(c) else R.drawable.widget_row_off)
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
        v.setTextColor(R.id.mTitle, WidgetLook.pal(c).main)
        v.setTextViewText(R.id.mTitle, L.t("أقرب مسجد", "Aqrab Masjid"))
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

    private val sIqamaIds = intArrayOf(R.id.sIqama0, R.id.sIqama1, R.id.sIqama2, R.id.sIqama3, R.id.sIqama4)

    /** Time without «ص / م» (the prayer name says it), so the digits are bigger in the narrow columns.
     *  A one-digit hour gets small side spaces: all columns then have the same letter size. */
    private fun shortTime(ms: Long): String {
        val s = PrayerCalc.fmtTime(ms).split(' ', '\u00A0', '\u202F').firstOrNull { ':' in it } ?: PrayerCalc.fmtTime(ms)
        return if (s.length < 5) "\u00A0$s\u00A0" else s
    }

    /** Five prayers side by side: app name and dates, then name, adhan and iqama; the coming one in green. */
    private fun stripViews(c: Context): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_strip)
        v.setInt(R.id.sRoot, "setBackgroundResource", WidgetLook.bg(c))
        val pal = WidgetLook.pal(c)
        paint(v, c, main = intArrayOf(R.id.sTitle), soft = intArrayOf(R.id.sDate, R.id.sAdhanLabel, R.id.sIqamaLabel))
        v.setTextViewText(R.id.sTitle, L.t("أقرب مسجد", "Aqrab Masjid"))
        v.setTextViewText(R.id.sDate, dates())
        v.setTextViewText(R.id.sAdhanLabel, L.t("الأذان", "Adhan"))
        v.setTextViewText(R.id.sIqamaLabel, L.t("الإقامة", "Iqama"))
        v.setOnClickPendingIntent(R.id.sRoot, openApp(c))
        val loc = Prefs.location(c)
        val n = now(c)
        if (loc == null || n == null) {
            v.setTextViewText(R.id.sDate, L.t("افتح التطبيق لتحديد موقعك", "Open the app to set your location"))
            return v
        }
        // 20 Dec 2026: after Isha keep today's times with Isha marked until midnight, then tomorrow's Fajr
        val nowMs = System.currentTimeMillis()
        val list = PrayerCalc.day(c, loc.first, loc.second, nowMs).list
        val mark = marked(c, loc, list, nowMs)
        for ((i, p) in list.withIndex()) {
            if (i > 4) break
            val on = p.prayer == mark
            v.setTextViewText(sNameIds[i], p.pname)
            v.setTextViewText(sTimeIds[i], shortTime(p.adhan))
            v.setTextViewText(sIqamaIds[i], shortTime(p.iqama))
            v.setTextColor(sIqamaIds[i], if (on) 0xFFFFFFFF.toInt() else pal.soft)
            v.setInt(sColIds[i], "setBackgroundResource", if (on) R.drawable.widget_strip_on else R.drawable.widget_row_off)
            v.setTextColor(sNameIds[i], if (on) 0xFFFFFFFF.toInt() else pal.main)
            v.setTextColor(sTimeIds[i], if (on) 0xFFF6D46B.toInt() else pal.accent)
        }
        return v
    }

    /**
     * Refresh the widgets exactly at each change: 60 min before adhan, adhan, iqama, 10 min after iqama, when the mark moves.
     * Each change has its own alarm, so one missed alarm does not stop the next ones.
     * 15 Dec 2026: the counter went below zero (-02:32) after the iqama, because the refresh came late:
     * the alarm did not wake the phone, and it was pushed 60 s ahead when the widget had just been updated.
     */
    private fun sameDay(a: Long, b: Long): Boolean {
        val x = java.util.Calendar.getInstance().apply { timeInMillis = a }
        val y = java.util.Calendar.getInstance().apply { timeInMillis = b }
        return x.get(java.util.Calendar.YEAR) == y.get(java.util.Calendar.YEAR) && x.get(java.util.Calendar.DAY_OF_YEAR) == y.get(java.util.Calendar.DAY_OF_YEAR)
    }

    private fun nextMidnight(): Long = java.util.Calendar.getInstance().apply {
        add(java.util.Calendar.DAY_OF_YEAR, 1); set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun scheduleTick(c: Context) {
        val n = now(c) ?: return
        val am = c.getSystemService(AlarmManager::class.java)
        val nowMs = System.currentTimeMillis()
        // The next moment the mark moves in the two tables
        val markMoves = Prefs.location(c)?.let { (lat, lng) ->
            PrayerCalc.day(c, lat, lng, nowMs).list.map { markEnd(it) }.filter { it > nowMs }.minOrNull()
        } ?: 0L
        val changes = longArrayOf(n.adhan - 60L * MIN, n.adhan, n.iqama, maxOf(n.adhan, n.iqama) + 10 * MIN, nextMidnight(), markMoves)
        for ((i, change) in changes.withIndex()) {
            val pi = PendingIntent.getBroadcast(
                c, 410 + i,
                Intent(c, NextPrayerWidget::class.java).setAction(ACTION_TICK).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            try {
                if (change <= nowMs) { am.cancel(pi); continue }
                val at = change + 300   // just after the change, so the new state is shown
                if (Alerts.canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } catch (_: Exception) {
            }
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
    /** The user changed the size: choose the right layout again. */
    override fun onAppWidgetOptionsChanged(c: Context, wm: AppWidgetManager, id: Int, o: android.os.Bundle) = PrayerWidgets.updateAll(c)
    override fun onUpdate(c: Context, wm: AppWidgetManager, ids: IntArray) = PrayerWidgets.updateAll(c)
}


class StripPrayerWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, wm: AppWidgetManager, ids: IntArray) = PrayerWidgets.updateAll(c)
}

class RadioWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, wm: AppWidgetManager, ids: IntArray) {
        L.init(c)
        PrayerWidgets.updateRadio(c)
    }
    /** The user changed the size: choose the right layout again. */
    override fun onAppWidgetOptionsChanged(c: Context, wm: AppWidgetManager, id: Int, o: android.os.Bundle) {
        L.init(c)
        PrayerWidgets.updateRadio(c)
    }
}
