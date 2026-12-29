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
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject

/** الباقيات الصالحات (site /baqiyat/): 4 dhikr buttons + counter. Voice counting uses the phone's
 *  speech recognizer (WebView has no web speech), sent to the page; the page counts only the chosen phrase. */
class BaqiyatActivity : Activity() {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(Look.wrap(base)) }
    private lateinit var web: WebView
    private var sr: SpeechRecognizer? = null
    private var on = false
        set(v) { field = v; micOn = v }
    companion object {
        @Volatile var micOn = false; private set
        /** 22 Dec 2026: the floating mic on the main screen stops the counting and closes this page. */
        var closer: (() -> Unit)? = null
    }
    /** Mic on: leave the page open behind the main screen, so it keeps counting (floating mic there brings it back). */
    private fun leave() {
        if (on) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        else finish()
    }
    /** 22 Dec 2026: opened from a notification or the icon menu, there is no screen behind this one,
     *  so ✕ used to leave the app. Now it goes to the main screen. */
    override fun finish() {
        if (isTaskRoot) startActivity(android.content.Intent(this, MainActivity::class.java))
        super.finish()
    }

    private var lang = "ar-SA"
    // Mic restarts after each silence and the phone plays a "beep" each time — mute it while the mic is on
    private val h = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        // Keep the screen on while the counter is open
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        BaqiyatService.onStop = { runOnUiThread { if (on) { end(); js("spState", "stopped") } } }
        closer = { if (on) { end(); js("spState", "stopped") }; finish() }
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#F7F1E3"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = OfflineClient(this)
        web.addJavascriptInterface(Bridge(), "AndroidSpeech")
        setContentView(web)
        onBack { back() }
        Edge.fit(this)
        web.openSite(Config.SITE_URL + "/baqiyat/?app=1&lang=" + (if (L.en) "en" else "ar") + (if (intent.getBooleanExtra("mic", false)) "&mic=1" else ""))
    }

    inner class Bridge {
        @JavascriptInterface fun start(l: String?) { runOnUiThread { lang = l ?: "ar-SA"; begin() } }
        @JavascriptInterface fun stop() { runOnUiThread { end() } }
        @JavascriptInterface fun close() { runOnUiThread { leave() } }
        /** 22 Dec 2026: the cards above and below on the page: "radio" (opens that card), "quran" (the mushaf), "close". */
        @JavascriptInterface fun go(card: String?) { runOnUiThread {
            if (card == "radio") MainActivity.openCard = "radio"
            leave()
            if (card == "quran") startActivity(Intent(this@BaqiyatActivity, QuranActivity::class.java))
        } }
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
        listen()
    }

    private fun listen() {
        if (!on) return
        val my = ++session         // answers of an older session are ignored
        BeepMute.mute(this)
        ReciteService.pause()      // the microphone must not hear the recitation
        stopFeed()
        // 22 Dec 2026: keep the same recognizer between sessions (a new one takes longer to open, and words are lost)
        if (fresh) { try { sr?.destroy() } catch (_: Exception) {}; sr = null; fresh = false }
        val r = sr ?: SpeechRecognizer.createSpeechRecognizer(this).also { sr = it }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
            override fun onPartialResults(b: Bundle?) {
                if (my == session) b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { js("spPartial", it) }
            }
            // Android 13+: one long session gives its results part by part, and the mic stays open between them
            override fun onSegmentResults(b: Bundle) {
                if (my == session) js("spFinal", b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: "")
            }
            override fun onEndOfSegmentedSession() {
                if (my != session) return
                js("spFinal", "")
                if (on) h.post { listen() }
            }
            override fun onResults(b: Bundle?) {
                if (my != session) return
                js("spFinal", b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: "")
                if (on) h.post { listen() }
            }
            override fun onError(e: Int) {
                if (my != session) return
                js("spFinal", "")
                if (e != SpeechRecognizer.ERROR_NO_MATCH && e != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) fresh = true
                when (e) {
                    // In the background the recognizer may not reach the mic: keep the mic on and use our own feed
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, SpeechRecognizer.ERROR_AUDIO ->
                        if (visible || !canFeed()) { end(); js("spState", "denied") } else { feedFail = false; h.postDelayed({ listen() }, 500) }
                    12, 13 -> { end(); js("spState", "offline") }   // language not supported / pack not downloaded
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> if (on) h.postDelayed({ listen() }, 400)
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> if (on) h.postDelayed({ listen() }, 1500)
                    else -> if (on) h.postDelayed({ listen() }, if (fresh) 100 else 20)   // no match / silence: keep listening
                }
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, !online())   // no internet: use the phone's Arabic pack if downloaded
        // Phone in hand, Android 13+: do not close the mic at each short silence (phones without this just ignore it)
        val long = Build.VERSION.SDK_INT >= 33 && visible
        val quiet = if (long) 10000L else 2500L
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, quiet)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, quiet)
        if (long) i.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
        // Screen off / app in background (Android 13+): the app records the mic itself (its foreground
        // service may use the mic) and gives the sound to the recognizer, so counting goes on
        if (!visible && canFeed()) startFeed(i)
        try { r.startListening(i) } catch (_: Exception) { fresh = true; if (on) h.postDelayed({ listen() }, 500) }
        // Our own feed never goes silent, so close each listening part after 8 s to get its result
        if (feed != null) h.postDelayed({ if (my == session) try { r.stopListening() } catch (_: Exception) {} }, 8000)
    }

    private var session = 0
    private var fresh = false      // true: the recognizer had a problem or its sound source changes, make a new one
    private var visible = true
    private var feed: Thread? = null
    private var feedOn: java.util.concurrent.atomic.AtomicBoolean? = null   // each recording has its own switch
    private var feedRead: android.os.ParcelFileDescriptor? = null
    private var feedFail = false
    private fun canFeed() = Build.VERSION.SDK_INT >= 33 && !feedFail

    private fun startFeed(i: Intent) {
        if (Build.VERSION.SDK_INT < 33) return
        try {
            val rate = 16000
            val min = android.media.AudioRecord.getMinBufferSize(rate, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT)
            @Suppress("MissingPermission")
            val rec = android.media.AudioRecord(android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
                android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate))
            if (rec.state != android.media.AudioRecord.STATE_INITIALIZED) { rec.release(); feedFail = true; return }
            val pipe = android.os.ParcelFileDescriptor.createPipe()
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, rate)
            val live = java.util.concurrent.atomic.AtomicBoolean(true)
            feedOn = live; feedRead = pipe[0]
            feed = Thread {
                val out = android.os.ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
                val buf = ByteArray(3200)
                try {
                    rec.startRecording()
                    while (live.get()) { val n = rec.read(buf, 0, buf.size); if (n > 0) out.write(buf, 0, n) else if (n < 0) break }
                } catch (_: Exception) {} finally {
                    try { rec.stop() } catch (_: Exception) {}
                    rec.release(); try { out.close() } catch (_: Exception) {}
                }
            }.also { it.start() }
        } catch (_: Exception) { feedFail = true; stopFeed() }
    }

    /** The recognizer may read our sound a moment later (it is still connecting): closing the pipe at once
     *  crashed the app («Bad file descriptor»), so it is closed after some seconds. */
    private fun stopFeed() {
        feedOn?.set(false); feedOn = null; feed = null
        val p = feedRead ?: return
        feedRead = null
        Handler(Looper.getMainLooper()).postDelayed({ try { p.close() } catch (_: Exception) {} }, 10_000)
    }

    private fun online(): Boolean = try {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (_: Exception) { true }

    private fun end() {
        on = false
        session++
        h.removeCallbacksAndMessages(null)
        try { sr?.cancel(); sr?.destroy() } catch (_: Exception) {}
        sr = null
        stopFeed()
        BeepMute.restore(this)
        BaqiyatService.stop(this)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code != 41) return
        if (res.firstOrNull() == PackageManager.PERMISSION_GRANTED) begin() else js("spState", "denied")
    }

    // Screen off / app in background: the mic keeps counting (foreground service + notification with the count)
    override fun onPause() { super.onPause(); visible = false; if (on && canFeed()) h.postDelayed({ if (on && !visible && feed == null) { fresh = true; listen() } }, 300) }
    override fun onResume() { super.onResume(); val was = visible; visible = true; if (!was && on && feed != null) h.post { fresh = true; listen() } }
    private fun back() { if (web.canGoBack()) web.goBack() else leave() }   // mic on: the page stays open and keeps counting
    @Deprecated("Android 15 and older; Android 16 uses onBack") override fun onBackPressed() = back()
    override fun onDestroy() { BaqiyatService.onStop = null; if (closer != null) closer = null; end(); web.destroy(); super.onDestroy() }
}

