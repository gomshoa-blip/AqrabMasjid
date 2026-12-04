package com.aqrabmasjid.app

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar

/** Month table: big number Gregorian, small number Hijri. Shown on the main screen. */
object MonthGrid {
    fun build(c: Context, month: Calendar, onChange: () -> Unit): LinearLayout {
        fun dp(v: Int) = (v * c.resources.displayMetrics.density + 0.5f).toInt()
        fun text(t: String, size: Float, color: Int, bold: Boolean) = TextView(c).apply {
            text = t; textSize = size; setTextColor(c.getColor(color)); gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
        fun nav(icon: Int, desc: String, click: () -> Unit) = android.widget.ImageView(c).apply {
            setImageResource(icon); imageTintList = android.content.res.ColorStateList.valueOf(c.getColor(R.color.accent_text))
            setPadding(dp(14), dp(10), dp(14), dp(10)); contentDescription = desc
            isClickable = true; setOnClickListener { click() }
        }
        fun cell() = GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 }

        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_white)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val first = month.timeInMillis
        val last = (month.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH)) }.timeInMillis
        val (hy1, hm1, _) = PrayerCalc.hijri(first)
        val (hy2, hm2, _) = PrayerCalc.hijri(last)
        val hTitle = if (hm1 == hm2) "${PrayerCalc.hijriMonthName(hm1)} $hy1" else
            "${PrayerCalc.hijriMonthName(hm1)}${if (hy1 != hy2) " $hy1" else ""} – ${PrayerCalc.hijriMonthName(hm2)} $hy2"
        card.addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(nav(R.drawable.ic_chev_prev, L.t("الشهر السابق", "Previous month")) { month.add(Calendar.MONTH, -1); onChange() })
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(java.text.SimpleDateFormat("MMMM yyyy", L.locale).format(month.time), 18f, R.color.title_text, true))
                addView(text(hTitle + L.t(" هـ", " AH"), 14f, R.color.text_secondary, false))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(nav(R.drawable.ic_chev_next, L.t("الشهر التالي", "Next month")) { month.add(Calendar.MONTH, 1); onChange() })
        })
        val grid = GridLayout(c).apply { columnCount = 7; layoutDirection = if (L.en) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL }
        val wk = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, Calendar.SUNDAY) }
        repeat(7) {
            grid.addView(text(java.text.SimpleDateFormat("EEE", L.locale).format(wk.time), 11f, R.color.text_hint, true), cell())
            wk.add(Calendar.DAY_OF_MONTH, 1)
        }
        repeat(month.get(Calendar.DAY_OF_WEEK) - 1) { grid.addView(View(c), cell()) }
        val d = month.clone() as Calendar
        val today = Calendar.getInstance()
        for (i in 1..month.getActualMaximum(Calendar.DAY_OF_MONTH)) {
            d.set(Calendar.DAY_OF_MONTH, i)
            val isToday = d.get(Calendar.YEAR) == today.get(Calendar.YEAR) && d.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
            val h = PrayerCalc.hijri(d.timeInMillis)
            grid.addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(4))
                if (isToday) setBackgroundResource(R.drawable.bg_station_idle)
                addView(text("$i", 15f, R.color.text_primary, true))
                addView(text("${h.third}", 11f, if (h.third == 1) R.color.title_text else R.color.text_hint, h.third == 1))
            }, cell())
        }
        card.addView(grid, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
        card.addView(text(L.t("الرقم الكبير ميلادي، والصغير هجري", "Big number: Gregorian · small: Hijri"), 12f, R.color.text_hint, false).apply { setPadding(0, dp(6), 0, 0) })
        return card
    }
}
