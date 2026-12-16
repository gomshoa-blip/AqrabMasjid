package com.aqrabmasjid.app.car
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CarRadioTest {
    @Test fun play() {
        val i = InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync { CarRadio.connect(i.targetContext) { p ->
            Log.i("CARTEST", "connected ${p != null}")
            p?.run { setMediaItem(MediaItem.Builder().setMediaId("quran").build()); prepare(); play() }
        } }
        var ok = false
        for (n in 1..12) { Thread.sleep(2500); i.runOnMainSync { CarRadio.controller!!.let {
            Log.i("CARTEST", "state ${it.playbackState} playing ${it.isPlaying} item ${it.currentMediaItem?.mediaId} title ${it.mediaMetadata.title} err ${it.playerError}"); ok = ok || it.isPlaying } } }
        i.runOnMainSync { CarRadio.controller!!.pause(); CarRadio.releaseIfIdle(); Log.i("CARTEST", "released ${CarRadio.controller == null}") }
        assertTrue(ok)
    }
}
