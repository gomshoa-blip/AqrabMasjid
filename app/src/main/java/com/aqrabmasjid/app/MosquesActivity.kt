package com.aqrabmasjid.app

import android.content.Context
import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * List of nearby mosques inside the app. The user picks one, then
 * navigation starts. Nothing is sent to Google Maps until the user picks.
 */
class MosquesActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))   // day / night choice
    }


    private lateinit var list: LinearLayout
    private lateinit var status: TextView

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Coming back after Google Maps (page rebuilt by Android): do NOT start navigation again
        if (savedInstanceState != null) intent.removeExtra(EXTRA_GO_FIRST)
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        if (L.systemFont) setTheme(R.style.AppTheme_SystemFont)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(getColor(R.color.bg))
        scroll.layoutDirection = View.LAYOUT_DIRECTION_RTL  // same layout in every language

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = dp(16)
        root.setPadding(pad, pad, pad, pad)
        scroll.addView(root)

        // Top: back button + title
        val back = Button(this)
        back.text = L.t("→  رجوع", "←  Back")
        back.isAllCaps = false
        back.textSize = 16f
        back.setTextColor(getColor(R.color.accent_text))
        back.setBackgroundResource(R.drawable.bg_btn_outline)
        back.stateListAnimator = null
        back.minHeight = 0; back.minimumHeight = 0
        back.setPadding(dp(20), 0, dp(20), 0)
        back.setOnClickListener { finish() }
        // Top row: back + map
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.addView(back, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(46)))
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val mapBtn = Button(this)
        mapBtn.text = L.t("🗺️ الخريطة", "🗺️ Map")
        mapBtn.isAllCaps = false
        mapBtn.textSize = 16f
        mapBtn.setTypeface(null, Typeface.BOLD)
        mapBtn.setTextColor(0xFF1B1606.toInt())
        mapBtn.setBackgroundResource(R.drawable.bg_circle_gold_rect)
        mapBtn.stateListAnimator = null
        mapBtn.minHeight = 0; mapBtn.minimumHeight = 0
        mapBtn.setPadding(dp(20), 0, dp(20), 0)
        mapBtn.setOnClickListener { startActivity(MosquesMapActivity.intent(this)) }
        top.addView(mapBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(46)))
        root.addView(top)

        val title = TextView(this)
        title.text = L.t("🕌 أقرب المساجد", "🕌 Nearest mosques")
        title.textSize = 24f
        title.setTypeface(null, Typeface.BOLD)
        title.setTextColor(getColor(R.color.title_text))
        root.addView(title, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })

        val hint = TextView(this)
        hint.text = L.t("اختر المسجد، ثم تبدأ الملاحة.", "Pick a mosque to start navigation.")
        hint.textSize = 14f
        hint.setTextColor(getColor(R.color.text_secondary))
        root.addView(hint)

        prayerLine = TextView(this)
        prayerLine.textSize = 17f
        prayerLine.setTypeface(null, Typeface.BOLD)
        prayerLine.setTextColor(getColor(R.color.title_text))
        prayerLine.setPadding(0, dp(10), 0, 0)
        root.addView(prayerLine)

        status = TextView(this)
        status.textSize = 16f
        status.setTextColor(getColor(R.color.text_primary))
        status.setPadding(0, dp(16), 0, dp(8))
        root.addView(status)

        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        root.addView(list)

        setContentView(scroll)

        // Status bar icons and safe area (Android 15+)
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                window.insetsController?.setSystemBarsAppearance(if (night) 0 else light, light)
            } catch (_: Exception) {
            }
        }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            }
            insets
        }

        load()
    }

    companion object {
        /** Open from the widget: start navigation to the nearest mosque as soon as it is found. */
        /** Widget one-tap goes straight only within these; farther = Google Maps search. */
        const val WALK_GO_KM = 0.8
        const val CAR_GO_KM = 1.5
        const val EXTRA_GO_FIRST = "go_first"
        /** With EXTRA_GO_FIRST: the walk button was tapped (else drive). */
        const val EXTRA_WALK = "walk"
    }

    private fun load() {
        val base = L.t("جاري البحث عن المساجد القريبة...", "Finding nearby mosques...")
        status.text = "$base  30"
        // Countdown 30 → 0; stops when the status text changes
        var n = 30
        val tick = object : Runnable {
            override fun run() {
                if (!status.text.toString().startsWith(base) || n <= 0) return
                n--; status.text = "$base  $n"; status.postDelayed(this, 1000)
            }
        }
        status.postDelayed(tick, 1000)
        list.removeAllViews()
        // Fast: show the list for the last saved place right away, then update with the fresh GPS
        var shownAt: Pair<Double, Double>? = null
        Prefs.location(this)?.let { saved -> shownAt = saved; show(saved, quick = true) }
        LocationHelper.get(this) { loc ->
            // From the widget: go ONLY from a fresh location. An old saved place
            // (another city) sent users on a 2-hour route. No fresh fix: Google Maps searches near the phone.
            if (intent.getBooleanExtra(EXTRA_GO_FIRST, false) && (loc == null || !LocationHelper.isFresh(loc))) {
                intent.removeExtra(EXTRA_GO_FIRST)
                MapsSearch.mosques(this)
            }
            if (loc == null) {
                if (shownAt == null) status.text = L.t("اسمح للتطبيق بالموقع من الإعدادات", "Allow location for the app in Settings")
                return@get
            }
            val s0 = shownAt
            // Same place and not driving: keep what is on screen (but still go, if asked)
            if (s0 != null && LocationHelper.heading() == null &&
                MosqueRepo.distanceKm(loc.first, loc.second, s0.first, s0.second) < 0.3) {
                if (intent.getBooleanExtra(EXTRA_GO_FIRST, false)) show(loc, quick = false)
                return@get
            }
            show(loc, quick = false)
        }
    }

    private lateinit var prayerLine: TextView
    private var iqamaAt = 0L

    private var tick: Runnable? = null

    /** Top line: adhan countdown first; after adhan it switches to the iqama countdown. */
    private fun updatePrayer(loc: Pair<Double, Double>) {
        // Refresh every 30 s so the line switches by itself at adhan time
        tick?.let { prayerLine.removeCallbacks(it) }
        tick = Runnable { if (!isFinishing) updatePrayer(loc) }.also { prayerLine.postDelayed(it, 30_000L) }
        try {
            val now = System.currentTimeMillis()
            val pt = PrayerCalc.status(this, loc.first, loc.second, now).time
            val name = if (pt.isJumuah) L.t("الجمعة", "Jumuah") else pt.prayer.ar
            iqamaAt = pt.iqama
            prayerLine.text = when {
                now < pt.adhan -> L.t("🕌 $name: الأذان بعد ${PrayerCalc.fmtLeft(pt.adhan - now)}",
                    "🕌 $name: adhan in ${PrayerCalc.fmtLeft(pt.adhan - now)}")
                now < pt.iqama -> L.t("🕌 $name: الإقامة بعد ${PrayerCalc.fmtLeft(pt.iqama - now)}",
                    "🕌 $name: iqama in ${PrayerCalc.fmtLeft(pt.iqama - now)}")
                else -> { iqamaAt = 0L; L.t("🕌 $name: أقيمت الصلاة", "🕌 $name: prayer has started") }
            }
        } catch (_: Exception) { prayerLine.text = ""; iqamaAt = 0L }
    }

    private fun show(loc: Pair<Double, Double>, quick: Boolean) {
            updatePrayer(loc)
            MosqueRepo.nearby(this, loc.first, loc.second) { result ->
                if (isFinishing) return@nearby
                list.removeAllViews()
                if (result.isNullOrEmpty()) {
                    status.text = if (result == null)
                        L.t("ما قدرنا نجيب المساجد الحين.", "Could not load mosques now.")
                    else L.t("ما لقينا مساجد قريبة.", "No mosques found nearby.")
                    list.addView(retryButton())
                    list.addView(mapsButton())
                    return@nearby
                }
                val top = result.take(10)
                status.text = L.t("جاري حساب الوقت بالسيارة...", "Working out driving time...")
                for (m in top) list.addView(row(m, null))
                list.addView(mapsButton())
                // Driving time on real roads, fastest first, with ahead / behind
                RouteTimes.get(loc.first, loc.second, LocationHelper.heading(), top) { info ->
                    if (isFinishing) return@get
                    status.text = if (info.any { it.minutes != null })
                        L.t("مرتّبة حسب وقت الوصول بالسيارة", "Sorted by driving time") else ""
                    val pairs = top.zip(info).sortedWith(MosqueRepo.rank<RouteInfo> { it.minutes })
                    // The fastest one is shown inside the widget's «أقرب مسجد» button
                    pairs.firstOrNull()?.let { (m, r) ->
                        Prefs.saveNearest(this, m)
                        Prefs.saveNearestRoute(this, loc.first, loc.second, r.minutes, r.roadKm)
                        PrayerWidgets.updateAll(this)
                    }
                    list.removeAllViews()
                    for ((m, r) in pairs) list.addView(row(m, r))
                    list.addView(mapsButton())
                }
                // From the home screen widget: one tap = go straight to the nearest mosque.
                // The list stays open behind Google Maps, so the user can come back and pick another.
                // Only after a FRESH location: the saved place can be old (home, another city)
                if (!quick && intent.getBooleanExtra(EXTRA_GO_FIRST, false)) {
                    val walk = intent.getBooleanExtra(EXTRA_WALK, false)
                    intent.removeExtra(EXTRA_GO_FIRST)
                    // Only go straight there when it is really close. In towns a mosque is
                    // never far: a far result means our map is missing the nearer one
                    // (e.g. user inside مسجد عقيل, our nearest was 2.9 km) - Google Maps knows it.
                    val maxKm = if (walk) WALK_GO_KM else CAR_GO_KM
                    if (result[0].distKm <= maxKm) navigate(result[0], walk) else MapsSearch.mosques(this)
                }
            }
        }

    private fun row(m: Mosque, r: RouteInfo?): View {
        val item = LinearLayout(this)
        item.orientation = LinearLayout.HORIZONTAL
        item.gravity = Gravity.CENTER_VERTICAL
        item.setBackgroundResource(R.drawable.bg_card_white)
        item.setPadding(dp(16), dp(12), dp(12), dp(12))
        item.setOnClickListener { navigate(m) }

        val text = LinearLayout(this)
        text.orientation = LinearLayout.VERTICAL
        val name = TextView(this)
        name.text = m.name
        name.textSize = 19f
        name.setTypeface(null, Typeface.BOLD)
        name.setTextColor(getColor(R.color.text_primary))
        val dist = TextView(this)
        val parts = mutableListOf<String>()
        when {
            m.near -> parts.add(L.t("✅ أنت قريب من المسجد", "✅ You are near the mosque"))
            m.walkable -> { parts.add(L.t("🚶 ${m.walkMin} دقيقة مشي", "🚶 ${m.walkMin} min walk")); parts.add(MosqueRepo.fmtDistance(m.distKm)) }
            else -> { r?.minutes?.let { parts.add(L.t("$it دقيقة", "$it min")) }; parts.add(MosqueRepo.fmtDistance(r?.roadKm ?: m.distKm)) }
        }
        when (r?.ahead) {
            true -> parts.add(L.t("⬆️ أمامك", "⬆️ Ahead"))
            false -> parts.add(L.t("⬇️ خلفك", "⬇️ Behind"))
            null -> {}
        }
        dist.text = parts.joinToString("  ·  ") + m.extras().let { if (it.isEmpty()) "" else "  ·  $it" }
        dist.textSize = 15f
        dist.setTextColor(getColor(R.color.text_secondary))
        text.addView(name)
        text.addView(dist)
        // Will you reach before iqama?
        val mins = r?.minutes
        if (mins != null && iqamaAt > System.currentTimeMillis() && iqamaAt - System.currentTimeMillis() < 60 * 60000L) {
            val spare = ((iqamaAt - System.currentTimeMillis()) / 60000L - mins).toInt()
            val catchT = TextView(this)
            catchT.textSize = 15f
            catchT.setTypeface(null, Typeface.BOLD)
            if (spare >= 0) {
                catchT.text = L.t("✅ تلحق الإقامة (قبلها بـ $spare د)", "✅ You reach before iqama ($spare min early)")
                catchT.setTextColor(0xFF2E9E5B.toInt())
            } else {
                catchT.text = L.t("⏱️ تتأخر عن الإقامة ${-spare} د", "⏱️ ${-spare} min late for iqama")
                catchT.setTextColor(0xFFE0A030.toInt())
            }
            text.addView(catchT)
        }
        item.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val go = Button(this)
        go.text = L.t("خذني", "Go")
        go.isAllCaps = false
        go.textSize = 17f
        go.setTypeface(null, Typeface.BOLD)
        go.setTextColor(getColor(android.R.color.white))
        go.setBackgroundResource(R.drawable.bg_btn_green)
        go.stateListAnimator = null
        go.minHeight = 0; go.minimumHeight = 0
        go.setPadding(dp(22), 0, dp(22), 0)
        go.setOnClickListener { navigate(m) }
        item.addView(go, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(50)))

        item.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
        return item
    }

    private fun retryButton(): View = outline(L.t("↻ حاول مرة ثانية", "↻ Try again")) { load() }

    /** Optional: let Google Maps search, only if the user taps this. */
    private fun mapsButton(): View =
        outline(L.t("🔎 ابحث في خرائط Google", "🔎 Search in Google Maps")) { MapsSearch.mosques(this) }

    private fun outline(label: String, onClick: () -> Unit): View {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.textSize = 16f
        b.setTextColor(getColor(R.color.accent_text))
        b.setBackgroundResource(R.drawable.bg_btn_outline)
        b.stateListAnimator = null
        b.setOnClickListener { onClick() }
        b.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(12) }
        return b
    }

    private fun navigate(m: Mosque, walkAsked: Boolean = false) {
        // Already at the mosque: Google Maps would send you around it to a far road
        if (m.near) {
            android.widget.Toast.makeText(this, L.t("أنت قريب من المسجد", "You are near the mosque"), android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${m.lat},${m.lng}&mode=" + navMode(m, walkAsked)))
        try {
            startActivity(nav)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${m.lat},${m.lng}&travelmode=" +
                        (if (navMode(m, walkAsked) == "w") "walking" else "driving"))))
            } catch (_: Exception) {
            }
        }
    }

    /** Walk only when asked, or the mosque is really close and we are not driving. Driving = always car. */
    private fun navMode(m: Mosque, walkAsked: Boolean): String {
        if (LocationHelper.heading() != null) return "d"
        return if (walkAsked || m.distKm <= 0.5) "w" else "d"
    }
}
