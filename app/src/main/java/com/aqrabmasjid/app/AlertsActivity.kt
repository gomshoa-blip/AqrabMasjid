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
import com.aqrabmasjid.app.Prefs.Sec

/**
 * Alerts page: one main switch; when on, one card per prayer with 4 alerts
 * (before adhan, at adhan, after adhan, at iqama): on/off, minutes and its own sound (listen first).
 * Then Duha and night prayer (Qiyam) sections.
 */
class AlertsActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))
    }

    private lateinit var root: LinearLayout
    private lateinit var scroll: ScrollView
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

        // Main switch: all alerts on / off. When on, the list for each prayer opens under it.
        val allOn = Prefs.alertsOn(this)
        root.addView(Switch(this).apply {
            text = L.t("تشغيل التنبيهات", "Alerts on")
            textSize = 18f; setTypeface(typeface, Typeface.BOLD); setTextColor(getColor(R.color.text_primary))
            isChecked = allOn
            setPadding(dp(16), dp(14), dp(16), dp(14)); setBackgroundResource(R.drawable.bg_card_white)
            setOnCheckedChangeListener { _, on -> Prefs.setAlerts(this@AlertsActivity, on); Alerts.scheduleNext(this@AlertsActivity); build() }
        }, LinearLayout.LayoutParams(-1, -2))

        if (allOn) {
            root.addView(text(L.t("لكل صلاة 4 تنبيهات. اضغط على النغمة لتسمعها قبل الحفظ.", "Each prayer has 4 alerts. Tap a sound to hear it before saving."),
                13f, R.color.text_hint, false).apply { setPadding(dp(4), dp(10), dp(4), 0) })
            for (p in Prayer.values()) prayerCard(p)
            otherSection()
            countSection()
        }
        silentSection()
        watchSection()
    }

    /** One card per prayer: before adhan, at adhan, after adhan, at iqama. */
    private fun prayerCard(p: Prayer) {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_white)
            setPadding(dp(14), dp(12), dp(14), dp(8))
        }
        c.addView(text(p.ar, 20f, R.color.title_text, true).apply { setPadding(0, 0, 0, dp(4)) })
        val parts = listOf(
            Sec.PRE to L.t("قبل الأذان", "Before adhan"),
            Sec.ADHAN to L.t("مع الأذان", "At adhan"),
            Sec.AFTER to L.t("بعد الأذان", "After adhan"),
            Sec.IQAMA to L.t("عند الإقامة", "At iqama"))
        for ((s, label) in parts) c.addView(row(s, p, label))
        root.addView(c, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(12) })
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
        val c = card(L.t("⏱ العد التنازلي قبل الأذان", "⏱ Countdown before adhan"),
            L.t("عداد صامت في شريط الإشعارات يبدأ قبل الأذان (60 دقيقة افتراضياً). شغّل أو أوقف أو غيّر الوقت لكل صلاة.",
                "A silent counter in the notification bar before adhan (60 min by default). Turn on/off or change the time for each prayer."))
        // Pin on top: the user decides
        c.addView(Switch(a).apply {
            text = L.t("تثبيت العداد في الأعلى", "Keep countdown on top")
            textSize = 17f; setTypeface(typeface, Typeface.BOLD); setTextColor(getColor(R.color.text_primary))
            isChecked = Prefs.cdPin(a); setPadding(0, dp(8), 0, dp(2))
            setOnCheckedChangeListener { _, v -> Prefs.setCdPin(a, v); Alerts.refreshCountdown(a) }
        }, LinearLayout.LayoutParams(-1, -2))
        c.addView(text(L.t("تشغيل: يبقى في الأعلى حتى الأذان. إيقاف: إشعار عادي يمكنك إزالته.",
            "On: stays on top until adhan. Off: a normal notification you can swipe away."), 13f, R.color.text_hint, false).apply { setPadding(0, 0, 0, dp(8)) })
        for (p in Prayer.values()) {
            val on = Prefs.cdOn(a, p)
            c.addView(LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
                addView(text(p.ar, 17f, R.color.text_primary, true), LinearLayout.LayoutParams(0, -2, 1f))
                addView(chip(L.t("${Prefs.cdMin(a, p)} د", "${Prefs.cdMin(a, p)} min"), on) {
                    pickMin(L.t("${p.ar}: يبدأ العد قبل الأذان بكم دقيقة؟", "${p.ar}: start countdown how many minutes before adhan?"), 5, 180, Prefs.cdMin(a, p)) { Prefs.setCdMin(a, p, it) }
                })
                addView(Switch(a).apply {
                    isChecked = on
                    setOnCheckedChangeListener { _, v -> Prefs.setCdOn(a, p, v); Alerts.scheduleNext(a); build() }
                })
            })
        }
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

    private fun extraToneDialog(k: String, name: String) {
        val opts = mutableListOf<Alerts.Tone?>(null)
        opts += Alerts.Tone.values().filter { it != Alerts.Tone.ADHAN && (it != Alerts.Tone.CUSTOM || Alerts.customUri(this) != null) }
        curPrayer = null; curSec = Sec.PRE
        var sel = opts.indexOf(Prefs.extraTone(this, k)).coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle(L.t("$name: اضغط للاستماع ثم حفظ", "$name: tap to listen, then Save"))
            .setSingleChoiceItems(opts.map { toneName(it) }.toTypedArray(), sel) { _, i -> sel = i; preview(opts[i]) }
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ -> Prefs.setExtraTone(this, k, opts[sel]); build() }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null)
            .setOnDismissListener { stopPreview() }
            .show()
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

    override fun onResume() { super.onResume(); if (::root.isInitialized) build() }

    private fun section(s: Sec, title: String, hint: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_white)
            setPadding(dp(14), dp(12), dp(14), dp(8))
        }
        card.addView(text(title, 19f, R.color.title_text, true))
        card.addView(text(hint, 13f, R.color.text_hint, false).apply { setPadding(0, 0, 0, dp(6)) })
        for (p in Prayer.values()) card.addView(row(s, p))
        root.addView(card, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(14) })
    }

    private fun row(s: Sec, p: Prayer, label: String = p.ar): View {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
        val on = Prefs.alOn(this, s, p)
        r.addView(text(label, 16f, R.color.text_primary, true), LinearLayout.LayoutParams(0, -2, 1f))
        if (s != Sec.ADHAN) r.addView(chip(L.t("${minutes(s, p)} د", "${minutes(s, p)} min"), on) { minDialog(s, p) })
        r.addView(chip(toneName(Prefs.alTone(this, s, p)), on) { toneDialog(s, p) })
        r.addView(Switch(this).apply {
            isChecked = on
            setOnCheckedChangeListener { _, v -> Prefs.setAlOn(this@AlertsActivity, s, p, v); Alerts.scheduleNext(this@AlertsActivity); build() }
        })
        return r
    }

    private fun minutes(s: Sec, p: Prayer) =
        if (s == Sec.IQAMA) PrayerCalc.iqamaMinutes(this, lat, lng, p) else Prefs.alMin(this, s, p)

    /** Minutes wheel 0–60, with checks so the order stays right (adhan → reminder → iqama). */
    private fun minDialog(s: Sec, p: Prayer) {
        val np = NumberPicker(this).apply {
            minValue = if (s == Sec.IQAMA) 0 else 1; maxValue = 60
            value = minutes(s, p).coerceIn(minValue, maxValue); wrapSelectorWheel = false
        }
        val title = when (s) {
            Sec.PRE -> L.t("${p.ar}: دقائق قبل الأذان", "${p.ar}: minutes before adhan")
            Sec.AFTER -> L.t("${p.ar}: دقائق بعد الأذان", "${p.ar}: minutes after adhan")
            else -> L.t("${p.ar}: الإقامة بعد الأذان (دقيقة)", "${p.ar}: iqama after adhan (min)")
        }
        AlertDialog.Builder(this).setTitle(title).setView(np)
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ ->
                val v = np.value
                val iq = PrayerCalc.iqamaMinutes(this, lat, lng, p)
                val after = Prefs.alMin(this, Sec.AFTER, p)
                val afterOn = Prefs.alOn(this, Sec.AFTER, p)
                val bad = when (s) {
                    Sec.AFTER -> v >= iq
                    Sec.IQAMA -> afterOn && v <= after
                    else -> false
                }
                if (bad) {
                    Toast.makeText(this, if (s == Sec.AFTER)
                        L.t("التذكير لازم يكون قبل الإقامة ($iq د)", "The reminder must be before iqama ($iq min)")
                    else L.t("الإقامة لازم تكون بعد التذكير ($after د)", "Iqama must be after the reminder ($after min)"),
                        Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                if (s == Sec.IQAMA) Prefs.setIqama(this, p, v) else Prefs.setAlMin(this, s, p, v)
                Alerts.scheduleNext(this); build()
            }
            .setNeutralButton(L.t("لكل الصلوات", "All prayers")) { _, _ ->
                val v = np.value
                for (q in Prayer.values()) {
                    val iq = PrayerCalc.iqamaMinutes(this, lat, lng, q)
                    when (s) {
                        Sec.AFTER -> if (v < iq) Prefs.setAlMin(this, s, q, v)
                        Sec.IQAMA -> if (!Prefs.alOn(this, Sec.AFTER, q) || v > Prefs.alMin(this, Sec.AFTER, q)) Prefs.setIqama(this, q, v)
                        else -> Prefs.setAlMin(this, s, q, v)
                    }
                }
                Alerts.scheduleNext(this); build()
            }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
    }

    private fun toneName(t: Alerts.Tone?): String = when (t) {
        null -> L.t("النغمة العامة", "Main sound")
        Alerts.Tone.CUSTOM -> Alerts.customName(this) ?: t.label
        else -> t.label
    }

    private var playing: android.media.Ringtone? = null
    private var curPrayer: Prayer? = null
    private var curSec: Sec? = null

    /** Play the sound once so the user can hear it before saving. */
    private fun preview(t0: Alerts.Tone?) {
        try { playing?.stop() } catch (_: Exception) {}
        playing = null
        Adhan.preview(this, null)
        val t = t0 ?: Alerts.tone(this)
        when {
            t == Alerts.Tone.ADHAN -> Adhan.preview(this, curPrayer?.let { Adhan.soundFor(this, it) })
            t == Alerts.Tone.CUSTOM -> play(Alerts.customUri(this))
            t == Alerts.Tone.BEEPS -> play(Alerts.soundUri(this, when (curSec) {
                Sec.ADHAN -> R.raw.tone_beep2; Sec.AFTER -> R.raw.tone_beep3; Sec.IQAMA -> R.raw.tone_beep4; else -> R.raw.tone_beep1 }))
            t.raw != null -> play(Alerts.soundUri(this, t.raw))
            t == Alerts.Tone.VIBRATE -> try {
                @Suppress("DEPRECATION")
                (getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator)
                    .vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1))
            } catch (_: Exception) {}
        }
    }

    private fun play(uri: android.net.Uri?) {
        if (uri == null) return
        try { playing = android.media.RingtoneManager.getRingtone(this, uri); playing?.play() } catch (_: Exception) {}
    }

    private fun stopPreview() {
        try { playing?.stop() } catch (_: Exception) {}
        playing = null
        Adhan.preview(this, null)
    }

    override fun onPause() { super.onPause(); stopPreview() }

    /** Tap a sound to hear it, then Save. */
    private fun toneDialog(s: Sec, p: Prayer) {
        val opts = mutableListOf<Alerts.Tone?>(null)
        opts += Alerts.Tone.values().filter {
            (it != Alerts.Tone.ADHAN || s == Sec.ADHAN) && (it != Alerts.Tone.CUSTOM || Alerts.customUri(this) != null)
        }
        curPrayer = p; curSec = s
        var sel = opts.indexOf(Prefs.alTone(this, s, p)).coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle(L.t("${p.ar}: اضغط للاستماع ثم حفظ", "${p.ar}: tap to listen, then Save"))
            .setSingleChoiceItems(opts.map { toneName(it) }.toTypedArray(), sel) { _, i -> sel = i; preview(opts[i]) }
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ -> Prefs.setAlTone(this, s, p, opts[sel]); build() }
            .setNeutralButton(L.t("لكل الصلوات", "All prayers")) { _, _ ->
                Prayer.values().forEach { Prefs.setAlTone(this, s, it, opts[sel]) }; build()
            }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null)
            .setOnDismissListener { stopPreview() }
            .show()
    }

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
