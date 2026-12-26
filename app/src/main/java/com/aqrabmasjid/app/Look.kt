package com.aqrabmasjid.app

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build

/** Day / night look chosen by the user: "auto" follows the phone. */
object Look {
    /**
     * The app follows the phone at system level; the user's choice is set on each screen by [wrap].
     * (The old way, the system app-level setting, changed one step late: "dark" did nothing and
     * "light" turned the app dark.) Here we only clear that old system setting.
     */
    fun apply(c: Context) {
        if (Build.VERSION.SDK_INT < 31) return
        try {
            c.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(UiModeManager.MODE_NIGHT_AUTO)
        } catch (_: Exception) {}
    }

    /**
     * Every Android: change the night flag for the screen that asks.
     * A very big phone font broke the screens: text still follows the phone, but only up to [maxFont].
     */
    fun wrap(base: Context, maxFont: Float = 1.3f): Context {
        val now = base.resources.configuration
        val flag = when (Prefs.theme(base)) {
            "day" -> Configuration.UI_MODE_NIGHT_NO
            "night" -> Configuration.UI_MODE_NIGHT_YES
            else -> null
        }
        val bigFont = now.fontScale > maxFont
        if (flag == null && !bigFont) return base
        val cfg = Configuration(now)
        if (flag != null) cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or flag
        if (bigFont) cfg.fontScale = maxFont
        return base.createConfigurationContext(cfg)
    }

    fun label(t: String): String = when (t) {
        "day" -> L.t("☀️ نهاري", "☀️ Day")
        "night" -> L.t("🌙 ليلي", "🌙 Night")
        else -> L.t("📱 تلقائي (حسب الجوال)", "📱 Auto (like the phone)")
    }
}
