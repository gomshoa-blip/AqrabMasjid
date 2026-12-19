package com.aqrabmasjid.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.location.Geocoder
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/**
 * «رحلتي»: start the drive from our app (home, work or any place).
 * Then at prayer time, a mosque tap opens: mosque first, then this place.
 */
class TripActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))
    }

    private val PICK_HOME = 1
    private val PICK_WORK = 2
    private val PICK_OTHER = 3
    private lateinit var box: LinearLayout

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.layoutDirection = if (L.en) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
        box.setPadding(dp(20), dp(20), dp(20), dp(20))
        val sc = ScrollView(this)
        sc.addView(box)
        setContentView(sc)
        Edge.fit(this)
        render()
    }

    private fun render() {
        box.removeAllViews()
        box.addView(text(L.t("رحلتي", "My trip"), 26f, true))
        box.addView(text(L.t("ابدأ الرحلة من هنا. وقت الصلاة اختر المسجد: يكون المسجد أولاً، ثم يكمل Google Maps إلى مكانك.",
            "Start the trip here. At prayer time pick a mosque: the mosque comes first, then Google Maps goes on to your place."), 16f, false))

        Trip.current(this)?.let { t ->
            box.addView(text(L.t("الرحلة الآن: ", "Trip now: ") + t.name, 18f, true).apply { setTextColor(Color.parseColor("#1A8E69")) })
            box.addView(button(L.t("إنهاء الرحلة", "End the trip"), false) { Trip.clear(this); render() })
        }

        val h = Trip.home(this)
        box.addView(button("🏠  " + L.t("البيت", "Home") + (if (h == null) L.t(" (اضغط لتحديده)", " (tap to set)") else ""), true) {
            if (h == null) pick(PICK_HOME) else go(h)
        }.apply { setOnLongClickListener { pick(PICK_HOME); true } })

        val w = Trip.work(this)
        box.addView(button("🏢  " + L.t("العمل", "Work") + (if (w == null) L.t(" (اضغط لتحديده)", " (tap to set)") else ""), true) {
            if (w == null) pick(PICK_WORK) else go(w)
        }.apply { setOnLongClickListener { pick(PICK_WORK); true } })

        box.addView(button("📍  " + L.t("مكان آخر", "Other place"), true) { other() })
        box.addView(text(L.t("لتغيير البيت أو العمل: اضغط عليه مطولاً.", "To change home or work: press and hold it."), 14f, false))
    }

    private fun go(pl: Trip.Place) {
        Trip.start(this, pl)
        try { startActivity(Intent(Intent.ACTION_VIEW, Trip.placeUri(pl))) } catch (_: Exception) {
            Toast.makeText(this, L.t("لا يوجد تطبيق ملاحة", "No navigation app"), Toast.LENGTH_LONG).show()
        }
        finish()
    }

    private fun pick(code: Int) {
        startActivityForResult(MapPickActivity.intent(this).putExtra(MapPickActivity.EXTRA_TRIP, true), code)
    }

    /** Type a place name, or pick it on the map. */
    private fun other() {
        val ed = EditText(this)
        ed.hint = L.t("اسم المكان", "Place name")
        AlertDialog.Builder(this)
            .setTitle(L.t("إلى أين؟", "Where to?"))
            .setView(ed)
            .setPositiveButton(L.t("بحث", "Search")) { _, _ -> search(ed.text.toString().trim()) }
            .setNeutralButton(L.t("على الخريطة", "On the map")) { _, _ -> pick(PICK_OTHER) }
            .show()
    }

    private fun search(q: String) {
        if (q.isEmpty()) return
        Thread {
            val r = try {
                @Suppress("DEPRECATION")
                Geocoder(this, Locale(if (L.en) "en" else "ar")).getFromLocationName(q, 1)
                    ?.firstOrNull() ?: Geocoder(this).getFromLocationName(q, 1)?.firstOrNull()
            } catch (_: Exception) { null }
            runOnUiThread {
                if (r == null) {
                    Toast.makeText(this, L.t("لم أجد المكان. اختره على الخريطة.", "Place not found. Pick it on the map."), Toast.LENGTH_LONG).show()
                    pick(PICK_OTHER)
                } else go(Trip.Place(q, r.latitude, r.longitude))
            }
        }.start()
    }

    @Deprecated("old API, fine here")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (res != RESULT_OK || data == null) return
        val lat = data.getDoubleExtra(MapPickActivity.EXTRA_LAT, 0.0)
        val lng = data.getDoubleExtra(MapPickActivity.EXTRA_LNG, 0.0)
        when (req) {
            PICK_HOME -> { Trip.saveHome(this, Trip.Place(L.t("البيت", "Home"), lat, lng)); render() }
            PICK_WORK -> { Trip.saveWork(this, Trip.Place(L.t("العمل", "Work"), lat, lng)); render() }
            PICK_OTHER -> go(Trip.Place(L.t("مكان على الخريطة", "Place on the map"), lat, lng))
        }
    }

    private fun text(s: String, size: Float, bold: Boolean) = TextView(this).apply {
        text = s; textSize = size
        if (bold) setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(8), 0, dp(8))
    }

    private fun button(s: String, gold: Boolean, onClick: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; textSize = 20f
        setTypeface(null, Typeface.BOLD)
        gravity = Gravity.CENTER
        setBackgroundResource(if (gold) R.drawable.bg_btn_gold else R.drawable.bg_btn_outline)
        if (gold) setTextColor(Color.parseColor("#111111"))
        stateListAnimator = null
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72)).apply { topMargin = dp(12) }
    }
}
