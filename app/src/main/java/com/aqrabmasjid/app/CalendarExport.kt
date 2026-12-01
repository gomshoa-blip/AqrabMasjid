package com.aqrabmasjid.app

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.Executors

/**
 * Section 14: put adhan and iqama times in the phone calendar (Google Calendar syncs it).
 * - Day, week, month or custom number of days; the user picks the prayers.
 * - App name and link inside every event.
 * - We keep the ids of our events. Exporting again (or a new place) first adds the new events,
 *   then removes our old ones, so nothing repeats and nothing is lost if adding fails.
 * - Auto update: when the saved place moves more than 5 km, and once a day (so a "week" never runs
 *   out), we export again for the same number of days, starting today.
 */
object CalendarExport {
    private const val SP = "aqrab_cal"
    private const val MIN = 60_000L
    private const val DAY = 24 * 60 * MIN
    private const val UID_END = "@masjid.gomshoa.com"
    private val exec = Executors.newSingleThreadExecutor()

    data class Cal(val id: Long, val name: String, val account: String, val google: Boolean)
    data class Result(val added: Int, val removed: Int, val error: String? = null)

    private fun sp(c: Context) = c.getSharedPreferences(SP, Context.MODE_PRIVATE)

    // ---------- Saved choices ----------
    fun calId(c: Context): Long = sp(c).getLong("cal_id", -1L)
    fun days(c: Context): Int = sp(c).getInt("days", 7)
    fun prayers(c: Context): Set<Prayer> =
        (sp(c).getString("prayers", null) ?: Prayer.values().joinToString(",") { it.name })
            .split(",").mapNotNull { n -> runCatching { Prayer.valueOf(n) }.getOrNull() }.toSet()
    fun withIqama(c: Context): Boolean = sp(c).getBoolean("iqama", true)
    fun alarmMin(c: Context): Int = sp(c).getInt("alarm", 0)
    fun autoUpdate(c: Context): Boolean = sp(c).getBoolean("auto", true)
    fun setAutoUpdate(c: Context, on: Boolean) = sp(c).edit().putBoolean("auto", on).apply()
    /** Events we added and that are still in the calendar. */
    fun count(c: Context): Int {
        val list = ids(c)
        if (list.isEmpty() || !hasPermission(c)) return list.size
        return try {
            c.contentResolver.query(CalendarContract.Events.CONTENT_URI, arrayOf(CalendarContract.Events._ID),
                "${CalendarContract.Events._ID} IN (${list.joinToString(",")}) AND ${CalendarContract.Events.DELETED} = 0",
                null, null)?.use { it.count } ?: list.size
        } catch (_: Exception) { list.size }
    }
    fun lastTime(c: Context): Long = sp(c).getLong("last_t", 0L)
    fun lastCalName(c: Context): String = sp(c).getString("last_cal", "") ?: ""

    fun save(c: Context, calId: Long, days: Int, prayers: Set<Prayer>, iqama: Boolean, alarm: Int) {
        sp(c).edit().putLong("cal_id", calId).putInt("days", days.coerceIn(1, 366))
            .putString("prayers", prayers.joinToString(",") { it.name })
            .putBoolean("iqama", iqama).putInt("alarm", alarm).apply()
    }

    private fun ids(c: Context): List<Long> =
        (sp(c).getString("ids", "") ?: "").split(",").mapNotNull { it.toLongOrNull() }

    fun hasPermission(c: Context): Boolean =
        c.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Calendars we can write to. Google accounts first. */
    fun calendars(c: Context): List<Cal> {
        if (!hasPermission(c)) return emptyList()
        val out = mutableListOf<Cal>()
        val proj = arrayOf(
            CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.VISIBLE
        )
        try {
            c.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, proj, null, null, null)?.use { cur ->
                while (cur.moveToNext()) {
                    val level = cur.getInt(4)
                    if (level < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue
                    val type = cur.getString(3) ?: ""
                    out += Cal(cur.getLong(0), cur.getString(1) ?: "", cur.getString(2) ?: "", type == "com.google")
                }
            }
        } catch (_: Exception) {}
        return out.sortedWith(compareByDescending<Cal> { it.google }.thenBy { it.account })
    }

