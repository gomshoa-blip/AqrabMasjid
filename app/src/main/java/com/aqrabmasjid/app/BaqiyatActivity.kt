package com.aqrabmasjid.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

/** الباقيات الصالحات (site /baqiyat/): 4 dhikr buttons + counter. Voice counting uses the phone's
 *  speech recognizer (WebView has no web speech), sent to the page; the page counts only the chosen phrase. */
class BaqiyatActivity : Activity() {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(Look.wrap(base)) }
    private lateinit var web: WebView
    private var sr: SpeechRecognizer? = null
    private var on = false
    private var lang = "ar-SA"
    // Mic restarts after each silence and the phone plays a "beep" each time — mute it while the mic is on
    private val muted = mutableListOf<Int>()
    private fun muteBeep() {
        if (muted.isNotEmpty() || Build.VERSION.SDK_INT < 23) return
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val list = mutableListOf(AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM)
        if (!am.isMusicActive) list.add(AudioManager.STREAM_MUSIC)   // keep radio/audio if something is playing
        for (st in list) try { if (!am.isStreamMute(st)) { am.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, 0); muted.add(st) } } catch (_: Exception) {}
    }
    private fun unmuteBeep() {
        if (muted.isEmpty()) return
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        for (st in muted) try { am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) {}
        muted.clear()
    }
    private val h = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        // Keep the screen on while the counter is open
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        BaqiyatService.onStop = { runOnUiThread { if (on) { end(); js("spState", "stopped") } } }
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#F7F1E3"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = WebViewClient()
        web.addJavascriptInterface(Bridge(), "AndroidSpeech")
        setContentView(web)
        Edge.fit(this)
        web.loadUrl(Config.SITE_URL + "/baqiyat/?app=1&lang=" + (if (L.en) "en" else "ar"))
    }

    inner class Bridge {
        @JavascriptInterface fun start(l: String?) { runOnUiThread { lang = l ?: "ar-SA"; begin() } }
        @JavascriptInterface fun stop() { runOnUiThread { end() } }
        @JavascriptInterface fun close() { runOnUiThread { finish() } }
        /** Page tells the count; shown in the notification while the mic is on. */
        @JavascriptInterface fun count(total: Int, line: String?) { runOnUiThread { if (on) BaqiyatService.update(this@BaqiyatActivity, total, line ?: "") } }
    }

    private fun js(fn: String, arg: String) {
        web.evaluateJavascript("window.$fn && window.$fn(" + JSONObject.quote(arg) + ")", null)
    }

    private fun begin() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 41); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { js("spState", "none"); return }
        on = true
        BaqiyatService.start(this)   // keeps the mic counting when the screen is off
        muteBeep()
        if (online()) { preparePack {}; listen() } else preparePack { listen() }
    }

    // Arabic voice pack of the phone (Android 13+): downloaded once with internet, then voice counting works without it
    private var pack: String? = null          // Arabic language already on the phone
    private var packSr: SpeechRecognizer? = null
    private fun preparePack(done: () -> Unit) {
        var called = false
        val go = { if (!called) { called = true; done() } }
        if (Build.VERSION.SDK_INT < 33 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) { go(); return }
        h.postDelayed({ go() }, 1500)   // never wait long for the answer
        try {
            packSr?.destroy()
            val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            packSr = r
            val ask = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            fun arabic(l: List<String>) = l.firstOrNull { it.equals(lang, true) } ?: l.firstOrNull { it.startsWith("ar", true) }
            r.checkRecognitionSupport(ask, mainExecutor, object : RecognitionSupportCallback {
                override fun onSupportResult(s: RecognitionSupport) {
                    pack = arabic(s.installedOnDeviceLanguages)
                    val can = arabic(s.supportedOnDeviceLanguages)
                    if (pack == null && can != null && arabic(s.pendingOnDeviceLanguages) == null && online())
                        try { r.triggerModelDownload(Intent(ask).putExtra(RecognizerIntent.EXTRA_LANGUAGE, can)) } catch (_: Exception) {}
                    go()
                }
                override fun onError(e: Int) { go() }
            })
        } catch (_: Exception) { go() }
    }

    private fun listen() {
        if (!on) return
        try { sr?.destroy() } catch (_: Exception) {}
        val net = online()
        val local = if (!net && Build.VERSION.SDK_INT >= 33) pack else null   // no internet: the pack on the phone
        val r = if (local != null && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
                else SpeechRecognizer.createSpeechRecognizer(this)
        sr = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
            override fun onPartialResults(b: Bundle?) {
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { js("spPartial", it) }
            }
            override fun onResults(b: Bundle?) {
                js("spFinal", b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: "")
                if (on) h.postDelayed({ listen() }, 50)
            }
            override fun onError(e: Int) {
                js("spFinal", "")
                when (e) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { on = false; js("spState", "denied") }
                    12, 13 -> { on = false; js("spState", "offline") }   // language not supported / pack not downloaded
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> if (on) h.postDelayed({ listen() }, 400)
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> if (on) h.postDelayed({ listen() }, 1500)
                    else -> if (on) h.postDelayed({ listen() }, 100)   // no match / silence: keep listening
                }
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, local ?: lang)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, !net)   // no internet: use the phone's Arabic pack if downloaded
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
        try { r.startListening(i) } catch (_: Exception) { if (on) h.postDelayed({ listen() }, 500) }
    }

    private fun online(): Boolean = try {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (_: Exception) { true }

    private fun end() {
        on = false
        h.removeCallbacksAndMessages(null)
        try { sr?.cancel(); sr?.destroy() } catch (_: Exception) {}
        sr = null
        unmuteBeep()
        BaqiyatService.stop(this)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code != 41) return
        if (res.firstOrNull() == PackageManager.PERMISSION_GRANTED) begin() else js("spState", "denied")
    }

    // Screen off / app in background: the mic keeps counting (foreground service + notification with the count)
    override fun onPause() { super.onPause() }
    override fun onBackPressed() { if (web.canGoBack()) web.goBack() else super.onBackPressed() }
    override fun onDestroy() { BaqiyatService.onStop = null; end(); try { packSr?.destroy() } catch (_: Exception) {}; web.destroy(); super.onDestroy() }
}
