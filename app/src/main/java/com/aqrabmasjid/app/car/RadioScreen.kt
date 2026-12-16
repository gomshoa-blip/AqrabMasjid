package com.aqrabmasjid.app.car

import android.content.ComponentName
import android.content.Context
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.versioning.CarAppApiLevels
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.aqrabmasjid.app.L
import com.aqrabmasjid.app.RadioCarService
import com.aqrabmasjid.app.RadioService

/** Connection from the car screens to the car radio player (RadioCarService). */
object CarRadio {
    var controller: MediaController? = null
        private set

    /** [cb] gets the player, or null if it could not start. Main thread. */
    fun connect(c: Context, cb: (MediaController?) -> Unit) {
        controller?.let { if (it.isConnected) { cb(it); return } }
        val app = c.applicationContext
        val f = MediaController.Builder(app, SessionToken(app, ComponentName(app, RadioCarService::class.java)))
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (CarRadio.controller === controller) CarRadio.controller = null
                }
            })
            .buildAsync()
        f.addListener({
            controller = try { f.get() } catch (_: Exception) { null }
            cb(controller)
        }, ContextCompat.getMainExecutor(app))
    }

    /** The car screen closed: let go of the player, unless a station is still playing. */
    fun releaseIfIdle() {
        val c = controller ?: return
        if (c.playWhenReady && c.playbackState != Player.STATE_IDLE) return
        controller = null
        c.release()
    }
}

/** Radio on the car screen: tap a station to play, tap it again to stop. */
class RadioScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver, Player.Listener {

    private var player: MediaController? = null
    private var failed = false

    init {
        lifecycle.addObserver(this)
    }

    override fun onCreate(owner: LifecycleOwner) = connect()

    private fun connect(then: () -> Unit = {}) {
        CarRadio.connect(carContext) { p ->
            failed = p == null
            if (p != null && lifecycle.currentState != androidx.lifecycle.Lifecycle.State.DESTROYED) {
                player?.removeListener(this)
                player = p
                p.addListener(this)
                then()
            }
            invalidate()
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        player?.removeListener(this)
        player = null
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) = invalidate()
    override fun onPlaybackStateChanged(playbackState: Int) = invalidate()
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = invalidate()
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = invalidate()
    override fun onPlayerError(error: PlaybackException) = invalidate()

    private fun tap(st: RadioService.Station) {
        val p = player?.takeIf { it.isConnected } ?: run { connect { tap(st) }; return }
        val same = p.currentMediaItem?.mediaId == st.id
        if (same && p.playWhenReady && p.playbackState != Player.STATE_IDLE && p.playbackState != Player.STATE_ENDED) {
            p.pause()
            return
        }
        // Recordings go on from where they stopped; live radio always starts from now
        if (same && RadioService.isRecording(st.id) && p.playbackState == Player.STATE_READY) {
            p.play()
            return
        }
        p.setMediaItem(MediaItem.Builder().setMediaId(st.id).build())
        p.prepare()
        p.play()
    }

    private fun stateText(st: RadioService.Station): String {
        val idle = if (RadioService.isRecording(st.id)) L.t("الأذكار", "Adhkar") else L.t("بث مباشر", "Live")
        if (failed) return L.t("تعذر التشغيل · اضغط للمحاولة", "Could not play · tap to retry")
        val p = player
        if (p == null || p.currentMediaItem?.mediaId != st.id) return idle
        return when {
            p.playerError != null -> L.t("تعذر التشغيل · اضغط للمحاولة", "Could not play · tap to retry")
            p.isPlaying -> L.t("يعمل الآن", "Playing now") + "  ·  " + L.t("⏹ إيقاف", "⏹ Stop")
            p.playWhenReady && p.playbackState == Player.STATE_BUFFERING -> L.t("جاري التشغيل…", "Starting…")
            else -> idle
        }
    }

    override fun onGetTemplate(): Template {
        val list = ItemList.Builder()
        (RadioService.STATIONS + RadioService.ADHKAR).take(listLimit()).forEach { st ->
            list.addItem(
                Row.Builder()
                    .setTitle(st.label)
                    .addText(stateText(st))
                    .setOnClickListener { tap(st) }
                    .build()
            )
        }
        return ListTemplate.Builder()
            .setTitle(L.t("الإذاعات", "Radio"))
            .setHeaderAction(Action.BACK)
            .setSingleList(list.build())
            .build()
    }

    /** Some cars show fewer rows while driving. */
    private fun listLimit(): Int {
        if (carContext.carAppApiLevel < CarAppApiLevels.LEVEL_2) return 6
        return carContext.getCarService(ConstraintManager::class.java)
            .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
    }
}
