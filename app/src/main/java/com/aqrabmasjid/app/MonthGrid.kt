package com.aqrabmasjid.app

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar

/**
 * One month as a table: big number = Gregorian day, small number = Hijri day.
 * Used on the home screen and on the calendar page.
 * Arrows: the right arrow (›) goes to the NEXT month, the left arrow (‹) to the PREVIOUS month.
 */
object MonthGrid {

    /** Fill [box] with the month of [month] (any day in it). [onNav] is called after the month changes. */
    fun fill(c: Context, box: LinearLayout, month: Calendar, onNav: () -> Unit) {
        box.removeAllViews()
        fun dp(v: Int) = (v * c.resources.displayMetrics.density + 0.5f).toInt()
        fun text(t: String, size: Float, color: Int, bold: Boolean) = TextView(c).apply {
            text = t; textSize = size; setTextColor(c.getColor(color))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
        fun nav(t: String, desc: String, click: () -> Unit) = TextView(c).apply {
            text = t; textSize = 30f; gravity = Gravity.CENTER
            setTextColor(c.getColor(R.color.accent_text)); setPadding(dp(14), 0, dp(14), dp(4))
            contentDescription = desc
            isClickable = true; setOnClickListener { click() }
        }
        val m = (month.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 12) }
        val first = m.timeInMillis
        val last = (m.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH)) }.timeInMillis
        val (hy1, hm1, _) = PrayerCalc.hijri(first)
        val (hy2, hm2, _) = PrayerCalc.hijri(last)
        val hTitle = if (hm1 == hm2) "${PrayerCalc.hijriMonthName(hm1)} $hy1" else
            "${PrayerCalc.hijriMonthName(hm1)}${if (hy1 != hy2) " $hy1" else ""} – ${PrayerCalc.hijriMonthName(hm2)} $hy2"
        // Header: the row is always right-to-left, so the first child sits on the right
        box.addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(nav("›", L.t("الشهر التالي", "Next month")) { month.add(Calendar.MONTH, 1); onNav() })
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(hTitle + L.t(" هـ", " AH"), 17f, R.color.title_text, true).apply { gravity = Gravity.CENTER })
                addView(text(java.text.SimpleDateFormat("MMMM yyyy", L.locale).format(m.time) + L.t(" م", ""),
                    14f, R.color.text_secondary, false).apply { gravity = Gravity.CENTER })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(nav("‹", L.t("الشهر السابق", "Previous month")) { month.add(Calendar.MONTH, -1); onNav() })
        })
        val grid = GridLayout(c).apply { columnCount = 7; layoutDirection = if (L.en) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL }
        fun cell() = GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 }
        val wk = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, Calendar.SUNDAY) }
        repeat(7) {
            grid.addView(text(java.text.SimpleDateFormat("EEE", L.locale).format(wk.time), 11f, R.color.text_hint, true).apply {
                gravity = Gravity.CENTER; maxLines = 1 }, cell())
            wk.add(Calendar.DAY_OF_MONTH, 1)
        }
        repeat(m.get(Calendar.DAY_OF_WEEK) - 1) { grid.addView(View(c), cell()) }
        val d = m.clone() as Calendar
        val today = Calendar.getInstance()
        for (i in 1..m.getActualMaximum(Calendar.DAY_OF_MONTH)) {
            d.set(Calendar.DAY_OF_MONTH, i)
            val isToday = d.get(Calendar.YEAR) == today.get(Calendar.YEAR) && d.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
            val h = PrayerCalc.hijri(d.timeInMillis)
            val special = Occasions.on(d.timeInMillis).any { it.id != "monthu" && it.id != "thu" && it.id != "white" }
            grid.addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(4))
                if (isToday) setBackgroundResource(R.drawable.bg_station_idle)
                addView(text("$i", 15f, if (special) R.color.title_text else R.color.text_primary, true).apply { gravity = Gravity.CENTER })
                addView(text("${h.third}", 11f, if (h.third == 1) R.color.title_text else R.color.text_hint, h.third == 1).apply { gravity = Gravity.CENTER })
            }, cell())
        }
        box.addView(grid, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
        box.addView(text(L.t("الرقم الكبير ميلادي، والصغير هجري", "Big number: Gregorian · small: Hijri"), 12f, R.color.text_hint, false).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
    }
}
