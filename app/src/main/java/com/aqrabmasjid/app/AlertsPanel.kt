package com.aqrabmasjid.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams as LP
import android.widget.NumberPicker
import android.widget.TextView
import android.widget.Toast
import com.aqrabmasjid.app.Prefs.Sec

/**
 * Prayer alerts: main switch, general alerts (the 5 alerts for all prayers together), then the path of the 5 prayers
 * (tap one) with its own 5 alerts and countdown, each with its clock time, minutes, sound and switch.
 * Used in the «تنبيهات الصلاة» card of the main screen.
 */
class AlertsPanel(private val a: Activity, private val onMain: (Boolean) -> Unit, wizard: () -> Unit) : LinearLayout(a) {
    private val ui = SetUi(a)
    private fun dp(v: Int) = ui.dp(v)
    private val min = 60_000L
    private var cur: Prayer? = null
    private var undo: List<() -> Unit>? = null

    private fun dark() = LinearLayout(a).apply { orientation = VERTICAL; setPadding(dp(14), dp(14), dp(14), dp(12))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#08352A"), Color.parseColor("#0D5440"), Color.parseColor("#14684F"))).apply { cornerRadius = dp(24).toFloat() } }
    private fun white() = LinearLayout(a).apply { orientation = VERTICAL; setBackgroundResource(R.drawable.set_group); setPadding(dp(12), dp(14), dp(12), dp(14)) }
    private val hero = dark()
    private val path = dark()
    private val gen = white()
    private val cdBox = white()
    /** The 5 prayers one by one: shown only when «same for all prayers» is No. */
    private val each = LinearLayout(a).apply { orientation = VERTICAL }
    private fun sp() = a.getSharedPreferences("aqrab", Context.MODE_PRIVATE)
    private fun allSame(k: String) = sp().getBoolean(k, true)
    private val bell = ui.icon(R.drawable.s7_bell).apply {
        background = GradientDrawable().apply { setColor(0x1FFFFFFF); cornerRadius = dp(13).toFloat() } }
    private val nextTv = ui.text("", 13.5f, Color.parseColor("#CFE3D9"), false)
    private val sky = Sky(a)
    private val tabs = LinearLayout(a).apply { orientation = HORIZONTAL }
    private val skyBox = FrameLayout(a).apply { addView(sky, FrameLayout.LayoutParams(-1, dp(70))); addView(tabs, FrameLayout.LayoutParams(-1, -2)) }
    private val day = white()
    /** Everything under the main switch: hidden while the alerts are off. */
    private val body = LinearLayout(a).apply { orientation = VERTICAL }
    private val times = HashMap<Sec?, TextView>()   // null = countdown
    private val ring = listOf(R.drawable.s7_fajr, R.drawable.s7_duha, R.drawable.s7_asr, R.drawable.s7_maghrib, R.drawable.s7_isha)
    private val lift = listOf(22, 7, 0, 7, 22)

    private val tick = object : Runnable { override fun run() { live(); postDelayed(this, 30_000) } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(tick); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); stopPreview(); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); if (v != View.VISIBLE) stopPreview() }

    init {
        orientation = VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
        addView(hero, LP(-1, -2))
        addView(ui.group(ui.row(R.drawable.s7_bell, AlertWizard.title(), ui.sub(AlertWizard.sub())) { wizard() }), LP(-1, -2).also { it.topMargin = dp(12) })
        addView(body, LP(-1, -2))
        path.addView(skyBox, LP(-1, -2))
        body.addView(ui.head(L.t("تنبيهات عامة", "General alerts"))); body.addView(gen, LP(-1, -2))
        body.addView(each, LP(-1, -2))
        body.addView(ui.head(L.t("العد التنازلي", "Countdown"))); body.addView(cdBox, LP(-1, -2))
        each.addView(ui.head(L.t("تنبيهات كل صلاة", "For each prayer"))); each.addView(path, LP(-1, -2))
        each.addView(day, LP(-1, -2).also { it.topMargin = dp(12) })
        build()
    }

    /** Today, or tomorrow once the Isha iqama has passed. */
    private fun list(): List<PrayerTime>? {
        val (lat, lng) = Prefs.location(a) ?: return null
        val now = System.currentTimeMillis()
        val t = PrayerCalc.day(a, lat, lng, now).list
        return if (now > t.last().iqama) PrayerCalc.day(a, lat, lng, now + 1440 * min).list else t
    }

    private fun isOn(s: Sec?, p: Prayer) = if (s == null) Prefs.cdOn(a, p) else Prefs.alOn(a, s, p)

    /** Clock time of one alert; null when it does not apply (no iqama alerts for Jumuah). */
    private fun at(s: Sec?, t: PrayerTime): Long? = when (s) {
        null -> t.adhan - Prefs.cdMin(a, t.prayer) * min
        Sec.PRE -> t.adhan - Prefs.alMin(a, Sec.PRE, t.prayer) * min
        Sec.ADHAN -> t.adhan
        Sec.AFTER -> (t.adhan + Prefs.alMin(a, Sec.AFTER, t.prayer) * min).takeIf { !t.isJumuah && it < t.iqama }
        Sec.IQAMA -> t.iqama.takeIf { !t.isJumuah }
        Sec.OUT -> (t.iqama + Prefs.alMin(a, Sec.OUT, t.prayer) * min).takeIf { !t.isJumuah }
    }

    private val kinds: List<Triple<Sec?, String, Int>> get() = listOf(
        Triple(Sec.PRE, L.t("قبل الأذان", "Before adhan"), R.drawable.s7_before),
        Triple(Sec.ADHAN, L.t("عند الأذان", "At adhan"), R.drawable.s7_adhan),
        Triple(Sec.AFTER, L.t("بعد الأذان", "After adhan"), R.drawable.s7_after),
        Triple(Sec.IQAMA, L.t("عند الإقامة", "At iqama"), R.drawable.s7_iqama),
        Triple(Sec.OUT, L.t("بعد الصلاة", "After prayer"), R.drawable.s7_out),
        Triple(null, L.t("العد التنازلي", "Countdown"), R.drawable.s7_count))

    fun build() {
        stopPreview()
        val on = Prefs.alertsOn(a); val l = list(); val now = System.currentTimeMillis()
        val p = cur ?: (l?.firstOrNull { it.adhan > now } ?: l?.first())?.prayer ?: Prayer.FAJR
        if (l != null) cur = p
        hero.removeAllViews()
        (bell.parent as? android.view.ViewGroup)?.removeView(bell); (nextTv.parent as? android.view.ViewGroup)?.removeView(nextTv)
        hero.addView(LinearLayout(a).apply {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(bell)
            addView(LinearLayout(a).apply { orientation = VERTICAL
                addView(ui.text(L.t("تنبيهات الصلاة", "Prayer alerts"), 18f, Color.WHITE, true)); addView(nextTv) }, LP(0, -2, 1f))
            addView(ui.switch(on, L.t("تنبيهات الصلاة", "Prayer alerts"), true) { v ->
                onMain(v); build()
                if (v) android.animation.ObjectAnimator.ofFloat(bell, View.ROTATION, 0f, 14f, -11f, 6f, 0f).setDuration(650).start()
            }, LP(-2, -2).also { it.marginStart = dp(8) })
        })
        body.visibility = if (on) View.VISIBLE else View.GONE
        if (on) { drawCd(p, l); drawGen(p); val al = allSame("alAll"); each.visibility = if (al) View.GONE else View.VISIBLE
            if (!al) { drawTabs(p, l); drawDay(p, l) } }
        live()
    }

    /** General alerts: one switch, minutes and sound for the 5 prayers together. */
    /** «Same for all prayers?» Yes / No. Yes copies prayer p to the other 4. */
    private fun yesNo(key: String, p: Prayer, label: String = L.t("طبّقه على كل الصلوات", "Same for all prayers"), copy: (Prayer) -> Unit) = LinearLayout(a).apply {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(56)
        addView(ui.title(label), LP(0, -2, 1f))
        val cur = if (allSame(key)) "1" else "0"
        addView(ui.seg(listOf(Triple("1", L.t("نعم", "Yes"), 0), Triple("0", L.t("لا", "No"), 0)), cur) { v ->
            sp().edit().putBoolean(key, v == "1").apply()
            if (v == "1") Prayer.values().filter { it != p }.forEach(copy)
            undo = null; changed() }.also { it.layoutParams = LP(dp(150), -2) })
    }

    /** Countdown to the next prayer (60 min by default): one row for all, or one row per prayer. */
    private fun drawCd(p: Prayer, l: List<PrayerTime>?) {
        cdBox.removeAllViews(); val all = Prayer.values()
        fun row(qs: List<Prayer>, ic: Int, label: String) {
            val n = qs.count { Prefs.cdOn(a, it) }; val on = n > 0; val m = qs.map { Prefs.cdMin(a, it) }.distinct()
            val r = LinearLayout(a).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(64) }
            r.addView(dot(ic, on, false), LP(dp(34), dp(34)).also { it.marginEnd = dp(8) })
            r.addView(LinearLayout(a).apply { orientation = VERTICAL
                addView(LinearLayout(a).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(ui.title(label).apply { maxLines = 1 })
                    if (qs.size > 1 && n in 1 until qs.size) addView(ui.text(L.t("$n من ${qs.size}", "$n of ${qs.size}"), 13f, a.getColor(R.color.set_muted), false), LP(-2, -2).also { it.marginStart = dp(7) }) })
                addView(ui.link(if (m.size == 1) L.t("يبدأ قبل الأذان بـ ${m[0]} د", "Starts ${m[0]} min before adhan") else L.t("مختلف", "Mixed"), on, label) { countDialog(qs) }, LP(-2, -2))
            }, LP(0, -2, 1f))
            r.addView(ui.switch(n == qs.size, label) { v -> qs.forEach { Prefs.setCdOn(a, it, v) }; changed() }, LP(-2, -2).also { it.marginStart = dp(6) })
            cdBox.addView(r, LP(-1, -2))
        }
        val same = allSame("cdAll")
        if (same) row(all.toList(), R.drawable.s7_count, L.t("العد التنازلي للصلاة القادمة", "Countdown to the next prayer"))
        cdBox.addView(yesNo("cdAll", p) { q -> Prefs.setCdOn(a, q, Prefs.cdOn(a, p)); Prefs.setCdMin(a, q, Prefs.cdMin(a, p)) }, LP(-1, -2))
        if (!same) all.forEachIndexed { i, q -> row(listOf(q), ring[i], l?.firstOrNull { it.prayer == q }?.pname ?: q.ar) }
    }

    private fun drawGen(p: Prayer) {
        gen.removeAllViews(); val all = Prayer.values()
        if (allSame("alAll")) for ((s0, label, ic) in kinds) { val s = s0 ?: continue
            val n = all.count { Prefs.alOn(a, s, it) }; val on = n > 0
            val row = LinearLayout(a).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(64) }
            row.addView(dot(ic, on, s == Sec.ADHAN), LP(dp(34), dp(34)).also { it.marginEnd = dp(8) })
            row.addView(LinearLayout(a).apply {
                orientation = VERTICAL
                addView(LinearLayout(a).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(ui.title(label).apply { maxLines = 1 })
                    if (n in 1 until all.size) addView(ui.text(L.t("$n من ${all.size}", "$n of ${all.size}"), 13f, a.getColor(R.color.set_muted), false), LP(-2, -2).also { it.marginStart = dp(7) }) })
                addView(LinearLayout(a).apply { orientation = HORIZONTAL
                    if (s == Sec.PRE || s == Sec.AFTER || s == Sec.OUT) { val m = all.map { Prefs.alMin(a, s, it) }.distinct()
                        addView(ui.link(if (m.size == 1) L.t("${m[0]} د", "${m[0]} min") else L.t("مختلف", "Mixed"), on, label) { genMinDialog(s) }) }
                    val tn = all.filter { !quietFajr(s, it) }.map { nameOf(s, it) }.distinct()
                    addView(ui.link(if (tn.size == 1) tn[0] else L.t("نغمات مختلفة", "Different sounds"), on, label) { toneDialog(s, null) }, LP(-2, -2))
                })
            }, LP(0, -2, 1f))
            row.addView(playBtn(label) { playTone(s, null) }, LP(dp(36), dp(36)).also { it.marginStart = dp(2) })
            row.addView(ui.switch(n == all.size, label + ": " + L.t("لكل الصلوات", "All prayers")) { v -> all.forEach { Prefs.setAlOn(a, s, it, v) }; undo = null; changed() },
                LP(-2, -2).also { it.marginStart = dp(6) })
            gen.addView(row, LP(-1, -2))
        }
        if (allSame("alAll")) silentRow(all.toList())?.let { gen.addView(it, LP(-1, -2)) }
        gen.addView(yesNo("alAll", p, L.t("طبّقها على الجميع", "Apply to all prayers")) { q -> Silent.setOn(a, q, Silent.on(a, p)); Silent.setBackMin(a, q, Silent.backMin(a, p)); for (s in Sec.values()) { Prefs.setAlOn(a, s, q, Prefs.alOn(a, s, p)); Prefs.setAlTone(a, s, q, Prefs.alTone(a, s, p)); Own.share(a, s, q, Own.id(a, s, p))
            if (s == Sec.PRE || s == Sec.OUT || (s == Sec.AFTER && Prefs.alMin(a, s, p) < minutes(Sec.IQAMA, q))) Prefs.setAlMin(a, s, q, Prefs.alMin(a, s, p)) } }, LP(-1, -2))
    }

    private fun genMinDialog(s: Sec) {
        val np = NumberPicker(a).apply { minValue = 1; maxValue = 60; value = Prefs.alMin(a, s, Prayer.FAJR).coerceIn(1, 60); wrapSelectorWheel = false }
        AlertDialog.Builder(a).setTitle(if (s == Sec.PRE) L.t("كل الصلوات: دقائق قبل الأذان", "All prayers: minutes before adhan") else if (s == Sec.OUT) L.t("كل الصلوات: دقائق بعد الإقامة", "All prayers: minutes after iqama") else L.t("كل الصلوات: دقائق بعد الأذان", "All prayers: minutes after adhan")).setView(np)
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ ->
                // The reminder after adhan must stay before the iqama: such a prayer keeps its own minutes
                val (ok, no) = Prayer.values().partition { s != Sec.AFTER || np.value < minutes(Sec.IQAMA, it) }
                ok.forEach { Prefs.setAlMin(a, s, it, np.value) }; undo = null
                if (no.isNotEmpty()) no.joinToString("، ") { it.ar }.let { Toast.makeText(a, L.t("لم تتغير ($it) لأن إقامتها أقرب", "Not changed ($it): the iqama is sooner"), Toast.LENGTH_LONG).show() }
                changed()
            }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
    }

    /** Round icon of one alert. */
    private fun dot(ic: Int, on: Boolean, gold: Boolean) = ImageView(a).apply {
        setImageResource(ic); setPadding(dp(7), dp(7), dp(7), dp(7))
        imageTintList = ColorStateList.valueOf(if (!on) a.getColor(R.color.set_muted) else if (gold) Color.parseColor("#0A3B2D") else Color.WHITE)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL
            setColor(if (!on) a.getColor(R.color.set_soft) else if (gold) Color.parseColor("#E5B94A") else a.getColor(R.color.set_green)) }
    }

    private fun playBtn(label: String, click: () -> Unit) = ImageView(a).apply {
        setImageResource(R.drawable.ic_play); imageTintList = ColorStateList.valueOf(a.getColor(R.color.set_green)); setPadding(dp(8), dp(8), dp(8), dp(8))
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(a.getColor(R.color.set_soft)) }
        contentDescription = L.t("استمع", "Listen") + ": " + label; isClickable = true; isFocusable = true
        setOnClickListener { click() }
    }

    /** Hear the sound of one alert (null = the general one); a second tap stops it. */
    private fun playTone(s: Sec, p: Prayer?) {
        val was = (playing?.isPlaying == true || Adhan.previewOn) && curSec == s; stopPreview()
        if (!was) { curPrayer = p ?: Prayer.DHUHR; curSec = s; val q = p ?: Prayer.DHUHR; preview(Prefs.alTone(a, s, q), Own.id(a, s, q)) }
    }

    private fun drawTabs(p: Prayer, l: List<PrayerTime>?) {
        tabs.removeAllViews()
        Prayer.values().forEachIndexed { i, q ->
            val sel = q == p; val c = if (sel) Color.parseColor("#FFE7A0") else Color.WHITE
            val t = l?.firstOrNull { it.prayer == q }
            tabs.addView(LinearLayout(a).apply {
                orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; isClickable = true; isFocusable = true; isSelected = sel
                addView(ImageView(a).apply {
                    setImageResource(ring[i]); setPadding(dp(9), dp(9), dp(9), dp(9))
                    imageTintList = ColorStateList.valueOf(Color.parseColor(if (sel) "#0A3B2D" else "#DCEBE3"))
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL
                        if (sel) { colors = intArrayOf(Color.parseColor("#FFE9A8"), Color.parseColor("#E5B94A")) }
                        else { setColor(Color.parseColor("#0D4A39")); setStroke(dp(1), 0x55FFFFFF) } }
                    if (sel) { scaleX = 1.1f; scaleY = 1.1f }
                }, LP(dp(42), dp(42)).also { it.topMargin = dp(lift[i] + 3); it.bottomMargin = dp(27 - lift[i]) })
                addView(ui.text(t?.pname ?: q.ar, 14.5f, c, true).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; maxLines = 1 })
                addView(ui.text(t?.let { PrayerCalc.fmtTime(it.adhan) } ?: "", 12f, if (sel) c else Color.parseColor("#CFE3D9"), false)
                    .apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; maxLines = 1 })
                setOnClickListener { cur = q; undo = null; build()
                    day.alpha = 0f; day.translationY = dp(8).toFloat(); day.animate().alpha(1f).translationY(0f).setDuration(240).start() }
            }, LP(0, -2, 1f))
        }
    }

    private fun drawDay(p: Prayer, l: List<PrayerTime>?) {
        day.removeAllViews(); times.clear()
        val name = l?.firstOrNull { it.prayer == p }?.pname ?: p.ar
        day.addView(ui.text(L.t("تنبيهات $name", "$name alerts"), 18f, a.getColor(R.color.text_primary), true).apply { setPadding(dp(2), 0, dp(2), dp(6)) })
        val ks = kinds.filter { it.first != null }
        ks.forEachIndexed { i, (s, label, ic) -> day.addView(line(s, label, ic, p, i == 0, i == ks.size - 1), LP(-1, -2)) }
        silentRow(listOf(p))?.let { day.addView(it, LP(-1, -2)) }
    }

    private fun line(s: Sec?, label: String, ic: Int, p: Prayer, first: Boolean, last: Boolean): View {
        val on = isOn(s, p)
        val row = LinearLayout(a).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(64) }
        // Icon on the day line
        row.addView(FrameLayout(a).apply {
            val c = a.getColor(R.color.set_line)
            if (!first) addView(View(a).apply { setBackgroundColor(c) }, FrameLayout.LayoutParams(dp(2), dp(18), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            if (!last) addView(View(a).apply { setBackgroundColor(c) }, FrameLayout.LayoutParams(dp(2), dp(18), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
            addView(dot(ic, on, s == Sec.ADHAN), FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER))
        }, LP(dp(34), dp(66)).also { it.marginEnd = dp(8) })
        // Name + clock time, then minutes and sound
        row.addView(LinearLayout(a).apply {
            orientation = VERTICAL
            addView(LinearLayout(a).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(ui.title(label).apply { maxLines = 1 })
                addView(ui.text("", 13f, a.getColor(R.color.set_muted), false).apply { maxLines = 1; times[s] = this }, LP(-2, -2).also { it.marginStart = dp(7) }) })
            addView(LinearLayout(a).apply { orientation = HORIZONTAL
                if (s == null) addView(ui.link(L.t("يبدأ قبل ${Prefs.cdMin(a, p)} د", "Starts ${Prefs.cdMin(a, p)} min before"), on, label) { countDialog(listOf(p)) })
                else {
                    if (s != Sec.ADHAN) addView(ui.link(L.t("${minutes(s, p)} د", "${minutes(s, p)} min"), on, label) { minDialog(s, p) })
                    addView(ui.link(nameOf(s, p), on, label) { toneDialog(s, p) }, LP(-2, -2))
                } })
        }, LP(0, -2, 1f))
        if (s != null) row.addView(playBtn(label) { playTone(s, p) }, LP(dp(36), dp(36)).also { it.marginStart = dp(2) })
        row.addView(ui.switch(on, label) { v -> if (s == null) Prefs.setCdOn(a, p, v) else Prefs.setAlOn(a, s, p, v); changed() },
            LP(-2, -2).also { it.marginStart = dp(6) })
        return row
    }

    /** 5th alert: phone goes silent at iqama, sound back after the chosen minutes. For all prayers, or one. */
    private fun silentRow(qs: List<Prayer>): View? {
        val label = L.t("صامت عند الإقامة", "Silent at iqama")
        val n = qs.count { Silent.on(a, it) }; val on = n > 0; val m = qs.map { Silent.backMin(a, it) }.distinct()
        val box = LinearLayout(a).apply { orientation = VERTICAL }
        val r = LinearLayout(a).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(64) }
        r.addView(dot(R.drawable.s7_phone, on, false), LP(dp(34), dp(34)).also { it.marginEnd = dp(8) })
        r.addView(LinearLayout(a).apply { orientation = VERTICAL
            addView(LinearLayout(a).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(ui.title(label).apply { maxLines = 1 })
                if (qs.size > 1 && n in 1 until qs.size) addView(ui.text(L.t("$n من ${qs.size}", "$n of ${qs.size}"), 13f, a.getColor(R.color.set_muted), false), LP(-2, -2).also { it.marginStart = dp(7) }) })
            addView(ui.link(if (m.size == 1) L.t("يرجع الصوت بعد ${m[0]} د", "Sound back after ${m[0]} min") else L.t("مختلف", "Mixed"), on, label) { silentDialog(qs) }, LP(-2, -2))
        }, LP(0, -2, 1f))
        r.addView(ui.switch(n == qs.size, label) { v -> qs.forEach { Silent.setOn(a, it, v) }; Silent.schedule(a); if (v) askDnd(); post { build() } }, LP(-2, -2).also { it.marginStart = dp(6) })
        box.addView(r, LP(-1, -2))
        if (on && !Silent.hasDnd(a)) box.addView(ui.link(dndText(), true, label) { openDnd() }.apply { maxLines = 3 }, LP(-2, -2).also { it.marginStart = dp(42); it.bottomMargin = dp(6) })
        // For testing only, not shown to users: long press on the row tells what happened the last time
        r.setOnLongClickListener { android.widget.Toast.makeText(a, Silent.lastText(a) ?: L.t("لا توجد نتيجة بعد", "No result yet"), android.widget.Toast.LENGTH_LONG).show(); true }
        // Without it Android may delay the silent time by many minutes
        if (on && !Alerts.canExact(a)) box.addView(ui.link(L.t("اسمح بالتنبيه في الوقت الدقيق", "Allow exact-time alerts"), true, label) { openExact() }.apply { maxLines = 3 }, LP(-2, -2).also { it.marginStart = dp(42); it.bottomMargin = dp(6) })
        return box
    }

    private fun dndText() = L.t("للصامت الكامل: اسمح بـ«عدم الإزعاج» (الآن: اهتزاز فقط)", "⚠️ For full silent: allow \"Do not disturb\" (now: vibrate only)")

    private fun openDnd() { try { a.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) } catch (_: Exception) {} }

    /** Switch turned on, but Android does not let the app make the phone fully silent yet: ask now. */
    private fun askDnd() {
        if (a.isFinishing) return
        if (Silent.hasDnd(a)) { askExact(); return }
        AlertDialog.Builder(a).setTitle(L.t("صامت عند الإقامة", "Silent at iqama")).setMessage(dndText())
            .setPositiveButton(L.t("افتح الإعدادات", "Open Settings")) { _, _ -> openDnd() }
            .setNegativeButton(L.t("لاحقاً", "Later")) { _, _ -> askExact() }.show()
    }

    private fun openExact() { try { a.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:${a.packageName}"))) } catch (_: Exception) {} }

    /** Without «Alarms & reminders» Android may start the silent time minutes late. */
    private fun askExact() {
        if (Alerts.canExact(a)) return
        AlertDialog.Builder(a).setTitle(L.t("التنبيه في وقته", "Alerts on time")).setMessage(L.t(
                "حتى يصل تنبيه الأذان في وقته بالضبط بدون تأخير، اسمح للتطبيق بـ «المنبّهات والتذكيرات».\n\nفي الصفحة التالية: فعّل الزر، ثم ارجع للتطبيق.",
                "So the adhan alert comes exactly on time, with no delay, allow the app to use \"Alarms & reminders\".\n\nOn the next page: turn the switch on, then come back to the app."))
            .setPositiveButton(L.t("اسمح", "Allow")) { _, _ -> openExact() }
            .setNegativeButton(L.t("لاحقاً", "Later"), null).show()
    }

    private fun silentDialog(qs: List<Prayer>) {
        val cur = Silent.backMin(a, qs[0]); val vals = (listOf(5, 10, 15, 20, 25, 30, 45, 60) + cur).distinct().sorted(); var sel = vals.indexOf(cur)
        AlertDialog.Builder(a).setTitle(L.t("رجوع الصوت بعد الإقامة", "Sound back after iqama"))
            .setSingleChoiceItems(vals.map { L.t("$it دقيقة", "$it min") }.toTypedArray(), sel) { _, i -> sel = i }
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ -> qs.forEach { Silent.setBackMin(a, it, vals[sel]) }; Silent.schedule(a); build() }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
    }

    private fun changed() { Alerts.scheduleNext(a); Alerts.refreshCountdown(a); Silent.schedule(a); post { build() } }

    /** Live part: clock times, how far the day has gone, and the next alert. */
    private fun live() {
        val on = Prefs.alertsOn(a); val now = System.currentTimeMillis()
        val l = list()
        if (l != null && cur == null) { build(); return }
        val ks = kinds
        l?.firstOrNull { it.prayer == cur }?.let { t -> ks.forEach { (s, _, _) -> times[s]?.text = at(s, t)?.let { PrayerCalc.fmtTime(it) } ?: "" } }
        var g = 0f
        l?.forEachIndexed { i, t -> if (now >= t.adhan) g = if (i < l.size - 1) i * .25f + .25f * ((now - t.adhan).toFloat() / (l[i + 1].adhan - t.adhan)).coerceAtMost(1f) else 1f }
        sky.part = g; sky.invalidate()
        val loc = Prefs.location(a)
        nextTv.text = when {
            !on -> L.t("متوقفة. شغّلها لتختار تنبيهات كل صلاة", "Off. Turn on to choose alerts for each prayer")
            loc == null -> L.t("حدد موقعك أولًا", "Choose your location first")
            else -> {
                val best = PrayerCalc.upcoming(a, loc.first, loc.second, now).flatMap { t -> ks.filter { isOn(it.first, t.prayer) }
                    .mapNotNull { k -> at(k.first, t)?.takeIf { it > now }?.let { w -> Triple(w, k.second, t.pname) } } }.minByOrNull { it.first }
                if (best == null) L.t("كل التنبيهات مغلقة", "All alerts are off")
                else L.t("التالي: ", "Next: ") + best.second + " · " + best.third + " ⁨" + PrayerCalc.fmtTime(best.first).replace(' ', ' ') + "⁩"
            }
        }
    }

    /** Same choices for the 5 prayers (iqama minutes stay as they are); one tap brings the old ones back. */
    private fun copyAll(p: Prayer) {
        val u = undo
        if (u != null) { u.forEach { it() }; undo = null; toast(L.t("رجعت إعداداتك السابقة", "Your earlier settings are back")); changed(); return }
        val back = mutableListOf<() -> Unit>()
        for (q in Prayer.values()) if (q != p) {
            val co = Prefs.cdOn(a, q); val cm = Prefs.cdMin(a, q)
            back += { Prefs.setCdOn(a, q, co); Prefs.setCdMin(a, q, cm) }
            Prefs.setCdOn(a, q, Prefs.cdOn(a, p)); Prefs.setCdMin(a, q, Prefs.cdMin(a, p))
            for (s in Sec.values()) {
                val o = Prefs.alOn(a, s, q); val tn = Prefs.alTone(a, s, q); val ow = Own.id(a, s, q)
                back += { Prefs.setAlOn(a, s, q, o); Prefs.setAlTone(a, s, q, tn); Own.set(a, s, q, ow) }
                Prefs.setAlOn(a, s, q, Prefs.alOn(a, s, p)); Prefs.setAlTone(a, s, q, Prefs.alTone(a, s, p)); Own.share(a, s, q, Own.id(a, s, p))
                if (s == Sec.PRE || s == Sec.AFTER || s == Sec.OUT) {
                    val m = Prefs.alMin(a, s, q); val v = Prefs.alMin(a, s, p)
                    // The reminder after adhan must stay before the iqama of that prayer
                    if (s != Sec.AFTER || v < minutes(Sec.IQAMA, q)) { back += { Prefs.setAlMin(a, s, q, m) }; Prefs.setAlMin(a, s, q, v) }
                }
            }
        }
        undo = back; toast(L.t("صارت التنبيهات نفسها لكل الصلوات", "All prayers now use these alerts")); changed()
    }

    private fun toast(t: String) = Toast.makeText(a, t, Toast.LENGTH_SHORT).show()

    private fun minutes(s: Sec, p: Prayer): Int =
        if (s == Sec.IQAMA) Prefs.location(a)?.let { PrayerCalc.iqamaMinutes(a, it.first, it.second, p) } ?: 20 else Prefs.alMin(a, s, p)

    private fun countDialog(qs: List<Prayer>) {
        val np = NumberPicker(a).apply { minValue = 5; maxValue = 180; value = Prefs.cdMin(a, qs[0]).coerceIn(5, 180); wrapSelectorWheel = false }
        val who = if (qs.size == 1) qs[0].ar + ": " else ""
        AlertDialog.Builder(a).setTitle(L.t("${who}يبدأ العد قبل الأذان بكم دقيقة؟", "${who}Start the countdown how many minutes before adhan?")).setView(np)
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ -> qs.forEach { Prefs.setCdMin(a, it, np.value) }; changed() }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
    }

    /** Minutes wheel 0–60, with checks so the order stays right (adhan → reminder → iqama). */
    private fun minDialog(s: Sec, p: Prayer) {
        val loc = Prefs.location(a) ?: run { toast(L.t("حدد موقعك أولًا", "Choose your location first")); return }
        val np = NumberPicker(a).apply {
            minValue = if (s == Sec.IQAMA) 0 else 1; maxValue = 60
            value = minutes(s, p).coerceIn(minValue, maxValue); wrapSelectorWheel = false
        }
        val title = when (s) {
            Sec.PRE -> L.t("${p.ar}: دقائق قبل الأذان", "${p.ar}: minutes before adhan")
            Sec.AFTER -> L.t("${p.ar}: دقائق بعد الأذان", "${p.ar}: minutes after adhan")
            Sec.OUT -> L.t("${p.ar}: دقائق بعد الإقامة", "${p.ar}: minutes after iqama")
            else -> L.t("${p.ar}: الإقامة بعد الأذان (دقيقة)", "${p.ar}: iqama after adhan (min)")
        }
        AlertDialog.Builder(a).setTitle(title).setView(np)
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ ->
                val v = np.value
                val iq = PrayerCalc.iqamaMinutes(a, loc.first, loc.second, p)
                val after = Prefs.alMin(a, Sec.AFTER, p)
                val afterOn = Prefs.alOn(a, Sec.AFTER, p)
                val bad = when (s) {
                    Sec.AFTER -> v >= iq
                    Sec.IQAMA -> afterOn && v <= after
                    else -> false
                }
                if (bad) {
                    Toast.makeText(a, if (s == Sec.AFTER)
                        L.t("التذكير لازم يكون قبل الإقامة ($iq د)", "The reminder must be before iqama ($iq min)")
                    else L.t("الإقامة لازم تكون بعد التذكير ($after د)", "Iqama must be after the reminder ($after min)"),
                        Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                if (s == Sec.IQAMA) Prefs.setIqama(a, p, v) else Prefs.setAlMin(a, s, p, v)
                Alerts.scheduleNext(a); changed()
            }
            .setNeutralButton(L.t("لكل الصلوات", "All prayers")) { _, _ ->
                val v = np.value
                for (q in Prayer.values()) {
                    val iq = PrayerCalc.iqamaMinutes(a, loc.first, loc.second, q)
                    when (s) {
                        Sec.AFTER -> if (v < iq) Prefs.setAlMin(a, s, q, v)
                        Sec.IQAMA -> if (!Prefs.alOn(a, Sec.AFTER, q) || v > Prefs.alMin(a, Sec.AFTER, q)) Prefs.setIqama(a, q, v)
                        else -> Prefs.setAlMin(a, s, q, v)
                    }
                }
                Alerts.scheduleNext(a); changed()
            }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
    }

    /** A full adhan of the user for all prayers: Fajr keeps the beeps until it gets its own sound. */
    private fun quietFajr(s: Sec, p: Prayer) = p == Prayer.FAJR && s == Sec.ADHAN && Prefs.alTone(a, s, p) == Alerts.Tone.CUSTOM &&
        Own.id(a, s, p) == null && Alerts.customUri(a) == null

    /** Short name of the sound of one alert. */
    private fun nameOf(s: Sec, p: Prayer): String {
        val t = Prefs.alTone(a, s, p)
        if (t == Alerts.Tone.CUSTOM) {
            Own.id(a, s, p)?.let { return Own.name(a, it) }
            if (Alerts.customUri(a) == null) return toneName(Alerts.Tone.BEEPS).substringBefore(" (")
        }
        return toneName(t).substringBefore(" (")
    }

    private fun toneName(t: Alerts.Tone?): String = when (t) {
        null -> toneName(Alerts.tone(a))   // nothing chosen: the main sound
        Alerts.Tone.CUSTOM -> Alerts.customName(a) ?: t.label
        else -> t.label
    }

    private var playing: android.media.Ringtone? = null
    private var curPrayer: Prayer? = null
    private var curSec: Sec? = null

    /** Play the sound once so the user can hear it before saving. */
    private fun preview(t0: Alerts.Tone?, own: String? = null) {
        try { playing?.stop() } catch (_: Exception) {}
        playing = null
        Adhan.preview(a, null)
        val t = t0 ?: Alerts.tone(a)
        when {
            t == Alerts.Tone.CUSTOM && own != null -> Adhan.preview(a, Own.file(a, own))
            t == Alerts.Tone.ADHAN -> Adhan.preview(a, curPrayer?.let { Adhan.soundFor(a, it) })
            t == Alerts.Tone.CUSTOM -> play(Alerts.customUri(a))
            t == Alerts.Tone.BEEPS -> play(Alerts.soundUri(a, when (curSec) {
                Sec.ADHAN -> R.raw.tone_beep2; Sec.AFTER -> R.raw.tone_beep3; Sec.IQAMA -> R.raw.tone_beep4; else -> R.raw.tone_beep1 }))
            t.raw != null -> play(Alerts.soundUri(a, t.raw))
            t == Alerts.Tone.VIBRATE -> try {
                @Suppress("DEPRECATION")
                (a.getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator)
                    .vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1))
            } catch (_: Exception) {}
        }
    }

    private fun play(uri: android.net.Uri?) {
        if (uri == null) return
        oneSound(a)
        try { playing = android.media.RingtoneManager.getRingtone(a, uri); playing?.play() } catch (_: Exception) {}
    }

    private fun stopPreview() {
        try { playing?.stop() } catch (_: Exception) {}
        playing = null
        Adhan.preview(a, null)
    }

    /** Full adhan recordings from our site: tap one, it is saved on the phone and played; [use] sets it. */
    private fun adhanDialog(use: () -> Unit) {
        fun gone() = a.isFinishing || a.isDestroyed
        fun say(ar: String, en: String) = Toast.makeText(a, L.t(ar, en), Toast.LENGTH_LONG).show()
        say("جاري تحميل قائمة الأذان…", "Loading the adhan list…")
        Thread {
            val l = Adhan.loadVoices()
            a.runOnUiThread {
                if (gone()) return@runOnUiThread
                if (l.isEmpty()) { say("تعذر تحميل القائمة. تأكد من الإنترنت", "Could not load the list. Check the internet"); return@runOnUiThread }
                val cur = Adhan.voiceId(a)
                AlertDialog.Builder(a).setTitle(L.t("🕌 الأذان كاملًا", "🕌 Full adhan"))
                    .setItems(l.map { (if (it.id == cur) "✅ " else "") + it.label }.toTypedArray()) { _, i ->
                        say("جاري حفظ الأذان في جوالك…", "Saving the adhan on your phone…")
                        Thread {
                            val ok = Adhan.download(a, l[i])
                            a.runOnUiThread {
                                if (gone()) return@runOnUiThread
                                if (!ok) { say("تعذر حفظ الأذان. تأكد من الإنترنت", "Could not save the adhan. Check the internet"); return@runOnUiThread }
                                use(); Adhan.preview(a, Adhan.file(a, l[i].id))
                                AlertDialog.Builder(a).setTitle("✅ " + l[i].label)
                                    .setMessage(L.t("يُرفع الأذان كاملًا عند دخول الوقت. لإيقافه اضغط «إيقاف الأذان».\nصلاة الفجر تبقى على التنبيه العادي.\nإذا كان الجوال صامتًا فلن يُسمع الأذان.",
                                        "The full adhan plays at prayer time. Tap “Stop adhan” to stop it.\nFajr keeps the normal alert.\nIf the phone is on silent, the adhan will not play."))
                                    .setPositiveButton(L.t("حسنًا", "OK"), null)
                                    .setOnDismissListener { Adhan.preview(a, null) }.show()
                            }
                        }.start()
                    }.setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
            }
        }.start()
    }

    /** Tap a sound to hear it, then Save. The last row adds a sound from the phone. */
    private fun toneDialog(s: Sec, p: Prayer?) {   // no prayer = the general one, for all
        val opts = mutableListOf<Pair<Alerts.Tone?, String?>>(null to null)   // sound, own sound id
        opts += Alerts.Tone.values().filter {
            (it != Alerts.Tone.ADHAN || s == Sec.ADHAN) && (it != Alerts.Tone.CUSTOM || Alerts.customUri(a) != null)
        }.map { it to null }
        opts += Own.all(a).map { Alerts.Tone.CUSTOM to it }
        val q = p ?: Prayer.DHUHR
        curPrayer = q; curSec = s
        val names = opts.map { (t, o) -> if (o != null) Own.name(a, o) else toneName(t) } + ("+ " + L.t("أضف صوتًا من جوالك", "Add a sound from your phone"))
        var sel = opts.indexOf(Prefs.alTone(a, s, q) to Own.id(a, s, q).takeIf { Prefs.alTone(a, s, q) == Alerts.Tone.CUSTOM }).coerceAtLeast(0)
        val who = p?.ar ?: L.t("لكل الصلوات", "All prayers")
        AlertDialog.Builder(a).setTitle(L.t("$who: اضغط للاستماع ثم حفظ", "$who: tap to listen, then Save"))
            .setSingleChoiceItems(names.toTypedArray(), sel) { d, i ->
                if (i == opts.size) {
                    d.dismiss()
                    if (!Own.pick(a, s, p)) toast(L.t("الجوال لا يدعم هذا", "Not supported on this phone"))
                    return@setSingleChoiceItems
                }
                sel = i; preview(opts[i].first, opts[i].second)
                // Full adhan: choose the recording first (saved on the phone, then it plays without internet)
                if (opts[i].first == Alerts.Tone.ADHAN) { d.dismiss(); adhanDialog { use(s, p, Alerts.Tone.ADHAN, null) } }
            }
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ -> use(s, p, opts[sel].first, opts[sel].second) }
            .apply { if (p != null) setNeutralButton(L.t("لكل الصلوات", "All prayers")) { _, _ -> use(s, null, opts[sel].first, opts[sel].second) } }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null)
            .setOnDismissListener { stopPreview() }
            .show()
    }

    /** Save the sound for one prayer, or for all (no prayer). */
    private fun use(s: Sec, p: Prayer?, t: Alerts.Tone?, own: String?) {
        if (p != null) { Prefs.setAlTone(a, s, p, t); Own.set(a, s, p, own) }
        else {
            Prayer.values().forEach { Prefs.setAlTone(a, s, it, t); Own.share(a, s, it, own) }
            if (own != null && Own.skipsFajr(a, s, own)) Toast.makeText(a, L.t("الفجر يبقى على التنبيه العادي. لتغييره اختر له صوتًا وحده.",
                "Fajr keeps the normal alert. To change it, choose a sound for Fajr alone."), Toast.LENGTH_LONG).show()
        }
        undo = null; changed()
    }

    /** The user picked a file: save it, set it and play it once. */
    fun picked(src: android.net.Uri) {
        val (s, p) = Own.waiting(a) ?: return
        toast(L.t("جاري حفظ النغمة…", "Saving the sound…"))
        Thread {
            val id = Own.save(a, src)
            a.runOnUiThread {
                if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                if (id == null) { Toast.makeText(a, L.t("ما قدرنا نستخدم هذا الملف", "Could not use this file"), Toast.LENGTH_LONG).show(); return@runOnUiThread }
                use(s, p, Alerts.Tone.CUSTOM, id)
                curPrayer = p ?: Prayer.DHUHR; curSec = s; preview(Alerts.Tone.CUSTOM, id)
            }
        }.start()
    }
}

/** The sun's path over the 5 prayers; the gold part shows how far the day has gone. */
private class Sky(c: Context) : View(c) {
    var part = 0f
    private val d = c.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * d; strokeCap = Paint.Cap.ROUND }
    private val path = Path()
    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        path.reset(); path.moveTo(w * .9f, 46 * d); path.quadTo(w * .5f, 2 * d, w * .1f, 46 * d)
        p.color = 0x38FFFFFF; cv.drawPath(path, p)
        cv.save(); cv.clipRect(w * .9f - w * .8f * part, 0f, w, height.toFloat())
        p.color = Color.parseColor("#F2CB63"); if (part > 0f) cv.drawPath(path, p); cv.restore()
    }
}
