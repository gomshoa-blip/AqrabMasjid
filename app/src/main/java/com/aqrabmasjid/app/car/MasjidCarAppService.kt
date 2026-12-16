package com.aqrabmasjid.app.car

import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.aqrabmasjid.app.Alerts

/** Entry point for Android Auto. */
class MasjidCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator {
        val debug = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return if (debug) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(): Session = MasjidSession()
}

class MasjidSession : Session() {

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) = CarRadio.releaseIfIdle()
        })
    }

    private val screens: ScreenManager
        get() = carContext.getCarService(ScreenManager::class.java)

    override fun onCreateScreen(intent: Intent): Screen {
        com.aqrabmasjid.app.L.init(carContext)
        // POI app: the first car screen is always the nearest mosques list
        return MosqueListScreen(carContext, isRoot = true)
    }

    override fun onNewIntent(intent: Intent) {
        if (intent.action == Alerts.ACTION_SHOW_MOSQUES) {
            screens.popToRoot()
        }
    }
}
