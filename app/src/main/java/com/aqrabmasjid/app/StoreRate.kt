package com.aqrabmasjid.app

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.car.app.connection.CarConnection
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import com.google.android.play.core.review.ReviewManagerFactory
import java.util.Calendar

/**
 * Google Play's own "rate this app" window (stars), at a calm moment. Same rules as the iPhone (RatePrompt.swift).
 * Shown to everyone the same way, with no question before it (Google Play rule).
 * Google decides if it really shows. In closed testing the answer comes to us privately, not in the store.
 */
object StoreRate {
    private const val NEED_DAYS = 4                      // days the app was opened before the first ask
    private const val MIN = 60_000L
    private const val DAY = 24 * 60 * MIN
    private const val GAP = 90 * DAY                     // between two asks
    private const val WAIT = 15_000L                     // the user sees the prayer time first
    private const val WAIT_UPDATE = 5_000L               // «يوجد تحديث جديد» (UpdateAsk) comes sooner

    private val h = Handler(Looper.getMainLooper())
    private var car: LiveData<Int>? = null
    private var carType = CarConnection.CONNECTION_TYPE_NOT_CONNECTED
    private val carSeen = Observer<Int> { carType = it }

    private fun sp(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)

    /** Main screen is showing. Counts one time per day. */
    fun opened(a: Activity) {
        val cal = Calendar.getInstance()
        val today = cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
        val p = sp(a)
        if (p.getInt("store_rate_day", 0) != today)
            p.edit().putInt("store_rate_day", today).putInt("store_rate_days", p.getInt("store_rate_days", 0) + 1).apply()
        closed()
        val upd = UpdateAsk.due(a)
        if (!upd && !due(a)) return
        car = CarConnection(a.applicationContext).type.also { it.observeForever(carSeen) }
        h.postDelayed({ runCatching { ask(a, upd) }; closed() }, if (upd) WAIT_UPDATE else WAIT)
    }

    /** Main screen left: do not ask. */
    fun closed() {
        h.removeCallbacksAndMessages(null)
        car?.removeObserver(carSeen)
        car = null
    }

    private fun due(c: Context): Boolean {
        val p = sp(c)
        val now = System.currentTimeMillis()
        // Our own WhatsApp notes message (RateAsk) was sent in the last 2 days: not both together
        val notesNow = now < p.getLong("rate_next", 0L) - 5 * DAY
        return p.getInt("store_rate_days", 0) >= NEED_DAYS && now - p.getLong("store_rate_last", 0L) > GAP && !notesNow
    }

    private fun ask(a: Activity, upd: Boolean) {
        // hasWindowFocus: no dialog or notification panel is open on top
        if (a.isFinishing || !a.hasWindowFocus()) return
        if (carType != CarConnection.CONNECTION_TYPE_NOT_CONNECTED || LocationHelper.heading() != null) return   // in the car
        if (nearPrayer(a)) return
        // One message at a time: the update first; with no update, the rating as before
        if (upd) UpdateAsk.check(a) { if (due(a)) runCatching { rate(a) } } else rate(a)
    }

    private fun rate(a: Activity) {
        val m = ReviewManagerFactory.create(a)
        m.requestReviewFlow().addOnCompleteListener { t ->
            if (!t.isSuccessful || a.isFinishing || !a.hasWindowFocus()) return@addOnCompleteListener
            sp(a).edit().putLong("store_rate_last", System.currentTimeMillis()).apply()
            runCatching { m.launchReviewFlow(a, t.result) }
        }
    }

    /** From 15 min before the adhan to 15 min after the iqama. */
    private fun nearPrayer(c: Context): Boolean {
        val (lat, lng) = Prefs.location(c) ?: return false
        val now = System.currentTimeMillis()
        return PrayerCalc.around(c, lat, lng, now).any { now > it.adhan - 15 * MIN && now < maxOf(it.adhan, it.iqama) + 15 * MIN }
    }
}
