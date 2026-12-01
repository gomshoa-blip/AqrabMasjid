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
import android.webkit.WebViewClient

/** Section 15: travel page (site /travel/). Mode and home town come back to the app through window.App. */
class TravelActivity : Activity() {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(Look.wrap(base)) }
    private lateinit var web: WebView

    inner class Bridge {
        @JavascriptInterface
        fun setTravel(mode: String, hlat: Double, hlng: Double) {
            Travel.save(this@TravelActivity, mode, hlat, hlng)
            Ga.ev(this@TravelActivity, "travel", "mode", mode)
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#0B100D"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(), "App")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                if (u.host == Uri.parse(Config.SITE_URL).host && u.path?.startsWith("/travel") == true) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                return true
            }
        }
        setContentView(web)
        var url = Config.SITE_URL + "/travel/?app=1&lang=" + (if (L.en) "en" else "ar") + "&mode=" + Travel.mode(this)
        Prefs.location(this)?.let { (lat, lng) -> url += "&lat=$lat&lng=$lng"; Travel.now(this, lat, lng) }
        Travel.home(this)?.let { (la, lo) -> url += "&hlat=$la&hlng=$lo" }
        web.loadUrl(url)
    }

    override fun onDestroy() { web.destroy(); super.onDestroy() }
}
