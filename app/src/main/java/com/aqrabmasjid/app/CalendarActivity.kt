package com.aqrabmasjid.app

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar

/**
 * Hijri and Gregorian calendar side by side, a converter both ways,
 * and a Hijri date fix (+/- days) used in the whole app.
 */
class CalendarActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))
    }

    private lateinit var root: LinearLayout
    private val month = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 12) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        if (L.systemFont) setTheme(R.style.AppTheme_SystemFont)
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(getColor(R.color.bg))
        scroll.layoutDirection = View.LAYOUT_DIRECTION_RTL
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(24)) }
        scroll.addView(root)
        setContentView(scroll)
        scroll.setOnApplyWindowInsetsListener { v, ins ->
            @Suppress("DEPRECATION")
            v.setPadding(0, ins.systemWindowInsetTop, 0, ins.systemWindowInsetBottom); ins
        }
        build()
    }

    private fun build() {
        root.removeAllViews()
        root.addView(Button(this).apply {
            text = L.t("→  رجوع", "←  Back"); isAllCaps = false; textSize = 16f
            setTextColor(getColor(R.color.accent_text)); setBackgroundResource(R.drawable.bg_btn_outline)
            stateListAnimator = null; minHeight = 0; minimumHeight = 0; setPadding(dp(20), 0, dp(20), 0)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-2, dp(46)))
        root.addView(text(L.t("📅 التقويم", "📅 Calendar"), 24f, R.color.title_text, true).apply { setPadding(0, dp(12), 0, dp(8)); gravity = Gravity.CENTER })
        monthView()   // opens straight on the month view
        val now = System.currentTimeMillis()
        root.addView(card().apply {
            addView(text(PrayerCalc.hijriText(now), 20f, R.color.title_text, true).apply { gravity = Gravity.CENTER })
            addView(text(java.text.SimpleDateFormat("EEEE d MMMM yyyy", L.locale).format(java.util.Date(now)) + L.t(" م", ""),
                16f, R.color.text_secondary, false).apply { gravity = Gravity.CENTER })
        })
        occasions()
        // Calendar tools: export to the phone calendar, convert a date, fix the Hijri date
        root.addView(text(L.t("🧰 أدوات التقويم", "🧰 Calendar tools"), 20f, R.color.title_text, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(4)) })
        root.addView(chip(L.t("📤 أضف الأذان والإقامة إلى التقويم", "📤 Add adhan and iqama to the calendar")) {
            startActivity(android.content.Intent(this, CalExportActivity::class.java))
        })
        converter()
        fixRow()
    }

    /** One Gregorian month; each day shows the Hijri day under it. */
    private fun monthView() {
        val c = card()
        val first = month.timeInMillis
        val last = (month.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH)) }.timeInMillis
        val (hy1, hm1, _) = PrayerCalc.hijri(first)
        val (hy2, hm2, _) = PrayerCalc.hijri(last)
        val hTitle = if (hm1 == hm2) "${PrayerCalc.hijriMonthName(hm1)} $hy1" else
            "${PrayerCalc.hijriMonthName(hm1)}${if (hy1 != hy2) " $hy1" else ""} – ${PrayerCalc.hijriMonthName(hm2)} $hy2"
        c.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(nav("‹") { month.add(Calendar.MONTH, -1); build() })
            addView(LinearLayout(this@CalendarActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(java.text.SimpleDateFormat("MMMM yyyy", L.locale).format(month.time), 18f, R.color.title_text, true).apply { gravity = Gravity.CENTER })
                addView(text(hTitle + L.t(" هـ", " AH"), 14f, R.color.text_secondary, false).apply { gravity = Gravity.CENTER })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(nav("›") { month.add(Calendar.MONTH, 1); build() })
        })
        val grid = GridLayout(this).apply { columnCount = 7; layoutDirection = if (L.en) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL }
        val wk = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, Calendar.SUNDAY) }
        repeat(7) {
            grid.addView(text(java.text.SimpleDateFormat("EEE", L.locale).format(wk.time), 11f, R.color.text_hint, true).apply { gravity = Gravity.CENTER }, cell())
            wk.add(Calendar.DAY_OF_MONTH, 1)
        }
        repeat(month.get(Calendar.DAY_OF_WEEK) - 1) { grid.addView(View(this), cell()) }
        val d = month.clone() as Calendar
        val today = Calendar.getInstance()
        for (i in 1..month.getActualMaximum(Calendar.DAY_OF_MONTH)) {
            d.set(Calendar.DAY_OF_MONTH, i)
            val isToday = d.get(Calendar.YEAR) == today.get(Calendar.YEAR) && d.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
            val h = PrayerCalc.hijri(d.timeInMillis)
            grid.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(4))
                if (isToday) setBackgroundResource(R.drawable.bg_station_idle)
                addView(text("$i", 15f, R.color.text_primary, true).apply { gravity = Gravity.CENTER })
                addView(text("${h.third}", 11f, if (h.third == 1) R.color.title_text else R.color.text_hint, h.third == 1).apply { gravity = Gravity.CENTER })
            }, cell())
        }
        c.addView(grid, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
        c.addView(text(L.t("الرقم الكبير ميلادي، والصغير هجري", "Big number: Gregorian · small: Hijri"), 12f, R.color.text_hint, false).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
        root.addView(c, lp())
    }

    /** Next occasions with days left, and reminder switches. */
    private fun occasions() {
        val c = card()
        c.addView(text(L.t("🌟 المناسبات القادمة", "🌟 Coming occasions"), 18f, R.color.title_text, true))
        // No Monday/Thursday fast in this list (own reminder below)
        for ((o, days) in Occasions.upcoming().filter { (o, _) -> !(o.id == "monthu" && (o.title.contains("الخميس") || o.title.contains("Thursday"))) }) {
            c.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
                addView(text(o.title, 15f, R.color.text_primary, false), LinearLayout.LayoutParams(0, -2, 1f))
                addView(text(when (days) {
                    0 -> L.t("اليوم", "Today"); 1 -> L.t("غدًا", "Tomorrow")
                    else -> L.t("بعد $days ${if (days in 3..10) "أيام" else "يوم"}", "in $days days")
                }, 14f, if (days <= 1) R.color.title_text else R.color.text_secondary, days <= 1))
            })
        }
        c.addView(android.widget.Switch(this).apply {
            text = L.t("🔔 تذكير مساء اليوم الذي قبلها (8 م)", "🔔 Reminder the evening before (8 PM)")
            textSize = 14f; setTextColor(getColor(R.color.text_primary)); setPadding(0, dp(10), 0, dp(4))
            isChecked = Occasions.remindOn(this@CalendarActivity)
            setOnCheckedChangeListener { _, v -> Occasions.setRemind(this@CalendarActivity, v); Occasions.schedule(this@CalendarActivity) }
        })
        c.addView(android.widget.Switch(this).apply {
            text = L.t("🌙 تذكير بصيام الإثنين والخميس (9 م في الليلة التي قبله)", "🌙 Monday & Thursday fast reminder (9 PM the night before)")
            textSize = 14f; setTextColor(getColor(R.color.text_primary)); setPadding(0, dp(4), 0, dp(4))
            isChecked = Occasions.monThuOn(this@CalendarActivity)
            setOnCheckedChangeListener { _, v -> Occasions.setMonThu(this@CalendarActivity, v); Occasions.schedule(this@CalendarActivity) }
        })
        root.addView(c, lp())
    }

    private fun converter() {
        val c = card()
        c.addView(text(L.t("🔄 تحويل التاريخ", "🔄 Convert a date"), 18f, R.color.title_text, true))
        c.addView(chip(L.t("ميلادي ← هجري", "Gregorian → Hijri")) {
            val cal = Calendar.getInstance()
            DatePickerDialog(this, { _, y, m, d ->
                val t = Calendar.getInstance().apply { set(y, m, d, 12, 0) }.timeInMillis
                show(java.text.SimpleDateFormat("d MMMM yyyy", L.locale).format(java.util.Date(t)) + L.t(" م", ""), PrayerCalc.hijriText(t))
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        })
        c.addView(chip(L.t("هجري ← ميلادي", "Hijri → Gregorian")) { hijriPicker() })
        root.addView(c, lp())
    }

    private fun hijriPicker() {
        val (y, m, d) = PrayerCalc.hijri(System.currentTimeMillis())
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val pd = NumberPicker(this).apply { minValue = 1; maxValue = 30; value = d }
        val pm = NumberPicker(this).apply {
            minValue = 1; maxValue = 12; value = m
            displayedValues = Array(12) { PrayerCalc.hijriMonthName(it + 1) }
        }
        val py = NumberPicker(this).apply { minValue = 1350; maxValue = 1500; value = y; wrapSelectorWheel = false }
        row.addView(pd); row.addView(pm); row.addView(py)
        AlertDialog.Builder(this).setTitle(L.t("اختر التاريخ الهجري", "Pick the Hijri date")).setView(row)
            .setPositiveButton(L.t("تحويل", "Convert")) { _, _ ->
                val t = PrayerCalc.fromHijri(py.value, pm.value, pd.value)
                show("${pd.value} ${PrayerCalc.hijriMonthName(pm.value)} ${py.value}" + L.t(" هـ", " AH"),
                    java.text.SimpleDateFormat("EEEE d MMMM yyyy", L.locale).format(java.util.Date(t)) + L.t(" م", ""))
            }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
    }

    private fun show(from: String, to: String) {
        AlertDialog.Builder(this).setTitle(from).setMessage("= $to")
            .setPositiveButton(L.t("تم", "OK"), null).show()
    }

    /** Hijri fix: -2..+2 days, for local moon sighting. */
    private fun fixRow() {
        val c = card()
        c.addView(text(L.t("🌙 تصحيح التاريخ الهجري", "🌙 Hijri date fix"), 18f, R.color.title_text, true))
        c.addView(text(L.t("إذا اختلف التاريخ عن رؤية الهلال في بلدك، غيّره هنا. يتغير في كل التطبيق (ومنه رمضان).",
            "If the date differs from the moon sighting in your country, fix it here. It changes in the whole app (and Ramadan)."),
            13f, R.color.text_hint, false))
        val adj = PrayerCalc.hijriAdj
        c.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0)
            for (v in -2..2) addView(TextView(this@CalendarActivity).apply {
                text = if (v > 0) "+$v" else "$v"; textSize = 16f; gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(getColor(if (v == adj) R.color.title_text else R.color.text_secondary))
                setBackgroundResource(if (v == adj) R.drawable.bg_station_idle else R.drawable.bg_btn_outline)
                alpha = if (v == adj) 1f else 0.7f
                isClickable = true
                setOnClickListener {
                    getSharedPreferences("aqrab", MODE_PRIVATE).edit().putInt("hijri_adj", v).apply()
                    PrayerCalc.hijriAdj = v
                    Alerts.scheduleNext(this@CalendarActivity)
                    build()
                }
            }, LinearLayout.LayoutParams(dp(52), dp(42)).also { it.marginStart = dp(4); it.marginEnd = dp(4) })
        })
        root.addView(c, lp())
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_card_white)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun lp() = LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(14) }

    private fun cell() = GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 }

    private fun nav(t: String, click: () -> Unit) = TextView(this).apply {
        text = t; textSize = 26f; setTextColor(getColor(R.color.accent_text)); setPadding(dp(16), 0, dp(16), 0)
        isClickable = true; setOnClickListener { click() }
    }

    private fun chip(label: String, click: () -> Unit) = TextView(this).apply {
        text = label; textSize = 15f; gravity = Gravity.CENTER
        setTextColor(getColor(R.color.accent_text)); setBackgroundResource(R.drawable.bg_btn_outline)
        setPadding(dp(12), dp(10), dp(12), dp(10)); isClickable = true; setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) }
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = t; textSize = size; setTextColor(getColor(color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
}
