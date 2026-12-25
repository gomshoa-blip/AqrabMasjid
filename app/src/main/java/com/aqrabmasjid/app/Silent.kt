package com.aqrabmasjid.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager

/**
 * Auto silent mode for each prayer.
 * Phone goes silent at iqama, and the sound comes back some minutes later (10 by default, its own for each prayer).
 * On Friday it is silent for the khutbah: from the "after adhan" time until 60 min after adhan.
 */
object Silent {
    private const val MIN = 60_000L
    private const val IQAMA_SOUND = 20_000L
    private fun sp(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)

    fun on(c: Context, p: Prayer) = sp(c).getBoolean("silent_$p", false)
    fun setOn(c: Context, p: Prayer, v: Boolean) {
        if (v == on(c, p)) return
        // Turned on by the user: allowed to start at once if we are inside the silent time now
        sp(c).edit().putBoolean("silent_$p", v).remove("silent_done").apply()
    }
    /** Minutes from the iqama until the sound comes back (the old single value is the fallback). */
    fun backMin(c: Context, p: Prayer) = sp(c).getInt("silent_back_$p", sp(c).getInt("silent_back", 10))
    fun setBackMin(c: Context, p: Prayer, m: Int) = sp(c).edit().putInt("silent_back_$p", m).apply()
    fun anyOn(c: Context) = Prayer.values().any { on(c, it) }

    /** Full silent needs "Do not disturb" access; without it we use vibrate. */
    fun hasDnd(c: Context) = c.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    /** Start and end of the silent time for one prayer. */
    fun window(c: Context, t: PrayerTime): Pair<Long, Long> {
        if (t.isJumuah) {
            val start = t.adhan + Prefs.alMin(c, Prefs.Sec.AFTER, t.prayer) * MIN
            val end = t.adhan + 60 * MIN
            // Silent must start before it ends
            return (if (start >= end) t.adhan + MIN else start) to end
        }
        // Let the iqama alert finish its sound first, then go silent
        val wait = if (Prefs.alertsOn(c) && Prefs.alOn(c, Prefs.Sec.IQAMA, t.prayer)) IQAMA_SOUND else 0L
        return t.iqama + wait to t.iqama + backMin(c, t.prayer) * MIN
    }

    fun schedule(c: Context) {
        val app = c.applicationContext
        val am = app.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(app, 101, Intent(app, SilentReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.cancel(pi)
        if (!anyOn(app) && !sp(app).getBoolean("silent_active", false)) return
        sync(app)
        val now = System.currentTimeMillis()
        val next = windows(app, now).flatMap { listOf(it.second.first, it.second.second) }
            .filter { it > now }.minOrNull() ?: return
        val i = Intent(app, SilentReceiver::class.java)
        val pending = PendingIntent.getBroadcast(app, 101, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (Alerts.canExact(app)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
    }

    /** Silent times (start to end) of the prayers that are turned on, with an id for each one. */
    private fun windows(c: Context, now: Long): List<Pair<String, Pair<Long, Long>>> {
        val (lat, lng) = Prefs.location(c) ?: return emptyList()
        return PrayerCalc.around(c, lat, lng, now).filter { on(c, it.prayer) }
            .map { "${it.prayer}_${it.adhan / 86_400_000L}" to window(c, it) }
            .filter { it.second.first < it.second.second }
    }

    /**
     * Put the phone in the right state for this minute. It looks at the clock, not at which alarm came,
     * so a late or lost alarm is fixed at the next one, or when the app is opened.
     */
    private fun sync(c: Context) {
        val now = System.currentTimeMillis()
        val cur = windows(c, now).firstOrNull { now >= it.second.first && now < it.second.second }
        val active = sp(c).getBoolean("silent_active", false)
        // Phone clock moved back (e.g. the user is testing): the same prayer may go silent again
        if (now < sp(c).getLong("silent_done_at", 0L)) sp(c).edit().remove("silent_done").remove("silent_done_at").apply()
        if (cur == null) { if (active) restore(c); return }
        // Once per prayer: if the user puts the sound back himself, leave it
        if (active || sp(c).getString("silent_done", null) != cur.first) mute(c, cur.first, active)
    }

    private fun mute(c: Context, id: String, active: Boolean) {
        val am = c.getSystemService(AudioManager::class.java)
        val mode = if (hasDnd(c)) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_VIBRATE
        if (active) {
            // Already done. Only go from vibrate to full silent if "Do not disturb" was allowed just now
            if (sp(c).getInt("silent_set", -1) == mode || am.ringerMode != sp(c).getInt("silent_set", -1)) return
        } else if (am.ringerMode == AudioManager.RINGER_MODE_SILENT) {   // already silent by the user
            sp(c).edit().putString("silent_done", id).putLong("silent_done_at", System.currentTimeMillis()).apply(); return
        }
        val prev = am.ringerMode
        try { am.ringerMode = mode } catch (_: SecurityException) { return }
        val e = sp(c).edit().putBoolean("silent_active", true).putInt("silent_set", mode).putString("silent_done", id)
            .putLong("silent_done_at", System.currentTimeMillis())
        if (!active) e.putInt("silent_prev", prev)
        e.apply()
    }

    fun restore(c: Context) {
        if (!sp(c).getBoolean("silent_active", false)) return
        val am = c.getSystemService(AudioManager::class.java)
        // Only if the user did not change it himself
        if (am.ringerMode == sp(c).getInt("silent_set", -1)) {
            try { am.ringerMode = sp(c).getInt("silent_prev", AudioManager.RINGER_MODE_NORMAL) } catch (_: SecurityException) {}
        }
        sp(c).edit().putBoolean("silent_active", false).apply()
    }
}

class SilentReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        L.init(c)   // clock of a city chosen by hand (the app may be closed)
        Silent.schedule(c)   // silent or sound back, as the time says, then the next alarm
    }
}
