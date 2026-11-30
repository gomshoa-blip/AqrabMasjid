package com.aqrabmasjid.app

import android.content.Context
import android.webkit.JavascriptInterface
import org.json.JSONObject
import java.util.Calendar

/**
 * Reading progress for the khatma widget. The mushaf page (site /quran/) keeps it in the
 * browser storage, and sends a copy here through AqrabWidget.sync(json) after each change.
 */
object Khatma {
    class Data(val n: Int, val today: Int, val behind: Int, val page: Int, val khPct: Int, val done: Int)

    private fun p(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)

    /** Same day key as the page: "2026-11-30" without leading zeros. */
    private fun dayKey(): String {
        val k = Calendar.getInstance()
        return "${k.get(Calendar.YEAR)}-${k.get(Calendar.MONTH) + 1}-${k.get(Calendar.DAY_OF_MONTH)}"
    }

    fun read(c: Context): Data {
        val s = p(c)
        val n = s.getInt("kh_n", 0)
        val sameDay = s.getString("kh_day", "") == dayKey()
        val t = if (sameDay) s.getInt("kh_t", 0) else 0
        // A new day since the last reading: yesterday's missing pages join the missed pages
        val behind = s.getInt("kh_behind", 0) + if (!sameDay && n > 0) maxOf(0, n - s.getInt("kh_t", 0)) else 0
        return Data(n, t, behind, s.getInt("kh_page", 1).coerceIn(1, 604), s.getInt("kh_pct", 0), s.getInt("kh_done", 0))
    }

    fun save(c: Context, json: String) {
        try {
            val j = JSONObject(json)
            p(c).edit()
                .putInt("kh_n", j.optInt("n", 0))
                .putInt("kh_t", j.optInt("t", 0))
                .putString("kh_day", j.optString("day", dayKey()))
                .putInt("kh_behind", j.optInt("behind", 0))
                .putInt("kh_page", j.optInt("page", 1))
                .putInt("kh_pct", j.optInt("kh", 0))
                .putInt("kh_done", j.optInt("done", 0))
                .apply()
        } catch (_: Exception) {
        }
    }
}

/** Given to the mushaf page as "AqrabWidget". */
class KhatmaBridge(private val c: Context) {
    @JavascriptInterface
    fun sync(json: String) {
        Khatma.save(c, json)
        PrayerWidgets.updateKhatma(c)
    }
}
