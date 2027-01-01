package com.aqrabmasjid.app

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 22 Dec 2026: one bar at the bottom of every screen for any sound of ours (radio, adhkar, Quran, short sounds):
 * its name, play / pause, stop, and a tap on the name opens where it came from. Same look as the site (/mini.js).
 */
object MiniBar {
    private var installed = false
    private val handler = Handler(Looper.getMainLooper())
    private var top: Activity? = null
    private var bar: LinearLayout? = null
    private var title: TextView? = null
    private var sub: TextView? = null
    private var pp: TextView? = null
    /** The mushaf hides its own buttons while reading: the bar hides with them. */
    private var calm = false

    // ---- Main screen only: the bar floats over the page, so it hides after a few seconds and a touch brings it back ----
    // (the other screens get shorter for it, so there it covers nothing and stays)
    private const val STAY = 4000L
    private var away = false
    private var shownAt = 0L
    private var lastKey = ""
    private val goAway = Runnable {
        val b = bar ?: return@Runnable
        if (top !is MainActivity || talkBack(b)) return@Runnable
        away = true
        b.animate().cancel()
        b.animate().alpha(0f).translationY(b.height * 0.6f).setDuration(260).withEndAction { if (away) b.visibility = View.INVISIBLE }.start()
    }
    private val comeBack = Runnable { wake() }

