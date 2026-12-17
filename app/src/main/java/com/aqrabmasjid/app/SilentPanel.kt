package com.aqrabmasjid.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.view.View
import android.widget.LinearLayout

/** Auto silent: one row per prayer with its own switch and its own minutes from the iqama. */
class SilentPanel(private val a: Activity) : LinearLayout(a) {
    private val ui = SetUi(a)
    private val icons = listOf(R.drawable.s7_fajr, R.drawable.s7_duha, R.drawable.s7_asr, R.drawable.s7_maghrib, R.drawable.s7_isha)

    init { orientation = VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; build() }

    private fun minTxt(m: Int) = L.t("$m ${if (m in 3..10) "دقائق" else "دقيقة"}", "$m min")

    fun build() {
        removeAllViews()
        val rows = mutableListOf<View>()
        if (Silent.anyOn(a) && !Silent.hasDnd(a)) rows += ui.row(R.drawable.s7_bell,
            L.t("للصامت الكامل: اسمح بـ«عدم الإزعاج» (الآن: اهتزاز فقط)", "⚠️ For full silent: allow \"Do not disturb\" (now: vibrate only)")) {
            try { a.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) } catch (_: Exception) {} }
        Prayer.values().forEachIndexed { i, p ->
            val on = Silent.on(a, p)
            val box = LinearLayout(a).apply { orientation = VERTICAL
                addView(ui.link(L.t("من الإقامة: ", "") + minTxt(Silent.backMin(a, p)), on, p.ar) { pick(p) }, LayoutParams(-2, -2)) }
            rows += ui.row(icons[i], p.ar, box, ui.switch(on, L.t("الوضع الصامت التلقائي", "🔕 Auto silent mode") + ": " + p.ar) { v ->
                Silent.setOn(a, p, v); Silent.schedule(a); post { build() } })
        }
        addView(ui.group(*rows.toTypedArray()), LayoutParams(-1, -2))
        addView(ui.sub(L.t("يصير الجوال صامت عند الإقامة، ويرجع الصوت بعد الدقائق التي تختارها. في الجمعة يبقى صامت وقت الخطبة، ويرجع بعد الأذان بساعة.",
            "Phone goes silent at iqama, then the sound comes back after the minutes you choose. On Friday it stays silent during the khutbah, until 1 hour after adhan."))
            .apply { setPadding(ui.dp(10), ui.dp(8), ui.dp(10), 0) }, LayoutParams(-1, -2))
    }

    private fun pick(p: Prayer) {
        val vals = (listOf(5, 10, 15, 20, 25, 30, 45, 60) + Silent.backMin(a, p)).distinct().sorted()
        var sel = vals.indexOf(Silent.backMin(a, p))
        fun done() { Silent.schedule(a); build() }
        AlertDialog.Builder(a).setTitle(p.ar + ": " + L.t("رجوع الصوت بعد الإقامة", "Sound back after iqama"))
            .setSingleChoiceItems(vals.map { minTxt(it) }.toTypedArray(), sel) { _, i -> sel = i }
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ -> Silent.setBackMin(a, p, vals[sel]); done() }
            .setNeutralButton(L.t("لكل الصلوات", "All prayers")) { _, _ -> Prayer.values().forEach { Silent.setBackMin(a, it, vals[sel]) }; done() }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
    }
}
