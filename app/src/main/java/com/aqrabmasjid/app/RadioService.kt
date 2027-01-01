package com.aqrabmasjid.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * Live Quran radio. Plays in the background (screen off, in the car) with
 * Play/Pause and Close in the notification. Streams are the stations' own live audio.
 */
class RadioService : Service() {

    data class Station(val id: String, val ar: String, val en: String, val urls: List<String>) {
        val label: String get() = L.t(ar, en)
        /** Short name for the favorite buttons on the radio card. */
        val short: String get() = when (id) {
            "quran" -> L.t("القرآن الكريم", "Holy Quran")
            "sunnah" -> L.t("السنة النبوية", "Prophet's Sunnah")
            "sabah" -> L.t("أذكار الصباح", "Morning adhkar")
            "masa" -> L.t("أذكار المساء", "Evening adhkar")
            "urdu" -> L.t("ترجمة أوردو", "Urdu translation")
            "spanish" -> L.t("ترجمة إسبانية", "Spanish translation")
            "french" -> L.t("ترجمة فرنسية", "French translation")
            "siyra" -> L.t("في ظلال السيرة", "Seerah")
            "anbiya" -> L.t("قصص الأنبياء", "Prophets' stories")
            "mukhtasar" -> L.t("المختصر في التفسير", "Tafsir Al-Mukhtasar")
            else -> label
        }
    }

    /**
     * What the radio is doing now (shown on the main screen).
     * PLAYING only when ExoPlayer has audio and is really playing; LOST when the sound stopped
     * after it was playing (no data / no internet) and we are trying again.
     */
    enum class Status { OFF, LOADING, PLAYING, LOST, PAUSED, ERROR }

