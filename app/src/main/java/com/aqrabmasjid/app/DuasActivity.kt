package com.aqrabmasjid.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import org.json.JSONObject

/** Recorded duas of the two Holy Mosques (site /duas/). The page plays; when it closes, the radio service goes on with the dua. */
class DuasActivity : Activity() {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(Look.wrap(base)) }
    private lateinit var web: WebView
    private var now: JSONObject? = null
    private var mine = false      // the sound of this page is on

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#F7F1E3"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(), "AqrabDuas")
        web.webViewClient = object : OfflineClient(this@DuasActivity) {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                if (u.path == "/close") { finish(); return true }
                if (u.host == Uri.parse(Config.SITE_URL).host && u.path?.startsWith("/duas") == true) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                return true
            }
        }
        setContentView(web)
        onBack { finish() }
        Edge.fit(this)
        web.openSite(Config.SITE_URL + "/duas/?app=1&lang=" + (if (L.en) "en" else "ar"))
    }

    inner class Bridge {
        /** The page tells what plays: {url, title, t (seconds), on}; empty = nothing. */
        @JavascriptInterface
        fun state(s: String) { runOnUiThread { if (!isFinishing && !isDestroyed) heard(s) } }
    }

    private fun heard(s: String) {
        now = if (s.isEmpty()) null else try { JSONObject(s) } catch (_: Exception) { null }
        val on = now?.optBoolean("on") == true
        if (on && !mine) { oneSound(this); mine = true }      // one sound at a time
        if (on) SoundNow.on(this, now?.optString("title") ?: "") { quiet() }
        else if (mine) { mine = false; SoundNow.off(this) }
    }

    private fun quiet() {
        mine = false; SoundNow.off(this)
        web.evaluateJavascript("miniNow()&&!miniNow().paused&&miniToggle()", null)
    }

    /** The page closes or the screen turns off: the phone's player goes on from the same place. */
    private fun handOver() {
        val o = now ?: return
        if (!mine || o.optString("url").isEmpty()) return
        quiet(); now = null
        try { RadioService.carryOnDua(this, o.optString("title"), o.optString("url"), o.optLong("t") * 1000) } catch (_: Exception) {}
    }

    override fun onStop() { handOver(); super.onStop() }
    override fun finish() { handOver(); super.finish() }
    @Deprecated("Android 15 and older; Android 16 uses onBack") override fun onBackPressed() = finish()
    override fun onDestroy() { SoundNow.off(this); web.destroy(); super.onDestroy() }
}
