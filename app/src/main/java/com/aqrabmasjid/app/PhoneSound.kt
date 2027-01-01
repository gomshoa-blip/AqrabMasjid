package com.aqrabmasjid.app

import android.content.Context
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** Short sounds of the phone (riding dua, adhkar page, adhan, saved clip): what plays now and how to stop it. */
object SoundNow {
    var owner: Any? = null
        private set
    var title: String? = null
        private set
    private var stopIt: (() -> Unit)? = null

    fun on(o: Any, t: String, stop: () -> Unit) { owner = o; title = t; stopIt = stop }
    fun off(o: Any) { if (owner === o) { owner = null; title = null; stopIt = null } }
    fun stop() { val f = stopIt; f?.invoke() }
}

/** One sound at a time: before a new sound starts, stop the radio, the recitation, a radio clip and the adhkar. */
fun oneSound(c: Context) {
    SoundNow.stop()
    runCatching { if (RadioService.current != null) RadioService.stop(c) }
    ReciteService.stop()
}

/**
 * Car screen (Android Auto): a sound started by the phone, not by the car's own radio.
 * The car's play / stop bar shows its name and stops it, so the driver does not look for it.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class PhoneSound(private val c: Context) : SimpleBasePlayer(Looper.getMainLooper()) {

    data class Now(val title: String, val from: String, val on: Boolean)

    private var now: Now? = null

    /** What the phone plays (or has paused); null = nothing. */
    fun find(): Now? = current()

    fun show(n: Now) { if (n != now) { now = n; invalidateState() } }

    /** A station was tapped in the car: only one sound. */
    fun stopAll() {
        SoundNow.stop()
        runCatching { if (RadioService.current != null) RadioService.stop(c) }
        ReciteService.stop()
    }

    private fun press(on: Boolean) {
        val n = find() ?: return
        if (n.on == on) return
        when {
            SoundNow.title != null -> SoundNow.stop()
            RadioService.current != null && RadioService.paused == on -> runCatching { RadioService.toggle(c) }
            else -> ReciteService.toggleNow()
        }
        now = find() ?: n.copy(on = false)
    }

    override fun getState(): State {
        val b = State.Builder().setAvailableCommands(COMMANDS)
        val n = now ?: return b.build()
        val meta = MediaMetadata.Builder().setTitle(n.title).setArtist(n.from).setIsPlayable(true).setIsBrowsable(false).build()
        val item = MediaItem.Builder().setMediaId("phone").setMediaMetadata(meta).build()
        return b.setPlaylist(listOf(MediaItemData.Builder("phone").setMediaItem(item).setMediaMetadata(meta).build()))
            .setPlaybackState(Player.STATE_READY)
            .setPlayWhenReady(n.on, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> { press(playWhenReady); return Futures.immediateVoidFuture() }
    override fun handleStop(): ListenableFuture<*> { press(false); return Futures.immediateVoidFuture() }
    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()
    override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()
    // A tap on a station goes to the car's own player before this is used (RadioCarService)
    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> =
        Futures.immediateVoidFuture()

    companion object {
        /** What the phone plays (or has paused), for the car screen and the bottom bar; null = nothing. */
        fun current(): Now? {
            SoundNow.title?.let { return Now(it, L.t("من الجوال", "From the phone"), true) }
            val radio = RadioService.station(RadioService.current)?.let {
                Now(it.label, if (RadioService.isDua(it.id)) L.t("أدعية مسجلة", "Recorded duas") else if (RadioService.isRecording(it.id)) L.t("الأذكار", "Adhkar") else L.t("الإذاعات", "Radio"), !RadioService.paused)
            }
            val quran = ReciteService.now()?.let { Now(it.first, L.t("القرآن الكريم", "Holy Quran"), it.second) }
            return listOfNotNull(radio, quran).let { l -> l.firstOrNull { it.on } ?: l.firstOrNull() }
        }

        private val COMMANDS: Player.Commands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP, Player.COMMAND_PREPARE, Player.COMMAND_RELEASE,
            Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA).build()
    }
}
