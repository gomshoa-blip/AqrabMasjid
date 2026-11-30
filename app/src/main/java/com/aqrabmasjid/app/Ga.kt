package com.aqrabmasjid.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window

/**
 * Google Analytics for the app's own buttons (section 13).
 * Same naming rule as the website:  <section>_<button>_<action>   e.g. main_qibla_tap, quran_open
 * - Every tap on a button that has an id is counted automatically (no code per button).
 * - Every screen open is counted.
 * Events are kept on the phone and sent in one go through the hidden page /app/ping.html
 * (at most every 15 minutes). Nothing personal: no location, no name, no phone number.
 */
object Ga {
    private const val SP = "aqrab_ga"
    private const val MAX = 300
    private var installed = false

    /** Count one event. Example: Ga.ev(this, "radio", "fav", "set") */
    fun ev(c: Context, section: String, button: String, action: String) {
        val n = name(section, button, action)
        val sp = c.getSharedPreferences(SP, Context.MODE_PRIVATE)
        val all = sp.all
        if (all.size >= MAX && !all.containsKey(n)) return
        sp.edit().putInt(n, (all[n] as? Int ?: 0) + 1).apply()
    }

    /** Take the waiting events as "name:count,name:count" and clear them. */
    fun drain(c: Context, maxLen: Int = 1500): String {
        val sp = c.getSharedPreferences(SP, Context.MODE_PRIVATE)
        val sb = StringBuilder()
        val ed = sp.edit()
        for ((k, v) in sp.all) {
            val part = "$k:${(v as? Int ?: 1).coerceAtMost(50)}"
            if (sb.length + part.length + 1 > maxLen) break
            if (sb.isNotEmpty()) sb.append(',')
            sb.append(part)
            ed.remove(k)
        }
        ed.apply()
        return sb.toString()
    }

    fun clean(x: String) = x
        .replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase()
        .replace(Regex("[^a-z0-9]+"), "_").trim('_')
        .removePrefix("btn_").removePrefix("button_")

    fun name(section: String, button: String, action: String): String {
        var n = listOf(clean(section), clean(button), clean(action)).filter { it.isNotEmpty() }.joinToString("_")
        if (n.isEmpty() || !n[0].isLetter()) n = "x_$n"
        return n.take(40)
    }

    private fun section(a: Activity) = clean(a.javaClass.simpleName.removeSuffix("Activity"))

    /** Call once (from MainActivity). Watches all screens of the app. */
    fun install(app: Application) {
        if (installed) return
        installed = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, b: Bundle?) { watch(a) }
            override fun onActivityStopped(a: Activity) { AppPing.flush(a) }
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    /** Count the screen open and watch its taps. */
    fun watch(a: Activity) {
        try {
            val w = a.window ?: return
            val old = w.callback ?: return
            if (old is TapWatcher) return
            w.callback = TapWatcher(a, old)
            ev(a, section(a), "", "open")
        } catch (_: Exception) {
        }
    }

    /** Wraps the screen's touch handling: on finger-up, finds the button under the finger. */
    private class TapWatcher(val a: Activity, val base: Window.Callback) : Window.Callback by base {
        private var downX = 0f
        private var downY = 0f
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            try {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) { downX = e.rawX; downY = e.rawY }
                if (e.actionMasked == MotionEvent.ACTION_UP &&
                    Math.abs(e.rawX - downX) < 30 && Math.abs(e.rawY - downY) < 30) {
                    val v = find(a.window.decorView, e.rawX.toInt(), e.rawY.toInt())
                    if (v != null) {
                        val id = try { a.resources.getResourceEntryName(v.id) } catch (_: Exception) { null }
                        if (id != null) ev(a, section(a), id, "tap")
                    }
                }
            } catch (_: Exception) {
            }
            return base.dispatchTouchEvent(e)
        }

        /** Deepest visible clickable view with an id under the point. */
        private fun find(v: View, x: Int, y: Int): View? {
            if (v.visibility != View.VISIBLE) return null
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            if (x < loc[0] || y < loc[1] || x > loc[0] + v.width || y > loc[1] + v.height) return null
            if (v is ViewGroup) {
                for (i in v.childCount - 1 downTo 0) {
                    val hit = find(v.getChildAt(i), x, y)
                    if (hit != null) return hit
                }
            }
            return if ((v.isClickable || v.isLongClickable) && v.id != View.NO_ID) v else null
        }
    }
}
