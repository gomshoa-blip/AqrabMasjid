package com.aqrabmasjid.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import org.json.JSONObject

/**
 * «صحّح تلاوتي» (trial): the phone turns the reader's voice into Arabic text and gives it to the
 * mushaf page (window.micText). The page compares it with the ayah. Listening starts again after
 * each pause until the page says stop. window.micState gets: listening | idle | denied | none.
 */
class QuranMic(private val act: Activity, private val web: WebView) {
    companion object { const val REQ = 4701 }

    private var sr: SpeechRecognizer? = null
    @Volatile private var on = false
    private var lang = "ar-SA"
    private var muted = false
    private var asking = false   // the permission window is open (the screen pauses for it)

    @JavascriptInterface
    fun start(l: String) {
        act.runOnUiThread {
            lang = if (l.matches(Regex("[a-zA-Z-]{2,10}"))) l else "ar-SA"
            if (act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                on = true; asking = true
                act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ)
                return@runOnUiThread
            }
            begin()
        }
    }

    /** Vibrate when a word is read wrong (the WebView may not vibrate by itself). */
    @JavascriptInterface
    fun vibrate(ms: Int) {
        try {
            val v = act.getSystemService(android.os.Vibrator::class.java) ?: return
            v.vibrate(android.os.VibrationEffect.createOneShot(ms.coerceIn(20, 600).toLong(), android.os.VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {}
    }

    /** «سمّع لي» without internet: the page itself uses the microphone (see [chrome]). Older app versions do not have this. */
    @JavascriptInterface
    fun web(): Boolean = true

    /** One sound at a time: the radio and a recitation stop before the page listens. */
    @JavascriptInterface
    fun hush() { act.runOnUiThread { try { if (RadioService.current != null) RadioService.stop(act); ReciteService.stop() } catch (_: Exception) {} } }

    @JavascriptInterface
    fun stop() { act.runOnUiThread { end() } }

    private var page: PermissionRequest? = null   // the mushaf page waits for the microphone

    /** Gives the microphone (only) to our own mushaf page. */
    val chrome = object : WebChromeClient() {
        override fun onPermissionRequest(r: PermissionRequest) {
            act.runOnUiThread {
                if (!Offline.own(r.origin) || PermissionRequest.RESOURCE_AUDIO_CAPTURE !in r.resources) { r.deny(); return@runOnUiThread }
                if (act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) give(r)
                else { page = r; asking = true; act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ) }
            }
        }
        override fun onPermissionRequestCanceled(r: PermissionRequest) { if (page === r) page = null }
    }
    private fun give(r: PermissionRequest) = r.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))

    /** Answer of the permission window (from QuranActivity). */
    fun onPermission(granted: Boolean) {
        asking = false
        page?.let { page = null; if (granted) give(it) else it.deny(); return }
        if (!on) return
        if (granted) begin() else { on = false; state("denied") }
    }

    private fun begin() {
        if (!SpeechRecognizer.isRecognitionAvailable(act)) { on = false; state("none"); return }
        on = true
        mute(true)   // no beep each time listening starts again
        if (sr == null) {
            sr = SpeechRecognizer.createSpeechRecognizer(act).apply { setRecognitionListener(listener) }
        }
        listen()
    }

    private fun listen() {
        if (!on) return
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)   // light each word as it is read
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
        try { sr?.startListening(i) } catch (_: Exception) { again(800) }
    }

    private fun again(ms: Long) { if (on) web.postDelayed({ listen() }, ms) }

    /** The screen is left: stop, except while the permission window is open. Returns true if it stopped. */
    fun pause(): Boolean { if (asking || !on) return false; end(); return true }

    fun end() {
        on = false
        try { sr?.cancel(); sr?.destroy() } catch (_: Exception) {}
        sr = null
        mute(false)
        state("idle")
    }

    private fun mute(m: Boolean) {
        if (m == muted) return
        try {
            val am = act.getSystemService(AudioManager::class.java)
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (m) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
            muted = m
        } catch (_: Exception) {}
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) { state("listening") }
        override fun onResults(b: Bundle?) {
            val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (t.isNotBlank()) js("window.micText && micText(${JSONObject.quote(t)})")
            again(150)
        }
        override fun onError(e: Int) {
            if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { end(); state("denied"); return }
            state("idle")
            // No speech / not understood: just listen again. Busy or network: wait a little more.
            again(if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) 200 else 1200)
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(b: Bundle?) {
            val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (t.isNotBlank()) js("window.micPart && micPart(${JSONObject.quote(t)})")
        }
        override fun onEvent(t: Int, b: Bundle?) {}
    }

    private fun state(s: String) = js("window.micState && micState('$s')")
    private fun js(code: String) = act.runOnUiThread { try { web.evaluateJavascript(code, null) } catch (_: Exception) {} }
}
