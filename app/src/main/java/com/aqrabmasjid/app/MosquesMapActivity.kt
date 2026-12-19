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

/**
 * Mosques map (section 2): mosques, Jami, women's prayer rooms, cemeteries, Riyadh funeral mosques,
 * Qibla line, search by city or mosque, adhan and iqama for any place.
 * Uses our site page /map/ (OpenStreetMap + our reviewed list, always up to date).
 * "Take me", phone calls and "add a mosque" open outside the map.
 */
class MosquesMapActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))   // day / night choice
    }

    private lateinit var web: WebView

    companion object {
        /** layer: null, "graves" (cemeteries + funeral mosques) or "funeral". */
        fun intent(c: Context, layer: String? = null): Intent =
            Intent(c, MosquesMapActivity::class.java).putExtra("layer", layer)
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
                callback?.invoke(origin, LocationHelper.hasPermission(this@MosquesMapActivity), false)
            }
        }
        web.webViewClient = object : OfflineClient(this@MosquesMapActivity) {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                // Stay on the map page
                if (u.host == Uri.parse(Config.SITE_URL).host && (u.path?.startsWith("/map") == true || u.path?.startsWith("/suqya") == true)) return false
                // The close button
                if (u.path == "/close") { finish(); return true }
                // "Take me": navigation in Google Maps
                val dest = u.getQueryParameter("destination")
                if (u.host?.contains("google.") == true && dest != null) {
                    val ll = dest.split(",").mapNotNull { it.trim().toDoubleOrNull() }
                    if (ll.size == 2 && Trip.current(this@MosquesMapActivity) != null) {
                        // A trip is on: mosque is a stop, then on to the trip's place
                        try { startActivity(Intent(Intent.ACTION_VIEW, Trip.mosqueUri(this@MosquesMapActivity, ll[0], ll[1]))); return true } catch (_: Exception) {}
                    }
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$dest"))); return true } catch (_: Exception) {}
                }
                // Calls, add-a-mosque form, other links: outside the app
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                return true
            }
        }
        setContentView(web)
        Edge.fit(this)

        var url = Config.MAP_URL + "?app=1&lang=" + (if (L.en) "en" else "ar")
        Prefs.location(this)?.let { (lat, lng) -> url += "&lat=$lat&lng=$lng" }
        intent.getStringExtra("layer")?.let { url += "&layer=" + Uri.encode(it) }
        web.openSite(url)
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
