package com.aqrabmasjid.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsetsController
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

class MainActivity : Activity() {
    /** Main page scroll — kept once so a later lookup can never return null (crash 1.2 build 1785). */
    private lateinit var rootSv: android.widget.ScrollView

    companion object {
        /** A card to open when this screen comes back ("radio"), asked by another page. */
        @Volatile var openCard: String? = null
        private const val REQ_RINGTONE = 51
        private const val REQ_AUDIO = 52
        private const val REQ_ADD_PHOTO = 53
        private const val REQ_MEDIA_LOC = 54
    }

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            renderTimes()
            handler.postDelayed(this, 15_000)
        }
    }

    /**
     * Updates the prayer card. Every second only while the countdown ring is showing
     * (last 30 min before adhan, and adhan to iqama) or the radio is on; otherwise every
     * 30 seconds, to save battery.
     */
    private val ringTick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            var delay = 30_000L
            Prefs.location(this@MainActivity)?.let { (lat, lng) ->
                fillHero(lat, lng, now)
                if (true) delay = 1_000L
                else heroStatus?.let { st ->
                    // Wake up just when the 30-minute countdown should start
                    if (!st.isCurrent) {
                        val untilRing = st.time.adhan - 60 * 60_000L - now
                        if (untilRing in 1 until delay) delay = untilRing.coerceAtLeast(1_000L)
                    }
                }
            }
            if (RadioService.current != null) { showRadioBar(); delay = 1_000L }
            else if (RadioRecorder.recording) { finishRec(); showSaveButton() }
            handler.postDelayed(this, delay)
        }
    }

    // Saved prayer status, so the times are not calculated again every second
    private var heroStatus: Status? = null
    private var heroStatusAt = 0L
    private var heroStatusLoc: Pair<Double, Double>? = null

    private fun statusNow(lat: Double, lng: Double, now: Long): Status {
        val c = heroStatus
        val stale = c == null || heroStatusLoc != (lat to lng) || now - heroStatusAt > 60_000L ||
            (!c.isCurrent && now >= c.time.adhan) || (c.isCurrent && now >= c.time.iqama)
        if (!stale) return c!!
        val st = PrayerCalc.status(this, lat, lng, now)
        heroStatus = st; heroStatusAt = now; heroStatusLoc = lat to lng
        return st
    }

    /** Sets text only when it changed (avoids redrawing the screen for nothing). */
    private fun setIf(tv: TextView, s: String) {
        if (tv.text.toString() == s) return
        // Countdown box: label on line 1, a bigger clock on line 2 (one line was too long and cut the clock off)
        val nl = s.indexOf('\n')
        if (::tvCountdown.isInitialized && tv === tvCountdown && nl > 0) {
            val sp = android.text.SpannableString(s)
            sp.setSpan(android.text.style.RelativeSizeSpan(1.5f), nl + 1, s.length, 0)
            tv.text = sp
        } else tv.text = s
        if (::tvCountdown.isInitialized && (tv === tvCountdown || tv === tvHeroLabel)) fitCardText()
    }

    /** Big phone font or zoomed screen: the card label and the countdown get smaller instead of wrapping (a wrapped label hid the clock). */
    private fun fitCardText() {
        fun fit(tv: TextView, sp: Float, room: Int) {
            if (room <= 0) return
            val base = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)
            val p = android.graphics.Paint(tv.paint).also { it.textSize = base }
            // Same width for every digit, so the size does not jump each second; the clock line is 1.5 times bigger
            val w = tv.text.toString().split('\n').mapIndexed { i, l -> p.measureText(l.replace(Regex("[0-9]"), "8")) * (if (i > 0) 1.5f else 1f) }.maxOrNull() ?: return
            val px = if (w > room) base * room / w * 0.96f else base
            if (kotlin.math.abs(tv.textSize - px) > 1f) tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px)
        }
        fit(tvCountdown, 21f, tvCountdown.width - tvCountdown.paddingLeft - tvCountdown.paddingRight)
        val mid = tvHeroLabel.parent as? View ?: return
        fit(tvHeroLabel, 16f, mid.width - dp(12) - tvHeroLabel.paddingLeft - tvHeroLabel.paddingRight)
    }

    private lateinit var tvHijri: TextView
    private lateinit var tvWeekday: TextView
    private lateinit var tvClock: TextView
    private lateinit var tvGregorian: TextView
    private lateinit var tvIqamaLeft: TextView
    private lateinit var ring: CountdownRing
    private lateinit var tvMethod: TextView
    private lateinit var tvStatus: TextView
    private lateinit var layoutTimes: LinearLayout
    private lateinit var btnExact: View
    private lateinit var tvHeroLabel: TextView
    private lateinit var tvHeroName: TextView
    private lateinit var tvHeroAdhan: TextView

    private var nearest: Mosque? = null

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base, 1.15f))   // the texts here are big already
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Look.apply(this)
        // A city chosen by hand: its times are shown in its own clock
        PrayerCalc.viewTz = Prefs.manualTz(this)?.let { java.util.TimeZone.getTimeZone(it) }
        super.onCreate(savedInstanceState)
        Ga.install(application); Ga.watch(this)
        CrashLog.install(this)
        L.init(this)
        // Urdu and Bengali letters are not in the Arabic font: use the phone's font
        if (L.systemFont) setTheme(R.style.AppTheme_SystemFont)
        setContentView(R.layout.activity_main)
        rootSv = findViewById(R.id.rootScroll)
        // Royal top half: same formal font as the bottom tabs (not for Urdu / Bengali)
        if (!L.systemFont) royalAll(findViewById(R.id.carSection))
        for (id in listOf(R.id.btnTone, R.id.btnPreMin, R.id.btnTheme, R.id.btnWaHelp, R.id.btnTelegram, R.id.btnEmail))
            findViewById<View>(id)?.let { keptViews[id] = it }
        applyLanguage()
        matchSystemBars()
        fitSystemBars()
        Alerts.createChannel(this)
        if (!BaqiyatActivity.micOn) BeepMute.restore(this)   // the app was killed while the dhikr mic was on

        tvHijri = findViewById(R.id.tvHijri)
        tvWeekday = findViewById(R.id.tvWeekday)
        tvClock = findViewById(R.id.tvClock)
        tvGregorian = findViewById(R.id.tvGregorian)
        tvIqamaLeft = findViewById(R.id.tvIqamaLeft)
        tvHeroLabel = findViewById(R.id.tvHeroLabel)
        tvHeroName = findViewById(R.id.tvHeroName)
        tvHeroAdhan = findViewById(R.id.tvHeroAdhan)
        ring = findViewById(R.id.ring)
        ring.bar = true
        tvMethod = findViewById(R.id.tvMethod)
        tvStatus = findViewById(R.id.tvStatus)
        layoutTimes = findViewById(R.id.layoutTimes)
        btnExact = findViewById(R.id.btnExact)
        reminderBtn = findViewById(R.id.btnTasbih)
        // Round corners also cut the star pattern inside the prayer card
        findViewById<View>(R.id.hero).clipToOutline = true

        for ((id, slot) in listOf(R.id.btnTopA to "a", R.id.btnTopB to "b"))
            findViewById<View>(id).setOnClickListener { topTap(Prefs.top(this, slot)) }
        if (!Tour.done(this) && !Prefs.langAsked(this)) firstLanguage()
        // Scrolling back up to the top part closes all the tabs
        // Back-to-top button (1 Jan 2027): a small green glass pill; it stays in its place and only fades in after a clear
        // scroll up by the user, never while the cards are moving
        val topBtn = android.widget.ImageView(this).apply {
            setImageDrawable(getDrawable(R.drawable.ic_chevron_up)?.mutate()?.also { it.setTint(Color.parseColor("#F6D46B")) })
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = L.t("الرجوع للأعلى", "Back to top")
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(21).toFloat(); setColor(Color.parseColor("#D90B3D2E")); setStroke(dp(1), Color.parseColor("#8CF6D46B")) }
            elevation = dp(6).toFloat(); visibility = View.GONE; alpha = 0f
        }
        findViewById<android.widget.FrameLayout>(android.R.id.content).addView(topBtn,
            android.widget.FrameLayout.LayoutParams(dp(42), dp(54), android.view.Gravity.BOTTOM or android.view.Gravity.END).also { it.setMargins(dp(14), dp(18), dp(14), dp(28)) })
        var topOn = false; var topSum = 0
        fun topShow(on: Boolean) {
            if (on == topOn) return
            topOn = on; topBtn.animate().cancel()
            if (on) topBtn.visibility = View.VISIBLE
            topBtn.animate().alpha(if (on) 1f else 0f).scaleX(if (on) 1f else 0.86f).scaleY(if (on) 1f else 0.86f).setDuration(350)
                .withEndAction { if (!topOn) topBtn.visibility = View.GONE }.start()
        }
        val topOff = Runnable { topShow(false) }
        topBtn.setOnClickListener {
            topShow(false)
            val up = android.animation.ObjectAnimator.ofInt(rootSv, "scrollY", 0).setDuration(800L)
            up.interpolator = soft; accAnim?.end(); accAnim = up
            up.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { if (accAnim === up) accAnim = null } })
            up.start()
        }
        rootSv.setOnScrollChangeListener { v, _, y, _, oldY ->
            val d = y - oldY
            if (accAnim != null || y <= v.height) { topSum = 0; topShow(false) }
            else {
                topSum = if ((d < 0) != (topSum < 0)) d else topSum + d
                if (topSum > dp(60)) topShow(false)
                else if (topSum < -dp(60)) { topShow(true); topBtn.removeCallbacks(topOff); topBtn.postDelayed(topOff, 2500) }
            }
            val home = findViewById<View>(R.id.homeSection)
            if (y < oldY && home.visibility == View.VISIBLE && y + v.height < home.top + dp(40) && accAnim == null && accCards.any { it.box.visibility == View.VISIBLE })
                accCards.forEach { c -> c.box.visibility = View.GONE; accDraw(c) }
        }
        // Mode: driving shows only the car part; home shows the full app
        findViewById<View>(R.id.btnMode).setOnClickListener {
            val open = getSharedPreferences("ui", MODE_PRIVATE).getBoolean("drive", true)
            val sv = rootSv
            setMode(!open)
            if (open) {
                accFit()
                // Soft fade only (no sliding of the section itself: moving it while scrolling looked like a jump)
                findViewById<View>(R.id.homeSection).apply { translationY = 0f; alpha = 0f
                    animate().alpha(1f).setDuration(500).start() }
            }
            // Opening "All services": ONE soft slide down to the services, aimed after the new layout is ready
            // (aiming before the layout settles, then correcting at the end, caused the sudden jump). "Hide": soft slide back up.
            val home = findViewById<View>(R.id.homeSection)
            fun glide() {
                val y = if (open) (home.top - dp(12)).coerceAtLeast(0) else 0
                // 0.5 s, and the user's own touch stops it (a slow slide looked stuck halfway)
                val anim = android.animation.ObjectAnimator.ofInt(sv, "scrollY", y).apply {
                    duration = 650L
                    interpolator = soft
                }
                sv.setOnTouchListener { _, ev ->
                    if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) { anim.cancel(); sv.setOnTouchListener(null) }
                    false
                }
                anim.start()
            }
            sv.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    sv.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    sv.post { glide() }
                }
            })
            sv.requestLayout()
        }
        // Always open on the top part only; the 4 squares open the rest
        setMode(true)
        // Riding dua by a human reader: download once so the car plays it without internet (no machine voice)
        CarVoice.cacheDua(this)
        // Nearest mosque / Jami: open Google Maps search
        // Nearest mosque: our list first (driving minutes, ahead / behind), then Google Maps
        findViewById<View>(R.id.btnGo).setOnClickListener { MapsSearch.mosques(this) }   // Google Maps knows far more mosques
        goPulse()
        // One button for mosques and Jami: the Jami button is hidden
        findViewById<View>(R.id.btnJami).visibility = View.GONE
        // Services
        findViewById<View>(R.id.tileQuran).setOnClickListener { startActivity(Intent(this, QuranActivity::class.java)) }
        findViewById<View>(R.id.tileAdhkar).setOnClickListener { startActivity(Intent(this, AdhkarActivity::class.java)) }
        findViewById<View>(R.id.tileQirat).setOnClickListener { openInApp(Config.QIRAT_URL) }
        // Support center: WhatsApp help, Telegram channel, report a problem, suggest a feature
        findViewById<View>(R.id.btnWaHelp).setOnClickListener { waHelp() }
        findViewById<View>(R.id.btnTelegram).setOnClickListener {
            if (Config.TELEGRAM_URL.isBlank())
                Toast.makeText(this, L.t("قناة التليجرام قريبًا إن شاء الله", "The Telegram channel is coming soon"), Toast.LENGTH_LONG).show()
            else openUrl(Config.TELEGRAM_URL)
        }
        findViewById<View>(R.id.tileIslam).setOnClickListener { openInApp(Config.DISCOVER_ISLAM_URL) }
        findViewById<View>(R.id.tileShare).setOnClickListener { share() }
        findViewById<View>(R.id.tileGcal).setOnClickListener { startActivity(Intent(this, CalExportActivity::class.java)) }
        findViewById<View>(R.id.btnEmail).setOnClickListener {
            val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Config.CONTACT_EMAIL))
                .putExtra(Intent.EXTRA_SUBJECT, L.t("أقرب مسجد", "Aqrab Masjid"))
            try { startActivity(i) } catch (_: Exception) { toast(Config.CONTACT_EMAIL) }
        }
        findViewById<View>(R.id.btnAtheer).setOnClickListener { openStore(null, "Atheer Radio MP3Quran") }
        findViewById<View>(R.id.btnHisn).setOnClickListener { openStore(Config.HISN_PKG, null) }
        // The alerts switch is gone: alerts are set per prayer on the alerts page, so keep them on
        getSharedPreferences("ui", MODE_PRIVATE).let { ui ->
            if (!ui.getBoolean("alertsSwitchGone", false)) {
                Prefs.setAlerts(this, true); Alerts.scheduleNext(this)
                // The rewards log is gone: stop its evening "log your day" reminder
                Rewards.save(this, false, Rewards.evTime(this), Rewards.friOn(this), Rewards.rawOn(this))
                ui.edit().putBoolean("alertsSwitchGone", true).apply()
            }
        }
        findViewById<View>(R.id.tileAdd).setOnClickListener { addMosqueDialog() }
        findViewById<View>(R.id.btnPrivacy).setOnClickListener { openUrl(Config.PRIVACY_URL) }
        // Suggest a feature / report a problem: our contact form (kind already chosen)
        findViewById<View>(R.id.btnSuggest).setOnClickListener { startActivity(ContactActivity.intent(this, 1)) }
        findViewById<View>(R.id.btnBug).setOnClickListener { startActivity(ContactActivity.intent(this, 2)) }
        findViewById<View>(R.id.radioSave).setOnClickListener { saveRadioClip() }
        findViewById<View>(R.id.radioRecs).setOnClickListener { radioClipsDialog() }
        findViewById<View>(R.id.radioPlay).setOnClickListener {
            if (RadioService.current != null && !RadioService.paused) RadioService.stop(this)
            else RadioService.play(this, radioSel())
            showRadioBar()
            handler.removeCallbacks(ringTick); handler.post(ringTick)   // refresh the status every second
        }
        findViewById<View>(R.id.btnAbout).setOnClickListener { openUrl(Config.ABOUT_URL) }
        findViewById<View>(R.id.tileNear).setOnClickListener { startActivity(MosquesMapActivity.intent(this)) }
        // Mosques map (under the mosques tiles) and Rajhi funerals (under Qirat, Riyadh only)
        fun wideBtn(label: String, click: () -> Unit) = TextView(this).apply {
            text = label; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(getColor(R.color.text_primary))
            setBackgroundResource(R.drawable.bg_surface); setPadding(dp(16), dp(15), dp(16), dp(15)); isClickable = true
            setOnClickListener { click() }
        }
        findViewById<View>(R.id.btnTarteel).setOnClickListener { openStore(Config.TARTEEL_PKG, null) }
        findViewById<View>(R.id.btnWahy).setOnClickListener { openStore(Config.WAHY_PKG, null) }
        findViewById<View>(R.id.btnMobasher).setOnClickListener { openStore(Config.MOBASHER_PKG, null) }
        val sw = findViewById<Switch>(R.id.switchAlerts)
        sw.isChecked = Prefs.alertsOn(this)
        sw.setOnCheckedChangeListener { _, on ->
            Prefs.setAlerts(this, on)
            Alerts.scheduleNext(this)
            updateAlertBanner()
            if (on) {
                // Turned on again: explain what is missing (if anything) right away
                getSharedPreferences("ui", MODE_PRIVATE).edit().remove("notifAsked").remove("exactAsked").apply()
                checkAlerts()
            }
        }

        showTone()
        findViewById<View>(R.id.btnTone).setOnClickListener { toneDialog() }
        findViewById<View>(R.id.btnPreMin).setOnClickListener { startActivity(AlertsActivity.intent(this)) }
        findViewById<View>(R.id.btnTheme).setOnClickListener { themeDialog() }
        themeBox()
        buildFloat()
        // Hijri / Gregorian calendar: tap the date, or the button in "More"
        tvHijri.setOnClickListener { startActivity(Intent(this, CalendarActivity::class.java)) }
        tvGregorian.setOnClickListener { startActivity(Intent(this, CalendarActivity::class.java)) }
        fun moreBtn(label: String, click: () -> Unit) = TextView(this).apply {
            text = label; textSize = 14f; setTextColor(getColor(R.color.text_primary)); setBackgroundResource(R.drawable.bg_surface)
            setPadding(dp(16), dp(16), dp(16), dp(16)); isClickable = true
            setOnClickListener { click() }
        }
        // Section 19: water for mosques — now one of the recommended apps and sites
        suqyaBtn = moreBtn(L.t("💧 سقيا الماء للمساجد  ›", "💧 Water for mosques  ›")) {
            Ga.ev(this, "main", "suqya", "tap"); startActivity(Intent(this, SuqyaActivity::class.java)) }
        // Calculation method and extra minutes (in More)
        calcBtn = moreBtn(L.t("⚙️ طريقة الحساب وتعديل الدقائق  ›", "Calculation method and minutes  ›")) { calcDialog() }
        // Section 16: virtues and rewards
        addMosqueBtn = moreBtn(L.t("🕌 أضف مسجدًا  ›", "Add a mosque  ›")) { addMosqueDialog() }
        // Home-screen widgets: own section
        widgetsBtn = moreBtn(L.t("إعدادات الشاشة والعناصر المصغّرة  ›", "Screen and widgets settings  ›")) {
            startActivity(WidgetLookActivity.intent(this)) }

        // Car: riding dua and morning/evening adhkar when the phone connects to the car (Bluetooth)
        val swDua = findViewById<Switch>(R.id.switchCarDua)
        val swAdhkar = findViewById<Switch>(R.id.switchCarAdhkar)
        swDua.text = L.t("🚗 دعاء الركوب", "🚗 Riding dua")
        swAdhkar.text = L.t("أذكار الصباح والمساء", "Morning and evening adhkar")
        swDua.isChecked = CarVoice.duaOn(this) && CarVoice.hasBtPermission(this)
        swAdhkar.isChecked = CarVoice.adhkarOn(this) && CarVoice.hasBtPermission(this)
        val carListener = android.widget.CompoundButton.OnCheckedChangeListener { b, on ->
            if (b.id == R.id.switchCarDua) CarVoice.setDua(this, on) else CarVoice.setAdhkar(this, on)
            if (on && !CarVoice.hasBtPermission(this) && Build.VERSION.SDK_INT >= 31)
                requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 2)
        }
        swDua.setOnCheckedChangeListener(carListener)
        // Suhoor alert before Fajr, all year; turning it on asks how long before Fajr
        findViewById<Switch>(R.id.switchSuhoor)?.apply {
            suhoorLabel(this)
            isChecked = Prefs.suhoorOn(this@MainActivity)
            setOnCheckedChangeListener { sw, on ->
                Prefs.setSuhoor(this@MainActivity, on); Alerts.scheduleNext(this@MainActivity); suhoorShow()
                if (on) suhoorMinDialog(sw as Switch)
            }
        }
        swAdhkar.setOnCheckedChangeListener(carListener)
        carBox(swDua, swAdhkar)

        // Warning button: opens the settings page for what is missing
        btnExact.setOnClickListener {
            if (btnExact.tag == "notif") openNotifSettings() else openExactSettings()
        }

        orderHome()
        addVersionLine()
        askPermissions()
        CrashLog.showIfAny(this)
    }

    override fun onResume() {
        super.onResume()
        AppShortcuts.update(this)
        updateAlertBanner()
        UqSync.run(this)   // official Umm Al-Qura times, once a day
        // Count app users once a day (Google Analytics, nothing personal)
        handler.postDelayed({ if (!isFinishing) AppPing.maybeSend(this) }, 3_000)
        // Google Play's own rating window, at a calm moment
        runCatching { StoreRate.opened(this) }
        // Section 14: keep the prayer times in the phone calendar for the chosen period (once a day)
        runCatching { CalendarExport.refreshIfDue(this) }
        // Back from Settings (or the app opened again): check the alerts can work
        if (resumedOnce) checkAlerts()
        handler.post(tick)
        handler.post(ringTick)
        handler.post(qTick)
        // Fill the radio stations list (it was only filled after a tap, so the card looked empty)
        radioLastShown = ""
        try { showRadioBar() } catch (_: Exception) {}
        Alerts.scheduleNext(this)
        PrayerWidgets.updateAll(this)
        // Update the location automatically when the app comes back
        if (resumedOnce && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) refresh()
        if (resumedOnce) { alertsPanel?.build(); silentPanel?.build() }
        resumedOnce = true
        if (openCard == "radio") { openCard = null
            radioCard?.let { c -> if (getSharedPreferences("ui", MODE_PRIVATE).getBoolean("drive", true)) setMode(false)
                if (c.box.visibility != View.VISIBLE) c.head.post { accOpen(c, true) } } }
    }

    private var resumedOnce = false

    override fun onDestroy() {
        stopClip()
        super.onDestroy()
    }

    override fun onPause() {
        super.onPause()
        StoreRate.closed()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(ringTick)
        handler.removeCallbacks(qTick)
    }

    // The bottom bar for any sound is MiniBar.kt (all screens); here only the floating dhikr mic
    private val qTick = object : Runnable {
        override fun run() { try { bqMicTick() } catch (_: Exception) {}; handler.postDelayed(this, 1000) }
    }

    /** The player bar hides after a few seconds: any touch brings it back. */
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        // The user's own touch stops a running move (the cards take their final size at once)
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) accAnim?.let { if (it is android.animation.ObjectAnimator) it.cancel() else it.end() }
        MiniBar.touched(e); return super.dispatchTouchEvent(e)
    }

    // ===== 22 Dec 2026: الباقيات mic still counting: a floating mic (tap = back to it, ✕ = stop) =====
    private var bqMic: LinearLayout? = null
    private fun bqMicShow() {
        if (!BaqiyatActivity.micOn) { bqMic?.visibility = View.GONE; return }
        val v = bqMic ?: bqMicBuild()
        v.visibility = View.VISIBLE
        val nav = androidx.core.view.ViewCompat.getRootWindowInsets(v)
            ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())?.bottom ?: 0
        val above = MiniBar.height(this).let { if (it > 0) it + dp(12) else 0 }
        (v.layoutParams as? android.widget.FrameLayout.LayoutParams)?.let {
            val want = nav + dp(16) + above
            if (it.bottomMargin != want) { it.bottomMargin = want; v.layoutParams = it }
        }
    }
    private fun bqMicBuild(): LinearLayout {
        val gold = Color.parseColor("#C9A227")
        val open = View.OnClickListener {
            startActivity(Intent(this, BaqiyatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; elevation = dp(12).toFloat() }
        val frame = android.widget.FrameLayout(this)
        val mic = TextView(this).apply {
            text = "🎤"; textSize = 30f; gravity = Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Color.parseColor("#0F4A35")); setStroke(dp(3), gold) }
            contentDescription = L.t("فتح الباقيات الصالحات", "Open Al-Baqiyat"); setOnClickListener(open)
        }
        val x = TextView(this).apply {
            text = "✕"; textSize = 15f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Color.parseColor("#B3261E")); setStroke(dp(2), Color.WHITE) }
            contentDescription = L.t("إيقاف المايك", "Stop the mic")
            setOnClickListener { BaqiyatActivity.closer?.invoke(); bqMic?.visibility = View.GONE }
        }
        frame.addView(mic, android.widget.FrameLayout.LayoutParams(dp(72), dp(72)).apply { setMargins(dp(6), dp(6), dp(6), 0) })
        frame.addView(x, android.widget.FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP or Gravity.END))
        val lbl = TextView(this).apply {
            text = L.t("الباقيات · يعدّ الآن", "Dhikr · counting"); textSize = 12f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.parseColor("#0B3D2E")); cornerRadius = dp(999).toFloat(); setStroke(dp(1), gold) }
            setPadding(dp(10), dp(3), dp(10), dp(3)); setOnClickListener(open)
        }
        col.addView(frame); col.addView(lbl)
        val lp = android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
        lp.setMargins(dp(16), 0, dp(16), dp(16))
        findViewById<ViewGroup>(android.R.id.content).addView(col, lp)
        bqMic = col
        return col
    }

    private fun bqMicTick() {
        try { bqMicShow() } catch (_: Exception) {}
    }

    private fun askPermissions() {
        val need = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) { refresh(); checkAlerts() } else requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MEDIA_LOC) { pickMosquePhoto(); return }
        if (requestCode == 2) {
            // "Nearby devices" refused: the car features can't work, so show them off
            if (!CarVoice.hasBtPermission(this)) {
                findViewById<Switch>(R.id.switchCarDua).isChecked = false
                findViewById<Switch>(R.id.switchCarAdhkar).isChecked = false
                Toast.makeText(this, L.t("نحتاج إذن «الأجهزة القريبة» لنعرف أن الجوال اتصل بالسيارة",
                    "We need the \"Nearby devices\" permission to know the phone connected to the car"), Toast.LENGTH_LONG).show()
            }
            return
        }
        refresh()
        updateAlertBanner()
        checkAlerts()
    }

    // ---- Alerts need: notifications allowed + exact time allowed (Android 12 and newer) ----

    private fun notifOk(): Boolean =
        try { androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled() } catch (_: Exception) { true }

    /** The button on the main screen shows what is missing, and hides when all is fine. */
    private fun updateAlertBanner() {
        val tv = btnExact as? TextView ?: return
        val on = Prefs.alertsOn(this)
        when {
            on && !notifOk() -> {
                tv.tag = "notif"
                tv.text = L.t("⚠️ الإشعارات مغلقة، فلن يصلك تنبيه الأذان. اضغط هنا لفتحها",
                    "⚠️ Notifications are off, so you will not get adhan alerts. Tap here to turn them on")
                tv.visibility = View.VISIBLE
            }
            on && !Alerts.canExact(this) -> {
                tv.tag = "exact"
                tv.text = L.t("اسمح بالتنبيه في الوقت الدقيق", "Allow exact-time alerts")
                tv.visibility = View.VISIBLE
            }
            else -> tv.visibility = View.GONE
        }
    }

    /** Explain in a short message what is missing. Asks again only after 3 days. */
    private fun checkAlerts() {
        if (!Prefs.alertsOn(this) || isFinishing) return
        val sp = getSharedPreferences("ui", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val wait = 3L * 24 * 60 * 60 * 1000
        if (!notifOk()) {
            if (now - sp.getLong("notifAsked", 0) < wait) return
            sp.edit().putLong("notifAsked", now).apply()
            AlertDialog.Builder(this)
                .setTitle(L.t("الإشعارات مغلقة", "Notifications are off"))
                .setMessage(L.t(
                    "بدون الإشعارات لن يصلك تنبيه الأذان ولا تنبيه الإقامة.\n\nافتح الإعدادات واسمح بالإشعارات لتطبيق أقرب مسجد.",
                    "Without notifications you will not get the adhan and iqama alerts.\n\nOpen Settings and allow notifications for Aqrab Masjid."))
                .setPositiveButton(L.t("افتح الإعدادات", "Open Settings")) { _, _ -> openNotifSettings() }
                .setNegativeButton(L.t("لاحقاً", "Later"), null)
                .show()
            return
        }
        if (!Alerts.canExact(this)) {
            if (now - sp.getLong("exactAsked", 0) < wait) return
            sp.edit().putLong("exactAsked", now).apply()
            AlertDialog.Builder(this)
                .setTitle(L.t("التنبيه في وقته", "Alerts on time"))
                .setMessage(L.t(
                    "حتى يصل تنبيه الأذان في وقته بالضبط بدون تأخير، اسمح للتطبيق بـ «المنبّهات والتذكيرات».\n\nفي الصفحة التالية: فعّل الزر، ثم ارجع للتطبيق.",
                    "So the adhan alert comes exactly on time, with no delay, allow the app to use \"Alarms & reminders\".\n\nOn the next page: turn the switch on, then come back to the app."))
                .setPositiveButton(L.t("اسمح", "Allow")) { _, _ -> openExactSettings() }
                .setNegativeButton(L.t("لاحقاً", "Later"), null)
                .show()
            return
        }
        // «صامت عند الإقامة» is on but the phone does not let the app make it fully silent: ask here too
        if (Silent.anyOn(this) && !Silent.hasDnd(this)) {
            if (now - sp.getLong("dndAsked", 0) < wait) return
            sp.edit().putLong("dndAsked", now).apply()
            AlertDialog.Builder(this).setTitle(L.t("صامت عند الإقامة", "Silent at iqama"))
                .setMessage(L.t("للصامت الكامل: اسمح بـ«عدم الإزعاج» (الآن: اهتزاز فقط)", "⚠️ For full silent: allow \"Do not disturb\" (now: vibrate only)"))
                .setPositiveButton(L.t("افتح الإعدادات", "Open Settings")) { _, _ ->
                    try { startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) } catch (_: Exception) {} }
                .setNegativeButton(L.t("لاحقاً", "Later"), null).show()
            return
        }
        // Pop-up alerts: on Xiaomi, Oppo, Vivo, Huawei… «الإشعارات العائمة» is off by default,
        // and a user may have lowered the alert channel. Ask once (again after 30 days) to turn it on.
        val brand = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
        val oem = listOf("xiaomi", "redmi", "poco", "oppo", "realme", "vivo", "huawei", "honor", "oneplus", "tecno", "infinix").any { brand.contains(it) }
        val low = try {
            val nm = getSystemService(android.app.NotificationManager::class.java)
            Build.VERSION.SDK_INT >= 26 && nm.notificationChannels.any { it.id.startsWith("prayer_") &&
                it.importance in 1 until android.app.NotificationManager.IMPORTANCE_HIGH && !it.id.startsWith("prayer_silent") }
        } catch (_: Exception) { false }
        if ((oem || low) && now - sp.getLong("popAsked", 0) > 30L * 24 * 60 * 60 * 1000) {
            sp.edit().putLong("popAsked", now).apply()
            AlertDialog.Builder(this)
                .setTitle(L.t("اجعل التنبيه يظهر أعلى الشاشة", "Make alerts pop up"))
                .setMessage(L.t(
                    "حتى يظهر تنبيه الأذان والإقامة أعلى الشاشة ويلفت انتباهك:\n\nفي الصفحة التالية افتح «تنبيه الصلاة» وفعّل «الإشعارات العائمة» أو «الظهور على الشاشة» (Pop-up / Floating).",
                    "So the adhan and iqama alerts show at the top of the screen:\n\nOn the next page open \"Prayer alerts\" and turn on \"Floating\" or \"Pop on screen\"."))
                .setPositiveButton(L.t("افتح الإعدادات", "Open Settings")) { _, _ -> openNotifSettings() }
                .setNegativeButton(L.t("لاحقاً", "Later"), null)
                .show()
        }
    }

    private fun openNotifSettings() {
        val i = if (Build.VERSION.SDK_INT >= 26)
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        try { startActivity(i) } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
        }
    }

    private fun openExactSettings() {
        if (Build.VERSION.SDK_INT < 31) return
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
        }
    }

    private fun refresh() {
        tvStatus.text = L.t("جاري تحديد موقعك...", "Finding your location...")
        LocationHelper.get(this) { loc ->
            if (loc == null) {
                // No default city: the user picks the place on the map
                tvStatus.text = L.t("ما قدرنا نحدد موقعك. فعّل الموقع (GPS)، أو اضغط هنا لتحديده على الخريطة 📍",
                    "We could not get your location. Turn on location (GPS), or tap here to choose it on the map 📍")
                tvStatus.setOnClickListener { startActivity(MapPickActivity.intent(this)) }
                return@get
            }
            // Get the nearby mosques ready now, so «أقرب مسجد» opens fast
            MosqueRepo.nearby(this, loc.first, loc.second) { l -> if (!l.isNullOrEmpty()) RouteTimes.warm(loc.first, loc.second, l.take(10)) }
            tvStatus.text = ""
            tvStatus.setOnClickListener(null)
            renderTimes()
            Alerts.scheduleNext(this)
            PrayerWidgets.updateAll(this)
            autoTour(1500)   // the first-open guide waits for the location
        }
    }

    // ---------- 26 Dec 2026: no location yet = the prayer card shows the location button and the main cities ----------
    private var needBox: LinearLayout? = null

    private fun showNeed(on: Boolean) {
        if (!on && needBox == null) return
        findViewById<View>(R.id.heroRow).visibility = if (on) View.GONE else View.VISIBLE
        if (!on) { (needBox?.parent as? ViewGroup)?.removeView(needBox); needBox = null; fitCard(); return }
        if (needBox != null) return
        val gold = 0xFFF6D46B.toInt(); val dark = 0xFF2A1E00.toInt()
        fun words(s: String, size: Float, color: Int, bold: Boolean = true) = TextView(this).apply {
            text = s; textSize = size; setTextColor(color); gravity = android.view.Gravity.CENTER
            if (bold) setTypeface(typeface, Typeface.BOLD) }
        fun btn(s: String, size: Float, fill: Int, color: Int, line: Int, tap: () -> Unit) = words(s, size, color).apply {
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(fill); setStroke(dp(1), line) }
            maxLines = 2; setPadding(dp(4), dp(4), dp(4), dp(4)); minHeight = dp(48)
            isClickable = true; isFocusable = true; setOnClickListener { tap() } }
        val full = ViewGroup.LayoutParams.MATCH_PARENT; val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(20), dp(18), dp(20)) }
        // The mushaf and Qibla buttons stay in their places
        fun icon(res: Int, label: String, ga: String, to: Class<*>) = android.widget.ImageView(this).apply {
            setImageResource(res); scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setPadding(dp(6), dp(6), dp(6), dp(6)); contentDescription = label
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(13).toFloat(); setColor(0x33000000); setStroke(dp(1), 0x99F6D46B.toInt()) }
            setOnClickListener { Ga.ev(this@MainActivity, "main", ga, "tap"); startActivity(Intent(this@MainActivity, to)) } }
        box.clipChildren = false; box.clipToPadding = false
        box.addView(LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; clipChildren = false
            addView(icon(R.drawable.mi_quran, L.t("القرآن الكريم", "Holy Quran"), "card_quran", QuranActivity::class.java), bigIcon())
            addView(words(L.t("حدد موقعك لعرض مواقيت الصلاة واتجاه القبلة", "Choose your location to see prayer times 📍"), 17f, Color.WHITE),
                LinearLayout.LayoutParams(0, wrap, 1f).also { it.marginStart = dp(6); it.marginEnd = dp(6) })
            addView(icon(R.drawable.ic_card_qibla, L.t("القبلة", "Qibla"), "card_qibla", QiblaActivity::class.java), bigIcon()) })
        box.addView(btn(L.t("استخدم موقع جوالي", "Use my phone location"), 18f, gold, dark, gold) { usePhoneLocation() },
            LinearLayout.LayoutParams(full, wrap).also { it.topMargin = dp(12) })
        box.addView(words(L.t("أو اختر مدينتك", "Or choose your city"), 15f, 0xFFFFF1C9.toInt(), false),
            LinearLayout.LayoutParams(full, wrap).also { it.topMargin = dp(12); it.bottomMargin = dp(4) })
        val cells = QUICK_CITIES.map { c -> btn(if (L.rtl) c.ar else c.en, 15f, 0x66041A13, Color.WHITE, gold) {
            Ga.ev(this, "main", "city_quick", c.en)
            LocationHelper.saveManual(this, c.lat, c.lng)   // like a place from the map: the phone location replaces it when it works
            renderTimes(); refresh() } } +
            btn(L.t("مدينة أخرى", "Other city"), 15f, Color.TRANSPARENT, gold, gold) { startActivity(MapPickActivity.intent(this)) }
        for (three in cells.chunked(3)) box.addView(LinearLayout(this).apply { isBaselineAligned = false
            for (v in three) addView(v, LinearLayout.LayoutParams(0, dp(48), 1f).also { it.setMargins(dp(4), dp(4), dp(4), dp(4)) }) })
        findViewById<android.widget.FrameLayout>(R.id.hero).addView(box, android.widget.FrameLayout.LayoutParams(full, wrap))
        needBox = box
        fitCard()
    }

    /** The card height again: fixed for the prayer card, as tall as needed for the city buttons. */
    private fun fitCard() {
        settling = needBox == null
        setMode(getSharedPreferences("ui", MODE_PRIVATE).getBoolean("drive", true))
        if (!settling) return
        // Start with a small prayer name and measure it when the card has its normal height again (else the card stays too tall)
        tvHeroName.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(29).toFloat())
        tvHeroAdhan.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(25).toFloat())
        tvHeroName.postDelayed({ settling = false; sizeHeroName() }, 400)
    }
    private var settling = false

    private class City(val ar: String, val en: String, val lat: Double, val lng: Double)
    private val QUICK_CITIES = listOf(City("الرياض", "Riyadh", 24.7136, 46.6753), City("جدة", "Jeddah", 21.5433, 39.1728),
        City("مكة المكرمة", "Makkah", 21.4225, 39.8262), City("المدينة المنورة", "Madinah", 24.4672, 39.6111), City("الدمام", "Dammam", 26.4207, 50.0888))

    /** Permission first, then GPS on. When the phone will not ask again, open the right settings page. */
    private fun usePhoneLocation() {
        Ga.ev(this, "main", "phone_location", "tap")
        val fine = Manifest.permission.ACCESS_FINE_LOCATION
        if (!LocationHelper.hasPermission(this)) {
            if (shouldShowRequestPermissionRationale(fine)) { askPermissions(); return }
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
            return
        }
        val lm = getSystemService(LOCATION_SERVICE) as? android.location.LocationManager
        if (lm != null && !androidx.core.location.LocationManagerCompat.isLocationEnabled(lm)) {
            try { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } catch (_: Exception) {}
            return
        }
        refresh()
    }

    private fun renderTimes() {
        // Calendar section: the month table, shown directly (no need to open it)
        val calKey = L.lang + "|" + PrayerCalc.hijriAdj + "|" + calMonth.timeInMillis + "|" + java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR)
        if (calKey != lastCalKey) { lastCalKey = calKey; fillCalendar() }
        val (lat, lng) = Prefs.location(this) ?: run {
            showNeed(true); drawTop()
            ring.visibility = View.GONE
            return
        }
        showNeed(false)
        val now = System.currentTimeMillis()
        val day = PrayerCalc.day(this, lat, lng, now)
        val st = PrayerCalc.status(this, lat, lng, now)

        tvHijri.text = PrayerCalc.hijriText(now) + if (day.ramadan) L.t(" · رمضان", " · Ramadan") else ""
        tvWeekday.text = java.text.SimpleDateFormat("EEEE", L.locale).format(java.util.Date(now))
        tvClock.text = PrayerCalc.fmtTime(now)
        drawTop()   // new day, or the city name was found
        tvGregorian.text = java.text.SimpleDateFormat("d MMMM yyyy", L.locale).format(java.util.Date(now)) + L.t(" م", "")
        // Qirat (Riyadh funerals and cemeteries): only for people in Riyadh (about 70 km from the center)
        val inRiyadh = MosqueRepo.distanceKm(lat, lng, 24.7136, 46.6753) <= 70
        rajhiBtn?.visibility = if (inRiyadh) View.VISIBLE else View.GONE
        fillHero(lat, lng, now)
        fillRamadan(lat, lng, now, day.ramadan)
        reminderBtn.text = PrayerReminders.ayah(st.time.prayer)
        tvMethod.text = java.text.SimpleDateFormat("d MMMM yyyy", L.locale).format(java.util.Date(now)) + L.t(" م", "") + "\n" +
            L.t("طريقة الحساب المعتمدة: ${day.methodName}", "Calculation method: ${day.methodName}")

        // Rebuild the table only when something in it changed (saves battery)
        val city = Prefs.city(this, lat, lng)
        // After prayer at a mosque: ask once to rate it
        MosqueRate.maybeAsk(this, lat, lng, day.list.map { it.adhan })
        // Arrows above the table: show another day (the top prayer card always stays on today)
        val vNow = now + dayOff * 86_400_000L
        val vDay = if (dayOff == 0) day else PrayerCalc.day(this, lat, lng, vNow)
        val tableKey = "d$dayOff|" + L.lang + "|" + city + "|" + Prefs.manualCity(this) + "|" + st.time.prayer + "|" + Prefs.locationTime(this) + "|" + day.list.joinToString { "${p(it)}" } + "|w" + Weather.ver + Weather.mode(this)
        // Temperature next to each prayer: download in the background, then redraw the table
        Weather.refresh(this, lat, lng) { runOnUiThread { lastTableKey = ""; renderTimes() } }
        if (tableKey == lastTableKey && layoutTimes.childCount > 0) return
        lastTableKey = tableKey
        layoutTimes.removeAllViews()
        // Title: the city the times are for — one modern pill: pin, city name, round pen button
        layoutTimes.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                setPaddingRelative(dp(14), dp(6), dp(6), dp(6))
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(999).toFloat(); setColor(Color.parseColor("#1FC9A227"))
                    setStroke(dp(1), Color.parseColor("#80C9A227")) }
                isClickable = true; setOnClickListener { cityDialog() }   // tap anywhere to change the city
                contentDescription = L.t("غيّر المدينة", "Change city")
                addView(android.widget.ImageView(this@MainActivity).apply {
                    setImageResource(R.drawable.ic_pin)
                    imageTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.jami_gold))
                }, LinearLayout.LayoutParams(dp(20), dp(20)))
                addView(TextView(this@MainActivity).apply {
                    text = city ?: L.t("لم نعرف اسم مكانك", "Place name not found")
                    textSize = 18f; maxLines = 1
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(getColor(R.color.title_text))
                    setPadding(dp(8), 0, dp(10), 0)
                })
                addView(android.widget.ImageView(this@MainActivity).apply {
                    setImageResource(R.drawable.ic_edit)
                    imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#0B3D2E"))
                    setPadding(dp(7), dp(7), dp(7), dp(7))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Color.parseColor("#C9A227")) }
                }, LinearLayout.LayoutParams(dp(32), dp(32)))
            })
            setPadding(0, 0, 0, dp(4))
        })
        // Last location update + button to update now
        layoutTimes.addView(TextView(this).apply {
            val at = Prefs.locationTime(this@MainActivity)
            val whenTxt = if (at <= 0) "" else {
                val d = java.util.Date(at)
                val today = android.text.format.DateUtils.isToday(at)
                (if (today) L.t("اليوم", "today") else java.text.SimpleDateFormat("d MMM", L.locale).format(d)) + " " + PrayerCalc.fmtTime(at)
            }
            text = (if (whenTxt.isNotEmpty()) L.t("🕒 آخر تحديث للموقع: ", "🕒 Location updated: ") + whenTxt + "   " else "") +
                L.t("حدّث موقعي", "Update my location")
            textSize = 14f
            setTextColor(getColor(R.color.text_primary))
            gravity = android.view.Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(10))
            isClickable = true
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { refresh() }
            if (Prefs.manualCity(this@MainActivity) != null) visibility = View.GONE
        })
        // City chosen by hand: a clear warning, and a way back to the phone location
        val man = Prefs.manualCity(this)
        if (man != null) layoutTimes.addView(TextView(this).apply {
            text = L.t("⚠️ مدينة مختارة يدويًا: $man\n📍 اضغط هنا للرجوع لموقعي الحالي", "⚠️ City chosen by hand: $man\n📍 Tap here to go back to my location")
            textSize = 14f; gravity = android.view.Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.parseColor("#E67E22"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(12).toFloat(); setColor(Color.parseColor("#26E67E22")); setStroke(dp(1), Color.parseColor("#99E67E22")) }
            isClickable = true
            setOnClickListener { Prefs.setManual(this@MainActivity, null, null); lastTableKey = ""; refresh() }
        }, LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = dp(8) })
        layoutTimes.addView(dayNav(vNow), LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = dp(6) })
        layoutTimes.addView(row(L.t("الصلاة", "Prayer"), L.t("الأذان", "Adhan"), L.t("الإقامة", "Iqama"), header = true, highlight = false))
        for (p in vDay.list) {
            layoutTimes.addView(
                row(p.pname, PrayerCalc.fmtTime(p.adhan), PrayerCalc.fmtTime(p.iqama),
                    header = false, highlight = dayOff == 0 && p.prayer == st.time.prayer, temp = if (dayOff in -7..7) Weather.at(this, p.adhan) else "")
            )
            // One row after Fajr: sunrise under adhan, Duha under iqama (tap to change Duha minutes)
            if (p.prayer == Prayer.FAJR && Gentle.duhaRow(this)) {
                val sr = PrayerCalc.sunrise(this, lat, lng, p.adhan)
                layoutTimes.addView(row(L.t("الشروق / الضحى", "Sunrise / Duha"), PrayerCalc.fmtTime(sr),
                    PrayerCalc.fmtTime(sr + Gentle.duhaMin(this) * 60_000L), header = false, highlight = false).apply {
                    setOnClickListener {
                        val opts = intArrayOf(15, 20, 25, 30)
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(L.t("الضحى بعد الشروق بـ", "Duha after sunrise by"))
                            .setSingleChoiceItems(opts.map { L.t("$it دقيقة", "$it min") }.toTypedArray(), opts.indexOf(Gentle.duhaMin(this@MainActivity))) { d, i ->
                                Gentle.setDuhaMin(this@MainActivity, opts[i]); Gentle.schedule(this@MainActivity); d.dismiss(); recreate()
                            }.show()
                    }
                })
            }
        }
        // Hijri date, Gregorian date, then the calculation method (before the iqama button)
        fun dateLine(t: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
            text = t; textSize = size; gravity = android.view.Gravity.CENTER
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(color))
        }
        layoutTimes.addView(dateLine(PrayerCalc.hijriText(vNow), 16f, R.color.title_text, true), LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
        layoutTimes.addView(dateLine(java.text.SimpleDateFormat("EEEE d MMMM yyyy", L.locale).format(java.util.Date(vNow)) + L.t(" م", ""), 15f, R.color.text_primary, true))
        // Method, temperature, iqama and alerts are now inside «إعدادات الصلاة والتنبيهات» (10 Dec 2026)
        methodNameNow = day.methodName; methodTv?.text = methodNameNow
        // Everything about prayer and alerts, on its own page
        prayerPill = iconPill(R.drawable.ic_sliders, L.t("تنبيهات الصلاة", "Prayer alerts")) { openSettingsCard() }
        layoutTimes.addView(prayerPill, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
    }

    /** Row above the prayer table: previous day, the day shown (tap = back to today), next day. */
    private fun dayNav(vNow: Long) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
        fun btn(t: String, d: Int) = TextView(this@MainActivity).apply {
            text = t; textSize = 15f; gravity = android.view.Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.title_text))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(999).toFloat(); setColor(Color.parseColor("#1FC9A227")); setStroke(dp(1), Color.parseColor("#C9A227")) }
            isClickable = true
            setOnClickListener { dayOff = (dayOff + d).coerceIn(-366, 366); lastTableKey = ""; renderTimes() }
        }
        // Row is right-to-left in Arabic, so "previous" sits on the right
        addView(btn(L.t("السابق", "Previous"), -1))
        addView(TextView(this@MainActivity).apply {
            val d = java.text.SimpleDateFormat("EEEE d MMMM", L.locale).format(java.util.Date(vNow))
            text = if (dayOff == 0) L.t("اليوم", "Today") + "\n" + d else d + "\n" + L.t("↺ ارجع لليوم", "↺ Back to today")
            textSize = 14f; gravity = android.view.Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(if (dayOff == 0) R.color.text_primary else R.color.title_text))
            isClickable = dayOff != 0
            setOnClickListener { if (dayOff != 0) { dayOff = 0; lastTableKey = ""; renderTimes() } }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(btn(L.t("التالي", "Next"), 1))
    }

    /** Modern button: a line icon in a round green badge, then the words (centered together). */
    private fun iconPill(icon: Int, label: String, click: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setBackgroundResource(R.drawable.bg_station_idle)
        isClickable = true; setOnClickListener { click() }
        contentDescription = label
        addView(android.widget.ImageView(this@MainActivity).apply {
            setImageResource(icon)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setPadding(dp(7), dp(7), dp(7), dp(7))
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(getColor(R.color.green)) }
        }, LinearLayout.LayoutParams(dp(34), dp(34)))
        addView(TextView(this@MainActivity).apply {
            text = label; textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.title_text))
            setPaddingRelative(dp(10), 0, 0, 0)
        })
    }

    /** Calendar section on the main screen: the month table, then a «أدوات التقويم» button. */
    private val calBox: LinearLayout by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }
    private val calMonth = java.util.Calendar.getInstance().apply { set(java.util.Calendar.DAY_OF_MONTH, 1); set(java.util.Calendar.HOUR_OF_DAY, 12) }
    private var lastCalKey = ""
    private fun fillCalendar() {
        calBox.removeAllViews()
        calBox.addView(MonthGrid.build(this, calMonth) { lastCalKey = ""; renderTimes() })
        calBox.addView(iconPill(R.drawable.ic_sliders, L.t("أدوات التقويم", "Calendar tools")) {
            startActivity(Intent(this@MainActivity, CalendarActivity::class.java))
        }, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
        // «إعدادات وتنبيهات التقويم» is now inside «أدوات التقويم» (19 Dec 2026)
    }

    /** Prayer settings and alerts page (made in [orderHome], shown full screen). */
    private var methodNameNow = ""
    private var alertsPanel: AlertsPanel? = null
    private var alertsMain: (Boolean) -> Unit = { Prefs.setAlerts(this, it) }
    /** «مساعد التنبيهات»: one question at a time. First open: [then] goes on with the guide. */
    private fun alertWizard(first: Boolean, then: () -> Unit) = AlertWizard(this, first, { alertsMain(it) }, { alertsPanel?.build(); updateAlertBanner() }) { full ->
        then()
        if (!first && Prefs.alertsOn(this) && !notifOk()) askPermissions()
        if (full) { if (getSharedPreferences("ui", MODE_PRIVATE).getBoolean("drive", true)) setMode(false)
            timesCard?.let { if (it.box.visibility != View.VISIBLE) accOpen(it, true) }
            if (prayerPage.visibility != View.VISIBLE) openSettingsCard()
            // The card is still opening: go down to the alerts once it has its size
            prayerPage.postDelayed({ if (!isFinishing && prayerPage.isShown) { val r = android.graphics.Rect(); prayerPage.getDrawingRect(r)
                rootSv.offsetDescendantRectToMyCoords(prayerPage, r); rootSv.smoothScrollTo(0, (r.top - dp(34)).coerceAtLeast(0)) } }, 500) }
    }.show()
    private var silentPanel: SilentPanel? = null
    private var suhoorShow: () -> Unit = {}
    private var methodTv: TextView? = null
    private val prayerPage: LinearLayout by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(8)) } }
    /** «إعدادات وتنبيهات التقويم» and «الإعدادات» (look, temperature, screen, car): their own cards. */
    private val calSetPage: LinearLayout by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(8)) } }
    private val lookPage: LinearLayout by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(8)) } }
    /** «تنبيهات الصلاة» is inside the prayer times card (18 Dec 2026): the button shows or hides it. */
    private var prayerPill: View? = null
    private var timesCard: AccCard? = null
    private fun openSettingsCard() {
        methodTv?.text = methodNameNow
        togglePage(prayerPage)
    }
    private fun togglePage(page: View) {
        val show = page.visibility != View.VISIBLE
        page.visibility = if (show) View.VISIBLE else View.GONE
        if (show) page.post { (page.parent?.parent as? android.widget.ScrollView)?.smoothScrollTo(0, page.top) }
    }

    /** Change the city by hand: search by name, then pick from the list. */
    private fun cityDialog() {
        val input = android.widget.EditText(this).apply {
            hint = L.t("اكتب اسم المدينة", "Type a city name"); setSingleLine(); setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0) }
        box.addView(TextView(this).apply {
            text = L.t("⚠️ المواقيت ستُحسب للمدينة التي تختارها، لا لموقعك الحالي.", "⚠️ Times will be for the city you choose, not where you are now.")
            textSize = 14f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#E67E22")); setPadding(0, 0, 0, dp(8))
        })
        box.addView(input)
        AlertDialog.Builder(this)
            .setTitle(L.t("غيّر المدينة", "Change city"))
            .setView(box)
            .setPositiveButton(L.t("بحث", "Search")) { _, _ -> searchCity(input.text.toString().trim()) }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null)
            .show()
    }

    private fun searchCity(q: String) {
        if (q.length < 2) return
        val app = applicationContext
        Thread {
            val found = try {
                @Suppress("DEPRECATION")
                android.location.Geocoder(app, L.locale).getFromLocationName(q, 6) ?: emptyList()
            } catch (_: Exception) { emptyList() }
            runOnUiThread {
                if (found.isEmpty()) {
                    Toast.makeText(this, L.t("لا توجد نتائج. تأكد من الإنترنت", "No results. Check the internet"), Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                val names = found.map { a -> listOfNotNull(a.locality ?: a.featureName, a.adminArea, a.countryName).distinct().joinToString("، ") }
                AlertDialog.Builder(this)
                    .setTitle(L.t("اختر المدينة", "Choose the city"))
                    .setItems(names.toTypedArray()) { _, i -> useCity(found[i].latitude, found[i].longitude, names[i]) }
                    .setNegativeButton(L.t("إلغاء", "Cancel"), null)
                    .show()
            }
        }.start()
    }

    private fun useCity(lat: Double, lng: Double, name: String) {
        val app = applicationContext
        Thread {
            // The city's time zone, so its times show in its own clock
            val tz = try {
                val c = java.net.URL("https://timeapi.io/api/timezone/coordinate?latitude=$lat&longitude=$lng").openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                val body = c.inputStream.bufferedReader().readText()
                org.json.JSONObject(body).optString("timeZone").ifBlank { null }
            } catch (_: Exception) { null }
            runOnUiThread {
                LocationHelper.saveManual(app, lat, lng)
                Prefs.setManual(app, name, tz)
                Prefs.saveCity(app, name, name, lat, lng)
                lastTableKey = ""; renderTimes(); Alerts.scheduleNext(this)
                Toast.makeText(this, L.t("تم الحفظ", "Saved"), Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    /** User can choose the calculation method and add or remove minutes for each time. */
    private fun calcDialog() {
        val loc = Prefs.location(this) ?: run {
            Toast.makeText(this, L.t("حدد موقعك أولًا", "Choose your location first"), Toast.LENGTH_LONG).show()
            startActivity(MapPickActivity.intent(this))
            return
        }
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(18), dp(8), dp(18), 0)
        // Warning
        box.addView(TextView(this).apply {
            text = L.t("⚠️ تنبيه: المواقيت الافتراضية محسوبة حسب طريقة بلدك، ولا تقع أي مسؤولية على التطبيق في حال تغييرها.",
                "⚠️ Note: the default times use your country's method. The app is not responsible if you change them.")
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(android.graphics.Color.parseColor("#C0392B"))
            setPadding(0, 0, 0, dp(10))
        })
        // Method
        val ck = PrayerCalc.countryKey(this, loc.first, loc.second)
        val keys = listOf<String?>(null) + PrayerCalc.METHODS.map { it.key }
        val names = listOf(L.t("حسب بلدك: ", "Your country: ") + PrayerCalc.calcName(ck)) + PrayerCalc.METHODS.map { L.t(it.ar, it.en) }
        val spin = android.widget.Spinner(this)
        spin.adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        spin.setSelection(keys.indexOf(Prefs.calcMethod(this)).coerceAtLeast(0))
        box.addView(TextView(this).apply { text = L.t("طريقة الحساب", "Calculation method"); textSize = 15f; setTypeface(typeface, android.graphics.Typeface.BOLD) })
        box.addView(spin)
        // Minutes (+ / -) for each time
        box.addView(TextView(this).apply {
            text = L.t("زيادة أو نقص دقائق", "Add or remove minutes"); textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, dp(12), 0, 0)
        })
        val times = listOf("fajr" to L.t("الفجر", "Fajr"), "sunrise" to L.t("الشروق", "Sunrise"), "dhuhr" to L.t("الظهر", "Dhuhr"),
            "asr" to L.t("العصر", "Asr"), "maghrib" to L.t("المغرب", "Maghrib"), "isha" to L.t("العشاء", "Isha"))
        val vals = (-30..30).map { if (it > 0) "+$it" else "$it" }.toTypedArray()
        val pickers = mutableMapOf<String, NumberPicker>()
        for ((k, n) in times) {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.addView(TextView(this).apply { text = L.t("$n (دقيقة)", "$n (min)"); textSize = 16f },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val np = NumberPicker(this)
            np.minValue = 0; np.maxValue = 60; np.displayedValues = vals
            np.value = Prefs.adj(this, k) + 30
            np.wrapSelectorWheel = false
            r.addView(np)
            pickers[k] = np
            box.addView(r)
        }
        val scroll = android.widget.ScrollView(this).apply { addView(box) }
        AlertDialog.Builder(this)
            .setTitle(L.t("طريقة الحساب", "Calculation method"))
            .setView(scroll)
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ ->
                Prefs.setCalcMethod(this, keys[spin.selectedItemPosition])
                pickers.forEach { (k, np) -> Prefs.setAdj(this, k, np.value - 30) }
                lastTableKey = ""
                renderTimes(); Alerts.scheduleNext(this); alertsPanel?.build()
                Toast.makeText(this, L.t("تم الحفظ", "Saved"), Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(L.t("الافتراضي", "Default")) { _, _ ->
                Prefs.setCalcMethod(this, null)
                times.forEach { (k, _) -> Prefs.setAdj(this, k, 0) }
                lastTableKey = ""
                renderTimes(); Alerts.scheduleNext(this)
            }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null)
            .show()
    }

    private var lastTableKey = ""
    /** Prayer table: days before (-) or after (+) today, changed by the arrows above the table */
    private var dayOff = 0
    private fun p(t: PrayerTime) = "${t.prayer}:${t.adhan}:${t.iqama}"

    /**
     * Prayer card: name, adhan and iqama times.
     * The ring shows only in the last 30 min before adhan (gold) and between adhan and iqama (green).
     */
    private lateinit var tvCountdown: TextView
    private var heroNewDone = false
    private var cdRed: Boolean? = null

    /** Build the new card once: name and time in one row, countdown box under them. */
    private fun heroNewCard() {
        if (heroNewDone) return
        heroNewDone = true
        val info = findViewById<LinearLayout>(R.id.heroInfo)
        (tvHeroName.parent as? ViewGroup)?.removeView(tvHeroName)
        (tvHeroAdhan.parent as? ViewGroup)?.removeView(tvHeroAdhan)
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val nameRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER }
        nameRow.addView(tvHeroName, LinearLayout.LayoutParams(wrap, wrap))
        nameRow.addView(View(this).apply { setBackgroundColor(0x80F6D46B.toInt()) },
            LinearLayout.LayoutParams(dp(2), ViewGroup.LayoutParams.MATCH_PARENT).also { it.marginStart = dp(16); it.marginEnd = dp(16) })
        nameRow.addView(tvHeroAdhan, LinearLayout.LayoutParams(wrap, wrap))
        tvHeroAdhan.textDirection = View.TEXT_DIRECTION_LTR
        tvHeroName.setTextColor(Color.WHITE)
        tvHeroAdhan.setTextColor(0xFFF6D46B.toInt())
        info.addView(nameRow, 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, wrap).also { it.topMargin = dp(10) })
        tvCountdown = TextView(this).apply {
            gravity = android.view.Gravity.CENTER; textSize = 21f; maxLines = 2
            setLineSpacing(dp(5).toFloat(), 1f)   // the words must not touch the clock under them
            typeface = tvHeroLabel.typeface; setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            // 31 Dec 2026: tap = prayer table opens (same as the city button); tap again = it closes
            setOnClickListener { countdownTap() }
        }
        // Countdown box with a gold mic button beside it: one tap opens الباقيات الصالحات with the mic on
        val cdRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        cdRow.addView(tvCountdown, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        cdRow.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_mic_gold); scaleType = android.widget.ImageView.ScaleType.CENTER
            contentDescription = L.t("الباقيات الصالحات بالمايك", "Al-Baqiyat with mic")
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFFF6D46B.toInt(), 0xFFD4A537.toInt())).apply { cornerRadius = dp(12).toFloat(); setStroke(dp(2), 0xFFF6D46B.toInt()) }
            setOnClickListener { Ga.ev(this@MainActivity, "main", "mic_baqiyat", "tap")
                startActivity(Intent(this@MainActivity, BaqiyatActivity::class.java).putExtra("mic", true)) }
        }, LinearLayout.LayoutParams(dp(54), ViewGroup.LayoutParams.MATCH_PARENT).also { it.marginStart = dp(8) })
        info.addView(cdRow, 2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, wrap).also { it.topMargin = dp(14) })
        tvHeroLabel.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(12).toFloat(); setColor(0x33000000); setStroke(dp(2), 0xB3F6D46B.toInt()) }
        tvHeroLabel.setPadding(dp(14), dp(4), dp(14), dp(4))
        tvHeroLabel.setTextColor(0xFFFFF1C9.toInt())
        tvIqamaLeft.visibility = View.GONE
        // 24 Dec 2026: the label between two small gold buttons: last mushaf page (right, under the date), Qibla (left, under the city)
        fun cardBtn(icon: Int, label: String, ga: String, to: Class<*>) = android.widget.ImageView(this).apply {
            setImageResource(icon); scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setPadding(dp(6), dp(6), dp(6), dp(6)); contentDescription = label
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(13).toFloat(); setColor(0x33000000); setStroke(dp(1), 0x99F6D46B.toInt()) }
            setOnClickListener { Ga.ev(this@MainActivity, "main", ga, "tap"); startActivity(Intent(this@MainActivity, to)) }
        }
        info.removeView(tvHeroLabel)
        val mid = android.widget.FrameLayout(this)
        mid.addView(tvHeroLabel, android.widget.FrameLayout.LayoutParams(wrap, wrap, android.view.Gravity.CENTER))
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL; clipChildren = false; clipToPadding = false }
        info.clipChildren = false; info.clipToPadding = false
        top.addView(cardBtn(R.drawable.mi_quran, L.t("القرآن الكريم", "Holy Quran"), "card_quran", QuranActivity::class.java), bigIcon())
        top.addView(mid, LinearLayout.LayoutParams(0, wrap, 1f))
        top.addView(cardBtn(R.drawable.ic_card_qibla, L.t("القبلة", "Qibla"), "card_qibla", QiblaActivity::class.java), bigIcon())
        info.addView(top, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, wrap))
        tvHeroLabel.maxLines = 1
        // First layout, or the screen turned: fit the texts to the new width
        info.addOnLayoutChangeListener { v, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) v.post { fitCardText() } }
        cdStyle(false)
    }

    /** 29 Dec 2026: Quran and Qibla in the card: 54 dp with a 42 dp picture; the -5 dp margin keeps the place of the texts. */
    private fun bigIcon() = LinearLayout.LayoutParams(dp(54), dp(54)).also { it.setMargins(-dp(5), -dp(5), -dp(5), -dp(5)) }

    /** Countdown box: white before adhan, red after adhan. */
    private fun cdStyle(red: Boolean) {
        if (cdRed == red) return
        cdRed = red
        tvCountdown.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (red) 0x2EAA141E else 0x14FFFFFF)
            setStroke(dp(2), if (red) 0xFFFF5A5F.toInt() else 0x99F6D46B.toInt())
        }
        tvCountdown.setTextColor(if (red) 0xFFFF4D4F.toInt() else Color.WHITE)
    }

    private var heroNameBig = false
    private var heroLayoutHook: View.OnLayoutChangeListener? = null

    /** Prayer name size: fills the card width when there is no ring, normal size with the ring. */
    private fun sizeHeroName() {
        if (needBox != null || settling) return   // city buttons in the card, or the card is changing its height
        if (heroNewDone) {
            val info = findViewById<View>(R.id.heroInfo)
            val avail = info.width.toFloat() - dp(40)
            if (avail <= 0) { tvHeroName.post { sizeHeroName() }; return }
            val pn = android.graphics.Paint(tvHeroName.paint).also { it.textSize = dp(58).toFloat() }
            val pt = android.graphics.Paint(tvHeroAdhan.paint).also { it.textSize = dp(50).toFloat() }
            val w = pn.measureText(tvHeroName.text.toString()) + pt.measureText(tvHeroAdhan.text.toString())
            var k = if (w > avail) avail / w * 0.95f else 1f
            // Also fit the card height, so the name, time and countdown are never cut off
            val hero = findViewById<View>(R.id.hero)
            val row = findViewById<View>(R.id.heroRow)
            if (hero.height > 0) {
                val used = row.paddingTop + row.paddingBottom + maxOf(tvHeroLabel.height, dp(44)) + tvCountdown.height + dp(10 + 14 + 12)
                val kH = (hero.height - used) / (dp(58) * 1.3f)
                k = k.coerceAtMost(kH).coerceAtLeast(0.5f)
            }
            val namePx = dp(58) * k
            if (kotlin.math.abs(tvHeroName.textSize - namePx) > 1f) {
                tvHeroName.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, namePx)
                tvHeroAdhan.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(50) * k)
            }
            // Still no room (small screen): let the top part grow and scroll instead of cutting the card
            row.post { fitHeroHeight() }
            if (heroLayoutHook == null) {
                heroLayoutHook = View.OnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob ->
                    if (b - t != ob - ot) tvHeroName.post { sizeHeroName() } }
                hero.addOnLayoutChangeListener(heroLayoutHook)
            }
            return
        }
        val drive = getSharedPreferences("ui", MODE_PRIVATE).getBoolean("drive", true)
        val ringOn = ring.visibility == View.VISIBLE
        val info = findViewById<View>(R.id.heroInfo)
        val avail = info.width.toFloat()
        if (avail <= 0) { tvHeroName.post { sizeHeroName() }; return }
        // Biggest size that fits on one line; smaller cap while the ring is showing
        val cap = dp(if (!ringOn) (if (drive) 110 else 72) else (if (drive) 80 else 56)).toFloat()
        val p = android.graphics.Paint(tvHeroName.paint)
        p.textSize = 100f
        val w = p.measureText(tvHeroName.text.toString()).coerceAtLeast(1f)
        var px = (100f * avail / w * 0.95f).coerceAtMost(cap)
        // Also fit the card height, so the adhan / iqama lines and the date always show under the name
        val hero = findViewById<View>(R.id.hero)
        if (hero.height > 0) {
            val row = findViewById<View>(R.id.heroRow)
            val dateV: View? = findViewById(R.id.heroDate)
            var used = row.paddingTop + row.paddingBottom + maxOf(tvHeroLabel.height, dp(44)) + tvHeroAdhan.height + dp(16)
            if (tvIqamaLeft.visibility == View.VISIBLE) used += tvIqamaLeft.height
            if (dateV != null && dateV.visibility == View.VISIBLE && dateV.parent === row) used += dateV.height + dp(8)
            if (ringOn) used += ring.height + dp(8)
            val maxByH = (hero.height - used) / 1.2f
            px = px.coerceAtMost(maxByH).coerceAtLeast(dp(28).toFloat())
        }
        if (heroLayoutHook == null) {
            heroLayoutHook = View.OnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob ->
                if (b - t != ob - ot) tvHeroName.post { sizeHeroName() } }
            hero.addOnLayoutChangeListener(heroLayoutHook)
        }
        if (kotlin.math.abs(tvHeroName.textSize - px) > 1f)
            tvHeroName.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px)
    }

    private var fitTries = 0
    /** If the card is shorter than its content, give it the full height it needs. */
    private fun fitHeroHeight() {
        if (needBox != null || settling) return
        val hero = findViewById<View>(R.id.hero)
        val row = findViewById<View>(R.id.heroRow)
        val info = findViewById<View>(R.id.heroInfo)
        // Card squeezed to 0 (tall radio card took all the room): still give it its height
        if (info.width <= 0) { if (!isFinishing && fitTries++ < 10) row.postDelayed({ fitHeroHeight() }, 200); return }
        fitTries = 0
        info.measure(View.MeasureSpec.makeMeasureSpec(info.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val need = info.measuredHeight + row.paddingTop + row.paddingBottom + dp(12)
        if (hero.height >= need) return
        (hero.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.height = need; lp.weight = 0f; hero.layoutParams = lp
        }
        val car = findViewById<View>(R.id.carSection)
        car.layoutParams = car.layoutParams.also { it.height = ViewGroup.LayoutParams.WRAP_CONTENT }
    }

    private fun fillHero(lat: Double, lng: Double, now: Long) {
        heroNewCard()
        val st = statusNow(lat, lng, now)
        val t = st.time
        val nameBefore = tvHeroName.text.toString()
        val ringBefore = ring.visibility
        // Name on the right, adhan time on the left, countdown box under them
        setIf(tvHeroName, t.pname)
        heroNameBig = false
        val tm = PrayerCalc.fmtTime(t.adhan)
        if (tvHeroAdhan.text.toString() != tm) {
            val sp = android.text.SpannableString(tm)
            val cut = tm.indexOfFirst { !(it.isDigit() || it == ':' || it == ' ') }
            if (cut > 0) sp.setSpan(android.text.style.RelativeSizeSpan(0.45f), cut, tm.length, 0)
            tvHeroAdhan.text = sp
        }
        ring.visibility = View.GONE
        tvIqamaLeft.visibility = View.GONE
        val lrm = { c: String -> "\u2066" + c + "\u2069" }
        if (!st.isCurrent) {
            setIf(tvHeroLabel, L.t("الصلاة القادمة", "Next prayer"))
            cdStyle(false)
            setIf(tvCountdown, L.t("متبقي على الأذان", "Time to adhan") + "\n" + lrm(CountdownRing.clock(t.adhan - now)))
        } else {
            val toIq = t.iqama - now
            setIf(tvHeroLabel, L.t("دخل وقت صلاة", "It is now time for"))
            cdStyle(true)
            setIf(tvCountdown, when {
                t.isJumuah -> L.t("خطبة الجمعة", "Jumuah khutbah")
                toIq > 0 -> L.t("تقام الصلاة بعد", "Iqama in") + "\n" + lrm(CountdownRing.clock(toIq))
                else -> L.t("أقيمت الصلاة", "Prayer has started")
            })
        }
        // Measure the big name again only when the name or the ring changed
        if (nameBefore != tvHeroName.text.toString() || ringBefore != ring.visibility || tvHeroName.tag != "sized") {
            tvHeroName.tag = "sized"
            sizeHeroName()
        }
    }

    /**
     * Ramadan line on the green card: before Maghrib "time left to iftar",
     * at night "suhoor ends (Fajr) at …". Hidden outside Ramadan.
     */
    private fun fillRamadan(lat: Double, lng: Double, now: Long, ramadan: Boolean) {
        val tv = findViewById<TextView>(R.id.tvRamadan) ?: return
        // Not Ramadan and not the night before it: nothing to compute
        if (!ramadan && !PrayerCalc.isRamadan(now + 86_400_000L)) { tv.visibility = View.GONE; return }
        val list = PrayerCalc.upcoming(this, lat, lng, now - 60 * 60_000L)
        val fajr = list.firstOrNull { it.prayer == Prayer.FAJR && it.adhan > now }
        val maghrib = list.firstOrNull { it.prayer == Prayer.MAGHRIB && it.adhan > now }
        val txt = when {
            // Daytime of a Ramadan day: iftar is today's Maghrib (before the next Fajr)
            maghrib != null && PrayerCalc.isRamadan(maghrib.adhan) && (fajr == null || maghrib.adhan < fajr.adhan) -> {
                val left = maghrib.adhan - now
                L.t("🌙 الإفطار ${PrayerCalc.fmtTime(maghrib.adhan)}", "Iftar ${PrayerCalc.fmtTime(maghrib.adhan)}") +
                    if (left <= 6 * 3600_000L) L.t(" · باقي ${CountdownRing.clock(left)}", " · in ${CountdownRing.clock(left)}") else ""
            }
            // Night before a fasting day: suhoor ends at Fajr
            fajr != null && PrayerCalc.isRamadan(fajr.adhan + 3 * 3600_000L) ->
                L.t("🌙 ينتهي السحور ${PrayerCalc.fmtTime(fajr.adhan)} (أذان الفجر)", "Suhoor ends ${PrayerCalc.fmtTime(fajr.adhan)} (Fajr)")
            else -> null
        }
        if (txt == null) { tv.visibility = View.GONE; return }
        if (tv.text.toString() != txt) tv.text = txt
        tv.visibility = View.VISIBLE
    }

    /** One line of the prayer table: bigger text, a gold line under it, and the temperature (thermometer + °C) under the prayer name. */
    private fun row(a: String, b: String, c: String, header: Boolean, highlight: Boolean, temp: String = ""): View {
        val l = LinearLayout(this)
        l.orientation = LinearLayout.HORIZONTAL
        l.setPadding(dp(6), dp(if (header) 8 else 16), dp(6), dp(if (header) 10 else 16))
        l.gravity = Gravity.CENTER_VERTICAL
        fun color() = getColor(when { header -> R.color.text_hint; highlight -> R.color.title_text; else -> R.color.text_primary })
        fun cell(t: String) = TextView(this).apply {
            text = t; textSize = if (header) 14f else 20f; gravity = Gravity.CENTER; setTextColor(color())
            if (header || highlight) setTypeface(null, Typeface.BOLD)
        }
        // First cell: the prayer name, then the temperature pill under it
        l.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(cell(a))
            if (temp.isNotEmpty()) addView(TextView(this@MainActivity).apply {
                text = temp; textSize = 13f; setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#7A5B00")); textDirection = View.TEXT_DIRECTION_LTR
                setPadding(dp(8), dp(2), dp(8), dp(2)); gravity = Gravity.CENTER
                val th = getDrawable(R.drawable.ic_thermo)?.mutate()?.apply { setTint(Color.parseColor("#7A5B00")); setBounds(0, 0, dp(15), dp(15)) }
                setCompoundDrawablesRelative(null, null, th, null); compoundDrawablePadding = dp(2)
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(999).toFloat(); setColor(Color.parseColor("#F6E7B0")); setStroke(dp(1), Color.parseColor("#D9B648")) }
            }, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = dp(6) })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        l.addView(cell(b), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        l.addView(cell(c), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (highlight) { l.setBackgroundResource(R.drawable.bg_row_on); return l }
        // Gold line under the row (thicker under the header)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(l, LinearLayout.LayoutParams(-1, -2))
            addView(View(this@MainActivity).apply { setBackgroundColor(Color.parseColor(if (header) "#C9A227" else "#73C9A227")) },
                LinearLayout.LayoutParams(-1, dp(if (header) 3 else 1).coerceAtLeast(if (header) 3 else 2)))
        }
    }


    /** Opens an app page (or a search) in Google Play. */
    private fun openStore(pkg: String?, search: String?) {
        val q = Uri.encode(search ?: "")
        val market = if (pkg != null) "market://details?id=$pkg" else "market://search?q=$q&c=apps"
        val web = if (pkg != null) "https://play.google.com/store/apps/details?id=$pkg"
                  else "https://play.google.com/store/search?q=$q&c=apps"
        // Open inside the Play Store app; if it is missing, open the store page in the browser
        try {
            // No NEW_TASK flag: Back from the store returns to our app
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(market)).setPackage("com.android.vending"))
        } catch (_: Exception) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(market))) } catch (_: Exception) { openUrl(web) }
        }
    }

    /** Opens a web site inside the app (Custom Tab) so Back / X returns to the app. */
    private fun openInApp(url: String) {
        try {
            androidx.browser.customtabs.CustomTabsIntent.Builder().setShowTitle(true).build()
                .launchUrl(this, Uri.parse(url))
        } catch (_: Exception) { openUrl(url) }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
        }
    }

    /** WhatsApp help: a ready message with the phone model, so we can help faster. */
    private fun waHelp() {
        val ver = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrDefault("")
        val text = L.t("السلام عليكم، أحتاج مساعدة في تطبيق أقرب مسجد:\n", "Hello, I need help with the Aqrab Masjid app:\n") +
            "\n\n(" + Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE + " · " + ver + ")"
        openUrl(Config.WHATSAPP_URL + "?text=" + Uri.encode(text))
    }

    /** The QR card (PDF, kept inside the app) in the share sheet: print, WhatsApp, Drive. No browser page. */
    private fun shareQrCard() {
        try {
            val f = java.io.File(java.io.File(cacheDir, "share").apply { mkdirs() }, "aqrab-masjid-qr-card.pdf")
            resources.openRawResource(R.raw.qr_card).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", f)
            val send = Intent(Intent.ACTION_SEND).setType("application/pdf")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = android.content.ClipData.newRawUri("", uri)
            startActivity(Intent.createChooser(send, L.t("مشاركة", "Share")))
        } catch (_: Exception) {
            openUrl(Config.SITE_URL + "/print/aqrab-masjid-qr-card.pdf")
        }
    }

    /** QR code of the app, with a short text about it, to print or share. */
    private fun qrDialog() {
        val about = L.t("تطبيق مجاني يذكرك بالصلاة ويدلك على أقرب مسجد وأنت تسوق. شاركه والدال على الخير كفاعله",
            "A free app that reminds you of prayer and guides you to the nearest mosque while you drive. Share it: who guides to good gets its reward.")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(8), dp(22), 0)
        }
        box.addView(TextView(this).apply {
            text = about; textSize = 16f; gravity = android.view.Gravity.CENTER; setLineSpacing(0f, 1.25f)
            setTypeface(typeface, Typeface.BOLD); setTextColor(getColor(R.color.text_primary))
        })
        box.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.qr_app); setBackgroundColor(Color.WHITE)
            setPadding(dp(8), dp(8), dp(8), dp(8)); contentDescription = "QR"
        }, LinearLayout.LayoutParams(dp(230), dp(230)).also { it.topMargin = dp(14) })
        box.addView(TextView(this).apply {
            text = Config.SITE_URL; textSize = 14f; gravity = android.view.Gravity.CENTER
            setTextColor(getColor(R.color.text_secondary))
        }, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
        AlertDialog.Builder(this)
            .setTitle(L.t("🔳 رمز QR للطباعة", "🔳 QR code to print"))
            .setView(box)
            .setPositiveButton(L.t("🖨️ ملف للطباعة", "🖨️ File to print")) { _, _ -> shareQrCard() }
            .setNeutralButton(L.t("📤 شارك", "📤 Share")) { _, _ -> share() }
            .setNegativeButton(L.t("إغلاق", "Close"), null)
            .show()
    }

    /** Discover Islam: QR to show a friend, open the page, or share the link. */
    private fun discoverIslamDialog() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = android.view.Gravity.CENTER_HORIZONTAL
        box.setPadding(dp(22), dp(8), dp(22), 0)
        box.addView(TextView(this).apply {
            text = L.t("صفحة تعرّف بالإسلام بلغات كثيرة. اعرض الرمز لصديقك غير المسلم ليصوره بجواله، أو أرسل له الرابط.",
                "A page that introduces Islam in many languages. Show the code to a non-Muslim friend to scan, or send them the link.")
            textSize = 15f; setTextColor(getColor(R.color.text_primary))
        })
        box.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.qr_islam)
            setBackgroundColor(android.graphics.Color.WHITE)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = "QR"
        }, LinearLayout.LayoutParams(dp(230), dp(230)).also { it.topMargin = dp(14) })
        box.addView(TextView(this).apply {
            text = "byenah.com"; textSize = 13f; gravity = android.view.Gravity.CENTER
            setTextColor(getColor(R.color.text_secondary))
        }, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
        AlertDialog.Builder(this)
            .setTitle(L.t("🤍 تعرّف على الإسلام", "🤍 Discover Islam"))
            .setView(box)
            .setPositiveButton(L.t("افتح الصفحة", "Open the page")) { _, _ -> openUrl(Config.DISCOVER_ISLAM_URL) }
            .setNeutralButton(L.t("أرسل الرابط", "Send the link")) { _, _ ->
                val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, L.t("تعرّف على الإسلام بلغتك:\n", "Discover Islam in your language:\n") + Config.DISCOVER_ISLAM_URL)
                try { startActivity(Intent.createChooser(i, null)) } catch (_: Exception) {}
            }
            .setNegativeButton(L.t("إغلاق", "Close"), null)
            .show()
    }

    /**
     * Add a mosque, no account needed, in every country:
     * - Kind: mosque, Jami, women's prayer room, or prayer room in a mall / hospital / station.
     * - Women's area, parking, stroller entrance.
     * - Optional new photo: we read where and when it was taken and compare it with the location.
     * - "I am at the mosque now": sends the phone location. "Pick on the map": the website form.
     * We review each request, then the mosque shows in the app and on the map.
     */
    private var rajhiBtn: TextView? = null
    private var addPhoto: Uri? = null
    private var addPhotoInfo: PhotoCheck.Info? = null
    private var addPhotoView: TextView? = null

    /** Add a mosque: opens our Google Form (reviewed by the admin). */
    private fun addMosqueDialog() { openUrl(Config.ADD_MOSQUE_FORM) }

    @Suppress("unused")
    private fun addMosqueDialogOld() {
        addPhoto = null; addPhotoInfo = null
        val scroll = android.widget.ScrollView(this)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(22), dp(8), dp(22), 0)
        scroll.addView(box)
        val msg = TextView(this)
        msg.text = L.t("هل أنت عند المسجد الآن؟ نأخذ موقعك ونرسله لنا، ونضيفه بعد المراجعة. يعمل في كل دول العالم، ولا تحتاج حساب.",
            "Are you at the mosque now? We send your location to us and add it after review. Works in every country. No account needed.")
        msg.textSize = 16f
        msg.setTextColor(getColor(R.color.text_primary))
        box.addView(msg)
        // What is it
        val kind = android.widget.RadioGroup(this)
        kind.orientation = LinearLayout.VERTICAL
        fun radio(t: String, on: Boolean = false) = android.widget.RadioButton(this).apply {
            id = View.generateViewId(); text = t; textSize = 15f; isChecked = on; setTextColor(getColor(R.color.text_primary))
        }
        val kMosque = radio(L.t("🕌 مسجد", "Mosque"), true)
        val kJami = radio(L.t("🕌 جامع (فيه جمعة)", "Jami (Friday prayer)"))
        val kWomen = radio(L.t("👩 مصلى نساء", "👩 Women's prayer room"))
        val kRoom = radio(L.t("🛍️ مصلى في مول أو مستشفى أو محطة", "🛍️ Prayer room in a mall, hospital or station"))
        listOf(kMosque, kJami, kWomen, kRoom).forEach { kind.addView(it) }
        box.addView(kind, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
        val name = android.widget.EditText(this)
        name.hint = L.t("اسم المسجد (اختياري)", "Mosque name (optional)")
        name.isSingleLine = true
        box.addView(name, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
        fun check(t: String) = android.widget.CheckBox(this).apply { text = t; textSize = 15f; setTextColor(getColor(R.color.text_primary)) }
        val women = check(L.t("👩 يوجد مصلى نساء", "👩 Has a women's prayer area"))
        val parking = check(L.t("🅿️ يوجد مواقف سيارات", "🅿️ Has car parking"))
        val stroller = check(L.t("♿ مدخل مناسب للعربات (أطفال أو كراسي)", "♿ Entrance good for strollers or wheelchairs"))
        box.addView(women, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
        box.addView(parking, LinearLayout.LayoutParams(-1, -2))
        box.addView(stroller, LinearLayout.LayoutParams(-1, -2))
        kind.setOnCheckedChangeListener { _, _ ->
            val room = kWomen.isChecked || kRoom.isChecked
            name.hint = if (room) L.t("اسم المكان (مثلاً: مصلى نساء مول …)", "Place name (e.g. mall women's room)") else L.t("اسم المسجد (اختياري)", "Mosque name (optional)")
            women.visibility = if (kWomen.isChecked) View.GONE else View.VISIBLE
        }
        // Optional new photo
        val ph = TextView(this).apply {
            textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(getColor(R.color.title_text))
            setBackgroundResource(R.drawable.bg_station_idle); setPadding(dp(12), dp(12), dp(12), dp(12)); isClickable = true
            text = L.t("📷 أرفق صورة حديثة للمسجد (اختياري)", "📷 Add a new photo of the mosque (optional)")
            setOnClickListener { pickMosquePhoto() }
        }
        box.addView(ph, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
        addPhotoView = TextView(this).apply {
            textSize = 13f; setTextColor(getColor(R.color.text_secondary))
            text = L.t("صورة من كاميرا الجوال وأنت عند المسجد. نتحقق من موقعها وتاريخها تلقائيًا.",
                "Take it with the phone camera at the mosque. We check its place and date automatically.")
        }
        box.addView(addPhotoView, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(4) })

        AlertDialog.Builder(this)
            .setTitle(L.t("أضف مسجدًا", "Add a mosque"))
            .setView(scroll)
            .setPositiveButton(L.t("📍 أنا عند المسجد", "📍 I am at the mosque")) { _, _ ->
                val type = when {
                    kJami.isChecked -> "جامع"
                    kWomen.isChecked -> "مصلى نساء"
                    kRoom.isChecked -> "مصلى (مول/مستشفى/محطة)"
                    else -> "مسجد"
                }
                fun yn(b: Boolean) = if (b) "نعم" else "غير محدد"
                sendMosqueHere(name.text.toString().trim(), yn(kWomen.isChecked || women.isChecked), yn(parking.isChecked),
                    type, yn(stroller.isChecked))
            }
            .setNeutralButton(L.t("حدد على الخريطة", "Pick on the map")) { _, _ -> openUrl(Config.ADD_MOSQUE_URL) }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null)
            .show()
    }

    /** Pick the photo. Android hides the photo's place unless we ask for it (only for the photo the user picks). */
    private fun pickMosquePhoto() {
        if (Build.VERSION.SDK_INT >= 29 &&
            checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            !getSharedPreferences("ui", MODE_PRIVATE).getBoolean("mediaLocAsked", false)) {
            getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean("mediaLocAsked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.ACCESS_MEDIA_LOCATION), REQ_MEDIA_LOC)
            return
        }
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        try { startActivityForResult(i, REQ_ADD_PHOTO) } catch (_: Exception) { toast(L.t("الجوال لا يدعم هذا", "Not supported on this phone")) }
    }

    private fun showPhotoCheck(here: Pair<Double, Double>?) {
        val c = PhotoCheck.check(addPhotoInfo, here?.first, here?.second) ?: return
        addPhotoView?.text = c.text
    }

    private fun sendMosqueHere(name: String, women: String = "غير محدد", parking: String = "غير محدد", type: String = "مسجد",
                               stroller: String = "غير محدد") {
        Toast.makeText(this, L.t("جاري أخذ موقعك…", "Getting your location…"), Toast.LENGTH_SHORT).show()
        val photoUri = addPhoto
        val photoInfo = addPhotoInfo
        LocationHelper.get(this) { loc ->
            if (loc == null) {
                Toast.makeText(this, L.t("ما قدرنا نحدد موقعك. حدد المسجد على الخريطة.", "Could not get your location. Pick it on the map."), Toast.LENGTH_LONG).show()
                openUrl(Config.ADD_MOSQUE_URL)
                return@get
            }
            val check = PhotoCheck.check(photoInfo, loc.first, loc.second)
            Thread {
                val jpg = photoUri?.let { PhotoCheck.smallJpeg(this, it) }
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    MosqueSubmit.send(this, name, loc.first, loc.second, women, parking, type, stroller, jpg, check, photoInfo) { ok ->
                        Toast.makeText(this,
                            if (ok) L.t("جزاك الله خيرًا! وصلنا المسجد، ونضيفه بعد المراجعة.", "Thank you! We received it and will add it after review.")
                            else L.t("ما قدرنا نرسل الآن. تأكد من الإنترنت وحاول مرة ثانية.", "Could not send now. Check the internet and try again."),
                            Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        }
    }

    /** Views moved to other pages are not found by findViewById, so we keep them here. */
    private val keptViews = HashMap<Int, View>()
    @Suppress("UNCHECKED_CAST")
    private fun <T : View> kept(id: Int): T? = (findViewById<View>(id) ?: keptViews[id]) as? T

    private fun showTone() {
        val t = Alerts.tone(this)
        val name = if (t == Alerts.Tone.CUSTOM) (Alerts.customName(this) ?: t.label)
            else if (t == Alerts.Tone.ADHAN) (Adhan.voiceName(this)?.let { "🕌 $it" } ?: t.label) else t.label
        kept<TextView>(R.id.btnTone)?.text = L.t("🔔 نغمة التنبيه: ", "🔔 Alert sound: ") + name + "  ›"
        kept<TextView>(R.id.btnPreMin)?.text = L.t("⏰ صفحة التنبيهات لكل صلاة", "⏰ Alerts page for each prayer") + "  ›"
        kept<TextView>(R.id.btnTheme)?.text = L.t("🎨 المظهر: ", "🎨 Look: ") + Look.label(Prefs.theme(this)) + "  ›"
        // Support center: icons only (the name is read aloud for blind users)
        for ((id, ic, ar, en) in listOf(Quad(R.id.btnWaHelp, R.drawable.ic_whatsapp, "واتساب للمساعدة", "WhatsApp help"),
                Quad(R.id.btnTelegram, R.drawable.ic_telegram, "تليجرام", "Telegram"), Quad(R.id.btnEmail, R.drawable.ic_mail, "البريد الإلكتروني", "Email")))
            kept<TextView>(id)?.apply {
                text = ""; contentDescription = L.t(ar, en); tooltipText = L.t(ar, en)
                setCompoundDrawablesRelative(null, null, null, null); setPadding(0, 0, 0, 0)
                layoutParams = layoutParams.also { it.height = dp(76) }
                // Box + icon (44dp) drawn exactly in the middle
                val box = getDrawable(R.drawable.bg_surface)!!.mutate()
                val icon = getDrawable(ic)!!.mutate()
                background = android.graphics.drawable.LayerDrawable(arrayOf(box, icon)).apply {
                    setLayerGravity(1, android.view.Gravity.CENTER); setLayerSize(1, dp(44), dp(44))
                }
            }
    }

    private var playing: android.media.Ringtone? = null

    private fun playSound(uri: Uri?) {
        try { playing?.stop() } catch (_: Exception) {}
        playing = null
        if (uri == null) return
        oneSound(this)
        try {
            playing = android.media.RingtoneManager.getRingtone(this, uri)
            playing?.play()
        } catch (_: Exception) {}
    }

    /** Pick the alert sound. Tapping a choice plays it once. The last choice opens the phone's own sounds. */
    private fun toneDialog() {
        val tones = Alerts.Tone.values().filter { it != Alerts.Tone.CUSTOM }
        val customName = Alerts.customName(this)
        val labels = tones.map { it.label } +
            (if (customName != null) L.t("📁 من جهازي: $customName", "📁 My phone: $customName") else L.t("📁 نغمة من جهازي…", "📁 Sound from my phone…"))
        val cur = Alerts.tone(this)
        var pick = if (cur == Alerts.Tone.CUSTOM) tones.size else tones.indexOf(cur)
        lateinit var dlg: AlertDialog
        dlg = AlertDialog.Builder(this)
            .setTitle(L.t("نغمة التنبيه", "Alert sound"))
            .setSingleChoiceItems(labels.toTypedArray(), pick) { _, i ->
                pick = i
                if (i == tones.size) {
                    // Own sound: play it if there is one, else open the phone's sounds
                    if (customName != null) playSound(Alerts.customUri(this))
                    else { dlg.dismiss(); pickPhoneSound() }
                    return@setSingleChoiceItems
                }
                val t = tones[i]
                Adhan.preview(this, null)
                if (t == Alerts.Tone.ADHAN) {
                    playSound(null)
                    // Pick the muezzin voice (saved on the phone)
                    dlg.dismiss(); adhanVoiceDialog()
                    return@setSingleChoiceItems
                }
                if (t.raw != null) playSound(Alerts.soundUri(this, t.raw))
                else {
                    playSound(null)
                    if (t == Alerts.Tone.VIBRATE) try {
                        getSystemService(android.os.Vibrator::class.java)
                            .vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1))
                    } catch (_: Exception) {}
                }
            }
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ ->
                playSound(null)
                if (pick == tones.size) Alerts.setTone(this, Alerts.Tone.CUSTOM) else Alerts.setTone(this, tones[pick])
                showTone()
            }
            .setNeutralButton(L.t("تغيير نغمتي", "Change my sound")) { _, _ -> playSound(null); pickPhoneSound() }
            .setNegativeButton(L.t("إلغاء", "Cancel")) { _, _ -> playSound(null) }
            .setOnDismissListener { playSound(null) }
            .create()
        dlg.show()
    }

    /** Adhan voices from our site: tap one to save it on the phone and use it at adhan time. */
    private fun adhanVoiceDialog() {
        toast(L.t("جاري تحميل قائمة الأذان…", "Loading the adhan list…"))
        Thread {
            val voices = Adhan.loadVoices()
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (voices.isEmpty()) {
                    AlertDialog.Builder(this)
                        .setTitle(L.t("🕌 الأذان بصوت المؤذن", "Full adhan"))
                        .setMessage(L.t("لا توجد أصوات أذان متاحة الآن. تأكد من الإنترنت، أو جرّب لاحقًا.\n\nيمكنك الآن اختيار ملف أذان من جوالك: «نغمة من جهازي» ← «ملف صوتي».",
                            "No adhan voices are available now. Check the internet, or try later.\n\nYou can pick an adhan file from your phone: “Sound from my phone” → “Audio file”."))
                        .setPositiveButton(L.t("حسنًا", "OK"), null)
                        .show()
                    return@runOnUiThread
                }
                val cur = Adhan.voiceId(this)
                val labels = voices.map { (if (it.id == cur) "✅ " else "") + it.label }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle(L.t("اختر صوت الأذان", "Choose the adhan voice"))
                    .setItems(labels) { _, i ->
                        val v = voices[i]
                        toast(L.t("جاري حفظ الأذان في جوالك…", "Saving the adhan on your phone…"))
                        Thread {
                            val ok = Adhan.download(this, v)
                            runOnUiThread {
                                if (isFinishing || isDestroyed) return@runOnUiThread
                                if (ok) {
                                    Alerts.setTone(this, Alerts.Tone.ADHAN)
                                    showTone()
                                    Adhan.preview(this, Adhan.file(this, v.id))
                                    AlertDialog.Builder(this)
                                        .setTitle("✅ " + v.label)
                                        .setMessage(L.t("سيُرفع الأذان كاملًا عند دخول وقت كل صلاة. لإيقافه اضغط «إيقاف الأذان» في التنبيه.\nإذا كان الجوال على الصامت أو الاهتزاز فلن يُسمع الأذان.",
                                            "The full adhan will play at every prayer time. To stop it, tap “Stop adhan” in the alert.\nIf the phone is on silent or vibrate, the adhan will not play."))
                                        .setPositiveButton(L.t("حسنًا", "OK")) { _, _ -> Adhan.preview(this, null) }
                                        .setOnDismissListener { Adhan.preview(this, null) }
                                        .show()
                                } else toast(L.t("تعذر حفظ الأذان. تأكد من الإنترنت", "Could not save the adhan. Check the internet"))
                            }
                        }.start()
                    }
                    .setNegativeButton(L.t("إلغاء", "Cancel"), null)
                    .show()
            }
        }.start()
    }

    /** Choose: one of the phone's sounds, or an audio file (Android 10+). */
    private fun pickPhoneSound() {
        val items = mutableListOf(L.t("🔔 نغمات الجوال", "🔔 Phone sounds"))
        if (Build.VERSION.SDK_INT >= 29) items += L.t("🎵 ملف صوتي (مثل أذان أو تلاوة)", "🎵 Audio file (like an adhan)")
        AlertDialog.Builder(this)
            .setTitle(L.t("نغمة من جهازي", "Sound from my phone"))
            .setItems(items.toTypedArray()) { _, i ->
                if (i == 0) {
                    val intent = Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE,
                            android.media.RingtoneManager.TYPE_NOTIFICATION or android.media.RingtoneManager.TYPE_RINGTONE or android.media.RingtoneManager.TYPE_ALARM)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE, L.t("اختر النغمة", "Pick a sound"))
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Alerts.customUri(this))
                    try { startActivityForResult(intent, REQ_RINGTONE) } catch (_: Exception) { toast(L.t("الجوال لا يدعم هذا", "Not supported on this phone")) }
                } else {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")
                    try { startActivityForResult(intent, REQ_AUDIO) } catch (_: Exception) { toast(L.t("الجوال لا يدعم هذا", "Not supported on this phone")) }
                }
            }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null)
            .show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        if (requestCode == Own.REQ) { data.data?.let { alertsPanel?.picked(it) }; return }
        if (requestCode == REQ_ADD_PHOTO) {
            val uri = data.data ?: return
            addPhoto = uri
            addPhotoView?.text = L.t("⏳ نفحص الصورة…", "⏳ Checking the photo…")
            Thread {
                addPhotoInfo = PhotoCheck.read(this, uri)
                runOnUiThread { showPhotoCheck(Prefs.location(this)) }
            }.start()
            return
        }
        if (requestCode == REQ_RINGTONE) {
            @Suppress("DEPRECATION")
            val uri = data.getParcelableExtra<Uri>(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI) ?: return
            val name = try { android.media.RingtoneManager.getRingtone(this, uri).getTitle(this) } catch (_: Exception) { null }
            saveCustom(uri, name ?: L.t("نغمة الجوال", "Phone sound"))
        } else if (requestCode == REQ_AUDIO) {
            val src = data.data ?: return
            toast(L.t("جاري حفظ النغمة…", "Saving the sound…"))
            Thread {
                val res = copyToNotifications(src)
                runOnUiThread {
                    if (res == null) toast(L.t("ما قدرنا نستخدم هذا الملف", "Could not use this file"))
                    else saveCustom(res.first, res.second)
                }
            }.start()
        }
    }

    private fun saveCustom(uri: Uri, name: String) {
        Alerts.setCustom(this, uri, name)
        showTone()
        playSound(uri)
        toast(L.t("تم: $name", "Saved: $name"))
    }

    /**
     * The alert is played by the system, which can't read files picked from other apps.
     * So we copy the audio into the phone's "Notifications" sounds folder and use that copy.
     */
    private fun copyToNotifications(src: Uri): Pair<Uri, String>? {
        if (Build.VERSION.SDK_INT < 29) return null
        return try {
            var name = "Aqrab Masjid sound"
            contentResolver.query(src, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0) ?: name
            }
            val mime = contentResolver.getType(src) ?: "audio/mpeg"
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Audio.Media.DISPLAY_NAME, "aqrab_" + name)
                put(android.provider.MediaStore.Audio.Media.MIME_TYPE, mime)
                put(android.provider.MediaStore.Audio.Media.RELATIVE_PATH, "Notifications/AqrabMasjid")
                put(android.provider.MediaStore.Audio.Media.IS_NOTIFICATION, 1)
                put(android.provider.MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val col = android.provider.MediaStore.Audio.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val dst = contentResolver.insert(col, values) ?: return null
            contentResolver.openInputStream(src).use { inp ->
                contentResolver.openOutputStream(dst).use { out -> if (inp == null || out == null) return null; inp.copyTo(out) }
            }
            values.clear()
            values.put(android.provider.MediaStore.Audio.Media.IS_PENDING, 0)
            contentResolver.update(dst, values, null, null)
            dst to name.substringBeforeLast('.')
        } catch (_: Exception) { null }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    /** Radio bar on the main screen: only while the radio is on. */
    /** Station chosen in the player bar (saved). */
    private fun radioSel(): String = getSharedPreferences("aqrab", MODE_PRIVATE).getString("radio_sel", "quran")
        ?.takeIf { id -> RadioService.STATIONS.any { it.id == id } } ?: "quran"   // a station removed later: back to the Quran radio

    /** Previous / next station; if the radio is on, switch to it right away. */
    private fun radioStep(d: Int) {
        val list = RadioService.STATIONS
        val cur = list.indexOfFirst { it.id == (RadioService.current ?: radioSel()) }.coerceAtLeast(0)
        radioSelect(list[(cur + d + list.size) % list.size].id)
    }

    /** Select a station; if the radio is on, switch to it right away. */
    private fun radioSelect(id: String) {
        getSharedPreferences("aqrab", MODE_PRIVATE).edit().putString("radio_sel", id).apply()
        PrayerWidgets.updateRadio(this)
        if (RadioService.current != null && RadioService.current != id) RadioService.play(this, id)
        radioLastShown = ""
        showRadioBar()
    }

    private var radioLastShown = ""
    private var dotAnim: android.animation.ObjectAnimator? = null

    /**
     * Radio card. The look follows the REAL player state from RadioService:
     * ready (grey) · connecting (gold, spinner) · live (green dot + moving wave on the playing station)
     * · signal lost (red, spinner, retrying) · error (red).
     */
    private fun showRadioBar() {
        showSaveButton()
        updateFloat()
        val cur = RadioService.current
        val sel = cur ?: radioSel()
        val st = if (cur == null) {
            if (RadioService.status == RadioService.Status.ERROR) RadioService.Status.ERROR else RadioService.Status.OFF
        } else RadioService.status
        val key = "$sel|$cur|$st|${L.lang}"
        if (key == radioLastShown) return      // nothing changed (this runs every second)
        radioLastShown = key
        val live = st == RadioService.Status.PLAYING
        val wantSound = cur != null && !RadioService.paused

        fillFavRow(cur, st)
        fillRadioList(cur, st)

        // Middle button: pause while sound is wanted, play otherwise; spinner while connecting / retrying
        findViewById<android.widget.ImageView>(R.id.radioPlay)?.let { pb ->
            pb.contentDescription = if (wantSound) L.t("إيقاف الإذاعة", "Stop radio") else L.t("تشغيل الإذاعة", "Play radio")
            pb.setImageResource(if (wantSound) R.drawable.ic_stop else R.drawable.ic_play)   // one clear shape: ▶ or ■
            // Royal player: always a round gold button with a light frame (same on phone, tablet and car)
            pb.setBackgroundResource(R.drawable.bg_play_royal)
            pb.imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#0B3D2E"))
        }
        // The sound wave moves only while the radio plays
        findViewById<android.widget.ImageView>(R.id.radioWave)?.let { w ->
            val a = w.drawable as? android.graphics.drawable.AnimationDrawable
            w.alpha = if (live) 1f else 0.45f
            if (live) a?.start() else { a?.stop(); a?.selectDrawable(0) }
        }
        val spin = findViewById<android.widget.ProgressBar>(R.id.radioSpin)
        spin?.visibility = if (st == RadioService.Status.LOADING || st == RadioService.Status.LOST) View.VISIBLE else View.GONE
        spin?.indeterminateTintList = android.content.res.ColorStateList.valueOf(
            if (st == RadioService.Status.LOST) 0xFFEF4444.toInt() else 0xFFC9A227.toInt())   // gold: seen on the white button

        // Status line: «الإذاعة» shows only when the radio is off, so the longer texts stay on one line
        findViewById<View>(R.id.radioLabel)?.visibility = if (st == RadioService.Status.OFF) View.VISIBLE else View.GONE
        val dot = findViewById<View>(R.id.radioDot)
        val txt = findViewById<TextView>(R.id.radioStatus)
        val name = RadioService.station(sel)?.label ?: ""
        dotAnim?.cancel(); dotAnim = null; dot?.alpha = 1f
        when (st) {
            RadioService.Status.PLAYING -> {
                dot?.setBackgroundResource(R.drawable.dot_green)
                txt?.text = L.t("مباشر – البث يعمل", "Live – on air")
                dotAnim = android.animation.ObjectAnimator.ofFloat(dot, "alpha", 1f, 0.25f).apply {
                    duration = 800; repeatMode = android.animation.ValueAnimator.REVERSE
                    repeatCount = android.animation.ValueAnimator.INFINITE; start()
                }
            }
            RadioService.Status.LOADING -> { dot?.setBackgroundResource(R.drawable.dot_amber); txt?.text = L.t("جاري الاتصال…", "Connecting…") }
            RadioService.Status.LOST -> { dot?.setBackgroundResource(R.drawable.dot_red); txt?.text = L.t("انقطع البث · نحاول من جديد", "Signal lost · retrying") }
            RadioService.Status.ERROR -> { dot?.setBackgroundResource(R.drawable.dot_red)
                val code = RadioService.lastError.let { if (it.isBlank()) "" else " ($it)" }
                txt?.text = L.t("تعذر التشغيل · اضغط للمحاولة", "Could not play · tap to retry") + code }
            else -> { dot?.setBackgroundResource(R.drawable.dot_grey); txt?.text = L.t("جاهز للتشغيل", "Ready to play") }
        }
        // Row 1: the station that is on now (also one that is not a favorite), clearly marked
        val on = RadioService.current != null && name.isNotEmpty()
        findViewById<TextView>(R.id.radioName)?.text = when {
            on && !RadioService.paused -> name
            name.isNotEmpty() -> name
            else -> L.t("اختر إذاعة", "Choose a station")
        }
    }

    // ---- Radio clips: save the last 3 minutes, keep the last 5 ----

    private var clipPlayer: android.media.MediaPlayer? = null

    private fun mmss(sec: Long) = L.latin(String.format(L.locale, "%d:%02d", sec / 60, sec % 60))

    /** "Record" button: shows the time while recording. Stops by itself if the radio stops. */
    private fun showSaveButton() {
        val v = findViewById<TextView>(R.id.radioSave) ?: return
        if (RadioRecorder.recording && RadioService.current == null) finishRec()
        if (RadioRecorder.recording) {
            val sec = (System.currentTimeMillis() - RadioRecorder.recStartedAt) / 1000
            v.text = L.t("إيقاف التسجيل  ", "Stop recording  ") + mmss(sec)
            v.setBackgroundResource(R.drawable.bg_rec_on); v.setTextColor(Color.WHITE)
        } else {
            v.text = L.t("تسجيل", "Record")
            v.setBackgroundResource(R.drawable.bg_rec_idle)
            // Softer text while no radio plays (the button itself keeps its look)
            v.setTextColor(Color.parseColor(if (RadioService.current != null && !RadioService.paused) "#FFF6D6" else "#A6FFF6D6"))
        }
    }

    private fun finishRec() {
        val f = RadioRecorder.stopRec()
        if (f == null) toast(L.t("لم يُسجَّل شيء", "Nothing was recorded"))
        else toast(L.t("تم حفظ التسجيل في «تسجيلاتي» (", "Saved in My clips (") + mmss(RadioRecorder.seconds(f)) + ")")
    }

    /** Tap once to start recording the radio, tap again to stop and save (10 minutes at most). */
    private fun saveRadioClip() {
        if (RadioRecorder.recording) { finishRec(); showSaveButton(); return }
        val id = RadioService.current
        if (id == null || RadioService.paused || RadioRecorder.station != id) {
            toast(L.t("شغّل الإذاعة أولاً، ثم اضغط تسجيل", "Play the radio first, then press Record")); return
        }
        if (RadioRecorder.startRec(this, id)) toast(L.t("بدأ التسجيل · اضغط مرة أخرى للإيقاف", "Recording · tap again to stop"))
        showSaveButton()
        handler.removeCallbacks(ringTick); handler.post(ringTick)
    }

    private var clipPlaying: java.io.File? = null

    /** "My clips": dark green panel like the radio card; each clip has Play, Share, Delete. */
    private fun radioClipsDialog() {
        val d = android.app.Dialog(this)
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(16), dp(18), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                colors = intArrayOf(Color.parseColor("#2B3A67"), Color.parseColor("#151D3B"))  // night blue: the clips page
                setStroke(dp(1), Color.parseColor("#66F6D46B"))
            }
        }
        val title = TextView(this).apply {
            text = L.t("🎧 تسجيلاتي", "🎧 My clips")
            setTextColor(Color.parseColor("#F6D46B")); textSize = 20f; setTypeface(typeface, Typeface.BOLD)
        }
        val sub = TextView(this).apply {
            text = L.t("آخر 5 تسجيلات – محفوظة في جوالك فقط", "Last 5 clips – saved on your phone only")
            setTextColor(Color.parseColor("#C3CBE6")); textSize = 13f
        }
        // Close button: top right
        val close = TextView(this).apply {
            setCompoundDrawablesRelative(XIcon.get(this@MainActivity, Color.parseColor("#F6D46B"), dp(32)), null, null, null)
            setPadding(dp(4), dp(6), dp(8), dp(6)); isClickable = true
            contentDescription = L.t("إغلاق", "Close"); setOnClickListener { d.dismiss() }
        }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(close); addView(title)
        })
        root.addView(sub)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = android.widget.ScrollView(this).apply { addView(list) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(12) })
        fun fill() {
            list.removeAllViews()
            val files = RadioRecorder.list(this)
            if (files.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = L.t("لا توجد تسجيلات.\nأثناء تشغيل الإذاعة اضغط «⏺ احفظ آخر 3 دقائق» ليُحفظ ما سمعته الآن.",
                        "No clips yet.\nWhile the radio plays, press \"⏺ Save last 3 min\" to keep what you just heard.")
                    setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER; setPadding(dp(8), dp(24), dp(8), dp(24))
                })
                return
            }
            val fmt = java.text.SimpleDateFormat("EEEE d MMM · h:mm a", L.locale)
            for (f in files) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(10), dp(10))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat()
                        setColor(Color.parseColor(if (f == clipPlaying) "#40F6D46B" else "#1AFFFFFF"))
                    }
                }
                val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                txt.addView(TextView(this).apply {
                    text = RadioService.station(RadioRecorder.stationId(f))?.label ?: L.t("إذاعة", "Radio")
                    setTextColor(Color.WHITE); textSize = 15f; setTypeface(typeface, Typeface.BOLD); maxLines = 2
                })
                txt.addView(TextView(this).apply {
                    text = fmt.format(java.util.Date(f.lastModified()))
                    setTextColor(Color.parseColor("#C3CBE6")); textSize = 13f
                })
                txt.addView(TextView(this).apply {
                    text = L.t("المدة ", "Length ") + mmss(RadioRecorder.seconds(f))
                    setTextColor(Color.parseColor("#F6D46B")); textSize = 13f; setTypeface(typeface, Typeface.BOLD)
                })
                row.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
                fun btn(label: String, gold: Boolean, onClick: () -> Unit) = TextView(this).apply {
                    text = label; gravity = Gravity.CENTER; textSize = 18f
                    setTextColor(Color.parseColor(if (gold) "#151D3B" else "#FFFFFF"))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(Color.parseColor(if (gold) "#F6D46B" else "#2EFFFFFF"))
                    }
                    setOnClickListener { onClick() }
                }.also { row.addView(it, LinearLayout.LayoutParams(dp(44), dp(44)).also { lp -> lp.marginStart = dp(6) }) }
                btn(if (f == clipPlaying) "⏹" else "▶", true) {
                    if (f == clipPlaying) stopClip() else playClip(f) { fill() }
                    fill()
                }
                btn("📤", false) { shareClip(f) }
                btn("🗑", false) {
                    AlertDialog.Builder(this)
                        .setMessage(L.t("حذف هذا التسجيل؟", "Delete this clip?"))
                        .setPositiveButton(L.t("حذف", "Delete")) { _, _ -> if (f == clipPlaying) stopClip(); f.delete(); fill() }
                        .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
                }
                list.addView(row, LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = dp(8) })
            }
        }
        fill()
        d.setContentView(root)
        d.setOnDismissListener { stopClip() }
        d.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        d.show()
        d.window?.setLayout((resources.displayMetrics.widthPixels * 0.92).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun stopClip() {
        try { clipPlayer?.release() } catch (_: Exception) {}
        clipPlayer = null
        clipPlaying = null
        SoundNow.off(this)
    }

    private fun playClip(f: java.io.File, onEnd: () -> Unit) {
        stopClip()
        SoundNow.stop(); ReciteService.stop()   // one sound at a time: the recitation and the adhkar stop
        // The live radio stops while the clip plays
        if (RadioService.current != null && !RadioService.paused) RadioService.toggle(this)
        val mp = android.media.MediaPlayer()
        try {
            mp.setDataSource(f.absolutePath)
            mp.prepare()
            mp.start()
        } catch (_: Exception) {
            mp.release(); toast(L.t("تعذر تشغيل التسجيل", "Could not play the clip")); return
        }
        clipPlayer = mp
        clipPlaying = f
        SoundNow.on(this, L.t("تسجيل من الإذاعة", "Radio clip")) { stopClip(); onEnd() }
        mp.setOnCompletionListener { stopClip(); onEnd() }
    }

    private fun shareClip(f: java.io.File) {
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", f)
            val i = Intent(Intent.ACTION_SEND)
                .setType(if (f.extension == "aac") "audio/aac" else "audio/mpeg")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, L.t("مشاركة التسجيل", "Share clip")))
        } catch (_: Exception) { toast(L.t("تعذرت المشاركة", "Could not share")) }
    }


    /** Play [id], or stop it if it is the one playing now. */
    private fun tapStation(id: String, cur: String?, st: RadioService.Status) {
        val mine = id == cur && !RadioService.paused
        if (mine) RadioService.stop(this)
        else { getSharedPreferences("aqrab", MODE_PRIVATE).edit().putString("radio_sel", id).apply(); RadioService.play(this, id) }
        radioLastShown = ""
        showRadioBar()
        handler.removeCallbacks(ringTick); handler.post(ringTick)   // refresh the status every second
    }

    /**
     * Station square: short name big, full name small under it, moving wave while it plays.
     * Playing = green frame, favorite = gold frame. Tap = play / stop, long press = favorite.
     */
    /** Royal station row: clear cream card with a gold edge, name in the formal font, round play / stop. */
    private fun royalStationRow(stn: RadioService.Station, cur: String?, st: RadioService.Status): View {
        val mine = stn.id == cur && !RadioService.paused
        val loading = mine && (st == RadioService.Status.LOADING || st == RadioService.Status.LOST)
        val live = mine && st == RadioService.Status.PLAYING
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = dp(70); setPadding(dp(16), dp(8), dp(10), dp(8)); elevation = dp(3).toFloat()
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor(if (mine) "#F7E3A0" else "#FFFDF5"))
                setStroke(dp(if (mine) 3 else 2), Color.parseColor(if (mine) "#8C6A0E" else "#C9A227"))
            }
            isClickable = true; isFocusable = true; contentDescription = stn.label
        }
        row.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = stn.label; textSize = 18f; typeface = clearFont; maxLines = 2
                setTextColor(Color.parseColor("#0B3D2E"))
            })
            if (live || loading) addView(TextView(this@MainActivity).apply {
                text = if (live) L.t("🔴 مباشر – يعمل الآن", "🔴 Live – playing now") else L.t("جاري الاتصال…", "Connecting…")
                textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#B3261E"))
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (live) row.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.anim_wave)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#0F5A42"))
            post { (drawable as? android.graphics.drawable.AnimationDrawable)?.start() }
        }, LinearLayout.LayoutParams(dp(40), dp(18)).also { it.marginEnd = dp(8) })
        // Round button: green with gold ring (play) / gold with green ring (stop)
        row.addView(android.widget.ImageView(this).apply {
            setImageResource(if (mine) R.drawable.ic_stop else R.drawable.ic_play)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(if (mine) "#0B3D2E" else "#F6D46B"))
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE; setPadding(dp(14), dp(14), dp(14), dp(14))
            elevation = dp(4).toFloat()
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                if (mine) intArrayOf(Color.parseColor("#FFF1A8"), Color.parseColor("#E5B321"), Color.parseColor("#A97A08"))
                else intArrayOf(Color.parseColor("#1A7A5C"), Color.parseColor("#0B3D2E"))).apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setStroke(dp(3), Color.parseColor(if (mine) "#0B3D2E" else "#C9A227")) }
            alpha = if (loading) 0.6f else 1f
        }, LinearLayout.LayoutParams(dp(56), dp(56)))
        row.setOnClickListener { tapStation(stn.id, cur, st) }
        row.setOnLongClickListener { toggleFav(stn.id); true }
        return row
    }

    private fun stationTile(stn: RadioService.Station, cur: String?, st: RadioService.Status, small: Boolean): View {
        val mine = stn.id == cur && !RadioService.paused
        val loading = mine && (st == RadioService.Status.LOADING || st == RadioService.Status.LOST)
        val live = mine && st == RadioService.Status.PLAYING
        val fav = stn.id in Prefs.favRadios(this)
        val t = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            minimumHeight = dp(if (small) 50 else 86)
            val pv = dp(if (small) 4 else 8); setPadding(dp(6), pv, dp(6), pv)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                if (small) {   // royal favorites: gold when chosen, dark with a gold line when not
                    val sel = stn.id == (cur ?: Prefs.favRadio(this@MainActivity, 0))
                    if (sel) { orientation = android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM
                        colors = intArrayOf(Color.parseColor("#FBE59A"), Color.parseColor("#E2B93F")); setStroke(dp(2), Color.parseColor("#FFF6D6")) }
                    else { setColor(Color.parseColor("#2E000000")); setStroke(dp(2), Color.parseColor("#E2C064")) }
                    return@apply
                }
                setColor(getColor(if (mine) R.color.station_sel_bg else R.color.tonal))
                setStroke(dp(if (mine || (fav && !small)) 3 else 2), getColor(when {
                    mine -> R.color.station_sel_stroke
                    fav && !small -> R.color.jami_gold
                    else -> R.color.station_idle_stroke }))
            }
            isClickable = true; isFocusable = true
            contentDescription = stn.label
        }
        t.addView(TextView(this).apply {
            text = stn.short
            textSize = if (small) 15f else 17f; maxLines = 2; gravity = android.view.Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            if (small) setTextColor(Color.parseColor(if (stn.id == (cur ?: Prefs.favRadio(this@MainActivity, 0))) "#0B3D2E" else "#FFF6D6"))
            else { setTextColor(getColor(if (mine) R.color.title_text else R.color.text_primary)); outline(this) }
        }, LinearLayout.LayoutParams(-1, -2))
        if (!small && stn.label != stn.short) t.addView(TextView(this).apply {
            text = stn.label
            textSize = 12f; maxLines = 2; gravity = android.view.Gravity.CENTER
            setTextColor(getColor(R.color.text_secondary))
        }, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(2) })
        // Favorites (small) stay one size: the line above them already shows the status and the wave
        if (live && !small) t.addView(android.widget.ImageView(this).apply {   // moving wave on the station that plays
            setImageResource(R.drawable.anim_wave)
            imageTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.station_sel_stroke))
            post { (drawable as? android.graphics.drawable.AnimationDrawable)?.start() }
        }, LinearLayout.LayoutParams(dp(54), dp(18)).also { it.topMargin = dp(4); it.gravity = android.view.Gravity.CENTER_HORIZONTAL })
        else if (loading && !small) t.addView(TextView(this).apply {
            text = L.t("جاري الاتصال", "Connecting"); textSize = 12f; gravity = android.view.Gravity.CENTER
            setTextColor(getColor(R.color.jami_gold)); setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(4) })
        t.setOnClickListener { tapStation(stn.id, cur, st) }
        t.setOnLongClickListener { toggleFav(stn.id); true }
        return t
    }

    /** Order of the station squares. */
    private val stationOrder = listOf("quran", "sunnah", "mukhtasar", "siyra", "anbiya", "urdu", "spanish", "french")

    /** Quick player: 2 favorites on the sides, play / stop in the middle (tap = play / stop, long press = remove). */
    private fun fillFavRow(cur: String?, st: RadioService.Status) {
        val favs = Prefs.favRadios(this).mapNotNull { RadioService.station(it) }
        for ((i, slotId) in listOf(R.id.favSlot0, R.id.favSlot1).withIndex()) {
            val slot = findViewById<android.widget.FrameLayout>(slotId) ?: continue
            slot.removeAllViews()
            val stn = favs.getOrNull(i)
            if (stn != null) slot.addView(stationTile(stn, cur, st, true), android.widget.FrameLayout.LayoutParams(-1, -2))
            else slot.addView(TextView(this).apply {   // empty place: tells how to add
                text = L.t("أضف من «كل الخدمات»", "Add from All services")
                textSize = 13f; gravity = android.view.Gravity.CENTER; minHeight = dp(50)
                setTextColor(Color.parseColor("#D9FFFFFF"))
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat(); setStroke(dp(2), Color.parseColor("#80FFFFFF"), dp(6).toFloat(), dp(4).toFloat())
                }
                setOnClickListener { goToStations() }
            }, android.widget.FrameLayout.LayoutParams(-1, -2))
        }
    }

    /** Open «كل الخدمات» if closed, then glide down to the radio stations. */
    private fun goToStations() {
        val sv = rootSv
        if (getSharedPreferences("ui", MODE_PRIVATE).getBoolean("drive", true)) setMode(false)
        radioCard?.let { if (it.box.visibility != View.VISIBLE) accOpen(it, false) else accFit() }
        sv.post { sv.smoothScrollTo(0, findViewById<View>(R.id.homeSection).top) }
    }

    /** Bottom half: every station as a square, 2 in each row, no groups. */
    /** «الإذاعات» section: closed by default, tap the title to open or close the list (keeps the page short). */
    private fun drawStationsHead() {
        val list = findViewById<View>(R.id.radioList) ?: return
        val open = list.visibility == View.VISIBLE
        val tv = findViewById<TextView>(R.id.tvStations)
        tv.text = L.t("الإذاعات", "Radio stations") + "   " + if (open) "▴" else "▾"
        tv.gravity = android.view.Gravity.CENTER
        tv.setBackgroundResource(R.drawable.bg_btn_outline)
        tv.setPadding(dp(14), dp(14), dp(14), dp(14))
        tv.contentDescription = L.t(if (open) "إخفاء الإذاعات" else "عرض الإذاعات", if (open) "Hide radio stations" else "Show radio stations")
        val hint = findViewById<TextView>(R.id.tvStationsHint)
        hint.text = L.t("اضغط مرة للتشغيل، ومطولاً للإضافة إلى المفضلة", "Tap to play, long press to add to favorites")
        hint.gravity = android.view.Gravity.CENTER
        hint.visibility = if (open) View.VISIBLE else View.GONE
        if (radioCard != null) { tv.visibility = View.GONE; list.visibility = View.VISIBLE; hint.visibility = View.VISIBLE }
        tv.setOnClickListener {
            list.visibility = if (list.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            drawStationsHead()
        }
    }

    private fun fillRadioList(cur: String?, st: RadioService.Status) {
        val box = findViewById<LinearLayout>(R.id.radioList) ?: return
        box.removeAllViews()
        // Royal panel (old color): deep green with a gold line
        box.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#0B3D2E"), Color.parseColor("#0F5A42"))).apply {
            cornerRadius = dp(16).toFloat(); setStroke(dp(2), Color.parseColor("#C9A227")) }
        box.setPadding(dp(12), dp(10), dp(12), dp(12))
        // Sorted by type, with a small title for each type
        val groups = listOf(
            L.t("القرآن الكريم", "Holy Quran") to listOf("quran"),
            L.t("التفسير والسنة والسيرة", "Tafsir, Sunnah and Seerah") to listOf("mukhtasar", "sunnah", "siyra", "anbiya"),
            L.t("ترجمات معاني القرآن", "Quran translations") to listOf("urdu", "spanish", "french"))
        val used = groups.flatMap { it.second }.toSet()
        val all = groups + listOf(L.t("أخرى", "Other") to RadioService.STATIONS.map { it.id }.filter { it !in used })
        for ((title, ids) in all) {
            val list = ids.mapNotNull { RadioService.station(it) }
            if (list.isEmpty()) continue
            // Group title: gold words between two thin gold lines
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                fun line() = View(this@MainActivity).apply { setBackgroundColor(Color.parseColor("#99C9A227")) }
                addView(line(), LinearLayout.LayoutParams(0, dp(1), 1f))
                addView(TextView(this@MainActivity).apply {
                    text = title; textSize = 16f; typeface = clearFont
                    setTextColor(Color.parseColor("#F6D46B")); setPadding(dp(10), 0, dp(10), 0)
                })
                addView(line(), LinearLayout.LayoutParams(0, dp(1), 1f))
            }, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10); it.bottomMargin = dp(8) })
            for (stn in list) box.addView(royalStationRow(stn, cur, st),
                LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = dp(10) })
        }
    }

    /** Long press: add to favorites (2 at most) or remove from them. */
    private fun toggleFav(id: String) {
        val favs = Prefs.favRadios(this).toMutableList()
        val name = RadioService.station(id)?.short ?: ""
        fun done(msg: String) { radioLastShown = ""; showRadioBar(); toast(msg) }
        when {
            id in favs -> AlertDialog.Builder(this)
                .setMessage(L.t("إزالة \"$name\" من المفضلة؟", "Remove \"$name\" from favorites?"))
                .setPositiveButton(L.t("إزالة", "Remove")) { _, _ ->
                    favs.remove(id); Prefs.setFavRadios(this, favs); done(L.t("تمت الإزالة", "Removed")) }
                .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
            favs.size < Prefs.MAX_FAV -> { favs.add(id); Prefs.setFavRadios(this, favs); done(L.t("أضيفت للمفضلة: ", "Added to favorites: ") + name) }
            else -> AlertDialog.Builder(this)   // already 3: choose which one to replace
                .setTitle(L.t("المفضلة إذاعتان فقط. اختر واحدة تستبدلها", "Only 2 favorites. Choose one to replace"))
                .setItems(favs.map { RadioService.station(it)?.label ?: it }.toTypedArray()) { _, i ->
                    favs[i] = id; Prefs.setFavRadios(this, favs); done(L.t("أضيفت للمفضلة: ", "Added to favorites: ") + name) }
                .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
        }
    }

    /** Gentle reminders card: today's short authentic dhikr / hadith, and a button for the reminders. */
    private fun gentleCard(): View {
        val it0 = Gentle.today()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setBackgroundResource(R.drawable.bg_station_idle)
            addView(TextView(this@MainActivity).apply {
                text = L.t("🌿 تذكيرات لطيفة", "Gentle reminders"); textSize = 17f
                setTypeface(typeface, Typeface.BOLD); setTextColor(getColor(R.color.title_text))
            })
            addView(TextView(this@MainActivity).apply {
                text = Gentle.text(it0); textSize = 17f; setLineSpacing(0f, 1.3f)
                setTypeface(typeface, Typeface.BOLD); setTextColor(getColor(R.color.text_primary))
            }, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
            addView(TextView(this@MainActivity).apply {
                text = Gentle.source(it0); textSize = 13f; setTextColor(getColor(R.color.text_secondary))
            }, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(4) })
            addView(TextView(this@MainActivity).apply {
                text = L.t("التنبيهات: الضحى، آخر ساعة من الجمعة، الثلث الأخير  ›", "Alerts: Duha, last hour of Friday, last third  ›")
                textSize = 14f; setTypeface(typeface, Typeface.BOLD); setTextColor(getColor(R.color.jami_gold))
                setPadding(0, dp(10), 0, dp(2)); isClickable = true
                setOnClickListener { gentleDialog() }
            })
        }
    }

    /** On / off for each gentle reminder (phone notifications). */
    private fun gentleDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        fun sw(label: String, on: Boolean, change: (Boolean) -> Unit) = box.addView(Switch(this).apply {
            text = label; textSize = 15f; isChecked = on; setTextColor(getColor(R.color.text_primary))
            setPadding(0, dp(10), 0, dp(10))
            setOnCheckedChangeListener { _, v -> change(v); Ga.ev(this@MainActivity, "gentle", label.take(20), if (v) "on" else "off") }
        })
        val dailyBtn = TextView(this)
        fun dailyLabel() { dailyBtn.text = L.t("وقت التذكير اليومي: ", "Daily reminder time: ") + Gentle.dailyTime(this) + "  ›" }
        sw(L.t("تذكير لطيف كل يوم", "A gentle reminder every day"), Gentle.dailyOn(this)) { Gentle.set(this, "g_daily", it) }
        box.addView(dailyBtn.apply {
            textSize = 14f; setTextColor(getColor(R.color.jami_gold)); setPadding(0, dp(2), 0, dp(10)); dailyLabel()
            setOnClickListener {
                val (h, m) = Gentle.dailyTime(this@MainActivity).split(":").map { it.toIntOrNull() ?: 0 }
                android.app.TimePickerDialog(this@MainActivity, { _, hh, mm ->
                    Gentle.setDailyTime(this@MainActivity, String.format(java.util.Locale.US, "%02d:%02d", hh, mm)); dailyLabel()
                }, h, m, false).show()
            }
        })
        sw(L.t("إظهار الشروق / الضحى في جدول الصلوات", "Show Sunrise / Duha in the prayer table"), Gentle.duhaRow(this)) { Gentle.set(this, "g_duha_row", it); recreate() }
        sw(L.t("صلاة الضحى (بعد الشروق بـ ${Gentle.duhaMin(this)} دقيقة)", "Duha prayer (${Gentle.duhaMin(this)} min after sunrise)"), Gentle.duhaOn(this)) { Gentle.set(this, "g_duha", it) }
        sw(L.t("آخر ساعة من يوم الجمعة (للدعاء)", "Last hour of Friday (for du'a)"), Gentle.friHourOn(this)) { Gentle.set(this, "g_frih", it) }
        sw(L.t("قيام الليل (الثلث الأخير)", "Night prayer (last third)"), Gentle.thirdOn(this)) { Gentle.set(this, "g_third", it) }
        sw(L.t("التبكير للجمعة (صباح الجمعة)", "Go early to Jumuah (Friday morning)"), Rewards.friOn(this)) {
            Rewards.save(this, false, Rewards.evTime(this), it, Rewards.rawOn(this)) }
        sw(L.t("السنن الرواتب (بعد أذان الظهر)", "Sunnah prayers (after Dhuhr adhan)"), Rewards.rawOn(this)) {
            Rewards.save(this, false, Rewards.evTime(this), Rewards.friOn(this), it) }
        AlertDialog.Builder(this)
            .setTitle(L.t("تذكيرات لطيفة", "Gentle reminders"))
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton(L.t("تم", "Done")) { _, _ -> checkAlerts() }
            .show()
    }

    /** Night look: a thin dark edge around important text so it stays clear. */
    private fun outline(tv: TextView) {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (night) tv.setShadowLayer(dp(2).toFloat(), 0f, 0f, Color.BLACK) else tv.setShadowLayer(0f, 0f, 0f, 0)
    }

    private fun suhoorTime(m: Int): String {
        val h = m / 60; val mm = m % 60
        val hs = when (h) { 0 -> ""; 1 -> L.t("ساعة", "1 h"); 2 -> L.t("ساعتين", "2 h"); else -> L.t("$h ساعات", "$h h") }
        val ms = if (mm == 0) "" else L.t("$mm دقيقة", "$mm min")
        return listOf(hs, ms).filter { it.isNotEmpty() }.joinToString(L.t(" و", " ")).ifEmpty { L.t("5 دقائق", "5 min") }
    }

    private fun suhoorLabel(@Suppress("UNUSED_PARAMETER") sw: Switch) = suhoorShow()

    /** How long before Fajr for the suhoor alert: 5 minutes to 4 hours. */
    private fun suhoorMinDialog(sw: Switch) {
        // Two wheels: hours (0-4) and minutes (0-59), to choose the exact time before Fajr
        val cur = Prefs.suhoorMin(this)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(dp(16), dp(10), dp(16), 0) }
        val hp = NumberPicker(this).apply { minValue = 0; maxValue = 4; value = cur / 60; wrapSelectorWheel = false }
        val mp = NumberPicker(this).apply { minValue = 0; maxValue = 59; value = cur % 60 }
        fun lbl(t: String) = TextView(this).apply { text = t; textSize = 16f; setPadding(dp(8), 0, dp(16), 0) }
        row.addView(hp); row.addView(lbl(L.t("ساعة", "h"))); row.addView(mp); row.addView(lbl(L.t("دقيقة", "min")))
        AlertDialog.Builder(this)
            .setTitle(L.t("تنبيه السحور قبل الفجر بـ", "Suhoor alert before Fajr"))
            .setView(row)
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ ->
                val m = (hp.value * 60 + mp.value).coerceIn(5, 240)
                Prefs.setSuhoorMin(this, m)
                Alerts.scheduleNext(this)
                suhoorLabel(sw)
            }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null)
            .show()
    }

    /** Minutes before adhan for the "adhan soon" alert. */
    private fun preMinDialog() {
        val opts = intArrayOf(5, 10, 15, 20)
        val cur = Prefs.preMin(this)
        AlertDialog.Builder(this)
            .setTitle(L.t("التنبيه قبل الأذان", "Alert before adhan"))
            .setSingleChoiceItems(opts.map { L.t("$it دقائق", "$it minutes") }.toTypedArray(), opts.indexOf(cur).coerceAtLeast(0)) { d, i ->
                Prefs.setPreMin(this, opts[i])
                Alerts.scheduleNext(this)
                showTone()
                d.dismiss()
            }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null)
            .show()
    }

    /** "Car connection settings": its own box — riding dua, a line, then morning/evening adhkar and the voice. */
    private fun carBox(swDua: Switch, swAdhkar: Switch) {
        val parent = swDua.parent as ViewGroup
        val at = parent.indexOfChild(swDua)
        parent.removeView(swDua); parent.removeView(swAdhkar)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(4), dp(14), dp(12))
        }
        fun note(ar: String, en: String) = TextView(this).apply {
            text = L.t(ar, en); textSize = 13f; setTextColor(getColor(R.color.text_secondary))
        }
        box.addView(SetUi(this).row(R.drawable.s7_car, L.t("إعدادات الربط بالسيارة", "🚗 Car connection settings")).apply { setPadding(0, dp(8), 0, 0) })
        box.addView(note("تعمل عند اتصال الجوال بالبلوتوث أو الكيبل بالسيارة.", "Works when the phone connects to the car by Bluetooth or cable."),
            LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(4) })
        fun sw(v: Switch) = box.addView(v.apply { background = null; setPadding(0, dp(8), 0, dp(8))
            thumbTintList = null; trackTintList = null; switchMinWidth = dp(50)
            setThumbResource(R.drawable.set_sw_thumb); setTrackResource(R.drawable.set_sw_track) },
            LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
        sw(swDua)
        box.addView(note("🔊 الصوت: قراءة الجوال", "🔊 Voice: phone reading voice"))
        box.addView(View(this).apply { setBackgroundColor(getColor(R.color.set_line)) },
            LinearLayout.LayoutParams(-1, dp(1)).also { it.topMargin = dp(12); it.bottomMargin = dp(4) })
        sw(swAdhkar)
        val voice = TextView(this).apply {
            textSize = 14f; setTextColor(getColor(R.color.accent_text))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(10), 0, dp(10)); isClickable = true
        }
        fun showVoice() {
            voice.text = L.t("🔊 القارئ: ", "🔊 Reader: ") + (if (CarVoice.adhkarReader(this))
                L.t("صوت قارئ", "Human reader") else L.t("قراءة الجوال", "Phone reading voice")) + "  ›"
        }
        showVoice()
        voice.setOnClickListener {
            val opts = arrayOf(L.t("🎙️ صوت قارئ (يحتاج إنترنت)", "🎙️ Human reader (needs internet)"),
                L.t("📱 قراءة الجوال (بدون إنترنت)", "📱 Phone reading voice (no internet)"))
            AlertDialog.Builder(this)
                .setTitle(L.t("قارئ أذكار الصباح والمساء", "Reader for morning/evening adhkar"))
                .setSingleChoiceItems(opts, if (CarVoice.adhkarReader(this)) 0 else 1) { d, i ->
                    CarVoice.setAdhkarReader(this, i == 0); showVoice(); d.dismiss()
                }
                .setNegativeButton(L.t("إغلاق", "Close"), null).show()
        }
        box.addView(voice)
        parent.addView(box, at, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
    }

    // ---- Floating radio player: shows at the bottom while the radio is on and its card is off screen ----
    private var floatBar: LinearLayout? = null
    private var floatName: TextView? = null
    private var floatPlay: TextView? = null
    private var floatKey = ""

    private fun buildFloat() {
        val sv = rootSv
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(18), dp(10), dp(12), dp(14))
            elevation = dp(8).toFloat()
            // Pinned to the bottom edge (full width), rounded on top only
            background = android.graphics.drawable.GradientDrawable().apply {
                val r = dp(20).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f); setColor(Color.parseColor("#0A4A37"))
                setStroke(dp(2), Color.parseColor("#F6D46B"))
            }
            visibility = View.GONE
            isClickable = true
            setOnClickListener {   // tap the bar: go to the radio card
                // this@MainActivity: inside the bar, findViewById alone looks only in the bar itself (null = crash)
                var v: View = this@MainActivity.findViewById(R.id.radioBar) ?: return@setOnClickListener; var y = 0
                while (v.parent is View && v.parent !== sv) { y += v.top; v = v.parent as View }
                sv.smoothScrollTo(0, (y - dp(12)).coerceAtLeast(0))
            }
        }
        floatName = TextView(this).apply {
            textSize = 15f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(Color.WHITE); setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        bar.addView(floatName, LinearLayout.LayoutParams(0, -2, 1f))
        fun btn(onClick: () -> Unit) = TextView(this).apply {
            textSize = 20f; gravity = android.view.Gravity.CENTER
            setTextColor(Color.parseColor("#0B3D2E"))
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Color.parseColor("#F6D46B"))
            }
            setOnClickListener { onClick(); radioLastShown = ""; showRadioBar(); handler.removeCallbacks(ringTick); handler.post(ringTick) }
        }
        // Shown only while the radio plays, so one stop button is enough (no pause)
        bar.addView(btn { RadioService.stop(this) }.apply { text = "⏹"; contentDescription = L.t("إيقاف الإذاعة", "Stop radio") },
            LinearLayout.LayoutParams(dp(46), dp(46)).also { it.marginStart = dp(8) })
        findViewById<android.widget.FrameLayout>(R.id.rootFrame).addView(bar,
            android.widget.FrameLayout.LayoutParams(-1, -2, android.view.Gravity.BOTTOM).also {
                it.setMargins(-dp(2), 0, -dp(2), -dp(2))   // hide the side and bottom edge lines
            })
        floatBar = bar
        sv.viewTreeObserver.addOnScrollChangedListener { updateFloat() }
    }

    private fun updateFloat() {
        val bar = floatBar ?: return
        val cur = RadioService.current
        val card = findViewById<View>(R.id.radioBar)
        val r = android.graphics.Rect()
        val cardSeen = card.isShown && card.getGlobalVisibleRect(r) && r.height() > card.height / 3
        // Only while the radio is playing, and the radio card is off screen
        val show = cur != null && !RadioService.paused && !cardSeen
        val want = if (show) View.VISIBLE else View.GONE
        if (bar.visibility != want) {
            bar.visibility = want
            // Room under the content so the pinned bar never covers it
            findViewById<View>(R.id.rootScroll).let { it.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, dp(if (show) 96 else 24)) }
        }
        if (!show) return
        val playing = !RadioService.paused
        val key = "$cur|$playing|${L.lang}"
        if (key == floatKey) return
        floatKey = key
        floatName?.text = RadioService.station(cur)?.label ?: ""
        floatPlay?.text = if (playing) "⏸" else "▶"
        floatPlay?.contentDescription = if (playing) L.t("إيقاف مؤقت", "Pause") else L.t("تشغيل", "Play")
    }

    /** Look (day / night / auto) as one box with 3 buttons, instead of a list that opens. */
    private fun themeBox() {
        val th = findViewById<TextView>(R.id.btnTheme)
        val parent = th.parent as ViewGroup
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_surface)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        box.addView(TextView(this).apply {
            text = L.t("🎨 المظهر", "🎨 Look"); textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.text_primary))
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cur = Prefs.theme(this)
        for ((id, ar, en) in listOf(Triple("day", "☀️ فاتح", "☀️ Light"), Triple("night", "داكن", "Dark"),
                Triple("auto", "📱 تلقائي", "📱 Auto"))) {
            val on = id == cur
            row.addView(TextView(this).apply {
                text = L.t(ar, en); textSize = 15f
                gravity = android.view.Gravity.CENTER
                minHeight = dp(48)
                setTypeface(typeface, if (on) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setTextColor(if (on) Color.WHITE else getColor(R.color.text_primary))
                setBackgroundResource(R.drawable.bg_station_idle)
                if (on) background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat(); setColor(getColor(R.color.jami_gold))
                }
                isClickable = true
                contentDescription = L.t(ar, en)
                setOnClickListener {
                    if (id == Prefs.theme(this@MainActivity)) return@setOnClickListener
                    Prefs.setTheme(this@MainActivity, id); Look.apply(this@MainActivity); recreate()
                }
            }, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginStart = dp(4); it.marginEnd = dp(4) })
        }
        box.addView(row, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
        parent.addView(box, parent.indexOfChild(th), LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
        th.visibility = View.GONE
    }

    /** Day / night / auto look. */
    private fun themeDialog() {
        val opts = arrayOf("auto", "day", "night")
        val cur = Prefs.theme(this)
        AlertDialog.Builder(this)
            .setTitle(L.t("المظهر", "Look"))
            .setSingleChoiceItems(opts.map { Look.label(it) }.toTypedArray(), opts.indexOf(cur).coerceAtLeast(0)) { d, i ->
                d.dismiss()
                if (opts[i] == cur) return@setSingleChoiceItems
                Prefs.setTheme(this, opts[i])
                Look.apply(this)
                recreate()
            }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null)
            .show()
    }

    private fun share() {
        val i = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, Config.SHARE_TEXT)
        startActivity(Intent.createChooser(i, L.t("شارك التطبيق", "Share the app")))
    }

    /** User can change iqama minutes for each prayer. */
    private fun iqamaDialog() {
        val loc = Prefs.location(this) ?: run {
            // Iqama times depend on the country: we need the user's place first
            Toast.makeText(this, L.t("حدد موقعك أولًا", "Choose your location first"), Toast.LENGTH_LONG).show()
            startActivity(MapPickActivity.intent(this))
            return
        }
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(40, 20, 40, 0)
        val pickers = mutableMapOf<Prayer, NumberPicker>()
        for (p in Prayer.values()) {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            val tv = TextView(this)
            tv.text = L.t("${p.ar} (دقيقة)", "${p.ar} (minutes)")
            tv.textSize = 16f
            r.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val np = NumberPicker(this)
            np.minValue = 0
            np.maxValue = 60
            np.value = PrayerCalc.iqamaMinutes(this, loc.first, loc.second, p)
            r.addView(np)
            pickers[p] = np
            box.addView(r)
        }
        // In a scroll view: with 5 pickers, Isha was cut off on small screens
        val sc = android.widget.ScrollView(this).apply { addView(box) }
        AlertDialog.Builder(this)
            .setTitle(L.t("وقت الإقامة بعد الأذان", "Iqama time after adhan"))
            .setView(sc)
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ ->
                pickers.forEach { (p, np) -> Prefs.setIqama(this, p, np.value) }
                renderTimes(); Alerts.scheduleNext(this); alertsPanel?.build()
            }
            .setNeutralButton(L.t("الافتراضي", "Default")) { _, _ ->
                Prayer.values().forEach { Prefs.setIqama(this, it, -1) }
                renderTimes(); Alerts.scheduleNext(this)
            }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null)
            .show()
    }

    /**
     * Android 15 draws the app under the status bar and the navigation bar.
     * Add padding so nothing is hidden at the top or bottom.
     */
    private fun fitSystemBars() {
        val root = (findViewById<ViewGroup>(android.R.id.content)).getChildAt(0) ?: return
        val start = intArrayOf(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingBottom)
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(start[0] + b.left, start[1] + b.top, start[2] + b.right, start[3] + b.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(start[0] + insets.systemWindowInsetLeft, start[1] + insets.systemWindowInsetTop,
                    start[2] + insets.systemWindowInsetRight, start[3] + insets.systemWindowInsetBottom)
            }
            insets
        }
        root.requestApplyInsets()
    }

    /** Set screen direction and all fixed texts in the chosen language. */
    private fun applyLanguage() {
        findViewById<View>(R.id.rootFrame).layoutDirection =
            View.LAYOUT_DIRECTION_RTL  // same layout in every language
        fun b(id: Int, ar: String, en: String) { findViewById<TextView>(id).text = L.t(ar, en) }
        b(R.id.tvAppName, "أقرب مسجد", "Aqrab Masjid")
        drawTop()
        b(R.id.btnGoText, "أقرب مسجد / جامع", "Nearest mosque / Jami")
        b(R.id.btnJamiText, "أقرب جامع", "Nearest Jami")
        findViewById<View>(R.id.tvServices).visibility = View.GONE
        b(R.id.tvGrpMosques, "المساجد", "Mosques")
        b(R.id.tvGrpContact, "مركز الدعم والتواصل", "Support and contact center")
        b(R.id.tileIslamText, "تعرّف على الإسلام", "Discover Islam")
        b(R.id.tvRecommended, "تطبيقات ومواقع ننصح بها", "Recommended apps and sites")
        b(R.id.btnPrivacy, "سياسة الخصوصية", "Privacy policy")
        b(R.id.btnAbout, "عن أقرب مسجد", "About Aqrab Masjid")
        b(R.id.radioLabel, "الإذاعة", "Radio")
        b(R.id.radioRecs, "تسجيلاتي", "My clips")
        drawStationsHead()
        // Night look: clear edge around the main texts
        for (id in listOf(R.id.tvHeroLabel, R.id.tvHeroName, R.id.tvHeroAdhan, R.id.tvIqamaLeft, R.id.btnGoText,
                R.id.btnJamiText, R.id.tvMode, R.id.radioName, R.id.radioStatus, R.id.tvStations))
            findViewById<TextView>(id)?.let { outline(it) }
        b(R.id.tileQuranText, "القرآن", "Quran")
        b(R.id.tileAdhkarText, "الأذكار", "Adhkar")
        b(R.id.tileQiratText, "قيراط", "Qirat")
        b(R.id.tileShareText, "شارك التطبيق", "Share the app")
        b(R.id.tileGcalText, "شارك أوقات الأذان والإقامة عبر التقويم", "Share adhan & iqama times via calendar")
        b(R.id.btnAtheerText, "إذاعة أثير", "Atheer Radio")
        b(R.id.btnHisnText, "حصن المسلم", "Hisn al-Muslim")
        b(R.id.tileAddText, "أضف مسجد", "Add a mosque")
        b(R.id.tileNearText, "خريطة المساجد والمقابر", "Mosques & cemeteries map")
        b(R.id.tvMore, "المزيد", "More")
        b(R.id.switchAlerts, "تنبيه قبل الأذان، وعند الأذان، وبعده بـ 7 دقائق، وعند الإقامة", "Alert before adhan, at adhan, 7 minutes later, and at iqama")
        b(R.id.btnExact, "اسمح بالتنبيه في الوقت الدقيق", "Allow exact-time alerts")
        b(R.id.btnTarteelText, "ترتيل", "Tarteel")
        b(R.id.btnWahyText, "وحي", "Wahy")
        b(R.id.btnMobasherText, "القرآن مباشر", "Quran Mobasher")
    }

    /** Dark icons on the top bar in day mode, light icons in night mode. */
    private fun matchSystemBars() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        if (Build.VERSION.SDK_INT >= 30) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (night) 0 else light, light)
        }
    }

    /** «أقرب مسجد / جامع»: soft, slow pulse so the eye finds it (off when the phone asks for less motion). */
    private fun goPulse() {
        val b = findViewById<View>(R.id.btnGo) ?: return
        val scale = android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        if (scale == 0f) return
        val sx = android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.03f)
        val sy = android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.03f)
        android.animation.ObjectAnimator.ofPropertyValuesHolder(b, sx, sy).apply {
            duration = 1200; repeatCount = android.animation.ValueAnimator.INFINITE; repeatMode = android.animation.ValueAnimator.REVERSE
            interpolator = android.view.animation.AccelerateDecelerateInterpolator(); start()
        }
        val ic = findViewById<View>(R.id.btnGoIcon) ?: return
        android.animation.ObjectAnimator.ofFloat(ic, View.TRANSLATION_Y, 0f, -4 * resources.displayMetrics.density, 0f).apply {
            duration = 1600; startDelay = 400; repeatCount = android.animation.ValueAnimator.INFINITE; start()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private lateinit var reminderBtn: TextView
    private lateinit var suqyaBtn: TextView
    private lateinit var calcBtn: TextView
    private lateinit var addMosqueBtn: TextView
    private var radioCard: AccCard? = null
    private lateinit var widgetsBtn: TextView

    /** Card body: scrolls inside itself when it is taller than the free space. */
    private class MaxScroll(c: android.content.Context) : android.widget.ScrollView(c) {
        var maxH = Int.MAX_VALUE
        private val dn = c.resources.displayMetrics.density
        private val thumb = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val edge = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeWidth = 1.5f * c.resources.displayMetrics.density; color = 0xFF8C6A0E.toInt() }
        override fun onMeasure(w: Int, h: Int) {
            // An exact height comes only while the card is opening / closing
            if (View.MeasureSpec.getMode(h) == View.MeasureSpec.EXACTLY) super.onMeasure(w, h)
            else super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST))
        }
        // No long thin bar: a short, thick gold handle on the side shows where you are
        override fun awakenScrollBars(): Boolean { invalidate(); return false }
        override fun onScrollChanged(l: Int, t: Int, ol: Int, ot: Int) { super.onScrollChanged(l, t, ol, ot); invalidate() }
        override fun draw(canvas: android.graphics.Canvas) {
            super.draw(canvas)
            val child = getChildAt(0) ?: return
            val max = child.height - height
            if (max <= 24) return
            val w = 8 * dn; val h = 48 * dn; val m = 6 * dn
            val top = scrollY + m + (scrollY.toFloat() / max) * (height - h - 2 * m)
            val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
            val x = if (rtl) scrollX + 3 * dn else scrollX + width - w - 3 * dn
            thumb.shader = android.graphics.LinearGradient(0f, top, 0f, top + h, 0xFFF7D560.toInt(), 0xFFC8920F.toInt(), android.graphics.Shader.TileMode.CLAMP)
            val r = android.graphics.RectF(x, top, x + w, top + h)
            canvas.drawRoundRect(r, w, w, thumb); canvas.drawRoundRect(r, w, w, edge)
        }
    }
    private class AccCard(val head: TextView, val box: MaxScroll, val title: String, val icon: Int)
    private val accCards = mutableListOf<AccCard>()
    private val royalFont: Typeface by lazy { androidx.core.content.res.ResourcesCompat.getFont(this, R.font.reem_kufi_bold) ?: Typeface.DEFAULT_BOLD }
    /** Clear, sharp font for all normal texts and numbers (Reem Kufi only for big titles). */
    private val clearFont: Typeface by lazy { androidx.core.content.res.ResourcesCompat.getFont(this, R.font.tajawal_bold) ?: Typeface.DEFAULT_BOLD }
    /** Card titles: clear font by default, Kufi when chosen in settings «الخط» (same as the site). */
    private val titleFont: Typeface by lazy { if (Prefs.font(this) == "kufi") royalFont else clearFont }
    private fun royalAll(v: View) {
        if (v is TextView) v.typeface = if (v.id == R.id.tvHeroName) royalFont else clearFont
        if (v is ViewGroup) for (i in 0 until v.childCount) royalAll(v.getChildAt(i))
    }
    /** Sub tabs: same formal font, words centered. */
    private fun royalText(v: View) {
        if (v is TextView && v !is android.widget.Button && v.id != R.id.layoutTimes) { v.typeface = clearFont }
        if (v is ViewGroup && v.id != R.id.layoutTimes && v !== calBox) for (i in 0 until v.childCount) royalText(v.getChildAt(i))
    }
    private fun forClear(v: View) { if (v is TextView) v.typeface = clearFont; if (v is ViewGroup) for (i in 0 until v.childCount) forClear(v.getChildAt(i)) }
    /** The open card is only as tall as its content (max 70% of the screen), so the other cards stay in view. */
    private fun accFit() {
        val sv = findViewById<View>(R.id.rootScroll)
        sv.post {
            // The open card takes only the space it needs (at most 70% of the screen); longer content scrolls with a visible bar.
            val avail = ((sv.height - sv.paddingTop - sv.paddingBottom) * 0.7).toInt().coerceAtLeast(dp(220))
            // Prayer times open to full height (the page scrolls); the other cards keep the 70% limit
            accCards.forEach { c -> val lim = if (c.box.findViewById<View>(R.id.layoutTimes) != null) Int.MAX_VALUE else avail
                if (c.box.maxH != lim || c.box.minimumHeight != 0) { c.box.maxH = lim; c.box.minimumHeight = 0
                c.box.isVerticalScrollBarEnabled = false; c.box.requestLayout() } }
        }
    }

    private fun accDraw(c: AccCard, open: Boolean = c.box.visibility == View.VISIBLE) {
        c.head.text = c.title
        c.head.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            if (open) intArrayOf(Color.parseColor("#E2B54A"), Color.parseColor("#F4D77E"), Color.parseColor("#C99A2E"))
            else intArrayOf(Color.parseColor("#0B3D2E"), Color.parseColor("#0F5A42"), Color.parseColor("#0B3D2E"))).apply {
            cornerRadius = dp(16).toFloat(); setStroke(dp(2), Color.parseColor(if (open) "#B58A1E" else "#C9A227")) }
        c.head.setTextColor(Color.parseColor(if (open) "#0B3D2E" else "#F6E7B0"))
        // Open / close arrow at the end of every card title
        val chev = getDrawable(if (open) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down)?.mutate()
        chev?.setTint(Color.parseColor(if (open) "#0B3D2E" else "#E5B321"))
        // Gold icon at the start (dark green when the card is open)
        val icon = getDrawable(c.icon)?.mutate()
        if (open) icon?.setTint(Color.parseColor("#0B3D2E"))
        c.head.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, chev, null)
        c.head.compoundDrawablePadding = dp(6)
        c.head.contentDescription = c.title + L.t(if (open) " — مفتوح" else " — مغلق", if (open) " — open" else " — closed")
    }

    /** Soft start and soft stop, like water. */
    private val soft = android.view.animation.Interpolator { k ->
        if (k >= 1f) 1f else ((1 - (1 + 8 * k) * Math.exp(-8.0 * k)) / (1 - 9 * Math.exp(-8.0))).toFloat() }
    /** The move now running (cards or back to top). */
    private var accAnim: android.animation.Animator? = null

    /**
     * Accordion: open one card, close the others. Tapping the open card closes it.
     * 1 Jan 2027: one soft move. The old card closes, the new one opens and the page follows the tapped title in the
     * same frames, so the title never jumps and the page never drops to its end.
     */
    private fun accOpen(c: AccCard?, scroll: Boolean) {
        accAnim?.end()
        val sv = rootSv
        val closing = accCards.filter { it.box.visibility == View.VISIBLE }
        val opening = c?.takeIf { it.box.visibility != View.VISIBLE }
        val follow = scroll && c != null && !getSharedPreferences("ui", MODE_PRIVATE).getBoolean("drive", true)
        fun finish() {
            closing.forEach { it.box.visibility = View.GONE }
            (closing + listOfNotNull(opening)).forEach { it.box.alpha = 1f
                it.box.layoutParams = it.box.layoutParams.also { p -> p.height = ViewGroup.LayoutParams.WRAP_CONTENT } }
        }
        accCards.forEach { accDraw(it, it === opening) }
        opening?.box?.let { it.visibility = View.VISIBLE; it.scrollTo(0, 0) }
        accFit()
        if (!scroll || !android.animation.ValueAnimator.areAnimatorsEnabled() || !sv.isLaidOut) {
            finish()
            if (follow && opening != null) sv.post { sv.scrollTo(0, (headTop(c!!) - dp(34)).coerceAtLeast(0)) }
            return
        }
        val avail = ((sv.height - sv.paddingTop - sv.paddingBottom) * 0.7).toInt().coerceAtLeast(dp(220))
        val sizes = closing.map { Triple(it.box, it.box.height, 0) } + listOfNotNull(opening?.let {
            it.box.maxH = if (it.box.findViewById<View>(R.id.layoutTimes) != null) Int.MAX_VALUE else avail
            val w = (it.box.parent as View).let { p -> p.width - p.paddingLeft - p.paddingRight } -
                (it.box.layoutParams as ViewGroup.MarginLayoutParams).let { m -> m.leftMargin + m.rightMargin }
            it.box.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            Triple(it.box, 0, it.box.measuredHeight) })
        val at0 = if (c != null) headTop(c) - sv.scrollY else 0     // where the title is on the screen now
        var at = at0.toFloat()
        val at1 = if (opening != null) dp(34) else at0.coerceAtLeast(dp(4))
        fun size(e: Float) = sizes.forEach { (b, from, to) ->
            val h = (from + (to - from) * e).toInt().coerceAtLeast(1)
            b.alpha = (h / dp(90).toFloat()).coerceAtMost(1f)
            b.layoutParams = b.layoutParams.also { it.height = h } }
        // The page follows after every new layout, before it is drawn
        val hold = android.view.ViewTreeObserver.OnPreDrawListener {
            if (follow) sv.scrollTo(0, (headTop(c!!) - at.toInt()).coerceAtLeast(0)); true }
        sv.viewTreeObserver.addOnPreDrawListener(hold)
        size(0f)
        val an = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(560L)
        an.interpolator = soft
        an.addUpdateListener { val e = it.animatedValue as Float; at = at0 + (at1 - at0) * e; size(e) }
        an.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) {
                finish(); accFit()
                // one more frame with the final sizes, then the page is free
                sv.postOnAnimation { sv.post { if (sv.viewTreeObserver.isAlive) sv.viewTreeObserver.removeOnPreDrawListener(hold)
                    if (accAnim === an) accAnim = null } }
            } })
        accAnim = an
        an.start()
    }
    /** Place of a card title inside the page. */
    private fun headTop(c: AccCard): Int { val r = android.graphics.Rect(); c.head.getDrawingRect(r); rootSv.offsetDescendantRectToMyCoords(c.head, r); return r.top }

    /** One card: a title button and its body under it (closed at start). */
    private fun foldSection(home: ViewGroup, title: String, icon: Int, views: List<View>, open: Boolean = false): AccCard {
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(8)) }
        views.forEach { v -> (v.parent as? ViewGroup)?.removeView(v)
            body.addView(v, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) }) }
        royalText(body)
        val box = MaxScroll(this).apply { isNestedScrollingEnabled = true; isVerticalScrollBarEnabled = false; setWillNotDraw(false)
            visibility = if (open) View.VISIBLE else View.GONE; addView(body, ViewGroup.LayoutParams(-1, -2))
            // Clear gold frame around the open card
            background = android.graphics.drawable.GradientDrawable().apply { setColor(getColor(R.color.surface)); setStroke(dp(3), 0xFFC9A227.toInt())
                cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, dp(16).toFloat(), dp(16).toFloat(), dp(16).toFloat(), dp(16).toFloat()) }
            setPadding(dp(10), 0, dp(10), dp(4)) }
        val head = TextView(this).apply {
            // Royal tab: deep green with a gold line and gold words (gold when open), formal font
            textSize = 20f; typeface = titleFont
            gravity = android.view.Gravity.CENTER
            minHeight = dp(64); maxLines = 2; elevation = dp(4).toFloat()
            setPadding(dp(16), dp(10), dp(16), dp(10)); isClickable = true; isFocusable = true
        }
        val c = AccCard(head, box, title, icon)
        accCards += c
        accDraw(c)
        head.setOnClickListener { accOpen(c, true) }
        home.addView(head, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
        home.addView(box, LinearLayout.LayoutParams(-1, -2))
        return c
    }

    private fun moreBtnTxt(label: String, click: () -> Unit) = TextView(this).apply {
        text = label; textSize = 15f; setTextColor(getColor(R.color.text_primary)); setBackgroundResource(R.drawable.bg_surface)
        setTypeface(typeface, Typeface.BOLD); setPadding(dp(16), dp(16), dp(16), dp(16)); isClickable = true; isFocusable = true
        setOnClickListener { click() }
    }

    /** Section title, same look as «المساجد» / «مركز الدعم والتواصل». */
    private fun groupTitle(t: String) = TextView(this).apply {
        text = t; textSize = 17f; setTypeface(typeface, Typeface.BOLD)
        setTextColor(getColor(R.color.text_secondary)); gravity = android.view.Gravity.CENTER
    }

    /**
     * Order of the full app (under «كل الخدمات»):
     * times → Quran & adhkar → calendar → mosques → «المزيد»:
     * recommended apps (incl. water) → virtues → widgets → settings →
     * support (WhatsApp, Telegram, email) → report / suggest → calendar share, share app → the rest.
     */
    /** Version shown to the user at the bottom of «كل الخدمات», e.g. «الإصدار 1.1 (بناء 340)». */
    private fun addVersionLine() {
        val home = findViewById<ViewGroup>(R.id.homeSection) ?: return
        val (name, code) = try {
            val pi = packageManager.getPackageInfo(packageName, 0)
            (pi.versionName ?: "") to (if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong())
        } catch (_: Exception) { "" to 0L }
        home.addView(TextView(this).apply {
            text = L.t("الإصدار $name (بناء $code)", "Version $name (build $code)")
            textSize = 14f; typeface = clearFont; gravity = android.view.Gravity.CENTER
            setTextColor(getColor(R.color.text_hint)); setPadding(0, dp(18), 0, dp(24))
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun orderHome() {
        val home = findViewById<ViewGroup>(R.id.homeSection)
        val tvMore = findViewById<View>(R.id.tvMore)
        fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(top) }
        fun tlp() = LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(24); it.marginStart = dp(4) }
        fun detach(v: View) { (v.parent as? ViewGroup)?.removeView(v) }
        // Find every view first: once taken off the screen, findViewById cannot see them
        val layoutTimes = findViewById<View>(R.id.layoutTimes)
        val tvMethod = findViewById<View>(R.id.tvMethod)
        val quranRow = findViewById<View>(R.id.tileQuran).parent as View
        val mosqTitle = findViewById<View>(R.id.tvGrpMosques)
        val mosqRow = findViewById<View>(R.id.tileNear).parent as View
        val recTitle = findViewById<View>(R.id.tvRecommended)
        val recTiles = listOf(R.id.btnTarteel, R.id.btnWahy, R.id.btnMobasher, R.id.btnHisn, R.id.tileIslam, R.id.tileQirat).map { findViewById<View>(it) }
        val contactTitle = findViewById<View>(R.id.tvGrpContact)
        val contactRow = findViewById<View>(R.id.btnWaHelp).parent as ViewGroup
        val shareRow = findViewById<View>(R.id.tileShare).parent as ViewGroup
        val ids = listOf(R.id.switchAlerts, R.id.btnPreMin, R.id.btnTone)
        val suhoorV: View? = findViewById(R.id.switchSuhoor)
        val alertViews = ids.map { findViewById<View>(it) }
        val carBoxV = findViewById<View>(R.id.switchCarDua).parent as View
        val themeV = (0 until home.childCount).map { home.getChildAt(it) }.firstOrNull { it is LinearLayout && it.findViewById<View>(R.id.btnTheme) == null && home.indexOfChild(it) == home.indexOfChild(findViewById(R.id.btnTheme)) - 1 }
        val endIds = listOf(R.id.btnExact, R.id.btnAbout, R.id.btnPrivacy)
        val endViews = endIds.mapNotNull { findViewById<View>(it) }
        val hideViews = listOf(R.id.btnAtheer, R.id.btnBug, R.id.btnSuggest, R.id.btnTheme).mapNotNull { findViewById<View>(it) }
        // Take everything off, then put it back in the new order
        val all = (0 until home.childCount).map { home.getChildAt(it) }
        all.forEach { home.removeView(it) }
        recTiles.forEach { detach(it) }
        // Views not shown any more stay in a hidden box (other code still looks for them)
        val holder = LinearLayout(this).apply { visibility = View.GONE; orientation = LinearLayout.VERTICAL }
        hiddenBox = holder

        findViewById<View>(R.id.tvServices)?.visibility = View.GONE
        // Atheer (it is a radio app; our stations are the same mp3quran radios), report and suggest: not shown
        hideViews.forEach { detach(it); holder.addView(it) }
        tvMore.visibility = View.GONE   // no "More" word above the recommended apps
        // All titles centered
        listOf(recTitle, contactTitle, mosqTitle).forEach { (it as? TextView)?.gravity = android.view.Gravity.CENTER; it.layoutParams = (it.layoutParams ?: LinearLayout.LayoutParams(-1, -2)).also { p -> p.width = -1 } }

        // Mosques section removed (map of mosques and cemeteries): kept hidden only
        holder.addView(mosqTitle); holder.addView(mosqRow)
        // Cards (accordion): one card open, the others closed. Order:
        // radio → prayer times (open at start) → Quran & adhkar → calendar → virtues →
        // recommended apps → settings → contact us
        accCards.clear()
        tvMethod.visibility = View.GONE
        // 1. Radio
        val rs = findViewById<ViewGroup>(R.id.radioSection)
        if (rs != null) { rs.setPadding(0, 0, 0, 0)
            findViewById<View>(R.id.radioList)?.visibility = View.VISIBLE
            findViewById<View>(R.id.tvStations)?.visibility = View.GONE
            radioCard = foldSection(home, L.t("الإذاعات", "Radio"), R.drawable.mi_radio, listOf(rs)) }
        // Adhkar: morning, evening, after prayer (Quran is its own section)
        findViewById<View>(R.id.tileAdhkar)?.visibility = View.GONE
        fun dk(label: String, tab: Int) = TextView(this).apply {
            text = label; textSize = 19f; typeface = clearFont; gravity = android.view.Gravity.CENTER
            setTextColor(Color.parseColor("#F8E7B0")); setPadding(dp(8), dp(8), dp(8), dp(8)); isClickable = true; isFocusable = true
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0F5A42"), Color.parseColor("#0B3D2E"))).apply { cornerRadius = dp(18).toFloat(); setStroke(dp(2), Color.parseColor("#C9A227")) }
            setOnClickListener { Ga.ev(this@MainActivity, "main", "adhkar", "tab$tab")
                startActivity(Intent(this@MainActivity, AdhkarActivity::class.java).putExtra("tab", tab)) }
        }
        // Quran button: same look as the adhkar squares (green, gold line, cream words, no icon)
        findViewById<ViewGroup>(R.id.tileQuran)?.let { q ->
            for (i in 0 until q.childCount) if (q.getChildAt(i) !is TextView) q.getChildAt(i).visibility = View.GONE
            q.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0F5A42"), Color.parseColor("#0B3D2E"))).apply { cornerRadius = dp(18).toFloat(); setStroke(dp(2), Color.parseColor("#C9A227")) }
            q.minimumHeight = dp(96)
            findViewById<TextView>(R.id.tileQuranText)?.apply { setTextColor(Color.parseColor("#F8E7B0")); textSize = 21f; (layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = 0 }
        }
        // 2. Al-Baqiyat As-Salihat: own section right under the radio
        // Tap the title to open the page directly (no inner button)
        foldSection(home, L.t("الباقيات الصالحات", "Al-Baqiyat As-Salihat"), R.drawable.mi_baqiyat, emptyList()).head.setOnClickListener {
            Ga.ev(this@MainActivity, "main", "baqiyat", "tap"); startActivity(Intent(this@MainActivity, BaqiyatActivity::class.java)) }
        // 3. Holy Quran: own section (tap the title to open the mushaf directly)
        detach(quranRow)
        foldSection(home, L.t("القرآن الكريم", "Holy Quran"), R.drawable.mi_quran, emptyList()).head.setOnClickListener {
            Ga.ev(this@MainActivity, "main", "quran", "tap"); startActivity(Intent(this@MainActivity, QuranActivity::class.java)) }
        // 4. Prayer times
        prayerPage.visibility = View.GONE; calSetPage.visibility = View.GONE
        timesCard = foldSection(home, L.t("أوقات الصلاة", "Prayer times"), R.drawable.mi_times, listOf(layoutTimes, prayerPage))
        val sq = dp(140)
        fun dkRow(a: View, b: View) = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            addView(a, LinearLayout.LayoutParams(0, sq, 1f).also { it.marginEnd = dp(5) })
            addView(b, LinearLayout.LayoutParams(0, sq, 1f).also { it.marginStart = dp(5) }) }
        val dkSec = foldSection(home, L.t("الأذكار", "Adhkar"), R.drawable.mi_adhkar, listOf(
            dkRow(dk(L.t("أذكار الصباح", "Morning adhkar"), 0), dk(L.t("أذكار المساء", "Evening adhkar"), 1)),
            dkRow(dk(L.t("أذكار بعد الصلاة", "After prayer"), 2), dk(L.t("أذكار النوم", "Sleep adhkar"), 4)),
            dk(L.t("دعاء الركوب", "Riding dua"), 3).also { it.minHeight = dp(96); it.layoutParams = LinearLayout.LayoutParams(-1, dp(96)).also { p -> p.topMargin = dp(10) } }))
        dkSec.box.post { forClear(dkSec.box) }
        // 4. Calendar
        foldSection(home, L.t("التقويم", "Calendar"), R.drawable.mi_calendar, listOf(calBox, calSetPage))
        // 6. Recommended apps and sites (water for mosques first, then 2 in a row)
        holder.addView(recTitle)
        // Water for mosques: text in the center, no arrow
        suqyaBtn.text = L.t("💧 سقيا الماء للمساجد  ›", "💧 Water for mosques  ›").removeSuffix("›").trim()
        suqyaBtn.gravity = android.view.Gravity.CENTER; suqyaBtn.textAlignment = View.TEXT_ALIGNMENT_CENTER
        val recViews = mutableListOf<View>(suqyaBtn)
        for (pair in recTiles.chunked(2)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (v in pair) row.addView(v, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginStart = dp(4); it.marginEnd = dp(4) })
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            recViews += row
        }
        foldSection(home, L.t("تطبيقات ومواقع ننصح بها", "Recommended apps and sites"), R.drawable.mi_apps, recViews)
        // 7. Settings (look, temperature, screen, car). Prayer alerts are in the prayer times card, calendar settings in the calendar card.
        val lookCard = foldSection(home, L.t("الإعدادات", "Settings"), R.drawable.mi_settings, listOf(lookPage))
        for (c in listOf(lookCard)) (c?.box?.background as? android.graphics.drawable.GradientDrawable)?.setColor(getColor(R.color.bg))
        // 8. Contact us, a row at the end of the settings (1 Jan 2027): WhatsApp, Telegram, email, then share and QR code, about, privacy
        detach(contactTitle); holder.addView(contactTitle)
        // Every row: same width, same height, same text size, words in the center
        fun cRow(v: TextView) = v.apply {
            text = text.toString().trim()
            textSize = 17f; gravity = android.view.Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
            setTypeface(typeface, Typeface.BOLD); setTextColor(getColor(R.color.text_primary)); setBackgroundResource(R.drawable.bg_tile)
            minHeight = dp(58); maxLines = 2; setPadding(dp(12), dp(8), dp(12), dp(8)); isClickable = true; isFocusable = true
        }
        fun cRow(label: String, click: () -> Unit) = cRow(TextView(this)).apply { text = label; setOnClickListener { click() } }
        // Old share squares stay hidden (other code still looks for them)
        detach(shareRow); holder.addView(shareRow)
        // The three contact boxes line up with the edges of the rows under them
        for (i in 0 until contactRow.childCount) (contactRow.getChildAt(i).layoutParams as LinearLayout.LayoutParams).let {
            it.marginStart = if (i == 0) 0 else dp(5); it.marginEnd = if (i == contactRow.childCount - 1) 0 else dp(5) }
        // About and privacy: two small links side by side
        val links = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (id in listOf(R.id.btnAbout, R.id.btnPrivacy)) endViews.firstOrNull { it.id == id }?.let { v ->
            detach(v); (v as TextView).apply { textSize = 14f; gravity = android.view.Gravity.CENTER; setTextColor(getColor(R.color.icon))
                minHeight = dp(48); setPadding(dp(4), 0, dp(4), 0) }
            links.addView(v, LinearLayout.LayoutParams(0, -2, 1f)) }
        val contactViews = listOfNotNull(contactRow, cRow(addMosqueBtn),
            cRow(Tour.replayLabel()) { startTour() },   // «شرح التطبيق»: play the first-open guide again
            groupTitle(L.t("مشاركة", "Share")),
            cRow(L.t("شارك أوقات الأذان والإقامة عبر التقويم", "Share adhan & iqama times via calendar")) { startActivity(Intent(this, CalExportActivity::class.java)) },
            cRow(L.t("شارك التطبيق", "Share the app")) { share() },
            cRow(L.t("رمز QR للطباعة", "QR code to print")) { qrDialog() },
            cRow(L.t("منشورات للمساجد", "Posters for mosques")) {
                Ga.ev(this, "main", "posters", "tap"); startActivity(Intent(this, PostersActivity::class.java)) },
            endViews.firstOrNull { it.id == R.id.btnExact }, links)
        // 9. Recorded duas of the two Holy Mosques: tap the title to open the page
        foldSection(home, L.t("أدعية مسجلة", "Recorded duas"), R.drawable.mi_duas, emptyList()).head.setOnClickListener {
            Ga.ev(this@MainActivity, "main", "duas", "tap"); startActivity(Intent(this@MainActivity, DuasActivity::class.java)) }
        home.addView(holder)
        accFit()

        // Prayer settings and alerts page
        val pg = prayerPage
        for (x in listOf(pg, calSetPage, lookPage)) x.removeAllViews()
        val ui = SetUi(this)
        fun add(v: View, top: Int = 12, to: LinearLayout = pg) { detach(v); to.addView(v, lp(top)) }
        // Hidden: old controls that other code still reads (main switch, alerts page button, alert sound)
        alertViews.forEach { detach(it); it.visibility = View.GONE; pg.addView(it) }
        listOf<View>(widgetsBtn, calcBtn).forEach { detach(it); holder.addView(it) }
        // 1) Prayer alerts: main switch, general alerts, then the 5 prayers with their own alerts
        alertsMain = { on -> (alertViews[0] as Switch).let { if (it.isChecked != on) it.isChecked = on else Prefs.setAlerts(this, on) } }
        alertsPanel = AlertsPanel(this, { on -> alertsMain(on) }) { alertWizard(false) {} }
        add(alertsPanel!!, 14)
        // Auto silent is now the 5th alert inside AlertsPanel
        // 3) Other alerts, in the order of the day (31 Dec 2026), then the smart watch
        add(ui.head(L.t("تنبيهات أخرى", "Other alerts")), 0)
        /** One simple alert: name, time to change, on/off. */
        fun one(icon: Int, name: String, isOn: () -> Boolean, set: (Boolean) -> Unit, time: () -> String, pick: (() -> Unit) -> Unit): View {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            fun draw() { box.removeAllViews(); box.addView(ui.link(time(), isOn(), name) { pick { draw() } }, LinearLayout.LayoutParams(-2, -2)) }
            draw()
            return ui.row(icon, name, box, ui.switch(isOn(), name) { v -> set(v); draw() })
        }
        val nightLbl = { v: Int -> if (v == 0) L.t("بداية الثلث الأخير", "Start of last third") else L.t("قبل الفجر $v د", "$v min before Fajr") }
        // Sleep time: minutes from midnight of the evening (1470 = 12:30 AM). Witr: after Isha, or a minus value = before Fajr
        val sleepLbl = { v: Int -> val h = v / 60 % 24; "${if (h % 12 == 0) 12 else h % 12}:${if (v % 60 == 0) "00" else "30"} " + if (h < 12) L.t("ص", "AM") else L.t("م", "PM") }
        val witrLbl = { v: Int -> if (v < 0) L.t("قبل الفجر ${-v} د", "${-v} min before Fajr") else L.t("بعد أذان العشاء $v د", "$v min after Isha") }
        val suhoorRow = (suhoorV as? Switch)?.let { sw ->
            detach(sw); ui.styled(sw)
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            suhoorShow = {
                val n = L.t("تنبيه السحور", "Suhoor alert"); val t = suhoorTime(Prefs.suhoorMin(this))
                sw.contentDescription = n; box.removeAllViews()
                box.addView(ui.link(L.t("قبل الفجر بـ $t", "$t before Fajr"), Prefs.suhoorOn(this), n) { suhoorMinDialog(sw) }, LinearLayout.LayoutParams(-2, -2))
            }
            suhoorShow()
            ui.row(R.drawable.s7_fajr, L.t("تنبيه السحور", "Suhoor alert"), box, sw)
        }
        add(ui.group(
            one(R.drawable.s7_adhan, L.t("دعاء الأذان", "Dua after the adhan"), { Gentle.xOn(this, "adua") }, { Gentle.set(this, "g_adua", it); Alerts.scheduleNext(this) },
                { L.t("بعد الأذان ${Gentle.xMin(this, "adua")} د", "${Gentle.xMin(this, "adua")} min after the adhan") }) { refresh ->
                minPick(L.t("بعد الأذان بكم دقيقة؟", "Minutes after the adhan"), 1, 15, Gentle.xMin(this, "adua"), null) { Gentle.setXMin(this, "adua", it); Alerts.scheduleNext(this); refresh() } },
            one(R.drawable.s7_fajr, L.t("أذكار الصباح", "Morning adhkar"), { Gentle.xOn(this, "sabah") }, { Gentle.set(this, "g_sabah", it) },
                { L.t("بعد أذان الفجر ${Gentle.xMin(this, "sabah")} د", "${Gentle.xMin(this, "sabah")} min after Fajr") }) { refresh ->
                minPick(L.t("بعد أذان الفجر بكم دقيقة؟", "How many minutes after Fajr?"), 5, 180, Gentle.xMin(this, "sabah"), null) { Gentle.setXMin(this, "sabah", it); refresh() } },
            one(R.drawable.s7_duha, L.t("صلاة الضحى", "Duha prayer"), { Gentle.duhaOn(this) }, { Gentle.set(this, "g_duha", it) },
                { L.t("بعد الشروق ${Gentle.duhaMin(this)} د", "${Gentle.duhaMin(this)} min after sunrise") }) { refresh ->
                minPick(L.t("الضحى: بعد الشروق بكم دقيقة؟", "Duha: how many minutes after sunrise?"), 15, 300, Gentle.duhaMin(this), null) {
                    Gentle.setDuhaMin(this, it); Gentle.schedule(this); refresh() } },
            one(R.drawable.s7_adhan, L.t("سورة الكهف (الجمعة)", "Surat Al-Kahf (Friday)"), { Gentle.xOn(this, "kahf") }, { Gentle.set(this, "g_kahf", it) },
                { val h = Gentle.xMin(this, "kahf"); val hh = if (h > 12) h - 12 else h; L.t("الجمعة الساعة $hh ${if (h < 12) "ص" else "م"}", "Friday at $hh ${if (h < 12) "AM" else "PM"}") }) { refresh ->
                minPick(L.t("الجمعة: الساعة كم؟", "Friday: what hour?"), 6, 20, Gentle.xMin(this, "kahf"), null) { Gentle.setXMin(this, "kahf", it); refresh() } },
            one(R.drawable.s7_adhan, L.t("التبكير لصلاة الجمعة", "Go early to Friday prayer"), { Gentle.xOn(this, "jum") }, { Gentle.set(this, "g_jum", it) },
                { L.t("قبل الأذان ${Gentle.xMin(this, "jum")} د", "${Gentle.xMin(this, "jum")} min before adhan") }) { refresh ->
                minPick(L.t("قبل أذان الجمعة بكم دقيقة؟", "How many minutes before the Friday adhan?"), 15, 240, Gentle.xMin(this, "jum"), null) { Gentle.setXMin(this, "jum", it); refresh() } },
            one(R.drawable.s7_maghrib, L.t("ساعة الإجابة (الجمعة)", "Last hour of Friday"), { Gentle.xOn(this, "frih") }, { Gentle.set(this, "g_frih", it) },
                { L.t("قبل المغرب ${Gentle.xMin(this, "frih")} د", "${Gentle.xMin(this, "frih")} min before Maghrib") }) { refresh ->
                minPick(L.t("ساعة الإجابة (الجمعة)", "Last hour of Friday"), 3, 12, Gentle.xMin(this, "frih") / 5, { L.t("قبل المغرب ${it * 5} د", "${it * 5} min before Maghrib") }) {
                    Gentle.setXMin(this, "frih", it * 5); refresh() } },
            one(R.drawable.s7_asr, L.t("أذكار المساء", "Evening adhkar"), { Gentle.xOn(this, "masa") }, { Gentle.set(this, "g_masa", it) },
                { L.t("بعد أذان العصر ${Gentle.xMin(this, "masa")} د", "${Gentle.xMin(this, "masa")} min after Asr") }) { refresh ->
                minPick(L.t("بعد أذان العصر بكم دقيقة؟", "How many minutes after Asr?"), 5, 120, Gentle.xMin(this, "masa"), null) { Gentle.setXMin(this, "masa", it); refresh() } },
            one(R.drawable.s7_isha, L.t("أذكار النوم", "Sleep adhkar"), { Gentle.xOn(this, "sleep") }, { Gentle.set(this, "g_sleep", it) },
                { sleepLbl(Gentle.xMin(this, "sleep")) }) { refresh ->
                minPick(L.t("أذكار النوم", "Sleep adhkar"), 40, 52, Gentle.xMin(this, "sleep") / 30, { sleepLbl(it * 30) }) { Gentle.setXMin(this, "sleep", it * 30); refresh() } },
            one(R.drawable.s7_isha, L.t("صلاة الوتر", "Witr prayer"), { Gentle.xOn(this, "witr") }, { Gentle.set(this, "g_witr", it) },
                { witrLbl(Gentle.xMin(this, "witr")) }) { refresh ->
                minPick(L.t("صلاة الوتر", "Witr prayer"), 0, Gentle.WITR.size - 1, Gentle.WITR.indexOf(Gentle.xMin(this, "witr")), { witrLbl(Gentle.WITR[it]) }) {
                    Gentle.setXMin(this, "witr", Gentle.WITR[it]); refresh() } },
            one(R.drawable.s7_qiyam, L.t("قيام الليل", "Night prayer"), { Gentle.thirdOn(this) }, { Gentle.set(this, "g_third", it) },
                { nightLbl(Gentle.thirdMin(this)) }) { refresh ->
                minPick(L.t("وقت تنبيه قيام الليل", "Night prayer alert time"), 0, 30, Gentle.thirdMin(this) / 10, { nightLbl(it * 10) }) {
                    Gentle.setThirdMin(this, it * 10); refresh() } },
            suhoorRow,
            ui.row(R.drawable.s7_count, L.t("الساعة الذكية", "Smart watch"),
                ui.sub(L.t("وتثبيت العداد في الأعلى", "And keep the countdown on top"))) { startActivity(AlertsActivity.intent(this)) }), 0)
        // 4) Calculation method and minutes, iqama time
        add(ui.head(L.t("طريقة الحساب", "Calculation method")), 0)
        add(ui.group(ui.row(R.drawable.s7_method, L.t("طريقة الحساب وتعديل الدقائق", "Calculation method and minutes"),
            ui.sub(methodNameNow).also { methodTv = it }) { calcDialog() },
            ui.row(R.drawable.s7_iqama, L.t("تعديل وقت الإقامة", "Change iqama time")) { iqamaDialog() }), 0)
        add(ui.sub(L.t("تنبيه: تُحسب المواقيت الافتراضية وفق طريقة الحساب الخاصة بالبلد والموقع، ولا تقع على التطبيق أي مسؤولية.",
            "⚠️ Note: default times follow the calculation method of your country and location. The app takes no responsibility.")).apply { setPadding(dp(10), 0, dp(10), 0) }, 8)
        // Card: settings (look, temperature, screen and widgets, car)
        val look = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            addView(ui.row(R.drawable.s7_look, L.t("المظهر", "Look")).apply { setPadding(dp(14), dp(12), dp(14), 0) })
            addView(ui.seg(listOf(Triple("auto", L.t("تلقائي", "📱 Auto"), R.drawable.s7_phone), Triple("day", L.t("نهاري", "☀️ Light"), R.drawable.s7_duha),
                Triple("night", L.t("ليلي", "Dark"), R.drawable.s7_isha)), Prefs.theme(this@MainActivity)) { id ->
                Prefs.setTheme(this@MainActivity, id); Look.apply(this@MainActivity); recreate() }) }
        val font = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            addView(ui.row(R.drawable.s7_font, L.t("الخط", "Font")).apply { setPadding(dp(14), dp(12), dp(14), 0) })
            addView(ui.seg(listOf(Triple("clear", L.t("واضح", "Clear"), 0), Triple("kufi", L.t("كوفي", "Kufi"), 0)), Prefs.font(this@MainActivity)) { id ->
                Prefs.setFont(this@MainActivity, id); recreate() }) }
        val temp = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun drawTemp() { temp.removeAllViews()
            temp.addView(ui.row(R.drawable.s7_temp, L.t("درجة الحرارة بجانب كل صلاة", "Temperature next to each prayer")).apply { setPadding(dp(14), dp(12), dp(14), 0) })
            temp.addView(ui.seg(listOf(Triple("c", "\u200E°C", 0), Triple("f", "\u200E°F", 0), Triple("off", L.t("إخفاء", "Hide"), 0)), Weather.mode(this)) { id ->
                Weather.setMode(this, id); lastTableKey = ""; renderTimes(); drawTemp() }) }
        drawTemp()
        // Language and Qibla, then what the two top buttons show
        val tops = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun drawTops() { tops.removeAllViews()
            for ((slot, name) in listOf("a" to L.t("الزر الأيمن في الأعلى", "Top right button"), "b" to L.t("الزر الأيسر في الأعلى", "Top left button"))) {
                tops.addView(ui.row(R.drawable.s7_phone, name).apply { setPadding(dp(14), dp(12), dp(14), 0) })
                for (two in listOf(listOf("d", "c"), listOf("q", "l")))
                    tops.addView(ui.seg(two.map { Triple(it, topName(it), 0) }, Prefs.top(this, slot)) { k ->
                        Prefs.setTop(this, slot, k); Ga.ev(this, "main", "top_button", k); drawTop(); drawTops() }
                        .apply { if (two[0] == "d") (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(4) })
            } }
        drawTops()
        add(ui.group(ui.row(R.drawable.s7_bell, AlertWizard.title(), ui.sub(AlertWizard.sub())) { alertWizard(false) {} },
            ui.row(R.drawable.s7_globe, L.t("اللغة", "Language"), ui.sub(L.name())) { languageDialog() },
            ui.row(R.drawable.s7_compass, L.t("القبلة", "Qibla")) { startActivity(Intent(this, QiblaActivity::class.java)) }, tops), 14, lookPage)
        add(ui.group(look, font, temp,
            ui.row(R.drawable.s7_phone, L.t("إعدادات الشاشة والعناصر المصغّرة", "Screen and widgets settings")) { startActivity(WidgetLookActivity.intent(this)) }), 14, lookPage)
        add(ui.group(carBoxV), 12, lookPage)
        // Contact us: the row opens and closes its buttons under it
        val conBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(dp(12), 0, dp(12), dp(14))
            contactViews.forEach { v -> detach(v); addView(v, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) }) } }
        royalText(conBox)
        val conName = L.t("تواصل معنا", "Contact us")
        val conArrow = ui.chevron().apply { rotation = 0f }
        val conRow = ui.row(R.drawable.mi_contact, conName, null, conArrow) {}
        fun conSay() { conRow.contentDescription = conName + if (conBox.visibility == View.VISIBLE) L.t(" — مفتوح", " — open") else L.t(" — مغلق", " — closed") }
        conSay()
        conRow.setOnClickListener {
            val open = conBox.visibility != View.VISIBLE
            conBox.visibility = if (open) View.VISIBLE else View.GONE; conArrow.rotation = if (open) 180f else 0f; conSay(); accFit()
            Ga.ev(this, "main", "contact", if (open) "open" else "close")
            if (open) lookCard.box.post { val r = android.graphics.Rect(); conRow.getDrawingRect(r)
                lookCard.box.offsetDescendantRectToMyCoords(conRow, r); lookCard.box.smoothScrollTo(0, (r.top - dp(12)).coerceAtLeast(0)) }
        }
        add(ui.group(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(conRow, LinearLayout.LayoutParams(-1, -2)); addView(conBox, LinearLayout.LayoutParams(-1, -2)) }), 12, lookPage)
        themeV?.let { detach(it); holder.addView(it) }
    }
    // ---------- 24 Dec 2026: the two top buttons (the user picks what they show) ----------
    private fun topName(k: String) = when (k) {
        "d" -> L.t("التاريخ واليوم", "Date and day"); "c" -> L.t("المدينة", "City")
        "q" -> L.t("القبلة", "Qibla"); else -> L.t("اللغة", "Language") }

    /** City only, without the district. */
    private fun topCity(): String? {
        Prefs.manualCity(this)?.let { return it.split('،', ',')[0].trim() }
        val (la, lo) = Prefs.location(this) ?: return null
        return Prefs.city(this, la, lo)?.split('،', ',')?.last()?.trim()?.ifEmpty { null }
    }

    private fun drawTop() {
        for ((id, slot) in listOf(R.id.btnTopA to "a", R.id.btnTopB to "b")) {
            val tv = findViewById<TextView>(id); val k = Prefs.top(this, slot)
            val txt: CharSequence = when (k) {
                "d" -> {
                    val now = System.currentTimeMillis()
                    fun g(p: String) = java.text.SimpleDateFormat(p, L.locale).apply { PrayerCalc.viewTz?.let { timeZone = it } }.format(java.util.Date(now))
                    val wd = g("EEEE")
                    android.text.SpannableString(L.latin(wd + "\n" + PrayerCalc.hijriShort(now) + "\n" + g("d MMMM"))).apply {
                        setSpan(android.text.style.ForegroundColorSpan(Color.parseColor("#F6D46B")), 0, wd.length, 0) }
                }
                "c" -> if (Prefs.location(this) == null) L.t("اختر مدينتك", "Choose your city") else topCity() ?: topName("c")
                "q" -> topName("q")
                else -> L.code() + " ▾"
            }
            if (tv.tag == k + "|" + txt) continue   // nothing changed
            tv.tag = k + "|" + txt
            tv.text = txt
            val need = k == "c" && Prefs.location(this) == null   // no location yet: a gold button
            if (need) tv.background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(0xFFF6D46B.toInt()) }
            else tv.setBackgroundResource(R.drawable.bg_pill_gold_frame)
            tv.setTextColor(if (need) 0xFF2A1E00.toInt() else Color.WHITE)
            tv.textDirection = if (L.rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            tv.textSize = if (k != "d") 15f else if (txt.split("\n").any { it.length > 12 }) 11f else 12.5f
            tv.maxLines = if (k == "c") 2 else 3
            tv.ellipsize = if (k == "c") android.text.TextUtils.TruncateAt.END else null
            tv.maxWidth = dp(if (k == "c") 100 else 124)
            tv.setCompoundDrawablesRelativeWithIntrinsicBounds(if (k == "q") R.drawable.ic_qibla_arrow else 0, 0, 0, 0)
            tv.contentDescription = topName(k) + ": " + txt.toString().replace("\n", " ")
            topSize[id] = tv.textSize; topFitKey = ""
        }
        fitTop()
    }

    private val topSize = HashMap<Int, Float>()
    private var topNameSize = 0f
    private var topFitKey = ""
    private var topHook = false

    /** Top row: date, name and city always fit side by side. Everything gets smaller together; the small pin goes last. */
    private fun fitTop() {
        val bar = findViewById<LinearLayout>(R.id.topBar)
        if (!topHook) { topHook = true
            bar.addOnLayoutChangeListener { v, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) v.post { fitTop() } } }
        val room = bar.width - bar.paddingLeft - bar.paddingRight
        if (room <= 0) return   // not on the screen yet: the listener calls again
        val name = findViewById<TextView>(R.id.tvAppName)
        val pin = findViewById<View>(R.id.imgTopPin)
        val pills = listOf(R.id.btnTopA, R.id.btnTopB).map { findViewById<TextView>(it) }
        val key = "$room|${name.text}"
        if (key == topFitKey) return
        topFitKey = key
        if (topNameSize == 0f) topNameSize = name.textSize
        val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        fun fits(k: Float, withPin: Boolean): Boolean {
            pin.visibility = if (withPin) View.VISIBLE else View.GONE
            name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, topNameSize * k)
            var w = if (withPin) dp(40) else 0
            for (p in pills) { p.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, (topSize[p.id] ?: p.textSize) * k); p.measure(free, free); w += p.measuredWidth }
            name.measure(free, free)
            return w + name.measuredWidth + dp(12) <= room
        }
        for (k in listOf(1f, 0.95f, 0.9f, 0.85f, 0.8f, 0.75f)) if (fits(k, true)) return
        for (k in listOf(0.9f, 0.85f, 0.8f, 0.75f, 0.7f, 0.65f, 0.6f)) if (fits(k, false)) return
    }

    private fun topTap(k: String) {
        Ga.ev(this, "main", "top_tap", k)
        when (k) {
            "d" -> openCardNow(L.t("التقويم", "Calendar"))
            "c" -> if (Prefs.location(this) == null) startActivity(MapPickActivity.intent(this)) else openCardNow(L.t("أوقات الصلاة", "Prayer times"))   // the city is changed inside the prayer table
            "q" -> startActivity(Intent(this, QiblaActivity::class.java))
            else -> languageDialog()
        }
    }

    private fun countdownTap() {
        val title = L.t("أوقات الصلاة", "Prayer times")
        val c = accCards.firstOrNull { it.title == title } ?: return
        val close = c.box.visibility == View.VISIBLE && findViewById<View>(R.id.homeSection).visibility == View.VISIBLE
        Ga.ev(this, "main", "countdown_tap", if (close) "close" else "open")
        if (close) accOpen(null, false) else openCardNow(title)
    }

    /** Opens «كل الخدمات» on one card. */
    private fun openCardNow(title: String) {
        val c = accCards.firstOrNull { it.title == title } ?: return
        setMode(false)
        findViewById<View>(R.id.homeSection).apply { alpha = 1f; translationY = 0f }
        if (c.box.visibility == View.VISIBLE) c.box.visibility = View.GONE   // accOpen closes an open card
        c.head.post { accOpen(c, true) }
    }

    private fun changeLanguage(code: String) {
        L.setLang(this, code)
        Alerts.createChannel(this)
        PrayerWidgets.updateAll(this)
        recreate()
    }

    private fun languageDialog() {
        val cur = L.LANGS.indexOfFirst { it.first == L.lang }
        AlertDialog.Builder(this)
            .setTitle(L.t("اللغة", "Language"))
            .setSingleChoiceItems(L.LANGS.map { it.second }.toTypedArray(), cur) { d, i -> d.dismiss(); if (i != cur) changeLanguage(L.LANGS[i].first) }
            .show()
    }

    /** First open: only one question, the language. The mushaf download is asked inside the Quran page. */
    private var firstLang: View? = null
    private fun firstLanguage() {
        val phone = java.util.Locale.getDefault().language.let { when (it) { "in" -> "id"; "tl" -> "fil"; else -> it } }
        var pick = if (L.LANGS.any { it.first == phone }) phone else L.lang
        val start = mapOf("ar" to "ابدأ", "ur" to "شروع کریں", "id" to "Mulai", "bn" to "শুরু করুন", "tr" to "Başla", "fr" to "Commencer", "it" to "Inizia", "es" to "Empezar", "ru" to "Начать", "sw" to "Anza", "fa" to "شروع", "ms" to "Mula", "ha" to "Fara", "fil" to "Magsimula")
        fun box(color: String, line: String) = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(16).toFloat(); setColor(Color.parseColor(color)); setStroke(dp(2), Color.parseColor(line)) }
        fun words(t: String, size: Float, color: String) = TextView(this).apply {
            text = t; textSize = size; setTextColor(Color.parseColor(color)); gravity = android.view.Gravity.CENTER; setTypeface(Typeface.DEFAULT_BOLD) }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true; elevation = dp(40).toFloat(); layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#0E5A41"), Color.parseColor("#052A1D")))
        }
        page.addView(android.widget.ImageView(this).apply { setImageResource(R.drawable.ic_logo_pin) },
            LinearLayout.LayoutParams(dp(56), dp(68)).also { it.gravity = android.view.Gravity.CENTER_HORIZONTAL })
        page.addView(words("اختر اللغة", 26f, "#FFFFFF"))
        page.addView(words("Choose your language", 17f, "#F6D46B"))
        val go = words("", 21f, "#0A3B2D").apply { minHeight = dp(58); background = box("#F4D77E", "#C99A2E"); isClickable = true; isFocusable = true }
        val cells = mutableListOf<Pair<String, TextView>>()
        fun draw() {
            for ((c, tv) in cells) { val on = c == pick
                tv.background = if (on) box("#EFCB66", "#FFF6D2") else box("#38000000", "#99F6D46B")
                tv.setTextColor(Color.parseColor(if (on) "#0A3B2D" else "#FFFFFF")); tv.isSelected = on }
            go.text = start[pick] ?: "Start"
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (two in L.LANGS.chunked(2)) list.addView(LinearLayout(this).apply {
            for (i in 0..1) { val l = two.getOrNull(i)
                val v = if (l == null) View(this@MainActivity) else words(l.second, 18f, "#FFFFFF").apply {
                    isClickable = true; isFocusable = true; setOnClickListener { pick = l.first; draw() } }.also { cells += l.first to it }
                addView(v, LinearLayout.LayoutParams(0, dp(56), 1f).also { it.setMargins(dp(5), dp(5), dp(5), dp(5)) }) }
        })
        page.addView(android.widget.ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f).also { it.topMargin = dp(12); it.bottomMargin = dp(12) })
        page.addView(go, LinearLayout.LayoutParams(-1, -2))
        go.setOnClickListener {
            Ga.ev(this, "main", "first_language", pick)
            if (pick == L.lang) {   // same language: no need to draw the screen again
                L.setLang(this, pick); (page.parent as? ViewGroup)?.removeView(page); firstLang = null
                autoTour(600)
            } else changeLanguage(pick)
        }
        draw()
        val pad = dp(18)
        page.setPadding(pad, pad * 2, pad, pad)
        page.setOnApplyWindowInsetsListener { v, ins ->
            @Suppress("DEPRECATION")
            v.setPadding(pad, pad + ins.systemWindowInsetTop, pad, pad + ins.systemWindowInsetBottom); ins }
        firstLang = page
        findViewById<android.widget.FrameLayout>(android.R.id.content).addView(page, android.widget.FrameLayout.LayoutParams(-1, -1))
        page.requestApplyInsets()
    }

    private fun minPick(title: String, min: Int, max: Int, cur: Int, label: ((Int) -> String)?, save: (Int) -> Unit) {
        val np = android.widget.NumberPicker(this).apply {
            minValue = min; maxValue = max; value = cur.coerceIn(min, max); wrapSelectorWheel = false
            if (label != null) displayedValues = (min..max).map(label).toTypedArray()
        }
        android.app.AlertDialog.Builder(this).setTitle(title).setView(np)
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ -> save(np.value) }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
    }

    /** Hidden box: the prayer settings page waits here when it is not on screen. */
    private var hiddenBox: ViewGroup? = null


    /** First-open guide: one button at a time, then the location and notification permissions. */
    private fun startTour(first: Boolean = false) {
        // 27 Dec 2026: 4 steps only (was 11): 6 of 10 people skipped the long guide
        val steps = listOf(
            Tour.Step({ null }, false, -2),
            Tour.Step({ findViewById(R.id.btnGo) }, false, 3),
            Tour.Step({ findViewById(R.id.btnMode) }, false, 5),
            Tour.Step({ timesCard?.let { if (it.box.visibility != View.VISIBLE) accOpen(it, false) }; prayerPill }, true, 9),
            Tour.Step({ null }, false, 11))
        Ga.ev(this, "main", "tour", "start")
        Tour.start(this, steps, findViewById(R.id.rootScroll), { open ->
            val drive = getSharedPreferences("ui", MODE_PRIVATE).getBoolean("drive", true)
            if (open == drive) setMode(!open)
        }, if (first) { next -> alertWizard(true, next) } else null) { finished -> Ga.ev(this, "main", "tour", if (finished) "done" else "skip"); if (finished) askPermissions() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Start the guide once, after any permission window has closed
        if (hasFocus) autoTour(1500)
    }

    /** Starts the first-open guide once: after the language, after any permission window, and only when there is a location. */
    private fun autoTour(wait: Long) {
        fun ok() = firstLang == null && !Tour.done(this) && !Tour.showing && Prefs.location(this) != null
        if (ok()) window.decorView.postDelayed({ if (!isFinishing && hasWindowFocus() && ok()) startTour(true) }, wait)
    }

    private fun setMode(drive: Boolean) {
        getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean("drive", drive).apply()
        // The card size changes: measure the prayer name again
        tvHeroName.tag = null
        tvHeroName.post { sizeHeroName() }
        findViewById<View>(R.id.homeSection).visibility = if (drive) View.GONE else View.VISIBLE
        // The button shows where it will take you: wheel -> driving, house -> full app
        // Main screen = car part only. "More" opens the rest; "Hide" closes it.
        // Closed: the words «كل الخدمات». Open: only the "hide" icon (two arrows pointing in).
        // One icon only: ⊞ (4 squares) opens all services, the two arrows close them
        // Big, clear gold button: icon + words «كل الخدمات» / «إخفاء الخدمات»
        findViewById<TextView>(R.id.tvMode).apply {
            visibility = View.VISIBLE
            text = if (drive) L.t("كل الخدمات", "All services") else L.t("إخفاء الخدمات", "Hide services")
            textSize = 22f; setTextColor(Color.parseColor("#0B3D2E")); typeface = clearFont
        }
        findViewById<android.widget.ImageView>(R.id.icMode).apply {
            setImageResource(if (drive) R.drawable.ic_grid else R.drawable.ic_chevron_up)   // 4 squares = open, arrow up = close
            imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#0B3D2E"))
            contentDescription = if (drive) L.t("كل الخدمات", "All services") else L.t("إخفاء الخدمات", "Hide services")
            layoutParams = layoutParams.also { val s = dp(36); it.width = s; it.height = s }
            (parent as View).apply {
                visibility = View.VISIBLE
                background = null
                layoutParams = layoutParams.also { val s = dp(44); it.width = s; it.height = s }
            }
        }
        findViewById<View>(R.id.btnMode).apply {
            layoutParams = layoutParams.also { it.height = dp(72) }
            background = android.graphics.drawable.LayerDrawable(arrayOf(
                android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(Color.parseColor("#6E5005")) },
                android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.parseColor("#FFF3B0"), Color.parseColor("#F7D560"), Color.parseColor("#E5B321"), Color.parseColor("#C8920F"))).apply {
                    cornerRadius = dp(20).toFloat(); setStroke(dp(1), Color.parseColor("#A97A08")) }
            )).apply { setLayerInset(1, 0, 0, 0, dp(5)) }
        }
        // The top part (green card, buttons) keeps the same size whether the services are open or not
        val big = true
        // Driving: the car part fills the whole screen (card, buttons, ayah, switch spread out)
        val car = findViewById<LinearLayout>(R.id.carSection)
        val sv0 = findViewById<View>(R.id.rootScroll)
        fun carHeight() = if (big && sv0.height > 0 && needBox == null) sv0.height - sv0.paddingTop - sv0.paddingBottom else ViewGroup.LayoutParams.WRAP_CONTENT
        car.layoutParams = car.layoutParams.also { it.height = carHeight() }
        fun weigh(id: Int, w: Float) {
            val v = findViewById<View>(id)
            val lp = v.layoutParams as LinearLayout.LayoutParams
            // Weight only works when the car part has a fixed height; else the card shrinks to nothing
            val fixed = big && sv0.height > 0 && needBox == null   // city buttons in the card: it grows to fit them
            lp.height = if (fixed) 0 else ViewGroup.LayoutParams.WRAP_CONTENT
            lp.weight = if (fixed) w else 0f
            v.layoutParams = lp
        }
        if (big && sv0.height == 0) sv0.post { car.layoutParams = car.layoutParams.also { it.height = carHeight() }; weigh(R.id.hero, 1f) }
        weigh(R.id.hero, 1f)
        // Buttons: fixed height, icon above the words in driving mode
        findViewById<View>(R.id.ctaRow).layoutParams = findViewById<View>(R.id.ctaRow).layoutParams.also {
            it.height = if (big) dp(100) else ViewGroup.LayoutParams.WRAP_CONTENT
        }
        // 3D gold button: big pin in a square on the side, words beside it (like the reference picture)
        findViewById<LinearLayout>(R.id.btnGo).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        findViewById<LinearLayout>(R.id.btnGoTexts).gravity = android.view.Gravity.CENTER
        findViewById<View>(R.id.btnGoIcon).layoutParams = findViewById<View>(R.id.btnGoIcon).layoutParams.also { val s = dp(if (big) 66 else 54); it.width = s; it.height = s }
        // Card: in driving mode the info is on top and a bigger ring sits under it
        val row = findViewById<LinearLayout>(R.id.heroRow)
        val infoV = findViewById<View>(R.id.heroInfo)
        // Date + time: at the bottom of the card (big) in the short view, under the times in the full view
        val dateV: View? = findViewById(R.id.heroDate)   // null after the first call (already taken off)
        row.removeAllViews()
        (dateV?.parent as? ViewGroup)?.removeView(dateV)
        for ((tv, bigSz, smallSz) in listOf(Triple(tvWeekday, 24f, 15f), Triple(tvClock, 24f, 15f),
                Triple(tvHijri, 20f, 13f), Triple(tvGregorian, 20f, 13f)))
            tv.textSize = if (big) bigSz else smallSz
        // New card (Dec 2026): label, then name | adhan time, then the countdown box
        row.orientation = LinearLayout.VERTICAL
        row.gravity = android.view.Gravity.CENTER
        row.addView(infoV, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        heroNewCard()
        findViewById<View>(R.id.heroRow).layoutParams = findViewById<View>(R.id.heroRow).layoutParams.also {
            it.height = if (big) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
        }
        findViewById<TextView>(R.id.btnTasbih).textSize = if (big) 24f else 21f
        // Prayer (adhan) time is bigger than the iqama line
                findViewById<TextView>(R.id.tvIqamaLeft).textSize = if (big) 20f else 15f
        for (id in listOf(R.id.btnGo, R.id.btnJami)) {
            val v = findViewById<View>(id)
            v.layoutParams = v.layoutParams.also { it.height = if (big) ViewGroup.LayoutParams.MATCH_PARENT else dp(80) }
        }
        // Mosque button words shrink by themselves to fit on one line (no cut text)
        for (id in listOf(R.id.btnGoText, R.id.btnJamiText))
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                findViewById(id), 12, if (big) 30 else 24, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        ring.requestLayout()   // ring is off the screen now: use the field, findViewById gives null
        tvHeroName.post { sizeHeroName() }
        // Keep the screen on only in the car view AND while charging (phone in the car).
        // Not on battery: the screen turns off as normal and the radio keeps playing (saves battery).
        val charging = try { registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0 } catch (_: Exception) { 0 }
        if (drive && charging != 0) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

}