    /** Blind users find things by swiping, not by touching the page: the bar stays for them. */
    private fun talkBack(v: View) = (v.context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE)
        as? android.view.accessibility.AccessibilityManager)?.isTouchExplorationEnabled == true

    private fun wake() {
        handler.removeCallbacks(goAway)
        val b = bar ?: return
        if (away) {
            away = false; shownAt = android.os.SystemClock.uptimeMillis()
            b.animate().cancel()
            b.visibility = View.VISIBLE
            b.animate().alpha(1f).translationY(0f).setDuration(180).withEndAction(null).start()
        }
        if (top is MainActivity) handler.postDelayed(goAway, STAY)
    }

    /** The main screen was touched. The bar comes when the finger is lifted, so it never takes that touch. */
    fun touched(e: android.view.MotionEvent) {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> handler.removeCallbacks(goAway)
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> handler.postDelayed(comeBack, 80)
        }
    }

    /** A quick second tap on the page must not press a bar that has just come up. */
    private fun ready() = android.os.SystemClock.uptimeMillis() - shownAt > 400

    private val tick = object : Runnable {
        override fun run() {
            val a = top ?: return
            try { show(a) } catch (_: Exception) {}
            handler.postDelayed(this, 700)
        }
    }

    /** Called by every screen when it opens. */
    fun install(app: Application) {
        if (installed) return
        installed = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) {
                remove(); top = a; calm = false
                handler.removeCallbacks(tick); handler.post(tick)
            }
            override fun onActivityPaused(a: Activity) { if (top === a) { remove(); top = null; handler.removeCallbacks(tick) } }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    /** Height of the bar when it is on this screen (the floating dhikr mic stays above it). */
    fun height(a: Activity): Int = if (top === a) bar?.height ?: 0 else 0

    private fun show(a: Activity) {
        val n = PhoneSound.current()
        val quran = n != null && SoundNow.title == null && ReciteService.now()?.first == n.title
        val radio = n != null && !quran && SoundNow.title == null
        val hide = n == null ||
            ((a is AdhkarActivity || a is DuasActivity) && SoundNow.owner === a) ||                         // its own player is on the screen
            (a is QuranActivity && quran) ||
            (a is MainActivity && radio && radioCardSeen(a))
        if (a is QuranActivity && !hide) askCalm(a)
        if (hide || (a is QuranActivity && calm)) { remove(); return }
        n!!
        val b = bar ?: build(a)
        title?.text = n.title
        sub?.text = when {
            radio && RadioService.current != null && n.on && RadioService.status != RadioService.Status.PLAYING -> RadioService.statusText()
            !n.on -> L.t("متوقف مؤقتًا", "Paused")
            quran -> L.t("القرآن الكريم · افتح المصحف", "Holy Quran · open the mushaf")
            else -> n.from + " · " + L.t("يعمل الآن", "Playing now")
        }
        pp?.visibility = if (SoundNow.title != null) View.GONE else View.VISIBLE     // short sounds: stop only
        pp?.text = if (n.on) "" else "▶\uFE0E"
        pp?.foreground = if (n.on) PauseIcon(Color.parseColor("#0B3D2E")) else null
        pp?.contentDescription = if (n.on) L.t("إيقاف مؤقت", "Pause") else L.t("تشغيل", "Play")
        place(a, b)
        val key = "${n.title.substringBefore(" – ")}|${n.on}"                       // another sound, or paused / playing: show it again
        if (key != lastKey) { lastKey = key; wake() }
    }

    /** Two thin lines with a clear space (the letters ❚❚ look like a book on some phones). */
    private class PauseIcon(color: Int) : android.graphics.drawable.Drawable() {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        override fun draw(c: android.graphics.Canvas) {
            val s = bounds.width().toFloat(); val x = bounds.exactCenterX(); val y = bounds.exactCenterY()
            val w = s * 0.09f; val gap = s * 0.065f; val h = s * 0.17f; val r = s * 0.025f
            c.drawRoundRect(x - gap - w, y - h, x - gap, y + h, r, r, p)
            c.drawRoundRect(x + gap, y - h, x + gap + w, y + h, r, r, p)
        }
        override fun setAlpha(a: Int) { p.alpha = a }
        override fun setColorFilter(f: android.graphics.ColorFilter?) { p.colorFilter = f }
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** The big radio player of the main screen is in view. */
    private fun radioCardSeen(a: Activity): Boolean {
        val v = a.findViewById<View>(R.id.radioBar) ?: return false
        val r = Rect()
        return v.isShown && v.getGlobalVisibleRect(r) && v.height > 0 && r.height() >= v.height * 0.3
    }

    private fun askCalm(a: Activity) {
        val web = content(a)?.getChildAt(0) as? WebView ?: return
        web.evaluateJavascript("document.body.classList.contains('calm')") { calm = it == "true" }
    }

    private fun content(a: Activity): ViewGroup? = a.findViewById(android.R.id.content)
    private fun dp(a: Activity, v: Int) = (v * a.resources.displayMetrics.density + 0.5f).toInt()

    /** Above the phone's own buttons. The page gets shorter, so the bar covers nothing (main screen and mushaf: it floats). */
    private fun place(a: Activity, b: View) {
        val root = content(a) ?: return
        val nav = if (root.paddingBottom > 0) 0 else if (Build.VERSION.SDK_INT >= 30)
            root.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars())?.bottom ?: 0
            else @Suppress("DEPRECATION") (root.rootWindowInsets?.systemWindowInsetBottom ?: 0)
        val up = nav + dp(a, 10) + if (a is QuranActivity) dp(a, 72) else 0
        (b.layoutParams as FrameLayout.LayoutParams).let { if (it.bottomMargin != up) { it.bottomMargin = up; b.layoutParams = it } }
        if (a !is MainActivity && a !is QuranActivity) push(root, if (b.height > 0) b.height + up + dp(a, 6) else 0)
    }

    private fun push(root: ViewGroup, px: Int) {
        val c = root.getChildAt(0) ?: return
        val lp = c.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (c !== bar && lp.bottomMargin != px) { lp.bottomMargin = px; c.layoutParams = lp }
    }

    private fun remove() {
        val b = bar ?: return
        handler.removeCallbacks(goAway); handler.removeCallbacks(comeBack)
        b.animate().cancel(); away = false; lastKey = ""
        val root = b.parent as? ViewGroup
        bar = null; title = null; sub = null; pp = null
        if (root != null) {
            root.removeView(b)
            val a = top
            if (a != null && a !is MainActivity && a !is QuranActivity) push(root, 0)
        }
    }

    private fun stopAll(a: Activity) {
        SoundNow.stop()
        try { if (RadioService.current != null) RadioService.stop(a) } catch (_: Exception) {}
        ReciteService.stop()
        remove()
    }

    private fun toggle(a: Activity) {
        try {
            val n = PhoneSound.current() ?: return
            if (ReciteService.now()?.first == n.title) ReciteService.toggleNow() else RadioService.toggle(a)
        } catch (_: Exception) {}
        handler.postDelayed({ if (top === a) try { show(a) } catch (_: Exception) {} }, 250)
    }

    private fun open(a: Activity) {
        val n = PhoneSound.current() ?: return
        val id = RadioService.current
        when {
            SoundNow.title != null -> return
            ReciteService.now()?.first == n.title -> a.startActivity(Intent(a, QuranActivity::class.java))
            RadioService.isDua(id) -> if (a !is DuasActivity) a.startActivity(Intent(a, DuasActivity::class.java))
            RadioService.adhkarTab(id) >= 0 -> if (a !is AdhkarActivity)
                a.startActivity(Intent(a, AdhkarActivity::class.java).putExtra("tab", RadioService.adhkarTab(id)).putExtra("quiet", true))
            a is MainActivity -> a.findViewById<android.widget.ScrollView>(R.id.rootScroll)?.smoothScrollTo(0, 0)
            else -> a.startActivity(Intent(a, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }

    private fun build(a: Activity): LinearLayout {
        val gold = Color.parseColor("#C9A227")
        fun circle(t: String, bg: Int, fg: Int) = TextView(a).apply {
            text = t; textSize = 22f; gravity = Gravity.CENTER; setTextColor(fg); setTypeface(null, Typeface.BOLD); includeFontPadding = false
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }
            isClickable = true
        }
        val play = circle("▶\uFE0E", gold, Color.parseColor("#0B3D2E")).apply { setOnClickListener { if (ready()) toggle(a) } }
        val x = circle("✕", Color.parseColor("#B3261E"), Color.WHITE).apply {
            contentDescription = L.t("إيقاف", "Stop"); setOnClickListener { if (ready()) stopAll(a) } }
        fun line(size: Float, c: Int) = TextView(a).apply {
            textSize = size; setTextColor(c); setTypeface(null, Typeface.BOLD); maxLines = 1; gravity = Gravity.CENTER
            ellipsize = android.text.TextUtils.TruncateAt.END }
        val t1 = line(17f, Color.WHITE); val t2 = line(13f, Color.parseColor("#F3D77A"))
        val mid = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isClickable = true; setOnClickListener { if (ready()) open(a) }
            addView(t1, LinearLayout.LayoutParams(-1, -2)); addView(t2, LinearLayout.LayoutParams(-1, -2)) }
        val b = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = GradientDrawable().apply { setColor(Color.parseColor("#0F4A35")); cornerRadius = dp(a, 40).toFloat(); setStroke(dp(a, 2), gold) }
            setPadding(dp(a, 10), dp(a, 8), dp(a, 10), dp(a, 8)); elevation = dp(a, 12).toFloat(); isClickable = true
            addView(play, LinearLayout.LayoutParams(dp(a, 56), dp(a, 56)))
            addView(mid, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(a, 10); marginEnd = dp(a, 10) })
            addView(x, LinearLayout.LayoutParams(dp(a, 56), dp(a, 56)))
        }
        val w = minOf(a.resources.displayMetrics.widthPixels - dp(a, 20), dp(a, 520))
        content(a)?.addView(b, FrameLayout.LayoutParams(w, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        bar = b; title = t1; sub = t2; pp = play
        return b
    }
}
