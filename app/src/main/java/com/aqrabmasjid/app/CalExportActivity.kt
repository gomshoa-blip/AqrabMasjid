package com.aqrabmasjid.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Section 14 screen: put adhan and iqama in Google Calendar (the phone calendar).
 * Choose the calendar account, the period, the prayers, iqama in the event, and a reminder.
 * Exporting again replaces our events (no repeats). Auto update when the place changes.
 */
class CalExportActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))
    }

    private lateinit var root: LinearLayout
    private var calId = -1L
    private var days = 7
    private var prayers = Prayer.values().toMutableSet()
    private var iqama = true
    private var alarm = 0
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        if (L.systemFont) setTheme(R.style.AppTheme_SystemFont)
        calId = CalendarExport.calId(this); days = CalendarExport.days(this)
        prayers = CalendarExport.prayers(this).toMutableSet(); iqama = CalendarExport.withIqama(this); alarm = CalendarExport.alarmMin(this)
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(getColor(R.color.bg))
        scroll.layoutDirection = if (L.en) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(24)) }
        scroll.addView(root)
        setContentView(scroll)
        scroll.setOnApplyWindowInsetsListener { v, ins ->
            @Suppress("DEPRECATION")
            v.setPadding(0, ins.systemWindowInsetTop, 0, ins.systemWindowInsetBottom); ins
        }
        build()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41) {
            if (CalendarExport.hasPermission(this) && calId < 0) calId = CalendarExport.calendars(this).firstOrNull()?.id ?: -1L
            build()
        }
    }

    private fun build() {
        root.removeAllViews()
        root.addView(Button(this).apply {
            text = L.t("→  رجوع", "←  Back"); isAllCaps = false; textSize = 16f
            setTextColor(getColor(R.color.accent_text)); setBackgroundResource(R.drawable.bg_btn_outline)
            stateListAnimator = null; minHeight = 0; minimumHeight = 0; setPadding(dp(20), 0, dp(20), 0)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-2, dp(46)))
        root.addView(text(L.t("📅 الأوقات في تقويمك", "📅 Prayer times in your calendar"), 24f, R.color.title_text, true).apply { setPadding(0, dp(12), 0, dp(4)) })
        root.addView(text(L.t("نضيف الأذان والإقامة إلى Google Calendar في جوالك، مع اسم التطبيق ورابطه في كل حدث.",
            "We add adhan and iqama to Google Calendar on your phone, with the app name and link in each event."), 14f, R.color.text_secondary, false))

        val loc = Prefs.location(this)
        if (loc == null) {
            root.addView(card().apply { addView(text(L.t("حدد موقعك أولًا من الشاشة الرئيسية.", "Set your location first on the main screen."), 15f, R.color.text_primary, false)) }, lp())
            return
        }
        statusCard()
        calendarCard()
        periodCard()
        prayersCard()

        root.addView(Switch(this).apply {
            text = L.t("🔄 حدّث الأوقات تلقائيًا كل يوم وإذا تغيّر موقعي", "🔄 Update the times every day and when my place changes")
            textSize = 14f; setTextColor(getColor(R.color.text_primary)); setPadding(dp(4), dp(14), dp(4), dp(6))
            isChecked = CalendarExport.autoUpdate(this@CalExportActivity)
            setOnCheckedChangeListener { _, v -> CalendarExport.setAutoUpdate(this@CalExportActivity, v) }
        })
        root.addView(Button(this).apply {
            text = if (busy) L.t("…جاري الإضافة", "Adding…") else L.t("📅 أضف إلى التقويم", "📅 Add to calendar")
            isAllCaps = false; textSize = 18f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.title_text)); setBackgroundResource(R.drawable.bg_station_idle); stateListAnimator = null
            isEnabled = !busy
            setOnClickListener { doExport(loc.first, loc.second) }
        }, LinearLayout.LayoutParams(-1, dp(58)).also { it.topMargin = dp(8) })
        root.addView(chip(L.t("🔗 شارك الرابط (يضيفه غيرك بلمسة)", "🔗 Share the link (others add it in one tap)"), false) {
            Ga.ev(this, "cal_export", "share", "tap")
            val link = CalendarExport.shareLink(this, loc.first, loc.second)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, L.t("أضف أوقات الأذان والإقامة إلى تقويمك من «أقرب مسجد»:\n", "Add adhan and iqama times to your calendar from “Aqrab Masjid”:\n") + link), null))
        })
        root.addView(chip(L.t("🌍 مدينة أخرى أو ملف تقويم (.ics)", "🌍 Another city or a calendar file (.ics)"), false) {
            Ga.ev(this, "cal_export", "web", "tap")
            val u = Config.SITE_URL + "/cal/?lat=" + String.format(java.util.Locale.US, "%.4f&lng=%.4f", loc.first, loc.second) + (if (L.en) "&lang=en" else "")
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (_: Exception) {}
        })
        if (CalendarExport.isOn(this)) root.addView(chip(L.t("🗑️ احذف أوقاتنا من التقويم", "🗑️ Remove our times from the calendar"), false) {
            AlertDialog.Builder(this).setMessage(L.t("نحذف أحداث الصلاة التي أضافها التطبيق ونوقف التحديث؟", "Remove the prayer events the app added and stop updating?"))
                .setPositiveButton(L.t("احذف", "Remove")) { _, _ ->
                    Thread {
                        val n = CalendarExport.stop(this)
                        runOnUiThread { toast(L.t("تم حذف $n حدث", "$n events removed")); build() }
                    }.start()
                }.setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
        })
        root.addView(text(L.t("إذا أضفت مرة ثانية، نحذف أحداثنا القديمة ونضيف الجديدة، فلا تتكرر.",
            "If you add again, we remove our old events and add the new ones, so nothing repeats."), 12f, R.color.text_hint, false).apply { setPadding(0, dp(12), 0, 0) })
    }

    private fun statusCard() {
        if (!CalendarExport.isOn(this)) return
        val t = CalendarExport.lastTime(this)
        val c = card()
        val n = CalendarExport.count(this)
        c.addView(text(L.t("✅ في تقويمك الآن: $n حدث", "✅ In your calendar now: $n events"), 16f, R.color.title_text, true))
        c.addView(text(CalendarExport.lastCalName(this) + (if (t > 0) " · " + L.t("آخر تحديث ", "updated ") +
            java.text.SimpleDateFormat("d MMM, h:mm a", L.locale).format(java.util.Date(t)) else ""), 13f, R.color.text_secondary, false))
        root.addView(c, lp())
    }

    private fun calendarCard() {
        val c = card()
        c.addView(text(L.t("👤 التقويم", "👤 Calendar"), 17f, R.color.title_text, true))
        if (!CalendarExport.hasPermission(this)) {
            c.addView(text(L.t("نحتاج إذنك لنضيف الأوقات إلى تقويمك.", "We need your permission to add the times to your calendar."), 14f, R.color.text_secondary, false))
            c.addView(chip(L.t("السماح بالوصول للتقويم", "Allow calendar access"), true) {
                requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), 41)
            })
            root.addView(c, lp()); return
        }
        val cals = CalendarExport.calendars(this)
        if (cals.isEmpty()) {
            c.addView(text(L.t("لا يوجد تقويم في الجوال. أضف حساب Google من إعدادات الجوال.", "No calendar on this phone. Add a Google account in phone settings."), 14f, R.color.text_secondary, false))
            root.addView(c, lp()); return
        }
        if (cals.none { it.id == calId }) calId = cals.first().id
        val cur = cals.first { it.id == calId }
        c.addView(chip("📅 " + label(cur) + "  ▾", true) {
            AlertDialog.Builder(this).setTitle(L.t("اختر التقويم", "Choose the calendar"))
                .setItems(cals.map { label(it) }.toTypedArray()) { _, i -> calId = cals[i].id; build() }.show()
        })
        root.addView(c, lp())
    }

    private fun label(cal: CalendarExport.Cal) =
        if (cal.name.isBlank() || cal.name == cal.account) cal.account.ifBlank { "—" } else "${cal.name} · ${cal.account}"

    private fun periodCard() {
        val c = card()
        c.addView(text(L.t("📆 المدة (تبدأ من اليوم)", "📆 Period (starting today)"), 17f, R.color.title_text, true))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val opts = listOf(1 to L.t("اليوم", "Today"), 7 to L.t("أسبوع", "Week"), 30 to L.t("شهر", "Month"))
        for ((v, t) in opts) row.addView(pill(t, days == v) { days = v; build() }, LinearLayout.LayoutParams(0, dp(44), 1f).also { it.marginEnd = dp(6) })
        val custom = opts.none { it.first == days }
        row.addView(pill(if (custom) L.t("$days يوم", "$days days") else L.t("مدة أخرى", "Other"), custom) {
            val np = NumberPicker(this).apply { minValue = 1; maxValue = 366; value = days; wrapSelectorWheel = false }
            AlertDialog.Builder(this).setTitle(L.t("كم يوم؟", "How many days?")).setView(np)
                .setPositiveButton(L.t("تم", "OK")) { _, _ -> days = np.value; build() }
                .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
        }, LinearLayout.LayoutParams(0, dp(44), 1.2f))
        c.addView(row, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
        root.addView(c, lp())
    }

    private fun prayersCard() {
        val c = card()
        c.addView(text(L.t("🕌 الصلوات", "🕌 Prayers"), 17f, R.color.title_text, true))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (p in Prayer.values()) row.addView(pill(p.ar, p in prayers) {
            if (p in prayers) prayers.remove(p) else prayers.add(p); build()
        }, LinearLayout.LayoutParams(0, dp(44), 1f).also { it.marginEnd = dp(4) })
        c.addView(row, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
        c.addView(Switch(this).apply {
            text = L.t("وقت الإقامة في نفس الحدث", "Iqama time in the same event")
            textSize = 14f; setTextColor(getColor(R.color.text_primary)); setPadding(0, dp(12), 0, dp(4))
            isChecked = iqama
            setOnCheckedChangeListener { _, v -> iqama = v }
        })
        c.addView(text(L.t("⏰ تنبيه من التقويم", "⏰ Calendar reminder"), 14f, R.color.text_primary, false).apply { setPadding(0, dp(8), 0, 0) })
        val ar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (m in listOf(0, 5, 10, 15)) ar.addView(pill(if (m == 0) L.t("بدون", "None") else L.t("قبل $m د", "$m min"), alarm == m) { alarm = m; build() },
            LinearLayout.LayoutParams(0, dp(42), 1f).also { it.marginEnd = dp(4) })
        c.addView(ar, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
        root.addView(c, lp())
    }

    private fun doExport(lat: Double, lng: Double) {
        if (!CalendarExport.hasPermission(this)) {
            requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), 41); return
        }
        if (prayers.isEmpty()) { toast(L.t("اختر صلاة واحدة على الأقل", "Choose at least one prayer")); return }
        if (calId < 0) { toast(L.t("اختر التقويم", "Choose the calendar")); return }
        CalendarExport.save(this, calId, days, prayers, iqama, alarm)
        busy = true; build()
        Ga.ev(this, "cal_export", "add", "d$days")
        Thread {
            val r = try { CalendarExport.export(applicationContext, lat, lng) } catch (e: Exception) { CalendarExport.Result(0, 0, e.message ?: "error") }
            Handler(Looper.getMainLooper()).post {
                busy = false
                if (isFinishing) return@post
                toast(when {
                    r.error == null -> L.t("✅ أضفنا ${r.added} حدث إلى تقويمك", "✅ Added ${r.added} events to your calendar")
                    r.error == "calendar" -> L.t("اختر التقويم", "Choose the calendar")
                    else -> L.t("لم نستطع الإضافة. حاول مرة ثانية.", "Could not add. Please try again.")
                })
                build()
            }
        }.start()
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_card_white)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun lp() = LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(14) }

    /** Choice button: gold when chosen. */
    private fun pill(label: String, on: Boolean, click: () -> Unit) = TextView(this).apply {
        text = label; textSize = 14f; gravity = Gravity.CENTER; maxLines = 1
        setTypeface(typeface, if (on) Typeface.BOLD else Typeface.NORMAL)
        setTextColor(getColor(if (on) R.color.title_text else R.color.text_secondary))
        setBackgroundResource(if (on) R.drawable.bg_station_idle else R.drawable.bg_btn_outline)
        isClickable = true; setOnClickListener { click() }
    }

    private fun chip(label: String, strong: Boolean, click: () -> Unit) = TextView(this).apply {
        text = label; textSize = 15f; gravity = Gravity.CENTER
        if (strong) setTypeface(typeface, Typeface.BOLD)
        setTextColor(getColor(R.color.accent_text)); setBackgroundResource(R.drawable.bg_btn_outline)
        setPadding(dp(12), dp(12), dp(12), dp(12)); isClickable = true; setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) }
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = t; textSize = size; setTextColor(getColor(color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
}
