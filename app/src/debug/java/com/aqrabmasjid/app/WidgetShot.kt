package com.aqrabmasjid.app
import android.app.Activity
import android.appwidget.*
import android.content.ComponentName
import android.graphics.*
import android.os.*
import android.util.Log
import android.view.*
import android.widget.*
/** TEST ONLY: a small launcher that holds the real widgets. */
class WidgetShot : Activity() {
    private lateinit var host: AppWidgetHost
    private val h = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private fun add(row: ViewGroup, cls: Class<*>, w: Int, hh: Int) {
        val wm = AppWidgetManager.getInstance(this); val d = resources.displayMetrics.density
        val sp = getSharedPreferences("shot", 0); val key = "${cls.simpleName}_${w}_$hh"
        var id = sp.getInt(key, -1)
        if (id < 0 || wm.getAppWidgetInfo(id) == null) {
            id = host.allocateAppWidgetId()
            if (!wm.bindAppWidgetIdIfAllowed(id, ComponentName(this, cls))) { Log.i("WTEST", "BINDFAIL $key"); return }
            sp.edit().putInt(key, id).commit()
        }
        wm.updateAppWidgetOptions(id, Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, w)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, hh); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hh) })
        val v = host.createView(applicationContext, id, wm.getAppWidgetInfo(id)); v.setPadding(0, 0, 0, 0)
        row.addView(v, LinearLayout.LayoutParams((w * d).toInt(), (hh * d).toInt()).apply { setMargins(8, 8, 8, 8) })
    }
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        host = AppWidgetHost(this, 77)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF24408E.toInt()); layoutDirection = View.LAYOUT_DIRECTION_LTR }
        fun row() = LinearLayout(this).also { root.addView(it) }
        add(row(), StripPrayerWidget::class.java, 350, 180)
        add(row(), DayPrayerWidget::class.java, 350, 290)
        add(row(), NextPrayerWidget::class.java, 350, 150)
        add(row(), MiniPrayerWidget::class.java, 350, 110)
        row().let { add(it, MiniPrayerWidget::class.java, 165, 150); add(it, RadioWidget::class.java, 165, 150) }
        add(row(), RadioWidget::class.java, 350, 110)
        setContentView(root); host.startListening()
        if (!intent.getBooleanExtra("quiet", false)) PrayerWidgets.updateAll(this)
        h.postDelayed(object : Runnable { override fun run() { dump(); h.postDelayed(this, 3000) } }, 2500)
    }
    override fun onDestroy() { h.removeCallbacksAndMessages(null); host.stopListening(); super.onDestroy() }
    private fun find(id: Int, v: View = root): View? { if (v.id == id) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) find(id, v.getChildAt(i))?.let { return it }
        return null }
    private fun alpha(v: View?): Int { val bg = v?.background ?: return 0; if (v.width == 0) return 0
        val m = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); bg.draw(Canvas(m)); return Color.alpha(m.getPixel(v.width / 2, v.height / 2)) }
    private fun marks(cols: IntArray, names: IntArray) = cols.indices.filter { alpha(find(cols[it])) > 0 }.joinToString(",") { find(names[it])?.let { (it as TextView).text }.toString() }
    private fun dump() {
        val t = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        val s = marks(intArrayOf(R.id.sCol0, R.id.sCol1, R.id.sCol2, R.id.sCol3, R.id.sCol4), intArrayOf(R.id.sName0, R.id.sName1, R.id.sName2, R.id.sName3, R.id.sName4))
        val d = marks(intArrayOf(R.id.dRow0, R.id.dRow1, R.id.dRow2, R.id.dRow3, R.id.dRow4), intArrayOf(R.id.dName0, R.id.dName1, R.id.dName2, R.id.dName3, R.id.dName4))
        fun tx(i: Int) = (find(i) as? TextView)?.let { if (it.visibility == View.VISIBLE) it.text else "-" }
        val times = intArrayOf(R.id.sTime0, R.id.sTime1, R.id.sTime2, R.id.sTime3, R.id.sTime4).joinToString(" ") { "" + tx(it) }
        Log.i("WTEST", "$t|strip=$s|day=$d|next=${tx(R.id.wName)} ${tx(R.id.wLeftLabel)} ${tx(R.id.wChrono)}|mini=${tx(R.id.mName)} ${tx(R.id.mLabel)} ${tx(R.id.mChrono)}|$times")
    }
}
