package com.aqrabmasjid.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.webkit.WebView
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference

/**
 * Quran recitation from the mushaf page, with the phone's own player: it keeps going with the
 * screen off, in another app, or after the app is closed. Control: notification / lock screen.
 *
 * The page sends the whole list of ayahs once ("play"), so no page is needed after that.
 * List item: "002005" (surah + ayah), "002001b" = the Basmala before ayah 2:1.
 * We answer with window.rcNative({...}).
 */
class ReciteService : Service() {
    companion object {
        private const val CHANNEL = "recite_v1"
        private const val NOTIF_ID = 510
        private const val ACTION_START = "com.aqrabmasjid.app.RECITE_START"
        private const val ACTION_TOGGLE = "com.aqrabmasjid.app.RECITE_TOGGLE"
        private const val ACTION_NEXT = "com.aqrabmasjid.app.RECITE_NEXT"
        private const val ACTION_PREV = "com.aqrabmasjid.app.RECITE_PREV"
        private const val ACTION_STOP = "com.aqrabmasjid.app.RECITE_STOP"
        private const val MAX_TRIES = 10

        private var instance: ReciteService? = null
        private var pending: JSONObject? = null
        /** The mushaf page now open (if any). */
        private var page = WeakReference<WebView>(null)

        fun attach(w: WebView) { page = WeakReference(w) }
        fun detach(w: WebView) { if (page.get() === w) page = WeakReference(null) }

        private fun tell(o: JSONObject) {
            try { page.get()?.evaluateJavascript("window.rcNative && rcNative($o)", null) } catch (_: Exception) {}
        }

        /** A command from the page. Main thread only. */
        fun command(c: Context, o: JSONObject) {
            val s = instance
            when (o.optString("c")) {
                "play" -> {
                    pending = o
                    if (s != null) s.begin()
                    else try {
                        val i = Intent(c, ReciteService::class.java).setAction(ACTION_START)
                        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
                    } catch (_: Exception) { pending = null; tell(JSONObject().put("st", "gone")) }
                }
                "stop" -> { pending = null; s?.stopAll(null) }
                else -> if (s != null) s.handle(o) else if (pending == null) tell(JSONObject().put("st", "gone"))
            }
        }

        /** 22 Dec 2026: mini player on the main screen. Title and playing?, or null when no recitation. */
        fun now(): Pair<String, Boolean>? = instance?.let { s ->
            if (s.items.isEmpty() || s.player == null) null else s.title() to (s.player?.playWhenReady == true || s.held)
        }
        fun toggleNow() { instance?.toggle() }

        /** Another sound of ours starts (radio): close the recitation. */
        fun stop() { pending = null; instance?.stopAll("stop") }
        /** The microphone starts (counting dhikr): pause, the user plays again when he wants. */
        fun pause() { instance?.pauseNow() }
        /** Adhan starts / ends: silent during the adhan, then go on by itself. */
        fun hold() { instance?.let { if (it.player?.playWhenReady == true) { it.held = true; it.player?.pause() } } }
        fun release() { instance?.let { if (it.held) it.resume() } }
    }

    // ---- The list ----
    private var items: List<String> = emptyList()
    private var idx = 0
    private var loop = -1              // after the last item go back to this one (-1 = finish)
    private var base = ""
    private var rid = ""
    private var reciter = ""
    private var surahFiles = false     // one file for each surah
    private var names: List<String> = emptyList()
    private var gen = 0.0
    private var ui = ""                // the page's own settings (repeat, timer), given back when it opens again
    private var until = 0L             // sleep timer (clock time), 0 = off

