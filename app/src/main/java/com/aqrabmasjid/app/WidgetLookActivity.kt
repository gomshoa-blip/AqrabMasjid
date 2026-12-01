package com.aqrabmasjid.app

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Widget look (Section 7): style, light/dark, color, text size, with a live preview,
 * and buttons that put each widget on the home screen.
 * Also opens by itself when the user adds a widget (configure screen).
 */
class WidgetLookActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))
    }

    companion object {
        fun intent(c: Context): Intent = Intent(c, WidgetLookActivity::class.java)
    }

    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var preview: FrameLayout
    private lateinit var box: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Leaving with "back" still keeps the widget (the default look is fine)
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))

        box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply { setBackgroundColor(getColor(R.color.bg)); addView(box) }
        setContentView(scroll)
        // Android 15 draws the page under the top bar (network, clock): push it down below the bars
        scroll.setOnApplyWindowInsetsListener { v, ins ->
            @Suppress("DEPRECATION")
            v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom); ins
        }
        scroll.requestApplyInsets()
        build()
    }

    private fun title(t: String, big: Boolean = false) = box.addView(TextView(this).apply {
        text = t
        textSize = if (big) 22f else 16f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(getColor(R.color.title_text))
        setPadding(0, dp(if (big) 0 else 16), 0, dp(8))
    })

    private fun note(t: String) = box.addView(TextView(this).apply {
        text = t
        textSize = 14f
        setTextColor(getColor(R.color.text_secondary))
        setPadding(0, dp(4), 0, dp(4))
    })

    /** A row of choices; the chosen one is green. */
    private fun choices(opts: List<Pair<String, String>>, now: String, pick: (String) -> Unit) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((key, label) in opts) {
            val on = key == now
            row.addView(TextView(this).apply {
                text = label
                textSize = 15f
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (on) 0xFFFFFFFF.toInt() else getColor(R.color.text_primary))
                setBackgroundResource(if (on) R.drawable.bg_seg_on else R.drawable.bg_seg)
                setPadding(dp(6), dp(12), dp(6), dp(12))
                setOnClickListener { pick(key); refresh() }
            }, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginEnd = dp(6) })
        }
        box.addView(row)
    }

    private fun build() {
        box.removeAllViews()
        title(L.t("🧩 الودجت – شاشة الجوال", "🧩 Widgets – home screen"), big = true)
        // Live preview of the "next prayer" widget
        preview = FrameLayout(this)
        box.addView(preview, LinearLayout.LayoutParams(-1, dp(190)))
        showPreview()

        title(L.t("القالب", "Style"))
        choices(listOf("simple" to L.t("بسيط", "Simple"), "glass" to L.t("زجاجي", "Glass"), "geo" to L.t("إسلامي هندسي", "Geometric")),
            WidgetLook.style(this)) { WidgetLook.set(this, "w_style", it) }
        title(L.t("الوضع", "Mode"))
        choices(listOf("auto" to L.t("تلقائي", "Auto"), "dark" to L.t("داكن", "Dark"), "light" to L.t("فاتح", "Light")),
            WidgetLook.mode(this)) { WidgetLook.set(this, "w_mode", it) }
        title(L.t("اللون", "Color"))
        choices(listOf("gold" to L.t("ذهبي", "Gold"), "green" to L.t("أخضر", "Green"), "white" to L.t("أبيض", "White"), "blue" to L.t("أزرق", "Blue")),
            WidgetLook.accent(this)) { WidgetLook.set(this, "w_accent", it) }
        title(L.t("حجم الخط", "Text size"))
        choices(listOf("n" to L.t("عادي", "Normal"), "b" to L.t("كبير", "Large")),
            if (WidgetLook.big(this)) "b" else "n") { WidgetLook.setBig(this, it == "b") }

        title(L.t("أضف ودجت إلى الشاشة", "Add a widget to the screen"))
        val list = listOf(
            MiniPrayerWidget::class.java to L.t("صغير: الصلاة القادمة والعداد", "Small: next prayer and counter"),
            NextPrayerWidget::class.java to L.t("متوسط: الصلاة القادمة والتاريخ وأقرب مسجد", "Medium: next prayer, date, nearest mosque"),
            DayPrayerWidget::class.java to L.t("كبير: مواقيت اليوم كاملة", "Large: all of today's times"),
            RoundPrayerWidget::class.java to L.t("حلقة التقدم: دائرة تنقص حتى الأذان والإقامة", "Progress ring: empties until adhan and iqama"),
            StripPrayerWidget::class.java to L.t("شريط: الصلوات الخمس في سطر", "Strip: five prayers in one row"),
            KhatmaWidget::class.java to L.t("ختمتي: الورد اليومي ونسبة الختمة", "My khatma: daily wird and progress")
        )
        val wm = AppWidgetManager.getInstance(this)
        val canPin = wm.isRequestPinAppWidgetSupported
        for ((cls, label) in list) {
            box.addView(TextView(this).apply {
                text = (if (canPin) "➕  " else "• ") + label
                textSize = 15f
                setTextColor(getColor(R.color.text_primary))
                setBackgroundResource(R.drawable.bg_station_idle)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                if (canPin) setOnClickListener {
                    try { wm.requestPinAppWidget(ComponentName(this@WidgetLookActivity, cls), null, null) } catch (_: Exception) {}
                }
            }, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
        }
        note(L.t(
            "أو: اضغط مطولًا على الشاشة الرئيسية ← الأدوات (Widgets) ← أقرب مسجد. ويمكنك تكبير أو تصغير الودجت بالضغط المطول عليه.",
            "Or: long-press the home screen → Widgets → Aqrab Masjid. Long-press a widget to resize it."))
        note(L.t("شاشة القفل: أغلب جوالات أندرويد لا تسمح بالودجت على شاشة القفل.",
            "Lock screen: most Android phones do not allow widgets on the lock screen."))

        box.addView(TextView(this).apply {
            text = L.t("تم", "Done")
            textSize = 17f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundResource(R.drawable.bg_seg_on)
            setPadding(dp(12), dp(14), dp(12), dp(14))
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(18) })
    }

    private fun showPreview() {
        preview.removeAllViews()
        try {
            val v = PrayerWidgets.nextViews(this).apply(this, preview)
            preview.addView(v, FrameLayout.LayoutParams(-1, -1))
        } catch (_: Exception) {
        }
    }

    private fun refresh() {
        PrayerWidgets.updateAll(this)
        build()
    }
}
