package com.aqrabmasjid.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build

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
    fun setOn(c: Context, p: Prayer, v: Boolean) = sp(c).edit().putBoolean("silent_$p", v).apply()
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
        val now = System.currentTimeMillis()
        // Sound still off from us and nothing more to do: bring it back later at the right time
        val (lat, lng) = Prefs.location(app) ?: return
        val evs = mutableListOf<Pair<Long, Boolean>>()   // time, mute?
        for (t in PrayerCalc.around(app, lat, lng, now)) {
            if (!on(app, t.prayer)) continue
            val (s, e) = window(app, t)
            evs += s to true; evs += e to false
        }
        if (sp(app).getBoolean("silent_active", false)) {
            // We muted the phone: make sure the sound comes back even if the user turned the prayer off
            val restoreAt = sp(app).getLong("silent_until", 0L)
            if (restoreAt <= now) { restore(app) } else evs += restoreAt to false
        }
        val next = evs.filter { it.first > now + 2_000 }.minByOrNull { it.first } ?: return
        val i = Intent(app, SilentReceiver::class.java).putExtra("mute", next.second)
        val pending = PendingIntent.getBroadcast(app, 101, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (Alerts.canExact(app)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.first, pending)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.first, pending)
    }

    fun mute(c: Context) {
        val am = c.getSystemService(AudioManager::class.java)
        val now = System.currentTimeMillis()
        val (lat, lng) = Prefs.location(c) ?: return
        // When to bring the sound back: end of the current window
        val until = PrayerCalc.around(c, lat, lng, now)
            .filter { on(c, it.prayer) }.map { window(c, it) }
            .firstOrNull { now >= it.first - MIN && now < it.second }?.second ?: return
        if (am.ringerMode == AudioManager.RINGER_MODE_SILENT) return   // already silent by the user
        val mode = if (hasDnd(c) || Build.VERSION.SDK_INT < 24) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_VIBRATE
        if (!sp(c).getBoolean("silent_active", false)) sp(c).edit().putInt("silent_prev", am.ringerMode).apply()
        try { am.ringerMode = mode } catch (_: SecurityException) { return }
        sp(c).edit().putBoolean("silent_active", true).putInt("silent_set", mode).putLong("silent_until", until).apply()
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
        if (i.getBooleanExtra("mute", false)) Silent.mute(c) else Silent.restore(c)
        Silent.schedule(c)
    }
}