    companion object {
        const val CHANNEL = "radio_v2"
        private const val NOTIF_ID = 500
        const val ACTION_PLAY = "com.aqrabmasjid.app.RADIO_PLAY"
        const val ACTION_STOP = "com.aqrabmasjid.app.RADIO_STOP"
        const val ACTION_TOGGLE = "com.aqrabmasjid.app.RADIO_TOGGLE"
        /** Button of the home screen widget: stop if playing, else play the last station. */
        const val ACTION_WIDGET = "com.aqrabmasjid.app.RADIO_WIDGET"
        /** Some stations refuse unknown players: introduce ourselves like a normal phone browser. */
        const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36 AqrabMasjid"

        /** MP3Quran live radio: main address first, then the backup addresses. */
        private fun mq(slug: String) = listOf(
            "https://backup.qurango.net/radio/$slug", "https://qurango.net/radio/$slug",
            "http://backup.qurango.net/radio/$slug")

        /** Error shown on the radio card (helps us know why a station did not play). */
        @Volatile var lastError: String = ""

        val STATIONS = listOf(
            Station("quran", "إذاعة القرآن الكريم – السعودية", "Holy Quran Radio – Saudi Arabia",
                listOf("https://stream.radiojar.com/0tpy1h0kxtzuv", "https://stream.radiojar.com/4wqre23fytzuv", "http://stream.radiojar.com/0tpy1h0kxtzuv")),
            Station("sunnah", "إذاعة السنة – المملكة العربية السعودية", "Sunnah Radio – Saudi Arabia",
                listOf("https://radiosunna.radioca.st/stream", "http://radiosunna.radioca.st/stream")),
            Station("siyra", "في ظلال السيرة النبوية", "In the shade of the Seerah",
                mq("fi_zilal_alsiyra")),
            Station("anbiya", "قصص الأنبياء", "Stories of the Prophets", mq("alanbiya")),
            Station("mukhtasar", "المختصر في تفسير القرآن الكريم", "Al-Mukhtasar in Quran Tafsir", mq("mukhtasartafsir")),
            Station("urdu", "ترجمة معاني القرآن بالأوردية", "Quran translation in Urdu",
                listOf("https://backup.qurango.net/radio/translation_quran_urdu_basit", "https://qurango.net/radio/translation_quran_urdu_basit")),
            Station("spanish", "ترجمة معاني القرآن بالإسبانية", "Quran translation in Spanish",
                listOf("https://backup.qurango.net/radio/translation_quran_spanish_afs", "https://qurango.net/radio/translation_quran_spanish_afs")),
            Station("french", "ترجمة معاني القرآن بالفرنسية", "Quran translation in French",
                listOf("https://backup.qurango.net/radio/translation_quran_french", "https://qurango.net/radio/translation_quran_french"))
        )

        private const val IH = "https://d1.islamhouse.com/data/ar/ih_sounds/chain_01/Mishari_Raashid/Azkar_AlSba7_w_AlMsa/"
        /** Full recordings (IslamHouse): start from the first dhikr; second link = backup. */
        val SABAH_URLS = listOf(IH + "ar_1432_Azkar_AlSba7.mp3", IH + "ar_1419_Azkar_AlSba7.mp3")
        val MASA_URLS = listOf(IH + "ar_1432_Azkar_AlMsa.mp3", IH + "ar_1419_Azkar_AlMsa.mp3")
        /** Recordings, not live radio: not in the stations list; used in the car. They stop at the end. */
        val ADHKAR = listOf(
            Station("sabah", "أذكار الصباح", "Morning adhkar", SABAH_URLS),
            Station("masa", "أذكار المساء", "Evening adhkar", MASA_URLS),
            Station("dua", "دعاء الركوب", "Riding dua", listOf(CarVoice.DUA_URL)))
        /** Same, only from the adhkar page (not in the car's list). */
        private val PAGE_ONLY = listOf(
            Station("afterprayer", "أذكار بعد الصلاة", "Adhkar after prayer", listOf("https://www.hisnmuslim.com/audio/ar/ar_7esn_AlMoslem_by_Doors_026.mp3")),
            Station("sleep", "أذكار النوم", "Sleep adhkar", listOf("https://www.hisnmuslim.com/audio/ar/ar_7esn_AlMoslem_by_Doors_029.mp3")))
        /** The recorded dua of the page /duas/ that goes on after the page closes. */
        @Volatile private var dua: Station? = null
        fun isDua(id: String?): Boolean = id == "rec_dua"
        fun isRecording(id: String?): Boolean = isDua(id) || (ADHKAR + PAGE_ONLY).any { it.id == id }
        /** Tabs of the adhkar page, in its order. */
        private val TABS = listOf("sabah", "masa", "afterprayer", "dua", "sleep")
        fun adhkarTab(id: String?): Int = TABS.indexOf(id)

        /** The adhkar page closes while it plays: the recording goes on from the same place. */
        fun carryOn(c: Context, tab: Int, link: Int, at: Long) {
            goOn(c, TABS.getOrNull(tab) ?: return, link, at)
        }
        fun carryOnDua(c: Context, title: String, url: String, at: Long) {
            dua = Station("rec_dua", title, title, listOf(url)); goOn(c, "rec_dua", 0, at)
        }
        private fun goOn(c: Context, id: String, link: Int, at: Long) {
            current = id
            status = Status.LOADING
            val i = Intent(c, RadioService::class.java).setAction(ACTION_PLAY).putExtra("id", id)
                .putExtra("resume", true).putExtra("at", at).putExtra("link", link)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        }

        /** Radio page groups (Arabic title, English title, station ids). */
        val GROUPS = listOf(
            Triple("📖 القرآن الكريم", "📖 Quran", listOf("quran")),
            Triple("🕌 السنة والبرامج", "🕌 Sunnah and programs", listOf("sunnah")),
            Triple("🎙️ التسجيلات والتفسير", "🎙️ Recordings and tafsir", listOf("mukhtasar")),
            Triple("📜 المحاضرات والسيرة", "📜 Lectures and Seerah", listOf("siyra", "anbiya"))
        )
        /** Quran translations: shown in their own row. */
        val TRANSLATIONS = listOf("urdu", "spanish", "french")

        /** Station chosen (playing, loading or paused); null when the radio is closed. */
        @Volatile var current: String? = null
            private set

        @Volatile var status = Status.OFF
            private set

        val paused: Boolean get() = status == Status.PAUSED || status == Status.ERROR

        fun station(id: String?): Station? = if (isDua(id)) dua else (STATIONS + ADHKAR + PAGE_ONLY).firstOrNull { it.id == id }

        /** Last station the user chose (adhkar recordings are not stations, so they are not kept). */
        fun last(c: Context): String = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE).getString("radio_sel", null)
            ?.takeIf { id -> STATIONS.any { it.id == id } } ?: "quran"

        fun remember(c: Context, id: String?) {
            if (STATIONS.any { it.id == id }) c.getSharedPreferences("aqrab", Context.MODE_PRIVATE).edit().putString("radio_sel", id).apply()
        }

