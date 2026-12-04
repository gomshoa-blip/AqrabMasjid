package com.aqrabmasjid.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Qibla on the map, for devices without a compass (car screens, some tablets).
 * Uses our site page /qibla/map/: a gold line from the user to the Kaaba.
 */
class QiblaMapActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))   // day / night choice
    }

    private lateinit var web: WebView

    companion object {
        fun intent(c: Context): Intent = Intent(c, QiblaMapActivity::class.java)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#0B100D"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.setGeolocationEnabled(true)
        web.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
                callback?.invoke(origin, LocationHelper.hasPermission(this@QiblaMapActivity), false)
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                // Stay on the map page; the close button (or any other link) closes the screen
                if (req.url.path?.startsWith("/qibla/map") == true) return false
                finish()
                return true
            }
        }
        setContentView(web)
        Edge.fit(this)

        var url = Config.SITE_URL + "/qibla/map/?app=1&lang=" + (if (L.en) "en" else "ar")
        Prefs.location(this)?.let { (lat, lng) -> url += "&lat=$lat&lng=$lng" }
        web.loadUrl(url)
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
