package com.aqrabmasjid.app

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams as LP
import android.widget.ScrollView
import android.widget.TextView
import com.aqrabmasjid.app.Prefs.Sec

/**
 * «مساعد التنبيهات» (1 Jan 2027): one short question at a time instead of the long alerts page (same as the website).
 * Full screen. Progress = a string of prayer beads (misbaha): each answer slides one numbered bead to the done side.
 * First open: after the welcome card. Later: from the alerts page and from Settings. Nothing is saved until the last question.
 * [main] turns the main alerts switch on or off; [saved] draws the alerts page again; [end] runs when it closes (true = open all alert settings).
 */
class AlertWizard(private val a: Activity, private val first: Boolean, private val main: (Boolean) -> Unit,
                  private val saved: () -> Unit, private val end: (full: Boolean) -> Unit) {
    private val all = Prayer.values().toList()
    private val four = listOf(Sec.PRE, Sec.ADHAN, Sec.AFTER, Sec.IQAMA)
    private val icons = listOf(R.drawable.s7_before, R.drawable.s7_adhan, R.drawable.s7_after, R.drawable.s7_iqama)
    private val sun = listOf(R.drawable.s7_fajr, R.drawable.s7_duha, R.drawable.s7_asr, R.drawable.s7_maghrib, R.drawable.s7_isha)
    /** ON yes/no, KINDS which alerts, then only what was chosen: BEFORE and AFTER minutes; then SOUND, ALL prayers or SOME of them, END ready. */
    private enum class St { ON, KINDS, BEFORE, AFTER, SOUND, ALL, SOME, END }
    private var step = St.ON
    private fun path() = listOfNotNull(St.ON, St.KINDS, St.BEFORE.takeIf { Sec.PRE in kinds }, St.AFTER.takeIf { Sec.AFTER in kinds }, St.SOUND, St.ALL)
    private var on = true
    private var every = true
    // Start from what the user has now
    private var min = Prefs.alMin(a, Sec.PRE, all.firstOrNull { Prefs.alOn(a, Sec.PRE, it) } ?: all[0])
    private var aft = Prefs.alMin(a, Sec.AFTER, all.firstOrNull { Prefs.alOn(a, Sec.AFTER, it) } ?: all[0])
    private val tones = listOf(Alerts.Tone.RING, Alerts.Tone.BEEPS, Alerts.Tone.TAKBEER, Alerts.Tone.SOFT, Alerts.Tone.SILENT)
    /** Different sounds now: none is marked, and they stay unless one is picked here. */
    private var snd: Alerts.Tone? = four.flatMap { s -> all.map { Prefs.alTone(a, s, it) ?: Alerts.tone(a) } }.distinct().singleOrNull()?.takeIf { it in tones }
    private var playing: android.media.Ringtone? = null
    private var playingTone: Alerts.Tone? = null
    private val kinds = four.filter { s -> all.any { Prefs.alOn(a, s, it) } }.ifEmpty { four }.toMutableSet()
    private val cfg = HashMap<Prayer, MutableSet<Sec>>().apply {
        val m = all.associateWith { p -> four.filter { Prefs.alOn(a, it, p) }.toMutableSet() }.filterValues { it.isNotEmpty() }
        if (m.size < all.size) putAll(m) }
    private var open: Prayer? = null
    /** The quiet dua after the prayer is not asked about: it stays as it is, for the chosen prayers. */
    private val out = all.any { Prefs.alOn(a, Sec.OUT, it) }

    private val dark = Color.parseColor("#0B3D2E"); private val cream = Color.parseColor("#FFF6DD"); private val gold = Color.parseColor("#F0CB66")
    private val glass = 0x1CFFFFFF; private val edge = 0x38FFFFFF
    private fun dp(v: Int) = (v * a.resources.displayMetrics.density).toInt()
    private val sky = Beads(a)
    private val count = text("", 15.5f, Color.parseColor("#FBE08E"))
    private val head = LinearLayout(a)
    private val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(14)) }
    private val scroll = ScrollView(a).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(body, FrameLayout.LayoutParams(-1, -2)) }
    private val feet = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val dlg = Dialog(a, android.R.style.Theme_Black_NoTitleBar)
    private var openFull = false

    private fun shape(fill: Int, r: Int, line: Int = Color.TRANSPARENT) = GradientDrawable().apply { setColor(fill); cornerRadius = dp(r).toFloat(); if (line != Color.TRANSPARENT) setStroke(dp(1), line) }
    private fun text(t: String, size: Float, c: Int = Color.WHITE, bold: Boolean = true) = TextView(a).apply {
        text = t; textSize = size; setTextColor(c); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); setLineSpacing(0f, 1.12f) }

    fun show() {
        Ga.ev(a, "main", "alert_wizard", if (first) "first" else "open")
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL
            layoutDirection = if (L.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            addView(head, LP(-1, dp(48)))
            addView(View(a), LP(-1, dp(104))); addView(count.apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER }, LP(-1, -2)); addView(scroll, LP(-1, 0, 1f)); addView(feet, LP(-1, -2)) }
        val root = FrameLayout(a).apply { addView(sky, FrameLayout.LayoutParams(-1, -1))
            addView(col, FrameLayout.LayoutParams(minOf(a.resources.displayMetrics.widthPixels, dp(480)), -1, Gravity.CENTER_HORIZONTAL)) }
        col.setPadding(dp(20), dp(34), dp(20), dp(28)); sky.topY = dp(34) + dp(48)
        root.setOnApplyWindowInsetsListener { _, ins ->
            @Suppress("DEPRECATION") val t = ins.systemWindowInsetTop; @Suppress("DEPRECATION") val b = ins.systemWindowInsetBottom
            col.setPadding(dp(20), t + dp(10), dp(20), b + dp(16)); sky.topY = t + dp(58); sky.invalidate(); ins }
        dlg.setContentView(root)
        dlg.window?.apply {
            setLayout(-1, -1); setBackgroundDrawable(ColorDrawable(Color.parseColor("#071F2B")))
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            @Suppress("DEPRECATION") run { statusBarColor = Color.TRANSPARENT; navigationBarColor = Color.TRANSPARENT
                decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION }
        }
        // The phone's back button goes one question back
        dlg.setOnKeyListener { _, k, e -> if (k == android.view.KeyEvent.KEYCODE_BACK && back() != null) { if (e.action == android.view.KeyEvent.ACTION_UP) back()?.let { go(it) }; true } else false }
        dlg.setOnDismissListener { hush(); if (!a.isFinishing && !a.isDestroyed) end(openFull) }
        draw(true); dlg.show(); root.requestApplyInsets()
    }

    private fun back(): St? = if (step == St.SOME) St.ALL else path().let { it.getOrNull(it.indexOf(step) - 1) }
    private fun go(n: St) { hush(); step = n; draw(true); sky.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
    private fun next() { val p = path(); p.getOrNull(p.indexOf(step) + 1)?.let { go(it) } }
    /** One choice: show it marked for a moment, then the next bead comes by itself. */
    private fun pick() { draw(); val s = step; sky.postDelayed({ if (dlg.isShowing && step == s) next() }, 260) }
    private fun hush() { try { playing?.stop() } catch (_: Exception) {}; playing = null; playingTone = null }
    /** Hear a sound; a second tap stops it. */
    private fun play(t: Alerts.Tone) { val was = playingTone == t && try { playing?.isPlaying == true } catch (_: Exception) { false }; hush(); if (was) return
        val raw = if (t == Alerts.Tone.BEEPS) R.raw.tone_beep2 else t.raw ?: return
        try { oneSound(a); playing = android.media.RingtoneManager.getRingtone(a, Alerts.soundUri(a, raw)); playing?.play(); playingTone = t } catch (_: Exception) {} }
    private fun sName(t: Alerts.Tone) = (T[L.lang] ?: T.getValue("en"))[KEYS.size + 5 + tones.indexOf(t)]
    private fun minT(m: Int) = if (L.lang == "ar" && m <= 10) "دقائق" else w("min")
    private fun kind(s: Sec) = (T[L.lang] ?: T.getValue("en"))[KEYS.size + s.ordinal]

    private fun round(res: Int, t: String, click: () -> Unit) = ImageView(a).apply {
        setImageResource(res); imageTintList = ColorStateList.valueOf(Color.WHITE); setPadding(dp(13), dp(13), dp(13), dp(13))
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x1FFFFFFF) }
        contentDescription = t; isClickable = true; isFocusable = true; setOnClickListener { click() }
        layoutParams = LP(dp(48), dp(48)) }

    private fun icon(res: Int, sel: Boolean) = ImageView(a).apply {
        setImageResource(res); setPadding(dp(9), dp(9), dp(9), dp(9)); imageTintList = ColorStateList.valueOf(if (sel) dark else Color.WHITE)
        background = shape(if (sel) gold else 0x24FFFFFF, 14); layoutParams = LP(dp(42), dp(42)).also { it.marginEnd = dp(14) } }

    /** One wide choice: icon, name, small line, and a check when [sel] is not null. */
    private fun opt(t: String, sel: Boolean?, ic: Int, sub: String = "", plain: Boolean = false, click: (() -> Unit)? = null) = LinearLayout(a).apply {
        val yes = sel == true; val c = if (yes) dark else Color.WHITE
        gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(64); setPadding(dp(14), dp(9), dp(14), dp(9))
        background = if (yes) shape(cream, 22) else if (plain) null else shape(glass, 22, edge)
        addView(icon(ic, yes))
        addView(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; addView(text(t, 18f, c))
            if (sub.isNotEmpty()) addView(text(sub, 13.5f, if (yes) Color.parseColor("#35584B") else Color.parseColor("#E3EAE6"), false)) }, LP(0, -2, 1f))
        if (sel != null) { addView(text(if (yes) "✓" else "", 15f).apply { gravity = Gravity.CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; if (yes) setColor(Color.parseColor("#0F6B4F")) else setStroke(dp(2), 0x8CFFFFFF.toInt()) } },
            LP(dp(28), dp(28)).also { it.marginStart = dp(10) }); isSelected = yes }
        if (click != null) { contentDescription = (if (yes) "✓ " else "") + t + (if (sub.isEmpty()) "" else ", $sub"); isClickable = true; isFocusable = true; setOnClickListener { click() } } }

    private fun add(v: View, bottom: Int = 12) = body.addView(v, LP(-1, -2).also { it.bottomMargin = dp(bottom) })
    private fun big(t: String, off: Boolean = false, click: () -> Unit) = feet.addView(text(t, 20f, dark).apply {
        gravity = Gravity.CENTER; isClickable = true; isFocusable = true; isEnabled = !off; alpha = if (off) .45f else 1f
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#FBE08E"), Color.parseColor("#EDC052"))).apply { cornerRadius = dp(31).toFloat() }
        setOnClickListener { click() } }, LP(-1, dp(62)))
    private fun second(t: String, click: () -> Unit) = feet.addView(text(t, 18f).apply {
        gravity = Gravity.CENTER; isClickable = true; isFocusable = true; background = shape(glass, 28, 0x73FFFFFF); setOnClickListener { click() } },
        LP(-1, dp(56)).also { it.topMargin = dp(10) })

    private fun draw(fresh: Boolean = false) {
        val y = if (fresh) 0 else scroll.scrollY
        head.removeAllViews(); body.removeAllViews(); feet.removeAllViews()
        back()?.let { bk -> head.addView(round(R.drawable.wz_back, w("back")) { go(bk) }.apply { if (!L.rtl) scaleX = -1f }) }
        head.addView(View(a), LP(0, 1, 1f)); head.addView(round(R.drawable.wz_close, L.t("إغلاق", "Close")) { dlg.dismiss() })
        val q = when (step) { St.ON -> w("q1"); St.KINDS -> w("qk"); St.BEFORE -> w("qm"); St.AFTER -> w("qf"); St.SOUND -> w("qt"); St.ALL -> w("qa"); St.SOME -> w("qs"); St.END -> if (on) w("fin") else w("off") }
        add(text(q, 28f).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true }, if (step >= St.SOME) 8 else 20)
        fun small(t: String) = add(text(t, 16f, Color.parseColor("#F4EAD0"), false).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER }, 18)
        when (step) {
            St.ON -> { big(w("yes")) { on = true; next() }; second(w("no")) { on = false; save() } }
            St.KINDS -> {
                four.forEachIndexed { i, s -> add(opt(kind(s), s in kinds, icons[i]) {
                    if (!kinds.remove(s)) kinds.add(s); cfg.keys.toList().forEach { cfg[it] = kinds.toMutableSet() }; draw() }) }
                big(w("next"), kinds.isEmpty()) { next() }
            }
            St.BEFORE -> minutes(listOf(5, 10, 15, 20, 30, 40, 50, 60), min) { min = it }
            St.AFTER -> minutes(listOf(3, 5, 7, 10), aft) { aft = it }
            St.SOUND -> {
                for (t in tones) { val sel = t == snd; val c = if (sel) dark else Color.WHITE
                    add(LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; background = if (sel) shape(cream, 22) else shape(glass, 22, edge); setPaddingRelative(0, 0, dp(10), 0)
                        addView(text(sName(t), 18f, c).apply { gravity = Gravity.CENTER_VERTICAL or Gravity.START; minHeight = dp(62); setPadding(dp(16), 0, dp(16), 0); isSelected = sel
                            isClickable = true; isFocusable = true; setOnClickListener { snd = t; pick() } }, LP(0, -2, 1f))
                        if (t != Alerts.Tone.SILENT) addView(ImageView(a).apply { setImageResource(R.drawable.ic_play); imageTintList = ColorStateList.valueOf(c); setPadding(dp(13), dp(13), dp(13), dp(13))
                            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (sel) gold else 0x29FFFFFF) }
                            contentDescription = L.t("استمع", "Listen") + ": " + sName(t); isClickable = true; isFocusable = true; setOnClickListener { play(t) } }, LP(dp(46), dp(46))) }, 10) }
                big(w("next")) { next() }
            }
            St.ALL -> {
                add(opt(w("all"), null, R.drawable.s7_bell) { every = true; save() })
                add(opt(w("some"), null, R.drawable.s7_count, w("somes")) { every = false; go(St.SOME) })
            }
            St.SOME -> { small(w("hint"))
                for (p in all) { val c = cfg[p]; val mine = open == p
                    add(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = shape(glass, 22, edge)
                        addView(opt(p.ar, c != null, sun[p.ordinal], if (c != null && !mine) four.filter { it in c }.joinToString(" · ") { kind(it) } else "", true) {
                            if (c == null) { cfg[p] = kinds.toMutableSet(); open = p } else if (!mine) open = p else { cfg.remove(p); open = null }; draw() }, LP(-1, -2))
                        // Its own alerts: start from the general choice, change them here
                        if (c != null && mine) for (two in four.chunked(2)) addView(LinearLayout(a).apply {
                            two.forEachIndexed { i, s -> val sel = s in c
                                addView(text(kind(s), 15f, if (sel) dark else Color.WHITE).apply { gravity = Gravity.CENTER; minHeight = dp(46); setPadding(dp(6), dp(4), dp(6), dp(4)); isSelected = sel
                                    background = if (sel) shape(gold, 15) else shape(Color.TRANSPARENT, 15, 0x66FFFFFF); isClickable = true; isFocusable = true
                                    setOnClickListener { if (!c.remove(s)) c.add(s); if (c.isEmpty()) { cfg.remove(p); open = null }; draw() } }, LP(0, -2, 1f).also { if (i > 0) it.marginStart = dp(8) }) }
                        }, LP(-1, -2).also { it.setMargins(dp(10), dp(8), dp(10), if (two[0] == Sec.AFTER) dp(10) else 0) })
                    }, 10) }
                big(w("done"), cfg.isEmpty()) { save() }
            }
            St.END -> { small(w("note"))
                fun names(c: Set<Sec>) = four.filter { it in c }.joinToString(" · ") { when (it) { Sec.PRE -> "${kind(it)} ($min ${minT(min)})"; Sec.AFTER -> "${kind(it)} ($aft ${minT(aft)})"; else -> kind(it) } }
                if (on) { if (every) add(opt(w("all"), null, R.drawable.s7_bell, names(kinds))) else all.forEach { p -> cfg[p]?.let { add(opt(p.ar, null, sun[p.ordinal], names(it))) } }; snd?.let { add(opt(sName(it), null, R.drawable.s7_adhan)) } }
                big(w("done")) { dlg.dismiss() }
                if (!first && on) second(w("full")) { openFull = true; dlg.dismiss() }
            }
        }
        val n = path().size; val at = if (step == St.END) n else path().indexOf(if (step == St.SOME) St.ALL else step)
        count.text = if (step == St.END) "" else w("of").replace("{1}", "${at + 1}").replace("{2}", "$n"); sky.show(at, n, on)
        if (fresh && ValueAnimator.areAnimatorsEnabled()) { body.alpha = 0f; body.translationY = dp(20).toFloat(); body.animate().alpha(1f).translationY(0f).setDuration(420).setInterpolator(DecelerateInterpolator()).start() }
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun minutes(vals: List<Int>, cur: Int, set: (Int) -> Unit) {
        for (row in (if (cur in vals) vals else (vals + cur).sorted()).chunked(4)) add(LinearLayout(a).apply {
            row.forEachIndexed { i, m -> val sel = m == cur; val c = if (sel) dark else Color.WHITE
                addView(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isSelected = sel
                    background = if (sel) shape(cream, 22) else shape(glass, 22, edge)
                    addView(text("$m", 25f, c).apply { gravity = Gravity.CENTER }, LP(-1, -2)); addView(text(minT(m), 12.5f, c).apply { gravity = Gravity.CENTER; maxLines = 1 }, LP(-1, -2))
                    contentDescription = "$m ${minT(m)}"; isClickable = true; isFocusable = true; setOnClickListener { set(m); pick() }
                }, LP(0, dp(84), 1f).also { if (i > 0) it.marginStart = dp(10) }) }
            repeat(4 - row.size) { addView(View(a), LP(0, 1, 1f).also { it.marginStart = dp(10) }) } }, 10)
        big(w("next")) { next() }
    }

    private fun save() {
        if (on) {
            for (p in all) { val c: Set<Sec> = if (every) kinds else cfg[p] ?: emptySet()
                for (s in four) Prefs.setAlOn(a, s, p, s in c)
                Prefs.setAlOn(a, Sec.OUT, p, c.isNotEmpty() && out); if (Sec.PRE in c) Prefs.setAlMin(a, Sec.PRE, p, min)
                // The reminder after adhan must stay before the iqama: such a prayer keeps its own minutes
                if (Sec.AFTER in c && aft < (Prefs.location(a)?.let { PrayerCalc.iqamaMinutes(a, it.first, it.second, p) } ?: 20)) Prefs.setAlMin(a, Sec.AFTER, p, aft)
                snd?.let { t -> for (s in four) { Prefs.setAlTone(a, s, p, t); Own.set(a, s, p, null) } } }
            // Some prayers only: the alerts page opens prayer by prayer
            a.getSharedPreferences("aqrab", Context.MODE_PRIVATE).edit().putBoolean("alAll", every).apply()
        }
        main(on)
        Alerts.scheduleNext(a); Alerts.refreshCountdown(a); Silent.schedule(a)
        Ga.ev(a, "main", "alert_wizard_done", if (!on) "off" else if (every) "all" else "some")
        saved(); go(St.END)
    }

    /** Behind the questions: a calm color for each, and the string of numbered prayer beads. */
    private class Beads(c: Context) : View(c) {
        private val d = resources.displayMetrics.density
        var topY = 0
        private class B(var x: Float, var r: Float, var on: Float, var big: Float)
        private var now = listOf<B>(); private var from = listOf<B>(); private var to = listOf<B>()
        private var tone = 0f; private var tone0 = 0f; private var tone1 = 0f; private var anim: ValueAnimator? = null
        private var at = 0; private var n = 6; private var vis = true
        private val sets = listOf("#071F2B,#0D4742,#8A6233", "#07382F,#0E5B49,#157257", "#0A372E,#2A5335,#7A5C1E", "#0A2A2B,#47363A,#96492A", "#06222A,#0A3A35,#0F5646")
            .map { s -> s.split(",").map { Color.parseColor(it) } }
        private val bg = Paint(); private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * d; color = 0x99FBE08E.toInt() }
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x70F4CB62; maskFilter = BlurMaskFilter(18 * d, BlurMaskFilter.Blur.NORMAL) }
        private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = androidx.core.content.res.ResourcesCompat.getFont(c, R.font.tajawal_bold) }
        init { setLayerType(LAYER_TYPE_SOFTWARE, null); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        private fun wide() = minOf(width - 40 * d, 350 * d)
        /** Places from the start side: done beads together, the current one in the middle, the rest together at the end. */
        private fun places(): List<B> { val w = wide(); val end = at >= n; val sp = minOf(30 * d, (w / 2 - 62 * d) / (n - 2)); val r = minOf(14.5f * d, (sp + d) / 2)
            return List(n) { i -> val c = i == at
                val x = if (end) w / 2 + (i - (n - 1) / 2f) * minOf(44 * d, (w - 50 * d) / (n - 1)) else if (c) w / 2 else if (i < at) 18 * d + i * sp else w - 18 * d - (n - 1 - i) * sp
                B(x, if (c) 29 * d else if (end) 18 * d else r, if (i <= at) 1f else 0f, if (c) 1f else 0f) } }
        fun show(at: Int, n: Int, on: Boolean) { this.at = at; this.n = n; vis = on; if (width > 0) move() }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { now = places(); to = now; tone = target(); tone1 = tone; invalidate() }
        private fun target() = (at.toFloat() / (n - 1) * 4).coerceIn(0f, 4f)
        private fun move() { anim?.cancel(); to = places(); tone0 = tone; tone1 = target()
            from = List(n) { i -> now.getOrNull(i) ?: to[i] }
            if (!ValueAnimator.areAnimatorsEnabled()) { now = to; tone = tone1; invalidate(); return }
            anim = ValueAnimator.ofFloat(0f, 1f).apply { duration = 520; interpolator = android.view.animation.OvershootInterpolator(.9f)
                addUpdateListener { val t = it.animatedValue as Float; val k = t.coerceIn(0f, 1f); tone = tone0 + (tone1 - tone0) * k
                    now = List(from.size) { i -> val a = from[i]; val b = to[i]; B(a.x + (b.x - a.x) * t, a.r + (b.r - a.r) * k, a.on + (b.on - a.on) * k, a.big + (b.big - a.big) * k) }; invalidate() }
                start() } }
        override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }
        private fun mix(a: Int, b: Int, f: Float) = androidx.core.graphics.ColorUtils.blendARGB(a, b, f)
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val i = tone.toInt().coerceIn(0, 3); val f = (tone - i).coerceIn(0f, 1f)
            bg.shader = LinearGradient(0f, 0f, 0f, h, IntArray(3) { mix(sets[i][it], sets[i + 1][it], f) }, floatArrayOf(0f, .58f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, bg)
            if (!vis) return
            val pw = wide(); val x0 = (w - pw) / 2
            fun y(x: Float): Float { val t = x / pw; return topY + 20 * d + 4 * t * (1 - t) * 44 * d }
            c.drawPath(Path().apply { moveTo(x0, y(0f)); for (s in 1..40) lineTo(x0 + pw * s / 40, y(pw * s / 40)) }, line)
            for ((k, b) in now.withIndex().sortedBy { it.value.big }) {
                val x = x0 + if (L.rtl) pw - b.x else b.x; val yy = y(b.x)
                if (b.big > .05f) { glow.alpha = (b.big * 112).toInt(); c.drawCircle(x, yy, b.r, glow) }
                p.shader = android.graphics.RadialGradient(x - b.r * .3f, yy - b.r * .44f, b.r * 1.6f,
                    intArrayOf(mix(0xFF4E8D78.toInt(), 0xFFFFF3C4.toInt(), b.on), mix(0xFF1D5546.toInt(), 0xFFF0CB66.toInt(), b.on), mix(0xFF123D33.toInt(), 0xFFC4932F.toInt(), b.on)), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(x, yy, b.r, p)
                num.color = mix(0xFFF4EAD0.toInt(), 0xFF0B3D2E.toInt(), b.on); num.textSize = b.r * .95f
                c.drawText("${k + 1}", x, yy - (num.ascent() + num.descent()) / 2, num)
            }
        }
    }

    companion object {
        private val KEYS = "nm sub q1 yes no qk qm qa all some somes qs hint next back done fin off note full min qf qt of".split(" ")
        /** Texts in the order of [KEYS], then the 5 alert names in the order of [Sec], then the sounds in the order of [tones]. */
        private val T: Map<String, List<String>> = mapOf(
        "ar" to listOf("مساعد التنبيهات", "أسئلة سريعة ترتّب تنبيهاتك", "هل تحب نفعّل تنبيهات الصلاة؟", "نعم", "لا", "أي التنبيهات تشغّل؟", "كم دقيقة قبل الأذان؟", "نطبّقها على كل الصلوات؟", "كل الصلوات", "صلوات معيّنة", "أختارها وأعدّل كل صلاة لحالها", "أي صلاة؟", "اضغط الصلاة، ثم عدّل تنبيهاتها.", "التالي", "رجوع", "تمام", "تنبيهاتك جاهزة", "التنبيهات متوقفة", "تقدر تغيّرها متى شئت من «مساعد التنبيهات» في الإعدادات.", "افتح كل إعدادات التنبيهات", "دقيقة", "وكم دقيقة بعد الأذان؟", "أي صوت تحب؟", "{1} من {2}", "قبل الأذان", "عند الأذان", "بعد الأذان", "عند الإقامة", "بعد الصلاة", "رنّة هادئة", "صفارة تصاعدية", "تكبير الحرم", "نغمة هادئة", "صامت"),
        "en" to listOf("Alerts assistant", "Quick questions to set your alerts", "Turn on prayer alerts?", "Yes", "No", "Which alerts should we turn on?", "How many minutes before adhan?", "Use this for all prayers?", "All prayers", "Certain prayers", "Pick them and change each one", "Which prayers?", "Tap a prayer, then change its alerts.", "Next", "Back", "Done", "Your alerts are ready", "Alerts are off", "You can change this any time from “Alerts assistant” in Settings.", "Open all alert settings", "min", "How many minutes after adhan?", "Which sound do you like?", "{1} of {2}", "Before adhan", "At adhan", "After adhan", "At iqama", "After prayer", "Soft ring", "Rising beeps", "Haram takbeer", "Soft chime", "Silent"),
        "ur" to listOf("الرٹ مددگار", "الرٹ ترتیب دینے کے لیے چند آسان سوال", "نماز کے الرٹ آن کریں؟", "ہاں", "نہیں", "کون سے الرٹ آن کریں؟", "اذان سے کتنے منٹ پہلے؟", "کیا یہ تمام نمازوں پر لگائیں؟", "تمام نمازیں", "مخصوص نمازیں", "نمازیں چنیں اور ہر ایک کو الگ بدلیں", "کون سی نمازیں؟", "نماز دبائیں، پھر اس کے الرٹ بدلیں۔", "اگلا", "واپس", "ٹھیک ہے", "آپ کے الرٹ تیار ہیں", "الرٹ بند ہیں", "آپ اسے کبھی بھی ترتیبات میں «الرٹ مددگار» سے بدل سکتے ہیں۔", "الرٹ کی تمام ترتیبات کھولیں", "منٹ", "اذان کے کتنے منٹ بعد؟", "کون سی آواز پسند ہے؟", "{2} میں سے {1}", "اذان سے پہلے", "اذان کے وقت", "اذان کے بعد", "اقامت کے وقت", "نماز کے بعد", "ہلکی سی ایک گھنٹی", "بڑھتی بیپ", "تکبیرِ حرم", "نرم گھنٹی", "خاموش"),
        "id" to listOf("Asisten pengingat", "Pertanyaan singkat untuk mengatur pengingat", "Aktifkan pengingat salat?", "Ya", "Tidak", "Pengingat mana yang diaktifkan?", "Berapa menit sebelum azan?", "Terapkan ke semua salat?", "Semua salat", "Salat tertentu", "Pilih dan atur tiap salat", "Salat yang mana?", "Ketuk salat, lalu ubah pengingatnya.", "Lanjut", "Kembali", "Selesai", "Pengingat Anda siap", "Pengingat nonaktif", "Anda bisa mengubahnya kapan saja dari “Asisten pengingat” di Pengaturan.", "Buka semua pengaturan pengingat", "menit", "Berapa menit setelah azan?", "Suara mana yang Anda suka?", "{1} dari {2}", "Sebelum azan", "Saat azan", "Setelah azan", "Saat iqamah", "Setelah salat", "Dering lembut", "Bip meningkat", "Takbir Masjidil Haram", "Nada lembut", "Senyap"),
        "bn" to listOf("সতর্কতা সহায়ক", "সতর্কতা ঠিক করতে কয়েকটি সহজ প্রশ্ন", "নামাজের সতর্কতা চালু করবেন?", "হ্যাঁ", "না", "কোন সতর্কতাগুলো চালু করব?", "আজানের কত মিনিট আগে?", "সব নামাজে প্রয়োগ করব?", "সব নামাজ", "নির্দিষ্ট নামাজ", "বেছে নিয়ে প্রতিটি আলাদা ঠিক করুন", "কোন নামাজ?", "নামাজে চাপুন, তারপর সতর্কতা বদলান।", "পরবর্তী", "পেছনে", "ঠিক আছে", "আপনার সতর্কতা প্রস্তুত", "সতর্কতা বন্ধ আছে", "সেটিংসের “সতর্কতা সহায়ক” থেকে যেকোনো সময় বদলাতে পারবেন।", "সতর্কতার সব সেটিংস খুলুন", "মিনিট", "আজানের কত মিনিট পরে?", "কোন শব্দটি পছন্দ?", "{2}-এর {1}", "আজানের আগে", "আজানের সময়", "আজানের পরে", "ইকামতের সময়", "নামাজের পরে", "মৃদু রিং", "ক্রমবর্ধমান বিপ", "হারামের তাকবির", "মৃদু সুর", "নীরব"),
        "tr" to listOf("Uyarı yardımcısı", "Uyarılarınızı ayarlayan kısa sorular", "Namaz uyarıları açılsın mı?", "Evet", "Hayır", "Hangi uyarılar açılsın?", "Ezandan kaç dakika önce?", "Tüm namazlara uygulansın mı?", "Tüm namazlar", "Belirli namazlar", "Seçip her birini ayrı ayarlayın", "Hangi namazlar?", "Namaza dokunun, sonra uyarılarını değiştirin.", "İleri", "Geri", "Tamam", "Uyarılarınız hazır", "Uyarılar kapalı", "İstediğiniz zaman Ayarlar'daki “Uyarı yardımcısı”ndan değiştirebilirsiniz.", "Tüm uyarı ayarlarını aç", "dk", "Ezandan kaç dakika sonra?", "Hangi sesi istersiniz?", "{1} / {2}", "Ezandan önce", "Ezan vaktinde", "Ezandan sonra", "Kamet vaktinde", "Namazdan sonra", "Yumuşak zil", "Artan bip", "Harem tekbiri", "Yumuşak melodi", "Sessiz"),
        "fr" to listOf("Assistant d'alertes", "Quelques questions pour régler vos alertes", "Activer les alertes de prière ?", "Oui", "Non", "Quelles alertes activer ?", "Combien de minutes avant l'adhan ?", "Appliquer à toutes les prières ?", "Toutes les prières", "Certaines prières", "Choisir et régler chacune", "Quelles prières ?", "Touchez une prière, puis modifiez ses alertes.", "Suivant", "Retour", "Terminé", "Vos alertes sont prêtes", "Les alertes sont désactivées", "Modifiable à tout moment depuis « Assistant d'alertes » dans les Réglages.", "Ouvrir tous les réglages d'alertes", "min", "Combien de minutes après l'adhan ?", "Quel son préférez-vous ?", "{1} sur {2}", "Avant l'adhan", "À l'adhan", "Après l'adhan", "À l'iqama", "Après la prière", "Sonnerie douce", "Bips croissants", "Takbir du Haram", "Carillon doux", "Silencieux"),
        "it" to listOf("Assistente avvisi", "Domande rapide per impostare gli avvisi", "Attivare gli avvisi di preghiera?", "Sì", "No", "Quali avvisi attivare?", "Quanti minuti prima dell'adhan?", "Applicare a tutte le preghiere?", "Tutte le preghiere", "Solo alcune preghiere", "Scegli e regola ognuna", "Quali preghiere?", "Tocca una preghiera, poi cambia i suoi avvisi.", "Avanti", "Indietro", "Fatto", "I tuoi avvisi sono pronti", "Gli avvisi sono disattivati", "Puoi cambiarli quando vuoi da “Assistente avvisi” nelle Impostazioni.", "Apri tutte le impostazioni degli avvisi", "min", "Quanti minuti dopo l'adhan?", "Quale suono preferisci?", "{1} di {2}", "Prima dell'adhan", "All'adhan", "Dopo l'adhan", "All'iqama", "Dopo la preghiera", "Squillo dolce", "Bip crescenti", "Takbir del Haram", "Suono dolce", "Silenzioso"),
        "es" to listOf("Asistente de avisos", "Preguntas rápidas para ajustar tus avisos", "¿Activar los avisos de oración?", "Sí", "No", "¿Qué avisos activamos?", "¿Cuántos minutos antes del adhan?", "¿Aplicarlo a todas las oraciones?", "Todas las oraciones", "Algunas oraciones", "Elige y ajusta cada una", "¿Qué oraciones?", "Toca una oración y cambia sus avisos.", "Siguiente", "Atrás", "Listo", "Tus avisos están listos", "Los avisos están desactivados", "Puedes cambiarlo cuando quieras en “Asistente de avisos”, en Ajustes.", "Abrir todos los ajustes de avisos", "min", "¿Cuántos minutos después del adhan?", "¿Qué sonido prefieres?", "{1} de {2}", "Antes del adhan", "En el adhan", "Después del adhan", "En la iqama", "Después de la oración", "Timbre suave", "Pitidos crecientes", "Takbir del Haram", "Tono suave", "Silencio"),
        "ru" to listOf("Помощник уведомлений", "Короткие вопросы для настройки уведомлений", "Включить уведомления о намазе?", "Да", "Нет", "Какие уведомления включить?", "За сколько минут до азана?", "Применить ко всем намазам?", "Все намазы", "Отдельные намазы", "Выбрать и настроить каждый", "Какие намазы?", "Нажмите на намаз и измените его уведомления.", "Далее", "Назад", "Готово", "Уведомления настроены", "Уведомления выключены", "Изменить можно в любое время: «Помощник уведомлений» в настройках.", "Открыть все настройки уведомлений", "мин", "Через сколько минут после азана?", "Какой звук вам нравится?", "{1} из {2}", "До азана", "Во время азана", "После азана", "Во время икамы", "После молитвы", "Мягкий звонок", "Нарастающие сигналы", "Такбир из Харама", "Мягкий сигнал", "Без звука"),
        "sw" to listOf("Msaidizi wa arifa", "Maswali mafupi ya kupanga arifa zako", "Uwashe arifa za swala?", "Ndiyo", "Hapana", "Tuwashe arifa zipi?", "Dakika ngapi kabla ya adhana?", "Tutumie kwa swala zote?", "Swala zote", "Swala fulani", "Chagua na urekebishe kila moja", "Swala zipi?", "Gusa swala, kisha badilisha arifa zake.", "Endelea", "Rudi", "Sawa", "Arifa zako ziko tayari", "Arifa zimezimwa", "Unaweza kubadilisha wakati wowote kupitia “Msaidizi wa arifa” kwenye Mipangilio.", "Fungua mipangilio yote ya arifa", "dakika", "Dakika ngapi baada ya adhana?", "Unapenda sauti gani?", "{1} kati ya {2}", "Kabla ya adhana", "Wakati wa adhana", "Baada ya adhana", "Wakati wa iqama", "Baada ya sala", "Kengele laini", "Milio inayoongezeka", "Takbiri ya Haram", "Mlio laini", "Kimya"),
        "fa" to listOf("دستیار هشدارها", "چند پرسش کوتاه برای تنظیم هشدارها", "هشدارهای نماز روشن شود؟", "بله", "نه", "کدام هشدارها روشن شود؟", "چند دقیقه پیش از اذان؟", "برای همهٔ نمازها اعمال شود؟", "همهٔ نمازها", "نمازهای مشخص", "انتخاب و تنظیم جداگانهٔ هر نماز", "کدام نمازها؟", "نماز را لمس کنید، سپس هشدارهایش را تغییر دهید.", "بعدی", "بازگشت", "تمام", "هشدارهای شما آماده است", "هشدارها خاموش است", "هر زمان خواستید از «دستیار هشدارها» در تنظیمات تغییرش دهید.", "باز کردن همهٔ تنظیمات هشدار", "دقیقه", "چند دقیقه پس از اذان؟", "کدام صدا را می‌پسندید؟", "{1} از {2}", "پیش از اذان", "هنگام اذان", "پس از اذان", "هنگام اقامه", "بعد از نماز", "یک زنگ آرام", "بوق افزایشی", "تکبیر حرم", "زنگ ملایم", "بی‌صدا"),
        "ms" to listOf("Pembantu peringatan", "Soalan ringkas untuk menetapkan peringatan", "Hidupkan peringatan solat?", "Ya", "Tidak", "Peringatan mana yang dihidupkan?", "Berapa minit sebelum azan?", "Guna untuk semua solat?", "Semua solat", "Solat tertentu", "Pilih dan ubah setiap satu", "Solat yang mana?", "Ketik solat, kemudian ubah peringatannya.", "Seterusnya", "Kembali", "Selesai", "Peringatan anda sudah sedia", "Peringatan dimatikan", "Anda boleh mengubahnya bila-bila masa dari “Pembantu peringatan” dalam Tetapan.", "Buka semua tetapan peringatan", "minit", "Berapa minit selepas azan?", "Bunyi mana yang anda suka?", "{1} daripada {2}", "Sebelum azan", "Ketika azan", "Selepas azan", "Ketika iqamah", "Selepas solat", "Dering lembut", "Bip meningkat", "Takbir Masjidil Haram", "Nada lembut", "Senyap"),
        "ha" to listOf("Mataimakin faɗakarwa", "Gajerun tambayoyi don saita faɗakarwarka", "A kunna faɗakarwar salla?", "Eh", "A'a", "Wace faɗakarwa za a kunna?", "Minti nawa kafin kiran salla?", "A yi amfani da shi ga duk salloli?", "Duk salloli", "Wasu salloli", "Zaɓa ka gyara kowacce", "Wace salla?", "Taɓa salla, sannan ka canza faɗakarwarta.", "Gaba", "Baya", "An gama", "Faɗakarwarka ta shirya", "An kashe faɗakarwa", "Za ka iya canzawa a kowane lokaci daga “Mataimakin faɗakarwa” a Saituna.", "Buɗe duk saitunan faɗakarwa", "minti", "Minti nawa bayan kiran salla?", "Wane sauti kake so?", "{1} cikin {2}", "Kafin kiran sallah", "Lokacin kiran sallah", "Bayan kiran sallah", "Lokacin iqama", "Bayan sallah", "Ƙararrawa mai laushi", "Ƙara mai ƙaruwa", "Kabbarar Harami", "Sauti mai laushi", "Shiru"),
        "fil" to listOf("Katulong sa alerto", "Mabilis na tanong para iayos ang mga alerto", "I-on ang mga alerto sa dasal?", "Oo", "Hindi", "Aling mga alerto ang io-on?", "Ilang minuto bago ang adhan?", "Gamitin sa lahat ng dasal?", "Lahat ng dasal", "Ilang dasal lang", "Piliin at ayusin ang bawat isa", "Aling mga dasal?", "I-tap ang dasal, saka baguhin ang mga alerto nito.", "Susunod", "Bumalik", "Tapos", "Handa na ang mga alerto mo", "Naka-off ang mga alerto", "Mababago mo ito anumang oras sa “Katulong sa alerto” sa Settings.", "Buksan ang lahat ng setting ng alerto", "min", "Ilang minuto pagkatapos ng adhan?", "Aling tunog ang gusto mo?", "{1} sa {2}", "Bago ang adhan", "Sa oras ng adhan", "Pagkatapos ng adhan", "Sa oras ng iqama", "Pagkatapos ng dasal", "Banayad na kiling", "Tumataas na beep", "Takbir ng Haram", "Banayad na tunog", "Tahimik"),
        )
        private fun w(k: String): String = (T[L.lang] ?: T.getValue("en"))[KEYS.indexOf(k)]
        fun title() = w("nm")
        fun sub() = w("sub")
    }
}