    private var player: ExoPlayer? = null
    private val ahead = ArrayDeque<Int>()   // list places of the items waiting in the player
    private var held = false
    private var tries = 0
    private var failed = false
    private var netOnly = false        // a saved file did not play: take it from the internet
    private val handler = Handler(Looper.getMainLooper())
    private var retryJob: Runnable? = null
    private val sleepJob = Runnable { stopAll("time") }
    private var session: MediaSessionCompat? = null
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() { super.onCreate(); L.init(this); instance = this }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                foreground()
                begin()
            }
            ACTION_TOGGLE -> toggle()
            ACTION_NEXT -> step(1)
            ACTION_PREV -> step(-1)
            ACTION_STOP -> stopAll("stop")
        }
        if (player == null) stopAll(null)     // nothing to play
        return START_NOT_STICKY
    }

    /** App swiped away: keep reciting; if it is only paused, close it. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (player?.playWhenReady != true && !held) stopAll("stop")
        super.onTaskRemoved(rootIntent)
    }

    private fun split(o: JSONObject) = o.optString("items").split(",").filter { it.length >= 6 }

    private fun load(o: JSONObject) {
        items = split(o)
        loop = o.optInt("loop", -1)
        ui = o.optString("ui")
        until = o.optLong("until", 0L)
        handler.removeCallbacks(sleepJob)
        if (until > 0) handler.postDelayed(sleepJob, (until - System.currentTimeMillis()).coerceAtLeast(0))
    }

    private fun begin() {
        val o = pending ?: return
        pending = null
        val b = o.optString("base")
        val host = Uri.parse(b).host ?: ""
        val ok = b.startsWith("https://") && listOf("everyayah.com", "mp3quran.net").any { host == it || host.endsWith(".$it") }
        load(o)
        if (!ok || items.isEmpty()) { stopAll("error"); return }
        // Only one sound: close the radio (phone and car), a radio clip and the adhkar
        SoundNow.stop()
        if (RadioService.current != null) RadioService.stop(this)
        runCatching { RadioCarService.pauseCar() }
        base = b
        rid = o.optString("rid"); reciter = o.optString("rec")
        surahFiles = o.optBoolean("sur")
        names = o.optString("names").split("|")
        gen = o.optDouble("gen", 0.0)
        idx = o.optInt("at", 0).coerceIn(0, items.size - 1)
        held = false; tries = 0; failed = false; netOnly = false
        open(0L, true)
        foreground()
    }

    private fun handle(o: JSONObject) {
        when (o.optString("c")) {
            "pause" -> pauseNow()
            "resume" -> resume()
            "seek" -> { player?.seekTo((o.optDouble("t", 0.0) * 1000).toLong().coerceAtLeast(0)); report() }
            "sync" -> report()
            "hello" -> { gen = o.optDouble("gen", gen); report("hello") }
            "update" -> {
                // New repeat / timer: change what comes next, the ayah playing now is not cut
                val now = items.getOrNull(idx) ?: return
                val new = split(o)
                var i = o.optInt("at", 0).coerceAtLeast(0)
                val end = minOf(new.size, i + 400)
                while (i < end && new[i] != now) i++
                if (i >= end) { report("late"); return }   // we moved on meanwhile: the page sends the list again
                load(o)
                idx = i
                player?.let { p ->
                    val from = p.currentMediaItemIndex + 1
                    if (from < p.mediaItemCount) p.removeMediaItems(from, p.mediaItemCount)
                }
                ahead.clear()
                fill()
            }
        }
    }

    // ---- Player ----
    private fun uri(key: String): Uri {
        if (surahFiles) return Uri.parse(base + key.take(3) + ".mp3")
        val name = (if (key.endsWith("b")) "001001" else key.take(6)) + ".mp3"
        if (!netOnly) QuranAudio.saved(this, rid, name)?.let { return Uri.fromFile(it) }
        return Uri.parse(base + name)
    }

    private fun after(i: Int) = if (i + 1 < items.size) i + 1 else if (loop in items.indices) loop else -1

    /** Keep the next 3 items ready (no gap between ayahs). */
    private fun fill() {
        val p = player ?: return
        while (ahead.size < 3) {
            val n = after(ahead.lastOrNull() ?: idx)
            if (n < 0) return
            ahead.addLast(n)
            p.addMediaItem(MediaItem.fromUri(uri(items[n])))
        }
    }

    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    private fun open(posMs: Long, play: Boolean) {
        cancelRetry()
        closePlayer()
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
            .setUserAgent(RadioService.UA).setConnectTimeoutMs(15_000).setReadTimeoutMs(20_000)
        val p = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http))).build()
        // Speech: a short sound (navigation, riding dua) pauses the recitation, then it goes on
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        p.setHandleAudioBecomingNoisy(true)      // headphones out: pause
        p.setWakeMode(C.WAKE_MODE_NETWORK)
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (player !== p) return
                if (isPlaying) { tries = 0; failed = false; unlock() }
                changed()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { if (player === p) changed() }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                if (player !== p || reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) return
                idx = ahead.removeFirstOrNull() ?: return
                netOnly = false
                val n = p.currentMediaItemIndex
                if (n > 0) p.removeMediaItems(0, n)
                fill()
                changed()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (player !== p) return
                if (state == Player.STATE_ENDED) stopAll("list")
                else if (state == Player.STATE_READY) changed()
            }
            override fun onPlayerError(error: PlaybackException) {
                if (player !== p) return
                // The internet is cut: try again from the same place (2 s, 4 s, 8 s … 30 s)
                val at = p.currentPosition
                val want = p.playWhenReady
                netOnly = true
                if (!want || tries >= MAX_TRIES) { failed = want; p.pause(); unlock(); changed(); return }
                val wait = minOf(2000L shl minOf(tries, 4), 30_000L)
                tries++
                keepAwake()
                val job = Runnable { if (player === p && p.playWhenReady) open(at, true) }
                retryJob = job
                handler.postDelayed(job, wait)
                changed()
            }
        })
        player = p
        p.setMediaItem(MediaItem.fromUri(uri(items[idx])), posMs)
        fill()
        p.prepare()
        p.playWhenReady = play
        changed()
    }

    private fun closePlayer() {
        val p = player
        player = null
        ahead.clear()
        try { p?.release() } catch (_: Exception) {}
    }

    private fun cancelRetry() { retryJob?.let { handler.removeCallbacks(it) }; retryJob = null }

    private fun keepAwake() {
        try {
            val l = lock ?: getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AqrabMasjid:recite").also { it.setReferenceCounted(false); lock = it }
            l.acquire(60_000L)
        } catch (_: Exception) {}
    }
    private fun unlock() { try { if (lock?.isHeld == true) lock?.release() } catch (_: Exception) {} }

    private fun pauseNow() { held = false; cancelRetry(); player?.pause(); unlock(); changed() }

    private fun resume() {
        val p = player ?: return
        held = false
        if (p.playbackState == Player.STATE_IDLE) { tries = 0; failed = false; open(p.currentPosition, true) }
        else p.play()
    }

    private fun toggle() { val p = player ?: return stopAll(null); if (p.playWhenReady) pauseNow() else resume() }

    /** Next / previous ayah (or surah) from the lock screen. Repeats of one ayah count as one. */
    private fun step(d: Int) {
        if (player == null) return
        fun v(i: Int) = items[i].take(6)
        var i = idx
        if (d > 0) {
            while (i < items.size && v(i) == v(idx)) i++
            if (i >= items.size) { if (loop in items.indices) i = loop else return }
        } else {
            while (i > 0 && v(i - 1) == v(idx)) i--
            if (i > 0) { i--; while (i > 0 && v(i - 1) == v(i)) i-- }
        }
        idx = i; netOnly = false; tries = 0; held = false
        open(0L, true)
    }

    // ---- Tell the page and the notification ----
    private fun changed() { report(); note() }

    private fun report(st: String = "now") {
        val p = player ?: return
        val key = items.getOrNull(idx) ?: return
        val dur = p.duration
        tell(JSONObject().put("st", st).put("gen", gen).put("i", idx).put("key", key)
            .put("pos", p.currentPosition / 1000.0)
            .put("dur", if (dur == C.TIME_UNSET) 0.0 else dur / 1000.0)
            .put("run", p.isPlaying).put("paused", !p.playWhenReady && !held).put("err", failed)
            .put("rid", rid).put("ui", ui).put("until", until))
    }

    private fun title(): String {
        val k = items.getOrNull(idx) ?: return L.t("القرآن الكريم", "Holy Quran")
        val s = "سورة " + (names.getOrNull(k.take(3).toInt() - 1) ?: "")
        return if (surahFiles) s else s + " – الآية " + k.substring(3, 6).toInt()
    }

    private fun svc(a: String, code: Int) = PendingIntent.getService(this, code,
        Intent(this, ReciteService::class.java).setAction(a), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun build(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, L.t("القرآن الكريم", "Holy Quran"), NotificationManager.IMPORTANCE_LOW)
                .apply { setSound(null, null); setShowBadge(false) })
        }
        val on = player?.playWhenReady ?: true
        val closeTxt = L.t("✕ إغلاق", "✕ Close").replace("✕", "").trim()
        val ms = session ?: MediaSessionCompat(this, "AqrabRecite").also { m ->
            m.setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = resume()
                override fun onPause() = pauseNow()
                override fun onStop() = stopAll("stop")
                override fun onSkipToNext() = step(1)
                override fun onSkipToPrevious() = step(-1)
                override fun onSeekTo(pos: Long) { player?.seekTo(pos); changed() }
                override fun onCustomAction(action: String?, extras: Bundle?) { if (action == "close") stopAll("stop") }
            }, handler)
            m.isActive = true
            session = m
        }
        val dur = player?.duration ?: C.TIME_UNSET
        ms.setMetadata(MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title())
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, reciter)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, if (dur == C.TIME_UNSET) -1L else dur)
            .build())
        ms.setPlaybackState(PlaybackStateCompat.Builder()
            .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_STOP or PlaybackStateCompat.ACTION_SEEK_TO or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS)
            .addCustomAction("close", closeTxt, R.drawable.ic_close)
            .setState(if (!on) PlaybackStateCompat.STATE_PAUSED
                else if (player?.isPlaying == true) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_BUFFERING,
                player?.currentPosition ?: 0L, 1f)
            .build())
        val open = PendingIntent.getActivity(this, 515, Intent(this, QuranActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_mosque)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentTitle(title())
            .setContentText(if (failed) L.t("تعذر التشغيل. تأكد من الإنترنت", "Could not play. Check the internet") else reciter)
            .setContentIntent(open)
            .setDeleteIntent(svc(ACTION_STOP, 514))
            .setOngoing(on)
            .setSilent(true)
            .addAction(android.R.drawable.ic_media_previous, "السابق", svc(ACTION_PREV, 511))
            .addAction(if (on) R.drawable.ic_pause else R.drawable.ic_play,
                if (on) L.t("⏸ إيقاف مؤقت", "⏸ Pause") else L.t("▶ تشغيل", "▶ Play"), svc(ACTION_TOGGLE, 512))
            .addAction(android.R.drawable.ic_media_next, "التالي", svc(ACTION_NEXT, 513))
            .addAction(R.drawable.ic_close, closeTxt, svc(ACTION_STOP, 514))
            .setStyle(androidx.media.app.NotificationCompat.MediaStyle().setMediaSession(ms.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun foreground() {
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(NOTIF_ID, build())
        } catch (_: Exception) {}
    }

    private fun note() {
        if (player == null) return
        try { getSystemService(NotificationManager::class.java).notify(NOTIF_ID, build()) } catch (_: Exception) {}
    }

    /** why: null = the page asked; "list" = finished; "time" = sleep timer; "stop" = closed outside the page. */
    private fun stopAll(why: String?) {
        cancelRetry(); unlock()
        handler.removeCallbacks(sleepJob)
        held = false
        val had = player != null
        closePlayer()
        if (why != null && (had || why == "error")) tell(JSONObject().put("st", "end").put("gen", gen).put("why", why))
        try { session?.isActive = false; session?.release() } catch (_: Exception) {}
        session = null
        if (instance === this) instance = null    // the next "play" opens a new one
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (player != null) stopAll("stop")
        handler.removeCallbacksAndMessages(null)
        if (instance === this) instance = null
        super.onDestroy()
    }
}

/** The mushaf page talks to the recitation player here. */
class ReciteBridge(private val c: Context, private val web: WebView) {
    @android.webkit.JavascriptInterface
    fun cmd(json: String) {
        val o = try { JSONObject(json) } catch (_: Exception) { return }
        web.post { ReciteService.command(c, o) }
    }
}
