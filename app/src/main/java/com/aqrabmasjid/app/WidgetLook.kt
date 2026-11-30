package com.aqrabmasjid.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/**
 * Widget look, chosen by the user (Section 7):
 * style: simple / glass / geo (Islamic geometric). The progress ring is the round widget.
 * mode: auto / dark / light. accent: gold / green / white / blue. big: bigger text.
 */
object WidgetLook {
    private fun p(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)

    fun style(c: Context): String = p(c).getString("w_style", "simple") ?: "simple"
    fun mode(c: Context): String = p(c).getString("w_mode", "dark") ?: "dark"
    fun accent(c: Context): String = p(c).getString("w_accent", "gold") ?: "gold"
    fun big(c: Context): Boolean = p(c).getBoolean("w_big", false)

    fun set(c: Context, key: String, v: String) = p(c).edit().putString(key, v).apply()
    fun setBig(c: Context, on: Boolean) = p(c).edit().putBoolean("w_big", on).apply()

    fun dark(c: Context): Boolean = when (mode(c)) {
        "light" -> false
        "dark" -> true
        else -> (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    /** Colors for the texts. */
    class Pal(val main: Int, val soft: Int, val accent: Int)

    fun pal(c: Context): Pal {
        val d = dark(c)
        val acc = when (accent(c)) {
            "green" -> if (d) 0xFF7FE0B4 else 0xFF0F6B4F
            "white" -> if (d) 0xFFFFFFFF else 0xFF1B1606
            "blue" -> if (d) 0xFF8EC9FF else 0xFF1565C0
            else -> if (d) 0xFFFFD43B else 0xFF9A7400
        }.toInt()
        return if (d) Pal(0xFFFFFFFF.toInt(), 0xFFCFE8DC.toInt(), acc)
        else Pal(0xFF1B1606.toInt(), 0xFF4A5A52.toInt(), acc)
    }

    /** Background of the box widgets. */
    fun bg(c: Context): Int {
        val d = dark(c)
        return when (style(c)) {
            "glass" -> if (d) R.drawable.widget_bg_glass_dark else R.drawable.widget_bg_glass_light
            "geo" -> if (d) R.drawable.widget_bg_geo_dark else R.drawable.widget_bg_geo_light
            else -> if (d) R.drawable.widget_bg else R.drawable.widget_light_bg
        }
    }

    /** Background of the round widget. */
    fun roundBg(c: Context): Int {
        val d = dark(c)
        return when (style(c)) {
            "glass" -> if (d) R.drawable.widget_round_glass_dark else R.drawable.widget_round_glass_light
            else -> if (d) R.drawable.widget_round_bg else R.drawable.widget_round_light
        }
    }

    fun rowOn(c: Context): Int = if (dark(c)) R.drawable.widget_row_on else R.drawable.widget_row_on_light

    /** Text size: normal or 20% bigger. */
    fun sp(c: Context, base: Float): Float = if (big(c)) base * 1.2f else base

    /** The progress ring: full = all the time left, empty = time is up. */
    fun ring(c: Context, frac: Float): Bitmap {
        val s = 300
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val acc = pal(c).accent
        val w = 18f
        val r = RectF(w, w, s - w, s - w)
        val pt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND
        }
        pt.color = (acc and 0x00FFFFFF) or 0x40000000
        cv.drawArc(r, 0f, 360f, false, pt)
        pt.color = acc
        val f = frac.coerceIn(0f, 1f)
        if (f > 0f) cv.drawArc(r, -90f, 360f * f, false, pt)
        return b
    }
}