    private fun deleteIds(c: Context, list: List<Long>): Int {
        var n = 0
        for (id in list) {
            try { n += c.contentResolver.delete(android.content.ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), null, null) } catch (_: Exception) {}
        }
        return n
    }

    /** Events the app added before a new install (ids lost). Only app events: they carry the Play link,
     *  so events the user imported from the website (.ics) are never touched. */
    private fun deleteLeftovers(c: Context): Int = try {
        c.contentResolver.delete(CalendarContract.Events.CONTENT_URI,
            "${CalendarContract.Events.UID_2445} LIKE ? AND ${CalendarContract.Events.DESCRIPTION} LIKE ? AND ${CalendarContract.Events.DTSTART} >= ?",
            arrayOf("%$UID_END", "%details?id=${c.packageName}%", (System.currentTimeMillis() - DAY).toString()))
    } catch (_: Exception) { 0 }

    /** Remove our events from the calendar. Returns how many were removed. */
    fun removeAll(c: Context): Int {
        if (!hasPermission(c)) return 0
        val n = deleteIds(c, ids(c)) + deleteLeftovers(c)
        sp(c).edit().putString("ids", "").apply()
        return n
    }

    /** Stop: remove our events and stop updating. */
    fun stop(c: Context): Int { val n = removeAll(c); sp(c).edit().putBoolean("on", false).apply(); return n }
    fun isOn(c: Context): Boolean = sp(c).getBoolean("on", false)

    /** Export from today for the saved number of days, at [lat], [lng]. Runs on the calling thread. */
    fun export(c: Context, lat: Double, lng: Double): Result {
        if (!hasPermission(c)) return Result(0, 0, "permission")
        val calId = calId(c)
        val cal = calendars(c).firstOrNull { it.id == calId } ?: return Result(0, 0, "calendar")
        val prayers = prayers(c)
        if (prayers.isEmpty()) return Result(0, 0, "prayers")
        val old = ids(c)
        // First time (or ids lost): clean leftovers now; there is nothing of ours to lose
        val leftovers = if (old.isEmpty()) deleteLeftovers(c) else 0

        val iqama = withIqama(c)
        val alarm = alarmMin(c)
        val tz = TimeZone.getDefault().id
        val place = Prefs.city(c, lat, lng) ?: String.format(java.util.Locale.US, "%.4f, %.4f", lat, lng)
        val desc = L.t("من تطبيق «أقرب مسجد» – أوقات الصلاة وأقرب مسجد في طريقك", "From the “Aqrab Masjid” app – prayer times and the nearest mosque on your way") +
            "\n${Config.SITE_URL}\n" + L.t("حمّل التطبيق: ", "Get the app: ") + "https://play.google.com/store/apps/details?id=${c.packageName}"
        val start = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }
        val now = System.currentTimeMillis()
        val events = ArrayList<ContentValues>()
        val day = Calendar.getInstance()
        val ymdF = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
        for (i in 0 until days(c)) {
            day.timeInMillis = start.timeInMillis; day.add(Calendar.DAY_OF_MONTH, i)
            val list = PrayerCalc.day(c, lat, lng, day.timeInMillis).list
            for (t in list) {
                if (t.prayer !in prayers) continue
                val jumua = t.isJumuah
                val both = iqama && !jumua
                val end = when { jumua -> t.adhan + 45 * MIN; both -> maxOf(t.iqama, t.adhan + 5 * MIN); else -> t.adhan + 15 * MIN }
                if (end < now) continue     // today's prayers that are over
                val title = (if (jumua) L.t("🕌 صلاة الجمعة", "🕌 Jumuah prayer") else L.t("🕌 صلاة ${t.prayer.ar}", "🕌 ${t.prayer.ar} prayer")) +
                    " · " + L.t("أذان", "Adhan") + " " + PrayerCalc.fmtTime(t.adhan) +
                    (if (both) " · " + L.t("الإقامة", "Iqama") + " " + PrayerCalc.fmtTime(t.iqama) else "")
                val v = ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, cal.id)
                    put(CalendarContract.Events.TITLE, title)
                    put(CalendarContract.Events.DESCRIPTION, (if (jumua) L.t("الخطبة بعد الأذان\n", "Khutbah after the adhan\n") else "") + desc)
                    put(CalendarContract.Events.EVENT_LOCATION, place)
                    put(CalendarContract.Events.DTSTART, t.adhan)
                    put(CalendarContract.Events.DTEND, end)
                    put(CalendarContract.Events.EVENT_TIMEZONE, tz)
                    put(CalendarContract.Events.AVAILABILITY, CalendarContract.Events.AVAILABILITY_FREE)
                    put(CalendarContract.Events.HAS_ALARM, if (alarm > 0) 1 else 0)
                    put(CalendarContract.Events.UID_2445, ymdF.format(java.util.Date(t.adhan)) + "-" + t.prayer.name.lowercase() + UID_END)
                }
                events += v
            }
        }
        val newIds = ArrayList<Long>()
        try {
            // Batches of 100 events; each reminder points back to its event inside the same batch
            for (chunk in events.chunked(100)) {
                val ops = ArrayList<ContentProviderOperation>()
                val at = ArrayList<Int>()
                for (v in chunk) {
                    at += ops.size
                    ops += ContentProviderOperation.newInsert(CalendarContract.Events.CONTENT_URI).withValues(v).build()
                    if (alarm > 0) ops += ContentProviderOperation.newInsert(CalendarContract.Reminders.CONTENT_URI)
                        .withValueBackReference(CalendarContract.Reminders.EVENT_ID, ops.size - 1)
                        .withValue(CalendarContract.Reminders.MINUTES, alarm)
                        .withValue(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT).build()
                }
                val res = c.contentResolver.applyBatch(CalendarContract.AUTHORITY, ops)
                for (k in at) res.getOrNull(k)?.uri?.lastPathSegment?.toLongOrNull()?.let { newIds += it }
            }
        } catch (e: Exception) {
            // Adding failed: undo the part we added and keep the old events as they were
            deleteIds(c, newIds)
            return Result(0, 0, e.message ?: "error")
        }
        // New events are in: now remove the old ones
        val removed = deleteIds(c, old) + leftovers
        saveIds(c, newIds)
        sp(c).edit().putLong("last_t", System.currentTimeMillis()).putString("last_cal", cal.account.ifBlank { cal.name })
            .putString("lat", lat.toString()).putString("lng", lng.toString()).putBoolean("on", true).apply()
        return Result(newIds.size, removed)
    }

    private fun saveIds(c: Context, list: List<Long>) =
        sp(c).edit().putString("ids", list.joinToString(",")).apply()

    /** Called when the saved place changes. Exports again in the background if the place moved more than 5 km. */
    fun onLocation(c: Context, lat: Double, lng: Double) {
        val app = c.applicationContext
        val s = sp(app)
        if (!s.getBoolean("on", false) || !autoUpdate(app) || !hasPermission(app)) return
        val la = s.getString("lat", null)?.toDoubleOrNull() ?: return
        val lo = s.getString("lng", null)?.toDoubleOrNull() ?: return
        if (MosqueRepo.distanceKm(lat, lng, la, lo) < 5) return
        exec.execute { try { export(app, lat, lng) } catch (_: Exception) {} }
    }

    /** Once a day: export again from today, so the chosen period never runs out. Safe to call often. */
    fun refreshIfDue(c: Context) {
        val app = c.applicationContext
        if (!isOn(app) || !autoUpdate(app) || !hasPermission(app)) return
        if (System.currentTimeMillis() - lastTime(app) < 20 * 60 * MIN) return
        val loc = Prefs.location(app) ?: return
        sp(app).edit().putLong("last_t", System.currentTimeMillis()).apply()   // no double run
        exec.execute { try { export(app, loc.first, loc.second) } catch (_: Exception) {} }
    }

    /** Link for the web page: the other person adds the same times to their calendar with one tap. */
    fun shareLink(c: Context, lat: Double, lng: Double): String {
        val p = prayers(c)
        val sb = StringBuilder("${Config.SITE_URL}/cal/?lat=")
            .append(String.format(java.util.Locale.US, "%.4f&lng=%.4f", lat, lng))
            .append("&d=").append(days(c))
            .append("&iq=").append(if (withIqama(c)) 1 else 0)
        if (p.size < 5) sb.append("&p=").append(Prayer.values().filter { it in p }.joinToString(",") { it.name.lowercase() })
        if (alarmMin(c) > 0) sb.append("&al=").append(alarmMin(c))
        Prefs.city(c, lat, lng)?.let { sb.append("&name=").append(java.net.URLEncoder.encode(it, "UTF-8")) }
        if (L.en) sb.append("&lang=en")
        return sb.append("&s=1").toString()
    }
}