        fun play(c: Context, id: String, resume: Boolean = false) {
            remember(c, id)
            // Phone radio starts: stop the car-screen radio so both don't play
            runCatching { RadioCarService.pauseCar() }
            ReciteService.stop()   // and the Quran recitation
            SoundNow.stop()        // and a radio clip or the adhkar
            current = id
            status = Status.LOADING
            val i = Intent(c, RadioService::class.java).setAction(ACTION_PLAY).putExtra("id", id).putExtra("resume", resume)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        }

        /** Status in words (notification and widget); empty when the radio is off. */
        fun statusText(): String = when (status) {
            Status.LOADING -> L.t("جاري التشغيل…", "Starting…")
            Status.PLAYING -> L.t("يعمل الآن", "Playing now")
            Status.LOST -> L.t("انقطع البث · نحاول من جديد", "Signal lost · retrying")
            Status.PAUSED -> L.t("متوقف مؤقتًا", "Paused")
            Status.ERROR -> L.t("تعذر التشغيل. تأكد من الإنترنت", "Could not play. Check the internet")
            Status.OFF -> ""
        }

        /** Pause, or play again (live: playing again starts from now). */
        fun toggle(c: Context) {
            val id = current ?: return
            if (paused) play(c, id, true)
            else c.startService(Intent(c, RadioService::class.java).setAction(ACTION_TOGGLE))
        }

