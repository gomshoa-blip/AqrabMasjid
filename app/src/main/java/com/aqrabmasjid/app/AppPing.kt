package com.aqrabmasjid.app

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebView

/**
 * Sends app numbers to Google Analytics (the same account as the website) through the hidden page /app/ping.html.
 * - Once a day: app_open with language and version (counts app users).
 * - The button taps and screen opens kept by [Ga], at most every 15 minutes.
 * No location, no name, no phone number.
 */
object AppPing {
    private const val DAY = 24 * 60 * 60 * 1000L
    private const val GAP = 15 * 60 * 1000L

    fun maybeSend(c: Context) = send(c, false)

    /** Called when a screen closes: send waiting events if 15 minutes passed. */
    fun flush(c: Context) = send(c, true)

    @SuppressLint("SetJavaScriptEnabled")
    private fun send(c: Context, eventsOnly: Boolean) {
        try {
            val sp = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val daily = !eventsOnly && now - sp.getLong("ping_at", 0L) >= DAY
            val evDue = now - sp.getLong("ga_at", 0L) >= GAP
            if (!daily && !evDue) return
            val ev = if (evDue) Ga.drain(c) else ""
            if (!daily && ev.isEmpty()) return
            val ed = sp.edit()
            if (daily) ed.putLong("ping_at", now)
            if (ev.isNotEmpty()) ed.putLong("ga_at", now)
            ed.apply()
            val ver = try { c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
            val url = Config.SITE_URL + "/app/ping.html?lang=" + L.lang + "&v=" + ver +
                (if (daily) "&d=1" else "") + (if (ev.isNotEmpty()) "&ev=" + Uri.encode(ev) else "")
            val w = WebView(c.applicationContext)
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.loadUrl(url)
            // Close it after the page had time to send
            Handler(Looper.getMainLooper()).postDelayed({ try { w.destroy() } catch (_: Exception) {} }, 20_000)
        } catch (_: Exception) {
        }
    }
}
