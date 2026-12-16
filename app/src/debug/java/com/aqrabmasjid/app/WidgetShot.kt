package com.aqrabmasjid.app
import android.app.Activity
import android.os.Bundle
import android.widget.*
import android.view.*
class WidgetShot : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); L.init(this); WidgetLook.set(this, "w_style", "geo")
        val d = resources.displayMetrics.density
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF10306A.toInt()); setPadding(0, 90, 0, 0) }
        setContentView(root)
        val P = PrayerWidgets
        fun call(n: String, vararg a: Any): RemoteViews { val m = P::class.java.declaredMethods.first { it.name == n && it.parameterTypes.size == a.size }; m.isAccessible = true; return m.invoke(P, *a) as RemoteViews }
        fun mini(l: Int) = call("counterViews", this, l, R.id.mRoot, R.id.mLabel, R.id.mName, R.id.mChrono, R.id.mTime)
        fun row(vararg v: Triple<RemoteViews, Int, Int>) { val r = LinearLayout(this); r.gravity = Gravity.CENTER; for ((x, w, h) in v) { val f = FrameLayout(this); f.addView(x.apply(applicationContext, f), FrameLayout.LayoutParams(-1, -1)); r.addView(f, LinearLayout.LayoutParams((w*d).toInt(), (h*d).toInt()).also { it.setMargins(8, 10, 8, 10) }) }; root.addView(r) }
        row(Triple(call("stripViews", this), 342, 186))
        row(Triple(mini(R.layout.widget_mini_wide), 342, 186))
        row(Triple(P.radioViews(this, R.layout.widget_radio), 342, 150))
        row(Triple(mini(R.layout.widget_mini), 165, 170), Triple(P.radioViews(this, R.layout.widget_radio_small), 165, 170))
    }
}