        fun stop(c: Context) {
            current = null
            status = Status.OFF
            c.startService(Intent(c, RadioService::class.java).setAction(ACTION_STOP))
        }
    }

    private var player: ExoPlayer? = null
    /** Second way to play (Android's own player) when ExoPlayer can not open the station. */
    private var mp: android.media.MediaPlayer? = null
    private var triedMp = false
    private var urlIndex = 0
    /** Recordings only: where the sound stopped (pause or lost internet), to go on from there. */
    private var resumeAt = 0L
    private var everPlayed = false
    private var retries = 0
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var retryJob: Runnable? = null

    private fun cancelRetry() { retryJob?.let { handler.removeCallbacks(it) }; retryJob = null }

    /** The stream stopped after it was playing: show "lost" and try again (2s, 4s, 8s … up to 6 times). */
    private fun lost(st: Station) {
        if (current == null) return
        status = Status.LOST
        notifyNow(st)
        cancelRetry()
        if (retries >= 6) { releasePlayer(); status = Status.ERROR; notifyNow(st); return }
        val wait = minOf(2000L shl retries, 15000L)
        retries++
        val job = Runnable { if (current == st.id && status == Status.LOST) { if (!isRecording(st.id)) urlIndex = 0; startPlayer(st) } }
        retryJob = job
        handler.postDelayed(job, wait)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        L.init(this)
        when (intent?.action) {
            ACTION_STOP -> { Ga.ev(this, "radio", current ?: "", "stop"); stopAll(); return START_NOT_STICKY }
            ACTION_PLAY -> {
                val st = station(intent.getStringExtra("id")) ?: STATIONS[0]
                Ga.ev(this, "radio", st.id, "play")
                current = st.id
                status = Status.LOADING
                val at = intent.getLongExtra("at", -1L)
                if (at >= 0) { releasePlayer(); resumeAt = at; urlIndex = intent.getIntExtra("link", 0).coerceIn(0, st.urls.size - 1) }
                begin(st, isRecording(st.id) && intent.getBooleanExtra("resume", false))
            }
            ACTION_WIDGET -> {
                val on = current != null && !paused
                val st = station(current) ?: station(last(this)) ?: STATIONS[0]
                Ga.ev(this, "widget", "radio", if (on) "stop" else "play")
                if (on) {
                    startForegroundNow(st)   // Android asks for this after every widget tap, even to stop
                    stopAll()
                    return START_NOT_STICKY
                }
                runCatching { RadioCarService.pauseCar() }
                ReciteService.stop()
                val goOn = isRecording(st.id) && paused
                current = st.id
                status = Status.LOADING
                begin(st, goOn)
            }
            ACTION_TOGGLE -> {
                val st = station(current) ?: run { stopAll(); return START_NOT_STICKY }
                Ga.ev(this, "radio", st.id, if (paused) "play" else "pause")
                if (paused) {
                    status = Status.LOADING
                    startForegroundNow(st)
                    if (!isRecording(st.id)) urlIndex = 0
                    everPlayed = false; retries = 0; triedMp = false; cancelRetry()
                    startPlayer(st)
                } else {
                    cancelRetry()
                    releasePlayer()
                    status = Status.PAUSED
                    notifyNow(st)
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Start the station from new; goOn = a recording continues from where it stopped. */
    private fun begin(st: Station, goOn: Boolean) {
        startForegroundNow(st)
        releasePlayer()
        if (!goOn) { urlIndex = 0; resumeAt = 0L }
        everPlayed = false; retries = 0; triedMp = false; lastError = ""; cancelRetry()
        startPlayer(st)
    }

    @androidx.annotation.OptIn(markerClass = [UnstableApi::class])
    private fun startPlayer(st: Station) {
        releasePlayer()
        RadioRecorder.begin(st.id)
        try {
            // The stream also goes to the recorder (last 3 minutes, for "Save")
            val http = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setUserAgent(UA)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(20_000)
            val base = DefaultDataSource.Factory(this, http)
            val rec = DataSource.Factory { RecordingDataSource(base.createDataSource()) }
            val p = ExoPlayer.Builder(this).setMediaSourceFactory(DefaultMediaSourceFactory(rec)).build()
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                true
            )
            p.setHandleAudioBecomingNoisy(true)   // headphones out: pause, not through the speaker
            p.setWakeMode(C.WAKE_MODE_NETWORK)
            p.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (player !== p) return
                    if (isPlaying) {
                        // Sound is really coming out
                        everPlayed = true; retries = 0; cancelRetry()
                        if (status != Status.PLAYING) { status = Status.PLAYING; notifyNow(st) }
                    }
                }

                // Headphones out, or another app took the sound for good: show «paused», not «playing»
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (player !== p || playWhenReady) return
                    if (reason != Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS &&
                        reason != Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) return
                    handler.post {
                        if (player !== p) return@post
                        cancelRetry(); releasePlayer(); status = Status.PAUSED; notifyNow(st)
                    }
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (player !== p) return
                    when (state) {
                        Player.STATE_BUFFERING -> {
                            // Data stopped while playing: the stream is cut (ExoPlayer keeps waiting)
                            if (status == Status.PLAYING) { status = Status.LOST; notifyNow(st) }
                            else if (status != Status.LOST) status = Status.LOADING
                        }
                        Player.STATE_ENDED -> if (isRecording(st.id)) stopAll()   // the recording finished
                            else if (current != null) lost(st)   // the station closed the stream
                        else -> {}
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (player !== p) return
                    // It was playing before: keep trying (internet may come back)
                    if (everPlayed) { releasePlayer(); lost(st); return }
                    // Try the next address of this station before giving up
                    if (urlIndex + 1 < st.urls.size) {
                        urlIndex++
                        releasePlayer(); resumeAt = 0L   // another recording: from its start
                        startPlayer(st)
                    } else {
                        releasePlayer()
                        lastError = "E" + error.errorCode
                        if (!triedMp) { triedMp = true; startMediaPlayer(st, 0) }
                        else { status = Status.ERROR; notifyNow(st) }
                    }
                }
            })
            p.setMediaItem(MediaItem.fromUri(st.urls[urlIndex]))
            if (isRecording(st.id) && resumeAt > 0) p.seekTo(resumeAt)
            p.prepare()
            p.playWhenReady = true
            player = p
        } catch (_: Exception) {
            status = Status.ERROR
            notifyNow(st)
        }
    }

    /** Android's own player: try each address of the station. */
    private fun startMediaPlayer(st: Station, idx: Int) {
        releaseMp()
        if (idx >= st.urls.size || current != st.id) { status = Status.ERROR; notifyNow(st); return }
        try {
            val m = android.media.MediaPlayer()
            m.setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
            m.setWakeMode(this, android.os.PowerManager.PARTIAL_WAKE_LOCK)
            m.setDataSource(this, android.net.Uri.parse(st.urls[idx]), mapOf("User-Agent" to UA))
            m.setOnPreparedListener {
                if (mp !== m || current != st.id) return@setOnPreparedListener
                it.start(); everPlayed = true; status = Status.PLAYING; lastError = ""; notifyNow(st)
            }
            m.setOnErrorListener { _, what, extra ->
                if (mp === m) {
                    lastError = "M$what/$extra"
                    if (everPlayed) { releaseMp(); lost(st) } else startMediaPlayer(st, idx + 1)
                }
                true
            }
            m.setOnCompletionListener { if (mp === m && current != null) { if (isRecording(st.id)) stopAll() else { releaseMp(); lost(st) } } }
            mp = m
            m.prepareAsync()
        } catch (e: Exception) {
            lastError = "M:" + (e.javaClass.simpleName)
            startMediaPlayer(st, idx + 1)
        }
    }

    private fun releaseMp() {
        try { mp?.release() } catch (_: Exception) {}
        mp = null
    }

    private fun buildNotification(st: Station): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, L.t("الإذاعة", "Radio"), NotificationManager.IMPORTANCE_LOW)
            ch.setSound(null, null)
            ch.setShowBadge(false)
            nm.deleteNotificationChannel("radio_v1")
            nm.createNotificationChannel(ch)
        }
        fun svc(action: String, code: Int) = PendingIntent.getService(
            this, code, Intent(this, RadioService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPi = PendingIntent.getActivity(
            this, 502, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val playLabel = if (paused) L.t("▶ تشغيل", "▶ Play") else L.t("⏸ إيقاف مؤقت", "⏸ Pause")
        // Lock screen control: a media session shows the station with play / pause on the lock screen
        val ms = session ?: android.support.v4.media.session.MediaSessionCompat(this, "AqrabRadio").also { m ->
            m.setCallback(object : android.support.v4.media.session.MediaSessionCompat.Callback() {
                fun send(a: String) { try { startService(Intent(this@RadioService, RadioService::class.java).setAction(a)) } catch (_: Exception) {} }
                // The car sends «play» by itself when it connects: it must not stop a playing radio
                override fun onPlay() { if (paused) send(ACTION_TOGGLE) }
                override fun onPause() { if (!paused) send(ACTION_TOGGLE) }
                override fun onStop() = send(ACTION_STOP)
            })
            m.isActive = true
            session = m
        }
        try {
            ms.setMetadata(android.support.v4.media.MediaMetadataCompat.Builder()
                .putString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_TITLE, st.label)
                .putString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST, L.t("أقرب مسجد", "Aqrab Masjid"))
                .build())
            ms.setPlaybackState(android.support.v4.media.session.PlaybackStateCompat.Builder()
                .setActions(android.support.v4.media.session.PlaybackStateCompat.ACTION_PLAY or android.support.v4.media.session.PlaybackStateCompat.ACTION_PAUSE or
                    android.support.v4.media.session.PlaybackStateCompat.ACTION_PLAY_PAUSE or android.support.v4.media.session.PlaybackStateCompat.ACTION_STOP)
                .setState(if (paused) android.support.v4.media.session.PlaybackStateCompat.STATE_PAUSED else android.support.v4.media.session.PlaybackStateCompat.STATE_PLAYING,
                    android.support.v4.media.session.PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build())
        } catch (_: Exception) {}
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_mosque)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setStyle(androidx.media.app.NotificationCompat.MediaStyle().setMediaSession(ms.sessionToken).setShowActionsInCompactView(0, 1))
            .setContentTitle(st.label)
            .setContentText(statusText())
            .setContentIntent(openPi)
            .setOngoing(true)
            .setSilent(true)
            .addAction(if (paused) R.drawable.ic_play else R.drawable.ic_pause, playLabel, svc(ACTION_TOGGLE, 503))
            .addAction(R.drawable.ic_close, L.t("✕ إغلاق", "✕ Close").replace("✕", "ⓧ"), svc(ACTION_STOP, 501))
            .build()
    }

    private fun startForegroundNow(st: Station) {
        val n = buildNotification(st)
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(NOTIF_ID, n)
        PrayerWidgets.updateRadio(this)
    }

    private fun notifyNow(st: Station) {
        try { getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(st)) } catch (_: Exception) {}
        PrayerWidgets.updateRadio(this)
    }

    private fun releasePlayer() {
        player?.let { if (it.currentPosition > 0) resumeAt = it.currentPosition }
        try { player?.release() } catch (_: Exception) {}
        player = null
        releaseMp()
    }

    private fun stopAll() {
        cancelRetry()
        releasePlayer()
        current = null
        status = Status.OFF
        PrayerWidgets.updateRadio(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Lock screen control (media session). */
    private var session: android.support.v4.media.session.MediaSessionCompat? = null

    override fun onDestroy() {
        try { session?.isActive = false; session?.release() } catch (_: Exception) {}
        session = null
        cancelRetry()
        releasePlayer()
        current = null
        status = Status.OFF
        PrayerWidgets.updateRadio(this)
        super.onDestroy()
    }
}
