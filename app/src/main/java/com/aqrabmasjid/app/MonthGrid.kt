package com.aqrabmasjid.app

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar

/** Month table: big number Gregorian (or Hijri, user's choice), small the other. Shown on the main screen.
 *  14 Dec 2026: special days marked (Eid, Ramadan, Arafah, Ashura, Shawwal, white days, Mon/Thu); tap a day to read about it. */
object MonthGrid {
    private const val GOLD = 0xFFC9A227.toInt()

    /** Kinds of a day: "eid", "ram", "day", "white", "mt" with a short text. Eid days are never fasting days. */
    fun kinds(hm: Int, hd: Int, weekday: Int): List<Pair<String, String>> {
        val k = mutableListOf<Pair<String, String>>()
        if ((hm == 10 && hd == 1) || (hm == 12 && hd in 10..13)) {
            k += "eid" to (if (hm == 10) L.t("عيد الفطر", "Eid al-Fitr") else if (hd == 10) L.t("عيد الأضحى", "Eid al-Adha") else L.t("أيام التشريق (لا صيام)", "Days of Tashreeq (no fasting)"))
            return k
        }
        if (hm == 9) k += "ram" to L.t("رمضان", "Ramadan")
        if (hm == 12 && hd == 9) k += "day" to L.t("يوم عرفة: صيامه يكفّر سنتين", "Day of Arafah: fasting it expiates two years")
        if (hm == 1 && hd == 10) k += "day" to L.t("يوم عاشوراء: صيامه يكفّر سنة", "Ashura: fasting it expiates a year")
        if (hm == 1 && hd == 9) k += "day" to L.t("تاسوعاء: يُستحب صيامه مع عاشوراء", "Tasu'a: fast it with Ashura")
        if (hm == 10 && hd >= 2) k += "day" to L.t("ست من شوال (أي ستة أيام من الشهر)", "Six days of Shawwal (any six days)")
        if (hm != 9 && hd in 13..15) k += "white" to L.t("الأيام البيض (13 و14 و15)", "White days (13, 14, 15)")
        if (hm != 9 && (weekday == Calendar.MONDAY || weekday == Calendar.THURSDAY))
            k += "mt" to (if (weekday == Calendar.MONDAY) L.t("صيام الاثنين", "Monday fast") else L.t("صيام الخميس", "Thursday fast"))
        return k
    }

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
        val sp = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)
        val hBig = sp.getBoolean("cal_hijri_big", false)
        val info = text(L.t("اضغط على أي يوم لمعرفة فضله", "Tap a day to see what is special about it"), 13f, R.color.text_primary, true).apply { setPadding(0, dp(6), 0, 0) }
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
            val ks = kinds(h.second, h.third, d.get(Calendar.DAY_OF_WEEK))
            val names = ks.map { it.first }
            val dayMs = d.timeInMillis
            grid.addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(4))
                if (isToday) setBackgroundResource(R.drawable.bg_station_idle)
                else if (names.isNotEmpty()) background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    when {
                        "eid" in names -> setColor(0x59C9A227)
                        "ram" in names -> setColor(0x382ECC8A)
                        else -> setColor(0)
                    }
                    if ("day" in names) setStroke(dp(2), GOLD) else if ("white" in names) setStroke(dp(2), 0xFF9FB8C8.toInt())
                }
                addView(text(if (hBig) "${h.third}" else "$i", 15f, R.color.text_primary, true))
                addView(text((if (hBig) "$i" else "${h.third}") + if ("mt" in names) " •" else "", 11f,
                    if (h.third == 1) R.color.title_text else R.color.text_hint, h.third == 1))
                isClickable = true
                setOnClickListener {
                    val g = java.text.SimpleDateFormat("EEEE d MMMM yyyy", L.locale).format(java.util.Date(dayMs))
                    val hs = "${h.third} ${PrayerCalc.hijriMonthName(h.second)} ${h.first}" + L.t(" هـ", " AH")
                    info.text = "$g · $hs" + if (ks.isEmpty()) "" else " — " + ks.joinToString(L.t("، ", ", ")) { it.second }
                }
            }, cell())
        }
        card.addView(grid, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
        card.addView(text(if (hBig) L.t("الرقم الكبير هجري، والصغير ميلادي", "Big number: Hijri · small: Gregorian")
            else L.t("الرقم الكبير ميلادي، والصغير هجري", "Big number: Gregorian · small: Hijri"), 12f, R.color.text_hint, false).apply { setPadding(0, dp(6), 0, 0) })
        card.addView(text(L.t("ذهبي: عيد · أخضر: رمضان · إطار ذهبي: يوم فاضل · إطار أزرق: الأيام البيض · • الاثنين والخميس",
            "Gold: Eid · Green: Ramadan · Gold frame: special day · Blue frame: white days · • Mon & Thu"), 11f, R.color.text_hint, false).apply { setPadding(0, dp(4), 0, 0) })
        card.addView(info)
        card.addView(text(if (hBig) L.t("اجعل الميلادي هو الكبير", "Show Gregorian big") else L.t("اجعل الهجري هو الكبير", "Show Hijri big"), 13f, R.color.title_text, true).apply {
            setPadding(0, dp(10), 0, dp(4)); isClickable = true
            setOnClickListener { sp.edit().putBoolean("cal_hijri_big", !hBig).apply(); onChange() }
        })
        return card
    }
}
