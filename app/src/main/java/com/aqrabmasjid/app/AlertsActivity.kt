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

/**
 * Alerts page: one main switch; when on, the alerts of each prayer ([AlertsPanel]).
 * Then Duha and night prayer (Qiyam) sections.
 */
class AlertsActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))
    }

    private lateinit var root: LinearLayout
    private lateinit var scroll: ScrollView
    private var panel: AlertsPanel? = null
    private var duhaCard: View? = null
    private var nightCard: View? = null
    private var lat = 0.0
    private var lng = 0.0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        if (L.systemFont) setTheme(R.style.AppTheme_SystemFont)
        val loc = Prefs.location(this) ?: run {
            Toast.makeText(this, L.t("حدد موقعك أولًا", "Choose your location first"), Toast.LENGTH_LONG).show()
            startActivity(MapPickActivity.intent(this)); finish(); return
        }
        lat = loc.first; lng = loc.second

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
        // Opened from «الضحى» or «قيام الليل»: go straight to that section
        val go = intent.getStringExtra("go")
        val target = if (go == "duha") duhaCard else if (go == "night") nightCard else null
        if (target != null) scroll.post { scroll.smoothScrollTo(0, target.top) }
    }

    private fun build() {
        root.removeAllViews()
        root.addView(Button(this).apply {
            text = L.t("→  رجوع", "←  Back"); isAllCaps = false; textSize = 16f
            setTextColor(getColor(R.color.accent_text)); setBackgroundResource(R.drawable.bg_btn_outline)
            stateListAnimator = null; minHeight = 0; minimumHeight = 0; setPadding(dp(20), 0, dp(20), 0)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-2, dp(46)))
        root.addView(text(L.t("🔔 التنبيهات", "🔔 Alerts"), 24f, R.color.title_text, true).apply { setPadding(0, dp(12), 0, dp(8)) })

        // Main switch, path of the prayers and the 4 alerts of the chosen prayer
        val pn = panel ?: AlertsPanel(this) { on -> Prefs.setAlerts(this, on); Alerts.scheduleNext(this); root.post { build() } }.also { panel = it }
        (pn.parent as? android.view.ViewGroup)?.removeView(pn)
        root.addView(pn, LinearLayout.LayoutParams(-1, -2))
        if (Prefs.alertsOn(this)) { otherSection(); countSection() }
        silentSection()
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

    private fun pickMin(title: String, min: Int, max: Int, cur: Int, label: ((Int) -> String)? = null, save: (Int) -> Unit) {
        val np = NumberPicker(this).apply {
            minValue = min; maxValue = max; value = cur.coerceIn(min, max); wrapSelectorWheel = false
            if (label != null) displayedValues = (min..max).map(label).toTypedArray()
        }
        AlertDialog.Builder(this).setTitle(title).setView(np)
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ -> save(np.value); Alerts.scheduleNext(this); build() }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
    }

    /** Live countdown in the notification bar before adhan (60 min by default), per prayer. */
    private fun countSection() {
        val a = this
        val c = card(L.t("العد التنازلي قبل الأذان", "⏱ Countdown before adhan"),
            L.t("عداد صامت في شريط الإشعارات. وقته مع تنبيهات كل صلاة في الأعلى.", "A silent counter in the notification bar. Its time is with the alerts of each prayer above."))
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

    /** Second part: other alerts (Duha, night prayer) in one card. Each one is a single alert. */
    private fun otherSection() {
        val c = card(L.t("تنبيهات أخرى", "Other alerts"),
            L.t("تنبيه واحد لكل صلاة: شغّل أو أوقف، واختر الوقت", "One alert each: on/off and pick the time"))
        duhaRow(c); nightRow(c)
        root.addView(c, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(14) })
        duhaCard = c; nightCard = c
    }

    private fun duhaRow(c: LinearLayout) {
        val a = this
        val on = Gentle.duhaOn(a)
        c.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
            addView(text(L.t("☀️ صلاة الضحى", "☀️ Duha"), 17f, R.color.text_primary, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(chip(L.t("بعد الشروق ${Gentle.duhaMin(a)} د", "${Gentle.duhaMin(a)} min after sunrise"), on) {
                pickMin(L.t("الضحى: بعد الشروق بكم دقيقة؟", "Duha: how many minutes after sunrise?"), 15, 300, Gentle.duhaMin(a)) { Gentle.setDuhaMin(a, it); Gentle.schedule(a) }
            })
            addView(Switch(a).apply { isChecked = on; setOnCheckedChangeListener { _, v -> Gentle.set(a, "g_duha", v); build() } })
        })
    }

    /** Night prayer (قيام الليل): start of the last third, or the user's minutes before Fajr. */
    private fun nightRow(c: LinearLayout) {
        val a = this
        val on = Gentle.thirdOn(a)
        val m = Gentle.thirdMin(a)
        val lbl = { v: Int -> if (v == 0) L.t("بداية الثلث الأخير", "Start of last third") else L.t("قبل الفجر $v د", "$v min before Fajr") }
        c.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
            addView(text(L.t("🌙 قيام الليل", "🌙 Qiyam"), 17f, R.color.text_primary, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(chip(lbl(m), on) {
                // 0 = last third, then 10..300 minutes before Fajr in steps of 10
                pickMin(L.t("وقت تنبيه قيام الليل", "Night prayer alert time"), 0, 30, m / 10, { lbl(it * 10) }) { Gentle.setThirdMin(a, it * 10) }
            })
            addView(Switch(a).apply { isChecked = on; setOnCheckedChangeListener { _, v -> Gentle.set(a, "g_third", v); build() } })
        })
    }

    /** Smart watch: silent vibration at adhan and before iqama (Wear OS, Galaxy Watch, Huawei, Apple Watch via iPhone). */
    private fun watchSection() {
        val a = this@AlertsActivity
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_white)
            setPadding(dp(14), dp(12), dp(14), dp(8))
        }
        card.addView(text(L.t("⌚ الساعة الذكية", "⌚ Smart watch"), 19f, R.color.title_text, true))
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

    /** Auto silent: phone goes silent at iqama, sound comes back after the chosen minutes. */
    private fun silentSection() {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_white)
            setPadding(dp(14), dp(12), dp(14), dp(8))
        }
        card.addView(text(L.t("🔕 الوضع الصامت التلقائي", "🔕 Auto silent mode"), 19f, R.color.title_text, true))
        card.addView(text(L.t("يصير الجوال صامت عند الإقامة، ويرجع الصوت بعد الدقائق التي تختارها. في الجمعة يبقى صامت وقت الخطبة، ويرجع بعد الأذان بساعة.",
            "Phone goes silent at iqama, then the sound comes back after the minutes you choose. On Friday it stays silent during the khutbah, until 1 hour after adhan."),
            13f, R.color.text_hint, false).apply { setPadding(0, 0, 0, dp(6)) })
        if (Silent.anyOn(this) && !Silent.hasDnd(this)) {
            card.addView(chip(L.t("⚠️ للصامت الكامل: اسمح بـ«عدم الإزعاج» (الحين: اهتزاز فقط)", "⚠️ For full silent: allow \"Do not disturb\" (now: vibrate only)"), true) {
                try { startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) } catch (_: Exception) {}
            }.apply { maxLines = 3 })
        }
        val back = Silent.backMin(this)
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
            addView(text(L.t("رجوع الصوت بعد الإقامة", "Sound back after iqama"), 15f, R.color.text_primary, false), LinearLayout.LayoutParams(0, -2, 1f))
            addView(chip(L.t("$back د", "$back min"), true) {
                val np = NumberPicker(this@AlertsActivity).apply { minValue = 1; maxValue = 60; value = back; wrapSelectorWheel = false }
                AlertDialog.Builder(this@AlertsActivity).setTitle(L.t("رجوع الصوت بعد الإقامة (دقيقة)", "Sound back after iqama (min)")).setView(np)
                    .setPositiveButton(L.t("حفظ", "Save")) { _, _ -> Silent.setBackMin(this@AlertsActivity, np.value); Silent.schedule(this@AlertsActivity); build() }
                    .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
            })
        })
        for (p in Prayer.values()) {
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
                addView(text(p.ar, 17f, R.color.text_primary, true), LinearLayout.LayoutParams(0, -2, 1f))
                addView(Switch(this@AlertsActivity).apply {
                    isChecked = Silent.on(this@AlertsActivity, p)
                    setOnCheckedChangeListener { _, v ->
                        Silent.setOn(this@AlertsActivity, p, v); Silent.schedule(this@AlertsActivity); build()
                    }
                })
            })
        }
        root.addView(card, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(14) })
    }

    override fun onResume() { super.onResume(); if (::root.isInitialized) { panel?.build(); build() } }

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
