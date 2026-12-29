package com.aqrabmasjid.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView

/** Section 19: سقيا المساجد (site /suqya/). Donation apps and stores open outside the app. */
class SuqyaActivity : Activity() {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(Look.wrap(base)) }
    private lateinit var web: WebView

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
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                callback.invoke(origin, true, false)
            }
        }
        web.webViewClient = object : OfflineClient(this@SuqyaActivity) {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                if (u.path == "/close") { if (view.canGoBack()) view.goBack() else finish(); return true }   // «needs internet» page
                if (u.host == Uri.parse(Config.SITE_URL).host && (u.path?.startsWith("/suqya") == true || u.path?.startsWith("/map") == true)) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                return true
            }
        }
        setContentView(web)
        onBack { back() }
        Edge.fit(this)
        web.openSite(Config.SITE_URL + "/suqya/?app=1&lang=" + (if (L.en) "en" else "ar"))
    }

    private fun back() { if (web.canGoBack()) web.goBack() else finish() }
    @Deprecated("Android 15 and older; Android 16 uses onBack") override fun onBackPressed() = back()
    override fun onDestroy() { web.destroy(); super.onDestroy() }
}
