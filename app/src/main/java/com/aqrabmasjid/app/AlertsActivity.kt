package com.aqrabmasjid.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Smart watch vibration and «keep the countdown on top». The prayer alerts are in the «تنبيهات الصلاة» card ([AlertsPanel]). */
class AlertsActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))
    }

    private lateinit var root: LinearLayout
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        if (L.systemFont) setTheme(R.style.AppTheme_SystemFont)
        if (Prefs.location(this) == null) {
            Toast.makeText(this, L.t("حدد موقعك أولًا", "Choose your location first"), Toast.LENGTH_LONG).show()
            startActivity(MapPickActivity.intent(this)); finish(); return
        }

        scroll = ScrollView(this)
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
        root.addView(text(L.t("الساعة الذكية وتثبيت العداد", "Smart watch and countdown"), 24f, R.color.title_text, true).apply { setPadding(0, dp(12), 0, dp(8)) })

        if (Prefs.alertsOn(this)) countSection()
        watchSection()
        SetUi(this).allSwitches(root)
    }

    private fun card(title: String, hint: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_card_white)
        setPadding(dp(14), dp(12), dp(14), dp(8))
        addView(text(title, 19f, R.color.title_text, true))
        addView(text(hint, 13f, R.color.text_hint, false).apply { setPadding(0, 0, 0, dp(6)) })
    }

    /** Live countdown in the notification bar before adhan (60 min by default), per prayer. */
    private fun countSection() {
        val a = this
        val c = card(L.t("العد التنازلي قبل الأذان", "⏱ Countdown before adhan"),
            L.t("عداد صامت في شريط الإشعارات. وقته في قسم «تنبيهات الصلاة».", "A silent counter in the notification bar. Its time is in the Prayer alerts section."))
        // Pin on top: the user decides
        c.addView(Switch(a).apply {
            text = L.t("تثبيت العداد في الأعلى", "Keep countdown on top")
            textSize = 17f; setTypeface(typeface, Typeface.BOLD); setTextColor(getColor(R.color.text_primary))
            isChecked = Prefs.cdPin(a); setPadding(0, dp(8), 0, dp(2))
            setOnCheckedChangeListener { _, v -> Prefs.setCdPin(a, v); Alerts.refreshCountdown(a) }
        }, LinearLayout.LayoutParams(-1, -2))
        c.addView(text(L.t("تشغيل: يبقى في الأعلى حتى الأذان. إيقاف: إشعار عادي يمكنك إزالته.",
            "On: stays on top until adhan. Off: a normal notification you can swipe away."), 13f, R.color.text_hint, false).apply { setPadding(0, 0, 0, dp(8)) })
        root.addView(c, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(14) })
    }

    /** Smart watch: silent vibration at adhan and before iqama (Wear OS, Galaxy Watch, Huawei, Apple Watch via iPhone). */
    private fun watchSection() {
        val a = this@AlertsActivity
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_white)
            setPadding(dp(14), dp(12), dp(14), dp(8))
        }
        card.addView(text(L.t("الساعة الذكية", "⌚ Smart watch"), 19f, R.color.title_text, true))
        card.addView(text(L.t("اهتزاز صامت بدون صوت في الساعة المربوطة بالجوال: اهتزاز طويل عند دخول الوقت، واهتزاز قصير قبل الإقامة. يعمل مع Wear OS وساعات سامسونج وهواوي وغيرها. لازم تسمح بإشعارات «أقرب مسجد» في تطبيق الساعة على الجوال.",
            "Silent vibration on the watch paired with your phone: a long buzz at prayer time, a short buzz before iqama. Works with Wear OS, Galaxy Watch, Huawei and others. Allow \"Aqrab Masjid\" notifications in your watch app on the phone."),
            13f, R.color.text_hint, false).apply { setPadding(0, 0, 0, dp(6)) })
        fun sw(label: String, on: Boolean, enabled: Boolean = true, set: (Boolean) -> Unit) = card.addView(Switch(this).apply {
            text = label; textSize = 16f; setTextColor(getColor(R.color.text_primary)); isChecked = on; isEnabled = enabled
            setPadding(0, dp(6), 0, dp(6))
            setOnCheckedChangeListener { _, v -> set(v); Alerts.scheduleNext(a); build() }
        })
        val on = Prefs.watchOn(this)
        sw(L.t("تشغيل تنبيه الساعة", "Watch alerts on"), on) { Prefs.setWatchOn(a, it) }
        sw(L.t("عند دخول الوقت", "At prayer time"), Prefs.watchAdhan(this), on) { Prefs.setWatchAdhan(a, it) }
        val m = Prefs.watchNearMin(this)
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(Switch(a).apply {
                text = L.t("قرب الإقامة (ليس في الجمعة)", "Before iqama (not Friday)"); textSize = 16f
                setTextColor(getColor(R.color.text_primary)); isChecked = Prefs.watchNear(a); isEnabled = on
                setPadding(0, dp(6), dp(8), dp(6))
                setOnCheckedChangeListener { _, v -> Prefs.setWatchNear(a, v); Alerts.scheduleNext(a); build() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(chip(L.t("قبل $m د", "$m min before"), on && Prefs.watchNear(a)) {
                val np = NumberPicker(a).apply { minValue = 1; maxValue = 15; value = m; wrapSelectorWheel = false }
                AlertDialog.Builder(a).setTitle(L.t("الاهتزاز قبل الإقامة بكم دقيقة؟", "Buzz how many minutes before iqama?")).setView(np)
                    .setPositiveButton(L.t("حفظ", "Save")) { _, _ -> Prefs.setWatchNearMin(a, np.value); Alerts.scheduleNext(a); build() }
                    .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
            })
        })
        card.addView(text(L.t("إذا كان تنبيه «عند الأذان» شغالاً بصوت أو اهتزاز، يصل للساعة نفسه بدون تكرار. Apple Watch: من تطبيق الآيفون.",
            "If the \"At adhan\" alert is on with sound or vibration, the same alert reaches the watch (no double buzz). Apple Watch: from the iPhone app."),
            12f, R.color.text_hint, false).apply { setPadding(0, dp(4), 0, 0) })
        root.addView(card, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(14) })
    }

    override fun onResume() { super.onResume(); if (::root.isInitialized) build() }

    private fun chip(label: String, on: Boolean, click: () -> Unit) = TextView(this).apply {
        text = label; textSize = 13f; maxLines = 1
        setTextColor(getColor(R.color.accent_text)); setBackgroundResource(R.drawable.bg_btn_outline)
        setPadding(dp(10), dp(6), dp(10), dp(6)); alpha = if (on) 1f else 0.45f
        isClickable = true; setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).also { it.marginEnd = dp(6) }
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = t; textSize = size; setTextColor(getColor(color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        fun intent(c: Context) = Intent(c, AlertsActivity::class.java)
    }
}
