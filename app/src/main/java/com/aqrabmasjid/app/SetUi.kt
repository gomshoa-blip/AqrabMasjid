package com.aqrabmasjid.app

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat

/** Building blocks of the settings and alerts page: one icon family, rows in soft white groups. Same look as the site. */
class SetUi(private val a: Activity) {
    fun dp(v: Int): Int = (v * a.resources.displayMetrics.density + 0.5f).toInt()
    val bold: Typeface by lazy { if (L.systemFont) Typeface.DEFAULT_BOLD else ResourcesCompat.getFont(a, R.font.tajawal_bold) ?: Typeface.DEFAULT_BOLD }
    val medium: Typeface by lazy { if (L.systemFont) Typeface.DEFAULT else ResourcesCompat.getFont(a, R.font.tajawal_medium) ?: Typeface.DEFAULT }

    fun text(t: String, size: Float, color: Int, strong: Boolean) = TextView(a).apply {
        text = t; textSize = size; setTextColor(color); typeface = if (strong) bold else medium
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START; gravity = Gravity.START
    }
    fun title(t: String) = text(t, 16f, a.getColor(R.color.text_primary), true)
    fun sub(t: String) = text(t, 13.5f, a.getColor(R.color.set_muted), false).apply { setLineSpacing(0f, 1.25f) }

    /** Section title over a group. */
    fun head(t: String) = text(t, 15.5f, a.getColor(R.color.set_muted), true).apply { setPadding(dp(8), dp(22), dp(8), dp(8)) }

    fun icon(res: Int) = ImageView(a).apply {
        setImageResource(res); imageTintList = ColorStateList.valueOf(Color.parseColor("#F6D98A"))
        setBackgroundResource(R.drawable.set_icon); setPadding(dp(8), dp(8), dp(8), dp(8))
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).also { it.marginEnd = dp(12) }
    }

    fun styled(sw: Switch, gold: Boolean = false) = sw.apply {
        layoutParams = LinearLayout.LayoutParams(-2, -2)
        text = ""; showText = false; background = null; setPadding(0, dp(9), 0, dp(9)); minWidth = 0; minimumWidth = 0
        thumbTintList = null; trackTintList = null; switchMinWidth = dp(50)
        setThumbResource(R.drawable.set_sw_thumb)
        setTrackResource(if (gold) R.drawable.set_sw_track_gold else R.drawable.set_sw_track)
        if (gold) tag = "gold"
    }
    /** Same switch look for every switch inside a page (texts stay). */
    fun allSwitches(v: View) {
        if (v is Switch) v.apply { if (text.isNullOrEmpty()) showText = false; thumbTintList = null; trackTintList = null; switchMinWidth = dp(50)
            if (tag != "gold") { setThumbResource(R.drawable.set_sw_thumb); setTrackResource(R.drawable.set_sw_track) } }
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) allSwitches(v.getChildAt(i))
    }
    fun switch(on: Boolean, name: String, gold: Boolean = false, set: (Boolean) -> Unit) = styled(Switch(a), gold).apply {
        isChecked = on; contentDescription = name; setOnCheckedChangeListener { _, v -> set(v) }
    }

    fun chevron() = ImageView(a).apply {
        // The page is always right to left: the arrow points to the left
        setImageResource(R.drawable.ic_chevron_down); rotation = 90f; alpha = 0.75f
        imageTintList = ColorStateList.valueOf(a.getColor(R.color.set_muted))
        layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
    }

    /** Small value the user can tap to change (with a little down arrow). */
    fun link(t: String, on: Boolean, name: String, click: () -> Unit) = text(t, 13f, a.getColor(if (on) R.color.set_green else R.color.set_muted), true).apply {
        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        val d = a.getDrawable(R.drawable.ic_chevron_down)?.mutate()?.apply { setBounds(0, 0, dp(12), dp(12)); setTint(currentTextColor) }
        setCompoundDrawablesRelative(null, null, d, null); compoundDrawablePadding = dp(2)
        setPaddingRelative(0, dp(6), dp(6), dp(6)); contentDescription = "$name: $t"; isClickable = true; isFocusable = true
        setOnClickListener { click() }
    }

    /** One row: icon, title, small line (text or a view), then a switch or an arrow. */
    fun row(icon: Int, title: String, under: View? = null, end: View? = null, click: (() -> Unit)? = null) = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(64); setPadding(dp(14), dp(10), dp(14), dp(10))
        addView(icon(icon))
        addView(LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            addView(this@SetUi.title(title)); if (under != null) addView(under)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (end != null) addView(end, (end.layoutParams ?: LinearLayout.LayoutParams(-2, -2)).let { LinearLayout.LayoutParams(it.width, it.height).also { p -> p.marginStart = dp(8) } })
        else if (click != null) addView(chevron())
        if (click != null) {
            isClickable = true; isFocusable = true
            val tv = android.util.TypedValue(); a.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId); setOnClickListener { click() }
        }
    }

    /** White rounded group; thin lines between the rows. */
    fun group(vararg rows: View?) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL; setBackgroundResource(R.drawable.set_group); clipToOutline = true
        rows.filterNotNull().forEachIndexed { i, r ->
            (r.parent as? android.view.ViewGroup)?.removeView(r)
            if (i > 0) addView(View(a).apply { setBackgroundColor(a.getColor(R.color.set_line)) },
                LinearLayout.LayoutParams(-1, dp(1)).also { it.marginStart = dp(66); it.marginEnd = dp(14) })
            addView(r, LinearLayout.LayoutParams(-1, -2))
        }
    }

    /** Choices side by side; one tap picks. Each choice: id, label, icon (0 = none). */
    fun seg(items: List<Triple<String, String, Int>>, cur: String, pick: (String) -> Unit): LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL; setBackgroundResource(R.drawable.set_soft); setPadding(dp(3), dp(3), dp(3), dp(3))
        for ((id, label, ic) in items) {
            val on = id == cur; val c = if (on) Color.WHITE else a.getColor(R.color.set_muted)
            addView(LinearLayout(a).apply {
                gravity = Gravity.CENTER; minimumHeight = dp(44); isClickable = true; isFocusable = true; isSelected = on; contentDescription = label
                if (on) background = GradientDrawable().apply { cornerRadius = dp(11).toFloat(); setColor(a.getColor(R.color.set_green)) }
                if (ic != 0) addView(ImageView(a).apply { setImageResource(ic); imageTintList = ColorStateList.valueOf(c) },
                    LinearLayout.LayoutParams(dp(18), dp(18)).also { it.marginEnd = dp(5) })
                addView(text(label, 14f, c, true).apply { maxLines = 1 }, LinearLayout.LayoutParams(-2, -2))
                setOnClickListener { if (!on) pick(id) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).also { it.marginStart = dp(14); it.marginEnd = dp(14); it.bottomMargin = dp(12) }
    }
}
