package com.aqrabmasjid.app

import android.content.Context
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.WebResourceRequest
import android.webkit.WebView

/** Full-screen mushaf: our simple Quran page (King Fahd Complex text and Hafs font). */
class QuranActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))   // day / night choice
    }


    private lateinit var web: WebView
    private lateinit var audio: QuranAudio
    private lateinit var mic: QuranMic

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        web = WebView(this)
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        web.setBackgroundColor(Color.parseColor(if (night) "#111613" else "#FBF7EC"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true   // remembers the last page
        // 20 Dec 2026: the mushaf page picks its own colors (night, day, green); the phone must not darken it
        if (Build.VERSION.SDK_INT >= 33) web.settings.setAlgorithmicDarkeningAllowed(false)
        // Recitation goes from ayah to ayah by itself
        web.settings.mediaPlaybackRequiresUserGesture = false
        // Reading or listening: the screen stays on
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Saved recitation (listen without internet)
        audio = QuranAudio(this, web)
        web.addJavascriptInterface(audio, "AqrabAudio")
        // Recitation that keeps going after this screen or the app is closed
        web.addJavascriptInterface(ReciteBridge(applicationContext, web), "AqrabRecite")
        ReciteService.attach(web)
        // «صحّح تلاوتي» (trial): speech to text for the mushaf page
        mic = QuranMic(this, web)
        web.addJavascriptInterface(mic, "AqrabMic")
        web.webChromeClient = mic.chrome
        // Tafsir text (the phone gets it, no browser limits) and sharing an ayah
        web.addJavascriptInterface(QuranNet(this, web), "AqrabNet")
        // Mushaf pages saved on the phone (read without internet)
        web.addJavascriptInterface(OfflineBridge(applicationContext), "AqrabOffline")
        // Reading progress for the khatma widget
        web.addJavascriptInterface(KhatmaBridge(applicationContext), "AqrabWidget")
        // Daily wird reminder (on/off + time), set from the mushaf page
        web.addJavascriptInterface(WirdBridge(applicationContext), "AqrabWird")
        web.webViewClient = object : OfflineClient(this@QuranActivity) {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): android.webkit.WebResourceResponse? =
                QuranAudio.local(this@QuranActivity, req.url.toString()) ?: super.shouldInterceptRequest(view, req)

            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                // Stay on the mushaf page; any other link (like ✕) closes the screen
                if (req.url.path?.startsWith("/quran") == true) return false
                finish()
                return true
            }
        }
        setContentView(web)

        // Use the whole screen, also the area around the camera notch
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        hideBars()

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else {
            // Opened from the Friday alert: go straight to a page (Al-Kahf = 293)
            val page = intent.getIntExtra("page", 0)
            web.openSite(if (page in 1..604) Config.QURAN_URL + "#p" + page else Config.QURAN_URL)
        }
    }

    // Already open (Friday alert, recitation notification): go to the page if one is asked for
    override fun onNewIntent(i: android.content.Intent) {
        super.onNewIntent(i)
        val p = i.getIntExtra("page", 0)
        if (p in 1..604) try { web.evaluateJavascript("window.go && go($p)", null) } catch (_: Exception) {}
    }

    /** 22 Dec 2026: opened from a notification or the icon menu, there is no screen behind this one,
     *  so ✕ used to leave the app. Now it goes to the main screen. */
    override fun finish() {
        if (isTaskRoot) startActivity(android.content.Intent(this, MainActivity::class.java))
        super.finish()
    }

    // The bars come back after a window or another app: hide them again each time
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
        // Offer to save the mushaf for reading without internet: asked only here, when the user reads Quran (24 Dec 2026)
        if (hasFocus) web.postDelayed({ if (!isFinishing && hasWindowFocus()) Offline.ask(this) }, 4000)
    }

    // Hide the status bar (time, notifications) and the bottom bar so the page fills the screen
    private fun hideBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                window.insetsController?.let {
                    it.hide(WindowInsets.Type.systemBars())
                    it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } catch (_: Exception) {
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == QuranMic.REQ) mic.onPermission(res.isNotEmpty() && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }

    // Leaving the screen stops the microphone (and gives the sound back)
    override fun onPause() {
        super.onPause()
        if (mic.pause()) try { web.evaluateJavascript("window.micStop && micStop()", null) } catch (_: Exception) {}
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onDestroy() {
        ReciteService.detach(web)
        audio.cancel()
        mic.end()
        web.destroy()
        super.onDestroy()
    }
}

/** Small helper for the mushaf page: get a web page's text, and share text. */
class QuranNet(private val a: Activity, private val web: WebView) {
    @android.webkit.JavascriptInterface
    fun get(url: String, cb: String) {
        // Only the tafsir site and the word times of the recitation (Quran.com)
        val ok = url.startsWith("https://quranenc.com/") || url.startsWith("https://api.quran.com/api/v4/recitations/")
        if (!ok || !cb.matches(Regex("[A-Za-z0-9_]+"))) return
        Thread {
            val txt = try {
                val con = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                con.connectTimeout = 15_000; con.readTimeout = 20_000
                if (con.responseCode in 200..299) con.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } else ""
            } catch (_: Exception) { "" }
            val arg = org.json.JSONObject.quote(txt)
            a.runOnUiThread { try { web.evaluateJavascript("window['$cb'] && window['$cb']($arg)", null) } catch (_: Exception) {} }
        }.start()
    }

    @android.webkit.JavascriptInterface
    fun share(text: String) {
        a.runOnUiThread {
            try {
                val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, text)
                a.startActivity(android.content.Intent.createChooser(i, L.t("مشاركة", "Share")))
            } catch (_: Exception) {}
        }
    }
    /** 21 Dec 2026: share an ayah card (PNG in base64) with a short text. */
    @android.webkit.JavascriptInterface
    fun shareImage(b64: String, text: String) {
        a.runOnUiThread {
            try {
                val dir = java.io.File(a.cacheDir, "share").apply { mkdirs() }
                val f = java.io.File(dir, "ayah.png")
                f.writeBytes(android.util.Base64.decode(b64, android.util.Base64.DEFAULT))
                val uri = androidx.core.content.FileProvider.getUriForFile(a, a.packageName + ".files", f)
                val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/png")
                    .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    .putExtra(android.content.Intent.EXTRA_TEXT, text)
                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                a.startActivity(android.content.Intent.createChooser(i, L.t("مشاركة", "Share")))
            } catch (_: Exception) { share(text) }
        }
    }
}

/** Daily Quran wird reminder: the mushaf page turns it on/off and picks the time ("HH:MM"). */
class WirdBridge(private val c: Context) {
    @android.webkit.JavascriptInterface
    fun set(on: Boolean, time: String) { Gentle.setWird(c, on, time) }
}