/** Turns the mic "beep" off while the dhikr mic is on. The muted sounds are saved on the phone, so they always
 *  come back: at each prayer alert, when the mic stops, and when the app opens after it was killed. */
object BeepMute {
    private const val K = "beep_muted"
    private const val ALERT_MS = 20_000L
    private var holdUntil = 0L
    private fun sp(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)

    fun mute(c: Context) {
        // A prayer alert is ringing: leave the sound on for a few seconds
        if (System.currentTimeMillis() < holdUntil || sp(c).contains(K)) return
        val am = c.getSystemService(AudioManager::class.java)
        val list = mutableListOf(AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM)
        if (!am.isMusicActive) list.add(AudioManager.STREAM_MUSIC)   // keep radio/audio if something is playing
        val todo = list.filter { try { !am.isStreamMute(it) } catch (_: Exception) { false } }
        if (todo.isEmpty()) return
        sp(c).edit().putString(K, todo.joinToString(",")).commit()   // saved first: the phone may kill the app any time
        for (st in todo) try { am.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, 0) } catch (_: Exception) {}
    }

    /** Sounds back on. Does nothing when the mic did not mute them. */
    fun restore(c: Context) {
        val s = sp(c).getString(K, null) ?: return
        holdUntil = System.currentTimeMillis() + ALERT_MS
        val am = c.getSystemService(AudioManager::class.java)
        for (st in s.split(",").mapNotNull { it.toIntOrNull() })
            try { am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) {}
        sp(c).edit().remove(K).apply()
    }
}
