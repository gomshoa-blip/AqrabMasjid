package com.aqrabmasjid.app

import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Quran radio on the car screen (Android Auto).
 * Android Auto shows the stations as a list; the driver taps one to play.
 * Uses the same stations as the radio on the phone.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class RadioCarService : MediaLibraryService() {

    companion object {
        private const val ROOT = "root"
        /** Running car radio (so the phone radio can pause it). */
        @Volatile var instance: RadioCarService? = null
            private set

        /** Called when the phone radio starts: stop the car radio so both don't play. */
        fun pauseCar() { instance?.player?.pause() }
    }

    private var player: ExoPlayer? = null
    private var session: MediaLibrarySession? = null

    /** Sounds of the phone (radio, Quran, riding dua, adhkar, adhan) in the car's play / stop bar. */
    private var phone: PhoneSound? = null
    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { follow(); ticker.postDelayed(this, 1_000) }
    }

    /** The bar shows what really plays: the car's own radio, or the phone's sound. */
    private fun follow() {
        val s = session ?: return
        val car = player ?: return
        val ph = phone ?: return
        val carOn = car.playWhenReady && car.playbackState != Player.STATE_ENDED
        val short = SoundNow.title != null && !car.isPlaying && car.playbackState != Player.STATE_BUFFERING
        val n = if (carOn && !short) null else ph.find()
        if (n != null) ph.show(n)
        val want: Player = if (n != null) ph else car
        if (s.player !== want) s.player = want
    }

    /** The driver chose a station: close the phone's sound, the car's own player takes over. */
    private fun toCar() {
        val s = session ?: return
        val car = player ?: return
        phone?.stopAll()
        if (s.player !== car) s.player = car
    }

    // The phone's sound already has its own notification: no second one
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        if (session.player === phone) return
        super.onUpdateNotification(session, startInForegroundRequired)
    }
    private var urlIndex = 0

    override fun onCreate() {
        super.onCreate()
        L.init(this)
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
            .setUserAgent(RadioService.UA).setConnectTimeoutMs(15_000).setReadTimeoutMs(20_000)
        val p = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = tryNextUrl()
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // Car radio started: stop the phone radio, so they don't play together
                if (isPlaying) { rounds = 0; ReciteService.stop(); Ga.ev(this@RadioCarService, "car_radio", player?.currentMediaItem?.mediaId ?: "", "play") }
                if (isPlaying) { RadioService.remember(this@RadioCarService, player?.currentMediaItem?.mediaId); PrayerWidgets.updateRadio(this@RadioCarService) }
                if (isPlaying && RadioService.current != null) RadioService.stop(this@RadioCarService)
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // Our own change to the next address is PLAYLIST_CHANGED: do not start again from the first one
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT &&
                    reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) urlIndex = 0
            }
        })
        player = p
        session = MediaLibrarySession.Builder(this, p, Callback()).build()
        instance = this
        // Ready with the last station, so the car's play button works without the phone
        lastStation()?.let { p.setMediaItem(item(it)) }
        phone = PhoneSound(this)
        ticker.post(tick)
    }

    /** All addresses failed (tunnel, no internet): wait and try again, up to 8 times. */
    private var rounds = 0
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    /** A station stream failed: try its next address (each station has backups). */
    private fun tryNextUrl() {
        val p = player ?: return
        val st = RadioService.station(p.currentMediaItem?.mediaId) ?: return
        urlIndex++
        if (urlIndex < st.urls.size) { open(p, st); return }
        urlIndex = 0
        if (RadioService.isRecording(st.id) || rounds >= 8) { rounds = 0; return }
        val wait = minOf(2_000L shl rounds, 30_000L)
        rounds++
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            // Only if the driver did not stop it, or choose another station, meanwhile
            if (player === p && p.playWhenReady && p.playbackState == Player.STATE_IDLE && p.currentMediaItem?.mediaId == st.id) open(p, st)
        }, wait)
    }

    private fun open(p: ExoPlayer, st: RadioService.Station) {
        p.setMediaItem(item(st, urlIndex))
        p.prepare()
        p.play()
    }

    private fun item(st: RadioService.Station, urlIdx: Int = 0): MediaItem =
        MediaItem.Builder()
            .setMediaId(st.id)
            .setUri(st.urls[urlIdx.coerceIn(0, st.urls.size - 1)])
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(st.label)
                    .setArtist(if (RadioService.isRecording(st.id)) L.t("أقرب مسجد", "Aqrab Masjid") else L.t("بث مباشر", "Live"))
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(if (RadioService.isRecording(st.id)) MediaMetadata.MEDIA_TYPE_MUSIC else MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                    // Two titled groups on the car screen: radio stations, then adhkar recordings
                    .setExtras(android.os.Bundle().apply {
                        putString("android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT",
                            if (RadioService.isRecording(st.id)) L.t("الأذكار", "Adhkar") else L.t("الإذاعات", "Radio"))
                    })
                    .setArtworkUri(Uri.parse("android.resource://$packageName/${R.mipmap.ic_launcher}"))
                    .build()
            )
            .build()

    /** Last station the user played (else the first station). */
    private fun lastStation(): RadioService.Station? =
        RadioService.station(RadioService.last(this)) ?: RadioService.STATIONS.firstOrNull()

    private val root: MediaItem
        get() = MediaItem.Builder()
            .setMediaId(ROOT)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(L.t("إذاعة القرآن", "Quran radio"))
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
                    .build()
            )
            .build()

    private inner class Callback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(root, params))

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
            page: Int, pageSize: Int, params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val list = if (parentId == ROOT) (RadioService.STATIONS + RadioService.ADHKAR).map { item(it) } else emptyList()
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(list), params))
        }

        override fun onGetItem(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val st = RadioService.station(mediaId)
            return Futures.immediateFuture(
                if (st != null) LibraryResult.ofItem(item(st), null)
                else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            )
        }

        // Play pressed in the car with nothing loaded: play the last station
        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            urlIndex = 0; rounds = 0
            val list = lastStation()?.let { listOf(item(it)) } ?: emptyList()
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(list, 0, C.TIME_UNSET))
        }

        // The car sends only the station id: add the stream address before playing
        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            urlIndex = 0; rounds = 0
            toCar()
            val out = mediaItems.mapNotNull { m -> RadioService.station(m.mediaId)?.let { item(it) } }.toMutableList()
            return Futures.immediateFuture(out)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        val p = player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        instance = null
        handler.removeCallbacksAndMessages(null)
        ticker.removeCallbacksAndMessages(null)
        session?.release()
        session = null
        phone?.release()
        phone = null
        player?.release()
        player = null
        super.onDestroy()
    }
}
