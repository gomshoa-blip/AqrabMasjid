package com.aqrabmasjid.app

import android.content.Context
import android.app.Activity
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Adhkar: morning, evening, and after prayer (from Hisn Al-Muslim).
 * Tap a card to count down; it turns green when done.
 */
class AdhkarActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))   // day / night choice
    }


    private val morning get() = AdhkarData.morning
    private val evening get() = AdhkarData.evening
    private val afterPrayer get() = AdhkarData.afterPrayer

    private val sleep get() = AdhkarData.sleep
    private val riding get() = listOf(Dhikr(AdhkarData.RIDING_DUA, 1))

    private lateinit var list: LinearLayout
    private lateinit var playBtn: TextView
    private var player: android.media.MediaPlayer? = null

    companion object {
        /** Recordings: morning / evening (IslamHouse, full recordings that start from the first dhikr; second link = backup), the rest Hisn Al-Muslim. */
        val AUDIO = listOf(
            RadioService.SABAH_URLS,
            RadioService.MASA_URLS,
            listOf("https://www.hisnmuslim.com/audio/ar/ar_7esn_AlMoslem_by_Doors_026.mp3"),
            listOf(CarVoice.DUA_URL),
            listOf("https://www.hisnmuslim.com/audio/ar/ar_7esn_AlMoslem_by_Doors_029.mp3"))
    }

    private fun tajawal(bold: Boolean): Typeface? = try {
        androidx.core.content.res.ResourcesCompat.getFont(this, if (bold) R.font.tajawal_bold else R.font.tajawal_medium)
    } catch (_: Exception) { null }

    private fun showPlay(on: Boolean) {
        playBtn.text = if (on) L.t("إيقاف الاستماع", "Stop listening") else L.t("استمع للأذكار", "Listen")
        playBtn.setBackgroundResource(if (on) R.drawable.bg_btn_green else R.drawable.bg_circle_gold_rect)
        playBtn.setTextColor(if (on) 0xFFFFF6D2.toInt() else 0xFF0B3D2E.toInt())
    }

    private fun stopPlay() {
        try { player?.release() } catch (_: Exception) {}
        player = null; showPlay(false)
    }

    private fun togglePlay(urls: List<String>) {
        if (player != null) { stopPlay(); return }
        startPlay(urls, 0)
    }

    /** Plays link number [i]; if it does not open, tries the next one. */
    private fun startPlay(urls: List<String>, i: Int) {
        try { startService(android.content.Intent(this, RadioService::class.java).setAction(RadioService.ACTION_STOP)) } catch (_: Exception) {}
        val mp = android.media.MediaPlayer()
        player = mp; showPlay(true)
        try {
            mp.setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(urls[i])
            var started = false
            mp.setOnPreparedListener { started = true; it.start() }
            mp.setOnCompletionListener { stopPlay() }
            mp.setOnErrorListener { _, _, _ ->
                if (!started && i + 1 < urls.size) { stopPlay(); startPlay(urls, i + 1); return@setOnErrorListener true }
                android.widget.Toast.makeText(this, L.t("تعذر التشغيل. تأكد من الإنترنت", "Could not play. Check the internet"), android.widget.Toast.LENGTH_LONG).show()
                stopPlay(); true }
            mp.prepareAsync()
        } catch (_: Exception) { stopPlay() }
    }

    override fun onDestroy() { stopPlay(); super.onDestroy() }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(getColor(R.color.bg))
        scroll.layoutDirection = View.LAYOUT_DIRECTION_RTL
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = dp(16)
        root.setPadding(pad, pad, pad, pad)
        scroll.addView(root)

        val tab = intent.getIntExtra("tab", -1).let { t ->
            if (t in 0..4) t else if (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) in 3..11) 0 else 1 }
        val titles = listOf(L.t("أذكار الصباح", "Morning adhkar"), L.t("أذكار المساء", "Evening adhkar"),
            L.t("أذكار بعد الصلاة", "Adhkar after prayer"), L.t("دعاء الركوب", "Riding dua"), L.t("أذكار النوم", "Sleep adhkar"))
        // Header: only this group's name (no tabs, no other groups)
        val head = TextView(this)
        head.text = titles[tab]
        head.textSize = 26f
        head.typeface = tajawal(true)
        head.setTextColor(getColor(R.color.title_text))
        head.gravity = Gravity.CENTER
        // Clear close button (X in a circle) next to the title
        val close = TextView(this).apply {
            setCompoundDrawablesRelative(XIcon.get(this@AdhkarActivity, getColor(R.color.text_primary), dp(34)), null, null, null)
            setPadding(dp(8), dp(6), dp(8), dp(6)); isClickable = true
            contentDescription = L.t("إغلاق", "Close"); setOnClickListener { finish() }
        }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(close, LinearLayout.LayoutParams(dp(50), LinearLayout.LayoutParams.WRAP_CONTENT))   // first = right (the page is always right to left)
            addView(head, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(View(this@AdhkarActivity), LinearLayout.LayoutParams(dp(50), 1))   // keeps the title in the middle
        })

        // Listen to the recording of this group
        playBtn = TextView(this).apply {
            textSize = 18f; typeface = tajawal(true); gravity = Gravity.CENTER
            setPadding(dp(12), dp(14), dp(12), dp(14))
            setOnClickListener { togglePlay(AUDIO[tab]) }
        }
        root.addView(playBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(12) })
        showPlay(false)

        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        root.addView(list)

        val src = TextView(this)
        src.text = "المصدر: حصن المسلم"
        src.textSize = 13f
        src.setTextColor(getColor(R.color.text_hint))
        src.gravity = Gravity.CENTER
        root.addView(src, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
        // Close button at the end too (easy to find after reading)
        root.addView(TextView(this).apply {
            text = L.t("إغلاق", "Close"); textSize = 18f; typeface = tajawal(true); gravity = Gravity.CENTER
            setTextColor(0xFFFFF6D2.toInt()); setBackgroundResource(R.drawable.bg_btn_green)
            setPadding(dp(12), dp(14), dp(12), dp(14)); setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })

        setContentView(scroll)

        // Bars and insets
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (Build.VERSION.SDK_INT >= 30) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            try { window.insetsController?.setSystemBarsAppearance(if (night) 0 else light, light) } catch (_: Exception) {}
        }
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(pad + b.left, pad + b.top, pad + b.right, pad + b.bottom)
            }
            insets
        }

        select(listOf(morning, evening, afterPrayer, riding, sleep)[tab])
        // Riding dua: plays at once when its page opens (not again when the screen turns)
        if (tab == 3 && savedInstanceState == null) togglePlay(AUDIO[tab])
    }

    private fun select(items: List<Dhikr>) {
        list.removeAllViews()
        for (d in items) list.addView(card(d))
    }

    private fun card(d: Dhikr): View {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setBackgroundResource(R.drawable.bg_card_white)
        c.setPadding(dp(16), dp(14), dp(16), dp(12))
        c.lp(dp(10))

        val t = TextView(this)
        t.text = d.text
        t.textSize = 20f
        t.typeface = tajawal(false)
        t.setLineSpacing(0f, 1.45f)
        t.setTextColor(getColor(R.color.text_primary))
        c.addView(t)

        val counter = TextView(this)
        counter.textSize = 16f
        counter.typeface = tajawal(true)
        counter.gravity = Gravity.CENTER
        counter.setPadding(0, dp(8), 0, dp(8))
        counter.setBackgroundResource(R.drawable.bg_btn_outline)
        counter.setTextColor(getColor(R.color.accent_text))
        c.addView(counter, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        var left = d.count
        fun show() {
            if (left > 0) {
                counter.text = if (d.count == 1) "مرة واحدة · اضغط عند الانتهاء" else "المتبقي: $left من ${d.count} · اضغط للعد"
            } else {
                counter.text = "تم"
                counter.setBackgroundResource(R.drawable.bg_btn_green)
                counter.setTextColor(0xFFFFFFFF.toInt())
            }
        }
        show()
        val tap = View.OnClickListener {
            if (left > 0) {
                left--
                show()
                if (left == 0) c.alpha = 0.75f
            }
        }
        c.setOnClickListener(tap)
        counter.setOnClickListener(tap)
        return c
    }

    private fun View.lp(top: Int) {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = top }
    }
}
